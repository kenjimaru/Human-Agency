package app.personalsupervisor.platform

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.personalsupervisor.ui.ActivityViewModel
import app.personalsupervisor.ui.DashboardViewModel
import app.personalsupervisor.ui.SupervisorApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val supervisor = application as SupervisorApplication
        val factory = viewModelFactory { initializer { DashboardViewModel(supervisor.tasks) } }
        val activityFactory = viewModelFactory {
            initializer { ActivityViewModel(supervisor.activities, supervisor.clock) }
        }
        setContent { SupervisorApp(viewModel(factory = factory), viewModel(factory = activityFactory)) }
    }
}
