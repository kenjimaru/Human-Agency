package app.personalsupervisor.platform

import android.app.Application
import app.personalsupervisor.data.RoomTaskRepository
import app.personalsupervisor.data.TaskDatabase
import app.personalsupervisor.domain.TaskRepository

class SupervisorApplication : Application() {
    val tasks: TaskRepository by lazy { RoomTaskRepository(TaskDatabase.open(this)) }
}
