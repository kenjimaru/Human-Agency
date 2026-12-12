package app.personalsupervisor.ui

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class DashboardState {
    Ready,
}

class DashboardViewModel : ViewModel() {
    private val currentState = MutableStateFlow(DashboardState.Ready)
    val state = currentState.asStateFlow()
}
