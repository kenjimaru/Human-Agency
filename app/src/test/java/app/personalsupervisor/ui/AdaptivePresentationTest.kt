package app.personalsupervisor.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptivePresentationTest {
    @Test
    fun windowClassesFollowAvailableWidth() {
        assertEquals(AdaptiveLayout.Compact, adaptiveLayout(599f))
        assertEquals(AdaptiveLayout.Medium, adaptiveLayout(600f))
        assertEquals(AdaptiveLayout.Medium, adaptiveLayout(839f))
        assertEquals(AdaptiveLayout.Expanded, adaptiveLayout(840f))
    }

    @Test
    fun privacyModeHidesTaskTitle() {
        assertEquals("Private objective",
            dedicatedObjectiveTitle(true, "Sensitive task", "Sensitive plan"))
    }

    @Test
    fun privacyModePrefersActiveTitleAndThenPlan() {
        assertEquals("Active task",
            dedicatedObjectiveTitle(false, "Active task", "Plan task"))
        assertEquals("Plan task",
            dedicatedObjectiveTitle(false, null, "Plan task"))
        assertEquals("No objective is active",
            dedicatedObjectiveTitle(false, null, null))
    }

    @Test
    fun dashboardPreferencesDefaultToSafeValues() {
        val preferences = DashboardPreferences()
        assertFalse(preferences.dedicatedEnabled)
        assertFalse(preferences.keepAwake)
        assertFalse(preferences.simplifyPrivacy)
        assertTrue(preferences.showMetrics)
        assertEquals(DashboardDensity.Comfortable, preferences.density)
        assertEquals(ClockPresentation.TwelveHour, preferences.clock)
    }
}
