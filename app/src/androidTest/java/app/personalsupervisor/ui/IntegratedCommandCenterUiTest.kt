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
    fun agencyOverviewCardRedactsPrivateTextInVisualAndSemanticTrees() {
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
                    createdAt = now,
                    updatedAt = now,
                ),
            ),
        )

        rule.setContent {
            IntegratedAgencyOverviewCard(
                snapshot = snapshot,
                simplifyPrivacy = true,
                onDecisionOptions = {},
                onAfterActionReview = {},
                onRecovery = {},
            )
        }

        rule.onNodeWithContentDescription("Command Center agency overview, privacy mode active").assertIsDisplayed()
        rule.onNodeWithText("Mission: Private daily mission (Selected)").assertIsDisplayed()
        rule.onNodeWithText(secretMission, substring = true).assertDoesNotExist()
        rule.onNodeWithText(secretTask, substring = true).assertDoesNotExist()
        rule.onNodeWithText("Mission & options").assertIsDisplayed()
        rule.onNodeWithText("After-action review").assertIsDisplayed()
    }
}
