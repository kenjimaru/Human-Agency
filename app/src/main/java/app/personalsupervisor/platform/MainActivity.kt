package app.personalsupervisor.platform

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import app.personalsupervisor.ui.ActivityViewModel
import app.personalsupervisor.ui.DashboardViewModel
import app.personalsupervisor.ui.SupervisorApp
import app.personalsupervisor.ui.PlanningViewModel
import app.personalsupervisor.ui.AccountabilityViewModel
import app.personalsupervisor.ui.AnalyticsViewModel
import app.personalsupervisor.ui.OperationalViewModel
import app.personalsupervisor.ui.StrategicMissionViewModel
import app.personalsupervisor.ui.SupervisionViewModel

class MainActivity : ComponentActivity() {
    private var syncIntervalJob: Job? = null

    override fun onStart() {
        super.onStart()
        (application as SupervisorApplication).triggerAutoSync(force = true)
    }

    override fun onResume() {
        super.onResume()
        val app = application as SupervisorApplication
        app.reminderQueue.reconcile()
        app.supervisionQueue.evaluate()
        syncIntervalJob?.cancel()
        syncIntervalJob = lifecycleScope.launch {
            while (isActive) {
                delay(5 * 60_000L)
                app.triggerAutoSync(force = false)
            }
        }
    }

    override fun onPause() {
        syncIntervalJob?.cancel()
        syncIntervalJob = null
        super.onPause()
    }

    override fun onStop() {
        val app = application as SupervisorApplication
        app.triggerAutoSync(force = true)
        app.enqueueBackgroundSync()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val supervisor = application as SupervisorApplication
        val factory = viewModelFactory { initializer { DashboardViewModel(supervisor.tasks) } }
        val activityFactory = viewModelFactory {
            initializer { ActivityViewModel(supervisor.activities, supervisor.clock) }
        }
        val planningFactory = viewModelFactory {
            initializer { PlanningViewModel(supervisor.planning, supervisor.recoveryHistory) }
        }
        val accountabilityFactory = viewModelFactory {
            initializer { AccountabilityViewModel(supervisor.accountability) }
        }
        val supervisionFactory = viewModelFactory {
            initializer { SupervisionViewModel(supervisor.interventions, supervisor.accountability) }
        }
        val analyticsFactory = viewModelFactory {
            initializer { AnalyticsViewModel(supervisor.analytics) }
        }
        val strategicFactory = viewModelFactory {
            initializer { StrategicMissionViewModel(supervisor.strategic) }
        }
        val operationalFactory = viewModelFactory {
            initializer { OperationalViewModel(supervisor.operational) }
        }
        setContent {
            SupervisorApp(viewModel(factory = factory), viewModel(factory = activityFactory),
                viewModel(factory = planningFactory), viewModel(factory = accountabilityFactory),
                viewModel(factory = supervisionFactory), viewModel(factory = analyticsFactory),
                viewModel(factory = strategicFactory), viewModel(factory = operationalFactory))
        }
    }
}
