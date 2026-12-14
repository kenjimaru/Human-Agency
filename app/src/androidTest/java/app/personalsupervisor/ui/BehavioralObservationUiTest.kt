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
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BehavioralObservationUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "observation-ui-${UUID.randomUUID()}.db"
    private val now = Instant.parse("2026-12-14T10:00:00Z")
    private val zone = ZoneOffset.UTC
    private val clock = Clock.fixed(now, zone)
    private lateinit var db: TaskDatabase
    private lateinit var tasks: RoomTaskRepository
    private lateinit var activities: RoomActivityRepository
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
        accountability = AccountabilityRepository(db, clock)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(name)
    }

    @Test
    fun b01_b04_b07_observationViewIsReadOnlyRedactsInPrivacyModeAndSupportsCompactAndExpanded() {
        val taskTitle = "Synthetic tax receipt scan"
        val activityTitle = "Scanning tax receipts"
        val unlinkedTitle = "Unlinked tea break"

        val taskId = runBlocking { tasks.create(TaskDetails(taskTitle, estimatedMinutes = 20)) }
        val proposed = OperationalCommitment(
            id = UUID.randomUUID().toString(),
            taskId = taskId,
            planRevisionId = null,
            objective = taskTitle,
            successCriteria = "Receipts stored",
            proposedStart = Instant.parse("2026-12-14T09:30:00Z"),
            acceptedStart = null,
            expectedDurationMinutes = 20,
            targetCompletion = Instant.parse("2026-12-14T10:00:00Z"),
            status = CommitmentStatus.Proposed,
            origin = CommitmentOrigin.Manual,
            created = Instant.parse("2026-12-14T09:00:00Z"),
            accepted = null,
            updated = Instant.parse("2026-12-14T09:00:00Z"),
            completed = null,
        )
        runBlocking {
            accountability.propose(proposed)
            accountability.accept(proposed.id, null, zone, PlanningSettings())
            // Normal manual activity logging with all optional observation fields blank.
            activities.save(
                record = null,
                details = ActivityDetails(
                    title = activityTitle,
                    category = "Maintenance",
                    taskId = taskId,
                    plannedMinutes = 20,
                    description = null,
                    intention = Intention.Unspecified,
                    evaluation = null,
                    notes = null,
                ),
                start = Instant.parse("2026-12-14T09:20:00Z").toEpochMilli(),
                end = Instant.parse("2026-12-14T09:40:00Z").toEpochMilli(),
                duration = 20 * 60_000L,
                acceptOverlap = true,
                requestedId = UUID.randomUUID().toString(),
            )
            activities.save(
                record = null,
                details = ActivityDetails(
                    title = unlinkedTitle,
                    category = "Recovery",
                    taskId = null,
                    plannedMinutes = null,
                    description = null,
                    intention = Intention.Unspecified,
                    evaluation = null,
                    notes = null,
                ),
                start = Instant.parse("2026-12-14T09:45:00Z").toEpochMilli(),
                end = Instant.parse("2026-12-14T09:55:00Z").toEpochMilli(),
                duration = 10 * 60_000L,
                acceptOverlap = true,
                requestedId = UUID.randomUUID().toString(),
            )
        }

        val liveTasks = runBlocking { tasks.observeTasks().first() }
        val liveRecords = runBlocking { activities.observe().first() }
        val liveCommitments = runBlocking { accountability.commitments.first() }
        val beforeTaskCount = liveTasks.size
        val beforeActivityCount = liveRecords.size
        val beforeCommitmentCount = liveCommitments.size

        val activityVm = ActivityViewModel(activities, ActivityClock { Reading(now.toEpochMilli(), 10_000L, 1) })
        val privacy = mutableStateOf(false)
        val layout = mutableStateOf(AdaptiveLayout.Compact)

        ui.setContent {
            SupervisorTheme(ThemeMode.Light) {
                ActivityHistory(
                    modifier = Modifier.fillMaxSize(),
                    vm = activityVm,
                    records = liveRecords,
                    tasks = liveTasks,
                    categories = defaultCategories,
                    zone = zone,
                    commitments = liveCommitments,
                    simplifyPrivacy = privacy.value,
                    layout = layout.value,
                )
            }
        }

        // Evidence view is collapsed by default (zero clutter on normal workflow).
        ui.onNodeWithText("Behavioral evidence").assertIsDisplayed()
        ui.onNodeWithText("Early by 10 min", substring = true).assertDoesNotExist()

        // Owner toggles read-only evidence view.
        ui.onNodeWithText("Behavioral evidence").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Early by 10 min", substring = true).assertExists()
        ui.onAllNodesWithText("Cue: Unknown", substring = true).assertCountEquals(2)
        ui.onNodeWithText("Activity without linked commitment").assertExists()

        // Expanded layout renders both cards cleanly.
        layout.value = AdaptiveLayout.Expanded
        ui.waitForIdle()
        ui.onNodeWithText("Early by 10 min", substring = true).assertExists()
        ui.onNodeWithText("Activity without linked commitment").assertExists()

        // Privacy mode redacts titles from visual text and accessibility semantics.
        privacy.value = true
        ui.waitForIdle()
        ui.onNodeWithText("Privacy mode active", substring = true).assertExists()
        ui.onNodeWithText("Private commitment", substring = true).assertExists()
        // Hide evidence and return to normal workflow; verify zero DB writes occurred.
        ui.onNodeWithText("Hide behavioral evidence").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Behavioral evidence").assertIsDisplayed()

        runBlocking {
            assertEquals(beforeTaskCount, tasks.observeTasks().first().size)
            assertEquals(beforeActivityCount, activities.observe().first().size)
            assertEquals(beforeCommitmentCount, accountability.commitments.first().size)
        }
    }
}
