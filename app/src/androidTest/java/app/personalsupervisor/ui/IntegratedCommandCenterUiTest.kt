package app.personalsupervisor.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.personalsupervisor.domain.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IntegratedCommandCenterUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun homeIntentRedactsMissionAndCriterionInVisualAndSemanticTrees() {
        val now = Instant.parse("2026-12-15T10:00:00Z")
        val utc = ZoneId.of("UTC")
        val secretMission = "Confidential medical appointment"
        val secretTask = "Private tax filing"
        val snapshot = deriveIntegratedCommandCenterSnapshot(
            now = now,
            zone = utc,
            tasks = listOf(
                Task(
                    id = "t1",
                    details = TaskDetails(secretTask, estimatedMinutes = 20),
                    status = TaskStatus.Pending,
                    createdAt = now.minusSeconds(3600),
                    updatedAt = now,
                    completedAt = null,
                ),
            ),
            metadata = emptyMap(),
            settings = PlanningSettings(),
            records = emptyList(),
            active = null,
            acceptedPlanTitle = secretTask,
            acceptedPlanTaskId = "t1",
            acceptedPlanStale = false,
            proposedPlanTitle = null,
            commitments = emptyList(),
            missions = listOf(
                DailyMission(
                    id = "m1",
                    localDate = LocalDate.of(2026, 12, 15),
                    zoneId = "UTC",
                    intention = secretMission,
                    completionCriterion = "P11 synthetic criterion",
                    createdAt = now,
                    updatedAt = now,
                ),
            ),
        )

        val privateMode = androidx.compose.runtime.mutableStateOf(true)
        rule.setContent {
            androidx.compose.foundation.layout.Column {
                HomeIntent(snapshot, privateMode.value, missionKnown = true, acceptedPlan = null, planFinding = null)
            }
        }

        rule.onNodeWithText("Mission: Private daily mission (Selected)").assertIsDisplayed()
        for (unmerged in listOf(false, true)) {
            rule.onNodeWithText(secretMission, substring = true, useUnmergedTree = unmerged).assertDoesNotExist()
            rule.onNodeWithText("P11 synthetic criterion", substring = true, useUnmergedTree = unmerged).assertDoesNotExist()
            rule.onNodeWithText(secretTask, substring = true, useUnmergedTree = unmerged).assertDoesNotExist()
        }

        rule.runOnIdle { privateMode.value = false }
        rule.onNodeWithText(secretMission, substring = true).assertIsDisplayed()
        rule.onNodeWithText("Criterion: P11 synthetic criterion").assertIsDisplayed()
    }
}
