package app.personalsupervisor.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.data.ActivityRow
import app.personalsupervisor.data.PlanRevision
import app.personalsupervisor.data.TaskDatabase
import app.personalsupervisor.data.TaskRow
import app.personalsupervisor.platform.MainActivity
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun primaryDestinationsAreVisibleAndSwitchable() {
        composeRule.onAllNodesWithText("Command Center").fetchSemanticsNodes().size.let { count ->
            assert(count >= 1)
        }
        composeRule.onAllNodesWithText("Daily Plan")[0].performClick()
        composeRule.onNodeWithText("Daily plan").assertIsDisplayed()
        composeRule.onAllNodesWithText("Tasks")[0].performClick()
    }

    @Test
    fun themePreferenceCanBeSelected() {
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Dark").performClick()
        composeRule.onNodeWithText("Theme preference is stored on this device.").assertIsDisplayed()
    }

    @Test
    fun dailyPlanIncludesIntegratedTimeline() {
        composeRule.onAllNodesWithText("Daily Plan")[0].performClick()
        composeRule.onNodeWithText("Integrated daily timeline").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Planned track").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Actual track").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun accountabilityInterfaceIsAccessible() {
        composeRule.onAllNodesWithText("Daily Plan")[0].performClick()
        composeRule.onNodeWithText("Accountability commitments").performClick()
        composeRule.onNodeWithText("Accountability commitments").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Commitments").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun recoveryEntryAndReasonAssessmentAreAccessible() {
        composeRule.onNodeWithText("I'm losing direction").assertIsDisplayed()
        composeRule.onNodeWithText("I'm losing direction").performClick()
        composeRule.onNodeWithText("Immediate recovery").assertIsDisplayed()
        composeRule.onNodeWithText("Directionless").performClick()
        composeRule.onNodeWithText("Recommended next action").assertIsDisplayed()
    }

    @Test
    fun reviewSkipAndSystemBackReturnToTheirOrigins() {
        val review = "After-action review"
        val home = composeRule.onNodeWithTag("command-center")
        home.performScrollToNode(hasText(review))
        composeRule.onNodeWithText(review).performClick()
        composeRule.onNodeWithText("Skip review").performClick()
        home.assertExists()

        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Accountability analytics").performScrollTo().performClick()
        composeRule.onNodeWithText(review).performClick()
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Accountability analytics").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun dashboardPreferencesAreAvailable() {
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Enable dedicated dashboard mode").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Keep screen awake while dashboard is visible").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Simplify task titles and sensitive details").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Show daily metrics").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Clock:", substring = true).performScrollTo().assertIsDisplayed()

        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val privacySwitch = composeRule.onNode(
            hasContentDescription("Simplify task titles and sensitive details") and isToggleable(),
        )
        privacySwitch.performScrollTo()
        privacySwitch.assertIsOff()
        assertFalse(readDashboardPreferences(targetContext).simplifyPrivacy)
        privacySwitch.performClick()
        privacySwitch.assertIsOn()
        assertTrue(readDashboardPreferences(targetContext).simplifyPrivacy)
        privacySwitch.performClick()
        privacySwitch.assertIsOff()
        assertFalse(readDashboardPreferences(targetContext).simplifyPrivacy)
    }

    @Test
    fun syntheticTimelineFixtureIsVisible() {
        assumeTrue(android.os.Build.MODEL.contains("sdk", ignoreCase = true) ||
            android.os.Build.FINGERPRINT.contains("generic"))
        runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = TaskDatabase.open(context)
        db.openHelper.writableDatabase.execSQL("UPDATE activities SET activeSlot = NULL WHERE activeSlot = 1")
        val taskId = UUID.randomUUID().toString()
        val planId = UUID.randomUUID().toString()
        val activeId = UUID.randomUUID().toString()
        val overlapId = UUID.randomUUID().toString()
        db.tasks().insert(TaskRow(
            taskId, "Synthetic objective", "Focused work", "Education",
            null, 7, 60, Instant.now().plusSeconds(3_600).toEpochMilli(),
            "Pending", Instant.now().toEpochMilli(), Instant.now().toEpochMilli(), null,
        ))
        val start = Instant.now().minusSeconds(45 * 60).toEpochMilli()
        db.activities().insert(ActivityRow(
            activeId, "Synthetic active work", "Education", taskId, 30,
            "Synthetic measured timer", "Planned", 1, null, start, null, null,
            "Timer", "Measured", 1, "synthetic-device",
            start, Instant.now().toEpochMilli(), start - 30 * 60_000L, 7,
        ))
        db.activities().insert(ActivityRow(
            overlapId, "Synthetic overlap", "Education", taskId, 20,
            "Synthetic overlap", "Unplanned", null, null,
            start + 15 * 60_000L, start + 45 * 60_000L, 30 * 60_000L,
            "Manual", "Estimated", null, "synthetic-device",
            start, start + 45 * 60_000L, null, null,
        ))
        db.planning().insert(PlanRevision(
            planId, java.time.LocalDate.now().toString(),
            Instant.now().toEpochMilli(), 2, "Accepted", syntheticPlanPayload(taskId),
        ))
        db.close()

        composeRule.onAllNodesWithText("Daily Plan")[0].performClick()
        composeRule.onNodeWithText("Integrated daily timeline").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Actual track").performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun timerOptionalFieldsCollapsedByDefaultAndReviewNoWrite() {
        composeRule.onNodeWithText("Start an activity").performClick()
        composeRule.onNodeWithText("Start timer").assertIsDisplayed()
        composeRule.onNodeWithText("Optional details (category, plan, notes)").assertIsDisplayed()
        composeRule.onNodeWithText("Notes").assertDoesNotExist()
        composeRule.onNodeWithText("Optional details (category, plan, notes)").performClick()
        composeRule.onNodeWithText("Planned minutes").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Notes").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Back").performClick()
        composeRule.onNodeWithTag("command-center").assertExists()
    }

    @Test
    fun settingsSectionsAndDeliveryHistoryConfirmationPreserveState() {
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Privacy & Display").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Simplify task titles and sensitive details").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Assistance & Notifications").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Data & Local Export").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Export local data (JSON)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("App & Build Info").performScrollTo().assertIsDisplayed()

        // Seed a reminder delivery row and verify Keep vs Delete delivery history confirmation.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val supervisorApp = context.applicationContext as app.personalsupervisor.platform.SupervisorApplication
        val now = Instant.now().toEpochMilli()
        val commitmentId = "p13-commitment-${UUID.randomUUID()}"
        val rowId = "p13-delivery-${UUID.randomUUID()}"
        runBlocking {
            supervisorApp.database.openHelper.writableDatabase.execSQL(
                "DELETE FROM commitments WHERE origin = 'OwnerAccepted'",
            )
            supervisorApp.database.accountability().insertCommitment(
                app.personalsupervisor.data.CommitmentRow(
                    id = commitmentId,
                    taskId = null,
                    planRevisionId = null,
                    objective = "Synthetic reminder fixture",
                    successCriteria = null,
                    proposedStart = null,
                    acceptedStart = now - 12_000_000L,
                    expectedDurationMinutes = 15,
                    targetCompletion = now - 8_000_000L,
                    status = "Completed",
                    origin = app.personalsupervisor.domain.CommitmentOrigin.Manual.name,
                    created = now - 12_000_000L,
                    accepted = now - 12_000_000L,
                    completed = now - 10_000_000L,
                    updated = now - 10_000_000L,
                ),
            )
            supervisorApp.database.reminders().insert(
                app.personalsupervisor.data.ReminderRow(
                    id = rowId,
                    subject = "commitment:$commitmentId",
                    commitmentId = commitmentId,
                    checkpointId = null,
                    purpose = "Check reminder",
                    due = now - 10_000_000L,
                    expires = now - 9_000_000L,
                    followUp = false,
                    state = "Posted",
                    updated = now - 10_000_000L,
                    posted = now - 10_000_000L,
                    reason = null,
                    hidden = false,
                ),
            )
        }

        composeRule.onNodeWithText("Accountability notifications").performScrollTo().performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodes(hasText("Delete notification delivery history") and androidx.compose.ui.test.isEnabled())
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithText("Delete notification delivery history").performScrollTo().performClick()
        composeRule.onNodeWithText("Delete notification delivery history?").assertIsDisplayed()
        composeRule.onNodeWithText("Keep").performClick()
        runBlocking {
            org.junit.Assert.assertFalse(supervisorApp.database.reminders().find(rowId)?.hidden ?: true)
        }

        composeRule.onNodeWithText("Delete notification delivery history").performScrollTo().performClick()
        composeRule.onNodeWithText("Delete delivery history").performClick()
        composeRule.waitUntil(10_000) {
            runBlocking {
                val row = supervisorApp.database.reminders().find(rowId)
                row == null || row.hidden
            }
        }
        runBlocking {
            supervisorApp.database.openHelper.writableDatabase.execSQL(
                "DELETE FROM reminder_delivery WHERE id = ?",
                arrayOf(rowId),
            )
            supervisorApp.database.openHelper.writableDatabase.execSQL(
                "DELETE FROM commitments WHERE id = ?",
                arrayOf(commitmentId),
            )
        }
    }

    private fun syntheticPlanPayload(taskId: String): String {
        val block = JSONObject()
            .put("title", "Synthetic objective")
            .put("start", Instant.now().minusSeconds(60 * 60).toEpochMilli())
            .put("end", Instant.now().minusSeconds(30 * 60).toEpochMilli())
            .put("kind", "Work")
            .put("task", taskId)
            .put("reason", "Synthetic deadline-aware objective")
        return JSONObject()
            .put("blocks", JSONArray().put(block))
            .put("next", block)
            .put("issues", JSONArray().put(JSONObject()
                .put("task", "Synthetic objective")
                .put("reason", "Synthetic overlap fixture")))
            .put("uncertainty", JSONArray().put("Synthetic uncertain duration"))
            .put("alternatives", JSONArray())
            .put("available", 240)
            .put("recorded", 45)
            .put("unrecorded", 195)
            .put("recreation", 0)
            .put("checkpoint", Instant.now().plusSeconds(900).toEpochMilli())
            .put("zone", java.time.ZoneId.systemDefault().id)
            .put("categories", JSONObject())
            .put("deadline", JSONObject.NULL)
            .put("observed", JSONArray())
            .toString()
    }
}
