package app.personalsupervisor.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardViewModelTest {
    @Test
    fun dashboardStartsReady() {
        assertEquals(DashboardState.Ready, DashboardViewModel().state.value)
    }
}
