package app.personalsupervisor.domain

import java.time.Instant
import java.time.LocalDate

enum class ObjectiveStatus {
    Active,
    Deferred,
    Completed,
    Archived,
}

internal data class StrategicObjective(
    val id: String,
    val label: String,
    val rationale: String? = null,
    val status: ObjectiveStatus = ObjectiveStatus.Active,
    val revision: Int = 1,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    init {
        require(id.isNotBlank()) { "Objective ID must not be blank." }
        require(label.isNotBlank()) { "Objective label must not be blank." }
        require(label.length <= 160) { "Objective label must be at most 160 characters." }
        require(rationale == null || rationale.length <= 500) { "Objective rationale must be at most 500 characters." }
        require(revision >= 1) { "Objective revision must be at least 1." }
    }
}

enum class DailyMissionStatus {
    Selected,
    Deferred,
    Cleared,
}

internal data class DailyMission(
    val id: String,
    val localDate: LocalDate,
    val zoneId: String,
    val intention: String,
    val completionCriterion: String? = null,
    val objectiveId: String? = null,
    val taskId: String? = null,
    val status: DailyMissionStatus = DailyMissionStatus.Selected,
    val revision: Int = 1,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    init {
        require(id.isNotBlank()) { "Mission ID must not be blank." }
        require(zoneId.isNotBlank()) { "Zone ID must not be blank." }
        require(intention.isNotBlank()) { "Daily mission intention must not be blank." }
        require(intention.length <= 200) { "Daily mission intention must be at most 200 characters." }
        require(completionCriterion == null || completionCriterion.length <= 300) {
            "Completion criterion must be at most 300 characters."
        }
        require(revision >= 1) { "Mission revision must be at least 1." }
    }
}

internal class StaleMissionRevisionException(message: String) : IllegalStateException(message)

internal data class MissionLinkHealth(
    val objective: StrategicObjective?,
    val objectiveMissing: Boolean,
    val objectiveInactive: Boolean,
    val task: Task?,
    val taskMissing: Boolean,
    val taskUnavailable: Boolean,
) {
    val hasWarning: Boolean
        get() = objectiveMissing || objectiveInactive || taskMissing || taskUnavailable
}

internal fun resolveMissionLinks(
    mission: DailyMission,
    objectives: List<StrategicObjective>,
    tasks: List<Task>,
): MissionLinkHealth {
    val objective = mission.objectiveId?.let { id -> objectives.firstOrNull { it.id == id } }
    val objectiveMissing = mission.objectiveId != null && objective == null
    val objectiveInactive = objective != null && objective.status != ObjectiveStatus.Active

    val task = mission.taskId?.let { id -> tasks.firstOrNull { it.id == id } }
    val taskMissing = mission.taskId != null && task == null
    val taskUnavailable = task != null && (!task.isActive || task.status == TaskStatus.Deferred)

    return MissionLinkHealth(
        objective = objective,
        objectiveMissing = objectiveMissing,
        objectiveInactive = objectiveInactive,
        task = task,
        taskMissing = taskMissing,
        taskUnavailable = taskUnavailable,
    )
}
