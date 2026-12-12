package app.personalsupervisor.platform

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.personalsupervisor.ui.DashboardViewModel
import app.personalsupervisor.ui.SupervisorApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repository = (application as SupervisorApplication).tasks
        val factory = viewModelFactory { initializer { DashboardViewModel(repository) } }
        setContent { SupervisorApp(viewModel(factory = factory)) }
    }
}
