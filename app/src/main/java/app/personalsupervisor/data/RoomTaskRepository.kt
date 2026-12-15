package app.personalsupervisor.data

import androidx.room.withTransaction
import app.personalsupervisor.domain.Task
import app.personalsupervisor.domain.TaskDetails
import app.personalsupervisor.domain.TaskRepository
import app.personalsupervisor.domain.TaskStatus
import java.time.Clock
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.map

internal class RoomTaskRepository(
    private val database: TaskDatabase,
    private val clock: Clock = Clock.systemUTC(),
) : TaskRepository {
    private val dao = database.tasks()

    override fun observeTasks() = dao.observeAll().map { rows -> rows.map { it.toTask() } }

    override suspend fun create(details: TaskDetails): String {
        val now = clock.instant()
        val task = Task(UUID.randomUUID().toString(), details, TaskStatus.Pending, now, now, null)
        dao.insert(task.toRow())
        return task.id
    }

    override suspend fun edit(id: String, details: TaskDetails) = change(id) {
        it.copy(details = details, updatedAt = clock.instant())
    }

    override suspend fun setStatus(id: String, status: TaskStatus) = change(id) {
        it.withStatus(status, clock.instant())
    }

    override suspend fun delete(id: String) = database.withTransaction {
        check(dao.delete(id) == 1) { "Task is no longer available." }
        database.operational().deleteSpec(id)
        Unit
    }

    private suspend fun change(id: String, transform: (Task) -> Task) {
        database.withTransaction {
            val current = checkNotNull(dao.find(id)) { "Task is no longer available." }.toTask()
            val updated = transform(current)
            if (updated != current) dao.update(updated.toRow())
        }
    }
}

private fun Task.toRow() = TaskRow(
    id, details.title, details.description, details.category, details.goalId, details.importance,
    details.estimatedMinutes, details.deadline?.toEpochMilli(), status.name,
    createdAt.toEpochMilli(), updatedAt.toEpochMilli(), completedAt?.toEpochMilli(),
)

private fun TaskRow.toTask() = Task(
    id,
    TaskDetails(title, description, category, goalId, importance, estimatedMinutes,
        deadline?.let(Instant::ofEpochMilli)),
    TaskStatus.valueOf(status),
    Instant.ofEpochMilli(createdAt),
    Instant.ofEpochMilli(updatedAt),
    completedAt?.let(Instant::ofEpochMilli),
)
