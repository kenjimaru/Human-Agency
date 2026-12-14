package app.personalsupervisor.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.data.*
import app.personalsupervisor.domain.*
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AnalyticsUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "analytics-ui-${UUID.randomUUID()}.db"
    private val now = Instant.parse("2026-03-29T15:00:00Z")
    private val zone = ZoneOffset.UTC
    private val clock = Clock.fixed(now, zone)
    private lateinit var db: TaskDatabase
    private lateinit var vm: AnalyticsViewModel
    private val privacy = mutableStateOf(false)

    @Before fun setup() {
        db = TaskDatabase.open(context, name)
        vm = AnalyticsViewModel(AnalyticsRepository(db, clock))
    }

    @After fun cleanup() {
        db.close()
        context.deleteDatabase(name)
    }

    private fun screenshot(label: String) {
        if (InstrumentationRegistry.getArguments().getString("capture007e") != "true" ||
            !Build.MODEL.contains("sdk", ignoreCase = true)) return
        ui.waitForIdle()
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(context.filesDir, "007e-$label.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }

    private fun seedPopulated() = runBlocking {
        val settings = PlanningSettings(wake = LocalTime.of(7, 0), bedtime = LocalTime.of(23, 0),
            workStart = LocalTime.of(8, 0), workEnd = LocalTime.of(18, 0))
        PlanningRepository(db, clock).save(settings)
        val tasks = RoomTaskRepository(db, clock)
        val taskId = tasks.create(TaskDetails("Synthetic analytics study", estimatedMinutes = 45, deadline = now.plusSeconds(3600)))
        tasks.setStatus(taskId, TaskStatus.Completed)

        val cStart = Instant.parse("2026-03-28T10:00:00Z")
        val accountability = AccountabilityRepository(db, Clock.fixed(cStart, zone))
        accountability.propose(OperationalCommitment("c-ui", taskId, null, "Synthetic study commitment", null,
            cStart, null, 45, cStart.plusSeconds(3600), CommitmentStatus.Proposed, CommitmentOrigin.Manual,
            cStart.minusSeconds(60), null, cStart, null))
        accountability.accept("c-ui", CommitmentTerms(cStart, 45, cStart.plusSeconds(3600), null, listOf(cStart.plusSeconds(1800))), zone, settings)
        val cp = accountability.checkpoints("c-ui").first().single()
        AccountabilityRepository(db, Clock.fixed(cStart.plusSeconds(2000), zone)).report(
            ProgressReport("r-ui", "c-ui", cp.id, cStart.plusSeconds(2000),
                ProgressExecutionStatus.Progressing, 70, 15, ObstacleClassification.UnexpectedInterruption, null, null))
        AccountabilityRepository(db, Clock.fixed(cStart.plusSeconds(3000), zone)).transition("c-ui", CommitmentStatus.Completed)

        val interventions = InterventionRepository(db, clock, SupervisionPolicy(cooldownMinutes = 0))
        interventions.insert(
            "int-ui-1",
            InterventionIdentity(InterventionType.InitialAssignment, SupervisionTrigger.WorkingDayBegins, taskId, null, null, "fp-ui", 2),
            """{"objective":"Synthetic analytics study"}""",
            now.plusSeconds(600),
        )
        interventions.transition("int-ui-1", InterventionStatus.Dismissed, now)

        db.activities().insert(ActivityRow(
            id = "act-ui-1", title = "Synthetic analytics study", category = "Education", taskId = taskId,
            plannedMinutes = 45, description = null, intention = "Planned", evaluation = null, notes = null,
            start = cStart.toEpochMilli(), end = cStart.plusSeconds(2700).toEpochMilli(), actual = 45 * 60_000L,
            method = "Timer", confidence = "Measured", activeSlot = null, deviceId = "dev-ui",
            created = cStart.toEpochMilli(), updated = cStart.plusSeconds(2700).toEpochMilli(),
            elapsedAtStart = null, boot = null,
        ))
    }

    @Test
    fun emptyStateAndStateRestorationPreserveSelectedPeriod() {
        val restoration = StateRestorationTester(ui)
        restoration.setContent {
            SupervisorTheme(ThemeMode.Light) {
                AnalyticsScreen(Modifier.fillMaxSize().padding(12.dp), vm, AdaptiveLayout.Compact, zone, privacy.value) {}
            }
        }
        ui.waitUntil(10_000) {
            ui.onAllNodesWithText("No recorded observations in this period").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("No recorded observations in this period").assertExists()
        screenshot("empty")

        // Switch to Last 30 days and emulate configuration/state restoration.
        ui.onNodeWithText("Last 30 days").performClick()
        restoration.emulateSavedInstanceStateRestore()
        ui.onNodeWithText("Last 30 days").assertIsSelected()
        ui.onNodeWithText("Metric definitions and caveats").performScrollTo().performClick()
        ui.onNodeWithText("Hide metric definitions").assertExists()
    }

    @Test
    fun populatedAnalyticsSupportsAccessibilityPrivacyAndCompactCapture() {
        seedPopulated()
        ui.setContent {
            SupervisorTheme(ThemeMode.Light) {
                AnalyticsScreen(Modifier.fillMaxSize().padding(12.dp), vm, AdaptiveLayout.Compact, zone, privacy.value) {}
            }
        }
        ui.waitUntil(10_000) {
            ui.onAllNodesWithText("100% (1/1)").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithContentDescription("Completion rate: 100% (1/1)").assertExists()
        ui.onNodeWithText("Unexpected Interruption", substring = true).performScrollTo().assertExists()
        screenshot("compact-populated")

        // Enable privacy mode -> obstacle details omitted from both UI and semantics tree!
        ui.runOnIdle { privacy.value = true }
        ui.onNodeWithText("Unexpected Interruption", substring = true, useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithText("Privacy mode active", substring = true).assertExists()
    }

    @Test
    fun expandedAnalyticsCapture() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("capture007e") == "true")
        assumeTrue(Build.MODEL.contains("sdk", ignoreCase = true))
        seedPopulated()
        ui.setContent {
            SupervisorTheme(ThemeMode.Light) {
                AnalyticsScreen(Modifier.fillMaxSize().padding(12.dp), vm, AdaptiveLayout.Expanded, zone, false) {}
            }
        }
        ui.waitUntil(10_000) {
            ui.onAllNodesWithText("100% (1/1)").fetchSemanticsNodes().isNotEmpty()
        }
        screenshot("expanded-populated")
    }
}
