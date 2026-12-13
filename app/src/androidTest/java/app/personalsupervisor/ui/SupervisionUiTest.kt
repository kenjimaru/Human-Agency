package app.personalsupervisor.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SupervisionUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "supervision-ui-${UUID.randomUUID()}.db"
    private val now = Instant.parse("2026-03-28T10:00:00Z")
    private val instant = AtomicReference(now)
    private val zone = ZoneOffset.UTC
    private val clock = object : Clock() {
        override fun instant() = instant.get()
        override fun getZone(): ZoneId = zone
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
    }
    private lateinit var db: TaskDatabase
    private lateinit var repository: InterventionRepository
    private lateinit var accountability: AccountabilityRepository
    private lateinit var vm: SupervisionViewModel
    private val privacy = mutableStateOf(false)
    private val title = "Synthetic chemistry worksheet"

    @Before fun seed() {
        db = TaskDatabase.open(context, name)
        repository = InterventionRepository(db, clock)
        accountability = AccountabilityRepository(db, clock)
        vm = SupervisionViewModel(repository, accountability, clock)
        runBlocking { RoomTaskRepository(db, clock).create(TaskDetails(title, estimatedMinutes = 30)) }
    }

    @After fun cleanup() {
        db.close()
        context.deleteDatabase(name)
    }

    private fun show(restoration: StateRestorationTester? = null) {
        val content: @androidx.compose.runtime.Composable () -> Unit = {
            SupervisorTheme(ThemeMode.Light) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    SupervisionPanel(vm, zone, privacy.value)
                }
            }
        }
        if (restoration == null) ui.setContent(content) else restoration.setContent(content)
    }

    private fun waitFor(label: String) {
        ui.waitUntil(10_000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun tap(label: String) {
        ui.waitUntil(10_000) {
            ui.onAllNodes(hasText(label) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText(label).performScrollTo().performClick()
    }

    private fun screenshot(name: String) {
        if (InstrumentationRegistry.getArguments().getString("capture007d3") != "true" ||
            !Build.MODEL.contains("sdk", ignoreCase = true)) return
        ui.waitForIdle()
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(context.filesDir, "007d3-$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }

    @Test fun reviewModifyRestoreAndAccept() {
        val restoration = StateRestorationTester(ui)
        show(restoration)
        tap("Request supervision review")
        waitFor(title)
        tap("Inspect reasoning")
        ui.onNodeWithText("Accept by", substring = true).performScrollTo()
        screenshot("proposal")
        tap("Modify duration")
        ui.onNodeWithText("Minutes").performTextReplacement("20")
        restoration.emulateSavedInstanceStateRestore()
        ui.onNodeWithText("20").assertExists()
        ui.waitUntil(10_000) {
            ui.onAllNodes(hasText("Validate duration") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("Validate duration").performClick()
        waitFor("Duration updated. Accept to create the commitment.")
        tap("Accept assignment")
        waitFor("Assignment accepted")
        ui.onNodeWithText("View accepted commitment").performScrollTo()
        screenshot("accepted")
        runBlocking {
            val commitment = accountability.commitments.first().single()
            assertEquals(20, commitment.expectedDurationMinutes)
            assertEquals(commitment.id, repository.acceptAssignment(AcceptInterventionAssignment(
                repository.unresolved().single().id), zone))
            assertEquals(1, accountability.commitments.first().size)
        }
    }

    @Test fun expiredReviewRejectsAndPrivacyHidesObjective() {
        show()
        tap("Request supervision review")
        waitFor(title)
        ui.runOnIdle { privacy.value = true }
        ui.onNodeWithText(title, substring = true, useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithText("Accept assignment", useUnmergedTree = true).assertDoesNotExist()
        screenshot("privacy")
        ui.runOnIdle { privacy.value = false }
        waitFor("Accept assignment")
        ui.waitUntil(10_000) { !vm.state.value.busy }
        val row = runBlocking { repository.unresolved().single() }
        ui.runOnIdle {
            instant.set(Instant.ofEpochMilli(row.expires))
            vm.accept(zone, row.id)
        }
        waitFor("This assignment is no longer available.")
        screenshot("rejection")
        assertTrue(runBlocking { accountability.commitments.first().isEmpty() })
    }

    @Test fun snoozePauseAndDeclineThroughPanel() {
        show()
        tap("Request supervision review")
        tap("Snooze")
        waitFor("Assignment snoozed")
        ui.onNodeWithText("Accept assignment").assertDoesNotExist()
        instant.set(now.plusSeconds(60))
        ui.runOnIdle { vm.refresh(zone) }
        waitFor("Accept assignment")
        tap("Pause supervision")
        waitFor("Supervision paused")
        ui.onNodeWithText("Accept assignment").assertDoesNotExist()
        tap("Resume supervision")
        tap("Decline")
        waitFor("Assignment declined.")
        runBlocking {
            assertNull(repository.generateAssignment("unsolicited", setOf(SupervisionTrigger.WorkingDayBegins), zone))
            assertTrue(accountability.commitments.first().isEmpty())
        }
    }

    @Test fun changedAvailabilityRejectsEditedTermsAndObsoletesTheOffer() {
        show()
        tap("Request supervision review")
        tap("Modify duration")
        ui.onNodeWithText("Minutes").performTextReplacement("20")
        runBlocking {
            PlanningRepository(db, clock).save(PlanningSettings(workEnd = java.time.LocalTime.of(10, 4)))
        }
        ui.waitUntil(10_000) {
            ui.onAllNodes(hasText("Validate duration") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("Validate duration").performClick()
        waitFor("This assignment is no longer available.")
        ui.waitUntil(10_000) { !vm.state.value.busy }
        ui.onNodeWithText("Accept assignment").assertDoesNotExist()
        runBlocking {
            assertTrue(accountability.commitments.first().isEmpty())
            assertEquals(InterventionStatus.Superseded.name, repository.resolved().single().status)
        }
    }

    @Test fun selectingNotificationInterventionDisplaysAndHidesInPrivacyMode() {
        val created = runBlocking {
            repository.evaluateProactive("proactive-select", zone)
        }
        assertNotNull(created)
        show()
        ui.runOnIdle { vm.select(zone, checkNotNull(created).id) }
        waitFor(title)
        waitFor("Accept assignment")
        ui.runOnIdle { privacy.value = true }
        ui.onNodeWithText(title, substring = true, useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithText("Accept assignment", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun expandedCapture() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("captureExpanded007d3") == "true")
        assumeTrue(Build.MODEL.contains("sdk", ignoreCase = true))
        val tasks = RoomTaskRepository(db, clock)
        val snapshot = runBlocking { tasks.observeTasks().first() }
        val timerClock = ActivityClock { Reading(instant.get().toEpochMilli(), 1, null) }
        val activities = ActivityViewModel(RoomActivityRepository(db, timerClock) { "fixture" }, timerClock)
        val planning = PlanningViewModel(PlanningRepository(db, clock), RecoveryHistoryRepository(db))
        val dashboard = DashboardViewModel(tasks)
        val accountabilityVm = AccountabilityViewModel(accountability)
        ui.setContent {
            SupervisorTheme(ThemeMode.Light) {
                AdaptiveCommandCenter(Modifier.fillMaxSize(), AdaptiveLayout.Expanded, snapshot, emptyList(),
                    now, zone, false, dashboard, activities, planning, accountabilityVm, vm)
            }
        }
        tap("Request supervision review")
        ui.waitUntil(10_000) {
            ui.onAllNodes(hasText("Accept assignment") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        screenshot("expanded")
    }
}
