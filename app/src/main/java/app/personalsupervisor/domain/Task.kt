package app.personalsupervisor.domain

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow

enum class TaskStatus { Pending, InProgress, Completed, Deferred, Cancelled }

data class TaskDetails(
    val title: String,
    val description: String? = null,
    val category: String? = null,
    val goalId: String? = null,
    val importance: Int = 0,
    val estimatedMinutes: Int? = null,
    val deadline: Instant? = null,
) {
    init {
        require(title.isNotBlank()) { "Enter a task title." }
        require(importance in 0..10) { "Importance must be between 0 and 10." }
        require(estimatedMinutes == null || estimatedMinutes >= 0) {
            "Estimated duration must be zero or a positive number of minutes."
        }
    }
}

data class Task(
    val id: String,
    val details: TaskDetails,
    val status: TaskStatus,
    val createdAt: Instant,
    val updatedAt: Instant,
    val completedAt: Instant?,
) {
    val isActive: Boolean
        get() = status != TaskStatus.Completed && status != TaskStatus.Cancelled

    fun isOverdue(now: Instant): Boolean =
        isActive && details.deadline?.isBefore(now) == true

    fun withStatus(next: TaskStatus, now: Instant): Task {
        if (next == status) return this
        return copy(
            status = next,
            updatedAt = now,
            completedAt = now.takeIf { next == TaskStatus.Completed },
        )
    }
}

interface TaskRepository {
    fun observeTasks(): Flow<List<Task>>
    suspend fun create(details: TaskDetails): String
    suspend fun edit(id: String, details: TaskDetails)
    suspend fun setStatus(id: String, status: TaskStatus)
    suspend fun delete(id: String)
}

enum class TaskSort { Deadline, Importance }

private val byDeadline = compareBy<Task, Instant?>(nullsLast(naturalOrder())) { it.details.deadline }
private val byImportance = compareByDescending<Task> { it.details.importance }
private val stableOrder = compareBy<Task> { it.createdAt }.thenBy { it.id }

fun List<Task>.forDisplay(status: TaskStatus?, sort: TaskSort): List<Task> {
    val order = when (sort) {
        TaskSort.Deadline -> byDeadline.then(byImportance)
        TaskSort.Importance -> byImportance.then(byDeadline)
    }
    return filter { status == null || it.status == status }.sortedWith(order.then(stableOrder))
}

data class TaskSummary(
    val pendingCount: Int,
    val completedToday: Int,
    val upcoming: List<Task>,
    val overdue: List<Task>,
)

fun List<Task>.summarize(now: Instant, zone: ZoneId): TaskSummary {
    val today = now.atZone(zone).toLocalDate()
    val scheduled = filter { it.isActive && it.details.deadline != null }
        .sortedWith(byDeadline.then(stableOrder))
    val (overdue, upcoming) = scheduled.partition { it.isOverdue(now) }
    return TaskSummary(
        pendingCount = count { it.status == TaskStatus.Pending },
        completedToday = count {
            it.status == TaskStatus.Completed && it.completedAt?.atZone(zone)?.toLocalDate() == today
        },
        upcoming = upcoming,
        overdue = overdue,
    )
}

/** A gap has no instant. For an overlap, choose the earlier occurrence. */
fun LocalDateTime.resolveDeadline(zone: ZoneId): Instant? =
    zone.rules.getValidOffsets(this).firstOrNull()?.let { toInstant(it) }
