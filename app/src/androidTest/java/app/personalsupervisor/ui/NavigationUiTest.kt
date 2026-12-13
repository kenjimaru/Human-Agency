package app.personalsupervisor.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.personalsupervisor.platform.MainActivity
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
}
