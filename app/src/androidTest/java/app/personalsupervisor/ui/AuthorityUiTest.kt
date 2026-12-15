package app.personalsupervisor.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.data.*
import app.personalsupervisor.domain.*
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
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
class AuthorityUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "authority-ui-${UUID.randomUUID()}.db"
    private val now = Instant.parse("2026-12-14T10:00:00Z")
    private val zone = ZoneOffset.UTC
    private val clock = Clock.fixed(now, zone)
    private lateinit var db: TaskDatabase
    private lateinit var interventions: InterventionRepository
    private lateinit var accountability: AccountabilityRepository
    private lateinit var activities: RoomActivityRepository
    private lateinit var tasks: RoomTaskRepository
    private lateinit var planning: PlanningRepository

    @Before
    fun setup() {
        db = TaskDatabase.open(context, name)
        interventions = InterventionRepository(db, clock)
        accountability = AccountabilityRepository(db, clock)
        activities = RoomActivityRepository(
            db,
            ActivityClock { Reading(now.toEpochMilli(), 10_000L, 1) },
            { "test-device" },
        )
        tasks = RoomTaskRepository(db, clock)
        planning = PlanningRepository(db, clock)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(name)
    }

    @Test
    fun supervisionPanelShowsSuggestionProvenanceAndPrivacyRedaction() {
        val taskTitle = "Synthetic quarterly filing"
        runBlocking { tasks.create(TaskDetails(taskTitle, estimatedMinutes = 30)) }
        val vm = SupervisionViewModel(interventions, accountability, clock)
        val privacy = mutableStateOf(false)

        ui.setContent {
            SupervisorTheme(ThemeMode.Light) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    SupervisionPanel(vm, zone, privacy.value)
                }
            }
        }

        ui.waitUntil(10_000) {
            ui.onAllNodes(hasText("Request supervision review") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("Request supervision review").performScrollTo().performClick()

        ui.waitUntil(10_000) {
            ui.onAllNodesWithText("Suggestion (not an accepted obligation) · Owner-requested (not yet accepted)")
                .fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("Suggestion (not an accepted obligation) · Owner-requested (not yet accepted)")
            .assertIsDisplayed()
        // Explicit request is not acceptance: zero commitments created.
        runBlocking { assertEquals(0, accountability.commitments.first().size) }

        privacy.value = true
        ui.waitForIdle()
        ui.onNodeWithText(taskTitle, substring = true, useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithText("Accept assignment", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun activeTimerAndEndorsedPlanAreBothSurfacedInCompactAndExpandedLayouts() {
        val endorsedTaskId = runBlocking {
            tasks.create(TaskDetails("Draft architecture notes", estimatedMinutes = 30))
        }
        val otherTaskId = runBlocking {
            tasks.create(TaskDetails("Replace desk lamp bulb", estimatedMinutes = 15))
        }
        val liveTasks = runBlocking { tasks.observeTasks().first() }
        runBlocking {
            val proposed = planning.propose(
                zone = zone,
                tasks = liveTasks,
                preferred = endorsedTaskId,
                day = now.atZone(zone).toLocalDate(),
            )
            planning.accept(proposed.id)
            planning.propose(zone, liveTasks, preferred = otherTaskId, day = now.atZone(zone).toLocalDate())
            activities.start(
                ActivityDetails(
                    title = "Replacing desk lamp bulb",
                    category = "P11 synthetic private category",
                    taskId = otherTaskId,
                    plannedMinutes = 15,
                    description = null,
                    intention = Intention.Unplanned,
                    evaluation = null,
                    notes = null,
                ),
                requestedId = UUID.randomUUID().toString(),
            )
        }

        val dashboardVm = DashboardViewModel(tasks)
        val activityVm = ActivityViewModel(activities, ActivityClock { Reading(now.toEpochMilli(), 10_000L, 1) })
        val planningVm = PlanningViewModel(planning, RecoveryHistoryRepository(db))
        val accountabilityVm = AccountabilityViewModel(accountability, clock)
        val supervisionVm = SupervisionViewModel(interventions, accountability, clock)
        val layout = mutableStateOf(AdaptiveLayout.Compact)
        val privateMode = mutableStateOf(false)
        val dedicated = mutableStateOf(false)
        val originalRevisions = runBlocking { planning.revisions.first() }

        val liveRecords = runBlocking { activities.observe().first() }

        ui.setContent {
            SupervisorTheme(ThemeMode.Light) {
                AdaptiveCommandCenter(
                    modifier = Modifier.fillMaxSize(),
                    layout = layout.value,
                    tasks = liveTasks,
                    records = liveRecords,
                    now = now,
                    zone = zone,
                    busy = false,
                    viewModel = dashboardVm,
                    activity = activityVm,
                    planning = planningVm,
                    accountability = accountabilityVm,
                    supervision = supervisionVm,
                    preferences = readDashboardPreferences(context).copy(simplifyPrivacy = privateMode.value),
                    dedicated = dedicated.value,
                )
            }
        }

        ui.waitUntil(10_000) {
            ui.onAllNodesWithText("Owner-endorsed plan: Draft architecture notes").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText(DecisionRole.CurrentAction.label).assertIsDisplayed()
        ui.onNodeWithText("Owner-endorsed plan: Draft architecture notes").assertExists()
        ui.onNodeWithText(ActionRelationship.UnrelatedToEndorsed.label).assertExists()

        // Switch to expanded layout and confirm both remain surfaced and active timer is intact.
        layout.value = AdaptiveLayout.Expanded
        ui.waitForIdle()
        ui.onNodeWithText(DecisionRole.CurrentAction.label).assertExists()
        ui.onNodeWithText("Owner-endorsed plan: Draft architecture notes").assertExists()
        ui.onNodeWithText(ActionRelationship.UnrelatedToEndorsed.label).assertExists()
        ui.runOnIdle { privateMode.value = true }
        for (width in AdaptiveLayout.entries) {
            ui.runOnIdle { layout.value = width }
            for (unmerged in listOf(false, true)) {
                for (secret in listOf("Draft architecture notes", "Replacing desk lamp bulb", "P11 synthetic private category")) {
                    ui.onNodeWithText(secret, substring = true, useUnmergedTree = unmerged).assertDoesNotExist()
                    ui.onNodeWithContentDescription(secret, substring = true, useUnmergedTree = unmerged).assertDoesNotExist()
                }
            }
            ui.onNodeWithText("Owner-endorsed plan: Private decision").assertExists()
        }
        ui.runOnIdle { dedicated.value = true }
        ui.onNodeWithText("Replacing desk lamp bulb", useUnmergedTree = true).assertDoesNotExist()
        ui.runOnIdle { privateMode.value = false; dedicated.value = false; layout.value = AdaptiveLayout.Expanded }
        ui.onNodeWithText("Replacing desk lamp bulb").assertExists()
        ui.onNodeWithText("Cancel timer").performClick()
        ui.onNodeWithText("Discard this timer?").assertIsDisplayed()
        ui.onNodeWithText("Keep").performClick()
        runBlocking {
            assertNotNull(db.activities().active())
            assertEquals(originalRevisions, planning.revisions.first())
        }
        ui.onNodeWithText("Cancel timer").performClick()
        ui.onNodeWithText("Discard timer").performClick()
        ui.waitUntil(10_000) { runBlocking { db.activities().active() == null } }
        runBlocking {
            assertEquals(0, activities.observe().first().size)
            assertEquals(originalRevisions, planning.revisions.first())
        }
    }

    @Test
    fun planAndActivityHistoryRedactLoadedSiblingContent() {
        val taskTitle = "P11 synthetic schedule title"
        val activityTitle = "P11 synthetic saved activity"
        val activityCategory = "P11 synthetic saved category"
        val activityDescription = "P11 synthetic saved description"
        val activityNotes = "P11 synthetic saved notes"
        val taskId = runBlocking { tasks.create(TaskDetails(taskTitle, estimatedMinutes = 30)) }
        val taskRows = runBlocking { tasks.observeTasks().first() }
        val (revision, activityRows) = runBlocking {
            val revision = planning.propose(zone, taskRows, preferred = taskId, day = now.atZone(zone).toLocalDate())
            activities.start(
                ActivityDetails(activityTitle, activityCategory, taskId, null, activityDescription,
                    Intention.Planned, null, activityNotes),
                requestedId = UUID.randomUUID().toString(),
            )
            activities.stop(checkNotNull(db.activities().active()).id, false)
            revision to activities.observe().first()
        }
        val activityVm = ActivityViewModel(activities, ActivityClock { Reading(now.toEpochMilli(), 10_000L, 1) })
        val planVm = PlanningViewModel(planning, RecoveryHistoryRepository(db))
        val accountabilityVm = AccountabilityViewModel(accountability, clock)
        val privateMode = mutableStateOf(false)
        val history = mutableStateOf(false)
        planVm.selection.value = revision.id
        ui.setContent {
            SupervisorTheme(ThemeMode.Light) {
                if (history.value) {
                    ActivityHistory(Modifier.fillMaxSize(), activityVm, activityRows, taskRows,
                        listOf(activityCategory), zone, simplifyPrivacy = privateMode.value)
                } else {
                    PlanningContent(Modifier.fillMaxSize(), planVm, activityVm, taskRows, zone,
                        "plan", emptyList(), accountabilityVm, simplifyPrivacy = privateMode.value)
                }
            }
        }

        ui.waitUntil(10_000) {
            ui.onAllNodesWithText(taskTitle, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        ui.runOnIdle { privateMode.value = true }
        for (unmerged in listOf(false, true)) {
            ui.onNodeWithText(taskTitle, substring = true, useUnmergedTree = unmerged).assertDoesNotExist()
        }
        ui.onNodeWithText("Private plan objective").assertExists()

        ui.runOnIdle { history.value = true }
        ui.onNodeWithText("Private activity").assertExists()
        val secrets = listOf(taskTitle, activityTitle, activityCategory, activityDescription, activityNotes)
        for (unmerged in listOf(false, true)) {
            for (secret in secrets) {
                ui.onNodeWithText(secret, substring = true, useUnmergedTree = unmerged).assertDoesNotExist()
                ui.onNodeWithContentDescription(secret, substring = true, useUnmergedTree = unmerged).assertDoesNotExist()
            }
        }
        ui.runOnIdle { privateMode.value = false }
        ui.onNodeWithText(activityTitle).assertExists()
        ui.onNodeWithText(activityNotes).assertExists()
    }

    @Test
    fun analyticsScreenUsesNeutralCheckpointResponseRateLabel() {
        val repo = AnalyticsRepository(db, clock)
        val vm = AnalyticsViewModel(repo)

        ui.setContent {
            SupervisorTheme(ThemeMode.Light) {
                AnalyticsScreen(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    vm = vm,
                    layout = AdaptiveLayout.Compact,
                    zone = zone,
                    simplifyPrivacy = false,
                    close = {},
                )
            }
        }

        ui.waitUntil(10_000) {
            ui.onAllNodesWithText("Checkpoint response rate").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("Checkpoint response rate").assertExists()
        ui.onNodeWithText("Reporting compliance", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }
}
