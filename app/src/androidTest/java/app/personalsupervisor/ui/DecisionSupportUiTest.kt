package app.personalsupervisor.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.data.*
import app.personalsupervisor.domain.*
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DecisionSupportUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "decision-support-ui-${UUID.randomUUID()}.db"
    private val now = Instant.parse("2026-12-14T10:00:00Z")
    private val zone = ZoneOffset.UTC
    private val clock = Clock.fixed(now, zone)
    private lateinit var db: TaskDatabase
    private lateinit var tasks: RoomTaskRepository
    private lateinit var activities: RoomActivityRepository
    private lateinit var planning: PlanningRepository
    private lateinit var accountability: AccountabilityRepository

    @Before
    fun setup() {
        db = TaskDatabase.open(context, name)
        tasks = RoomTaskRepository(db, clock)
        activities = RoomActivityRepository(
            db,
            ActivityClock { Reading(now.toEpochMilli(), 10_000L, 1) },
            { "test-device" },
        )
        planning = PlanningRepository(db, clock)
        accountability = AccountabilityRepository(db, clock)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(name)
    }

    @Test
    fun c01_c05_c06_c08_decisionSupportSeparatesReviewFromCommitPreservesTimerAndRedactsInPrivacy() {
        val feasibleTitle = "Synthetic architecture review"
        val conditionalTitle = "Synthetic unestimated errand"
        val timerTitle = "Synthetic unrelated maintenance"

        runBlocking {
            planning.save(
                PlanningSettings(
                    wake = LocalTime.of(7, 0),
                    bedtime = LocalTime.of(23, 0),
                    workStart = LocalTime.of(9, 0),
                    workEnd = LocalTime.of(18, 0),
                ),
            )
            val t1 = tasks.create(TaskDetails(feasibleTitle, description = "Read section 2", importance = 8, estimatedMinutes = 25))
            tasks.create(TaskDetails(conditionalTitle, importance = 5, estimatedMinutes = null))
            val tTimer = tasks.create(TaskDetails(timerTitle, importance = 3, estimatedMinutes = 15))
            val liveTasks = tasks.observeTasks().first()
            val proposed = planning.propose(zone, liveTasks, preferred = t1, day = now.atZone(zone).toLocalDate())
            planning.accept(proposed.id)
            activities.start(
                ActivityDetails(timerTitle, "Maintenance", tTimer, 15, null, Intention.Unplanned, null, null),
                requestedId = UUID.randomUUID().toString(),
            )
        }

        val liveTasks = runBlocking { tasks.observeTasks().first() }
        val liveRecords = runBlocking { activities.observe().first() }
        val planningVm = PlanningViewModel(planning, RecoveryHistoryRepository(db))
        val accountabilityVm = AccountabilityViewModel(accountability, clock)
        val activityVm = ActivityViewModel(activities, ActivityClock { Reading(now.toEpochMilli(), 10_000L, 1) })
        val strategicRepo = StrategicMissionRepository(db, clock)
        val strategicVm = StrategicMissionViewModel(strategicRepo)
        val privacy = mutableStateOf(false)
        val layout = mutableStateOf(AdaptiveLayout.Compact)

        ui.setContent {
            SupervisorTheme(ThemeMode.Light) {
                DecisionSupportScreen(
                    modifier = Modifier.fillMaxSize(),
                    tasks = liveTasks,
                    records = liveRecords,
                    planning = planningVm,
                    accountability = accountabilityVm,
                    activity = activityVm,
                    strategic = strategicVm,
                    now = now,
                    zone = zone,
                    layout = layout.value,
                    simplifyPrivacy = privacy.value,
                    close = {},
                )
            }
        }

        // Typing a draft does NOT persist a mission until Save daily mission is tapped.
        val missionText = "Synthetic daily focus mission"
        ui.onNodeWithText("Mission intention (unsaved draft)").performScrollTo().performTextInput(missionText)
        ui.waitForIdle()
        runBlocking { assertEquals(0, strategicRepo.missions.first().size) }

        // Explicit Save daily mission persists to Room without creating commitments or stopping active timer.
        ui.onNodeWithText("Save daily mission").performScrollTo().performClick()
        ui.waitUntil(10_000) {
            runBlocking { strategicRepo.missions.first().size == 1 }
        }
        runBlocking {
            assertEquals(missionText, strategicRepo.missions.first().single().intention)
            assertEquals(0, accountability.commitments.first().size)
            assertNotNull(db.activities().active())
        }

        // Viewing shows active timer + endorsed plan + feasible suggestion + conditional clarification without DB writes.
        ui.onNodeWithText("Decision options").assertIsDisplayed()
        ui.onNodeWithText(DecisionRole.CurrentAction.label, substring = true).assertExists()
        ui.onNodeWithText("Owner-endorsed plan: $feasibleTitle").assertExists()
        ui.onNodeWithText(feasibleTitle).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Needs clarification (not guaranteed feasible)").performScrollTo().assertIsDisplayed()

        // Selecting "Choose for review" performs zero writes.
        ui.onAllNodesWithText("Choose for review")[0].performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Propose commitment").performScrollTo().assertIsDisplayed()
        runBlocking {
            assertEquals(0, accountability.commitments.first().size)
            assertNotNull(db.activities().active())
        }

        // Expanded layout & privacy mode redaction (including saved mission text).
        layout.value = AdaptiveLayout.Expanded
        privacy.value = true
        ui.waitForIdle()
        ui.onNodeWithText("Privacy mode active", substring = true).assertExists()
        ui.onNodeWithText(missionText, substring = true, useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithText(feasibleTitle, substring = true, useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithText(timerTitle, substring = true, useUnmergedTree = true).assertDoesNotExist()

        // Explicit Propose commitment creates a Proposed (unaccepted) commitment without stopping the active timer.
        privacy.value = false
        ui.waitForIdle()
        ui.onNodeWithText("Propose commitment").performScrollTo().performClick()
        ui.waitUntil(10_000) {
            runBlocking { accountability.commitments.first().size == 1 }
        }
        runBlocking {
            assertEquals(CommitmentStatus.Proposed, accountability.commitments.first().single().status)
            assertNotNull(db.activities().active())
        }
    }

    @Test
    fun p12_prefilledMissionEditDraftRetentionAndDeleteConfirmation() {
        val today = now.atZone(zone).toLocalDate()
        val strategicRepo = StrategicMissionRepository(db, clock)
        runBlocking {
            strategicRepo.saveDailyMission(
                localDate = today,
                zone = zone,
                intention = "Initial mission",
                completionCriterion = "Initial criterion",
            )
        }
        val strategicVm = StrategicMissionViewModel(strategicRepo)
        val planningVm = PlanningViewModel(planning, RecoveryHistoryRepository(db))
        val accountabilityVm = AccountabilityViewModel(accountability, clock)
        val activityVm = ActivityViewModel(activities, ActivityClock { Reading(now.toEpochMilli(), 10_000L, 1) })
        val privacy = mutableStateOf(false)

        ui.setContent {
            SupervisorTheme(ThemeMode.Light) {
                DecisionSupportScreen(
                    modifier = Modifier.fillMaxSize(),
                    tasks = emptyList(),
                    records = emptyList(),
                    planning = planningVm,
                    accountability = accountabilityVm,
                    activity = activityVm,
                    strategic = strategicVm,
                    now = now,
                    zone = zone,
                    layout = AdaptiveLayout.Compact,
                    simplifyPrivacy = privacy.value,
                    close = {},
                )
            }
        }

        // Prefilled mission edit when Privacy Mode is OFF.
        ui.waitUntil(10_000) {
            ui.onAllNodesWithText("Initial mission").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("Initial criterion").assertExists()

        // Privacy Mode ON blocks editor and hides private mission text in visual & semantic trees.
        privacy.value = true
        ui.waitForIdle()
        ui.onNodeWithText("To edit private details, turn off Privacy Mode explicitly in Settings.").assertExists()
        ui.onNodeWithText("Initial mission", substring = true, useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithText("Initial criterion", substring = true, useUnmergedTree = true).assertDoesNotExist()

        // Privacy OFF restores prefill; edit draft and trigger a stale-revision conflict -> draft must be retained.
        privacy.value = false
        ui.waitForIdle()
        val draftField = ui.onNode(hasSetTextAction() and hasText("Initial mission"))
        draftField.performScrollTo().performTextReplacement("Edited draft mission")
        ui.waitForIdle()

        // Bump revision concurrently in Room while UI holds stale revision 1, then verify draft stays intact.
        runBlocking {
            strategicRepo.saveDailyMission(
                localDate = today,
                zone = zone,
                intention = "Concurrent mission",
                expectedRevision = 1,
            )
        }
        ui.waitForIdle()
        ui.onNodeWithText("Edited draft mission").assertExists()

        // Delete mission confirmation: Keep cancels with zero writes; Delete mission removes record.
        ui.onNodeWithText("Delete mission").performScrollTo().performClick()
        ui.onNodeWithText("Delete daily mission?").assertIsDisplayed()
        ui.onNodeWithText("Keep").performClick()
        runBlocking { assertEquals(1, strategicRepo.missions.first().size) }

        ui.onNodeWithText("Delete mission").performScrollTo().performClick()
        ui.onNodeWithText("Delete daily mission?").assertIsDisplayed()
        val deleteNodes = ui.onAllNodesWithText("Delete mission")
        deleteNodes[deleteNodes.fetchSemanticsNodes().lastIndex].performClick()
        ui.waitUntil(10_000) {
            runBlocking { strategicRepo.missions.first().isEmpty() }
        }
    }
}
