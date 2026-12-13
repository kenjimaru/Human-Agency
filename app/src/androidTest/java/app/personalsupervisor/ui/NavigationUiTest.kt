package app.personalsupervisor.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
        composeRule.onNodeWithText("Integrated daily timeline").assertIsDisplayed()
        composeRule.onNodeWithText("Planned track").assertIsDisplayed()
        composeRule.onNodeWithText("Actual track").assertIsDisplayed()
    }

    @Test
    fun syntheticTimelineFixtureIsVisible() {
        runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = TaskDatabase.open(context)
        db.tasks().insert(TaskRow(
            "timeline-task", "Synthetic objective", "Focused work", "Education",
            null, 7, 60, Instant.now().plusSeconds(3_600).toEpochMilli(),
            "Pending", Instant.now().toEpochMilli(), Instant.now().toEpochMilli(), null,
        ))
        val start = Instant.now().minusSeconds(45 * 60).toEpochMilli()
        db.activities().insert(ActivityRow(
            "timeline-active", "Synthetic active work", "Education", "timeline-task", 30,
            "Synthetic measured timer", "Planned", 1, null, start, null, null,
            "Timer", "Measured", 1, "synthetic-device",
            start, Instant.now().toEpochMilli(), start - 30 * 60_000L, 7,
        ))
        db.activities().insert(ActivityRow(
            "timeline-overlap", "Synthetic overlap", "Education", "timeline-task", 20,
            "Synthetic overlap", "Unplanned", null, null,
            start + 15 * 60_000L, start + 45 * 60_000L, 30 * 60_000L,
            "Manual", "Estimated", null, "synthetic-device",
            start, start + 45 * 60_000L, null, null,
        ))
        db.planning().insert(PlanRevision(
            "timeline-plan", java.time.LocalDate.now().toString(),
            Instant.now().toEpochMilli(), 2, "Accepted", syntheticPlanPayload(),
        ))
        db.close()

        composeRule.onAllNodesWithText("Daily Plan")[0].performClick()
        composeRule.onNodeWithText("Integrated daily timeline").assertIsDisplayed()
        composeRule.onNodeWithText("Synthetic active work").assertIsDisplayed()
        }
    }

    private fun syntheticPlanPayload(): String {
        val block = JSONObject()
            .put("title", "Synthetic objective")
            .put("start", Instant.now().minusSeconds(60 * 60).toEpochMilli())
            .put("end", Instant.now().minusSeconds(30 * 60).toEpochMilli())
            .put("kind", "Work")
            .put("task", "timeline-task")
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
