package app.personalsupervisor.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal const val ACTION_MAINTENANCE_CONTRACT_VERSION = 2

internal class StaleOperationalRevisionException(message: String) : IllegalStateException(message)

internal data class TaskExecutionSpec(
    val taskId: String,
    val nextAction: String? = null,
    val completionCriterion: String? = null,
    val revision: Int = 1,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    init {
        require(taskId.isNotBlank()) { "Task ID must not be blank." }
        require(nextAction == null || nextAction.length <= 240) { "Next action must be at most 240 characters." }
        require(completionCriterion == null || completionCriterion.length <= 240) {
            "Completion criterion must be at most 240 characters."
        }
        require(revision >= 1) { "Revision must be at least 1." }
    }
}

enum class RecurrenceRuleStatus { Active, Paused, Archived }

internal data class RecurrenceRule(
    val id: String,
    val taskId: String? = null,
    val label: String,
    val cadenceDays: Int,
    val anchorDate: LocalDate,
    val zoneId: String,
    val status: RecurrenceRuleStatus = RecurrenceRuleStatus.Active,
    val revision: Int = 1,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    init {
        require(id.isNotBlank()) { "Rule ID must not be blank." }
        require(label.isNotBlank()) { "Rule label must not be blank." }
        require(label.length <= 160) { "Rule label must be at most 160 characters." }
        require(cadenceDays in 1..3650) { "Cadence days must be between 1 and 3650." }
        require(zoneId.isNotBlank()) { "Zone ID must not be blank." }
        require(revision >= 1) { "Revision must be at least 1." }
    }
}

enum class OccurrenceStatus { Open, Completed, Skipped, Deferred, Unknown }

internal data class RecurrenceOccurrence(
    val id: String,
    val ruleId: String,
    val scheduledLocalDate: LocalDate,
    val zoneId: String,
    val status: OccurrenceStatus = OccurrenceStatus.Open,
    val outcomeNote: String? = null,
    val linkedTaskId: String? = null,
    val linkedActivityId: String? = null,
    val resolvedAt: Instant? = null,
    val revision: Int = 1,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    init {
        require(id.isNotBlank()) { "Occurrence ID must not be blank." }
        require(ruleId.isNotBlank()) { "Rule ID must not be blank." }
        require(zoneId.isNotBlank()) { "Zone ID must not be blank." }
        require(outcomeNote == null || outcomeNote.length <= 300) { "Outcome note must be at most 300 characters." }
        require(revision >= 1) { "Revision must be at least 1." }
    }
}

internal data class ActivityFunctionalContext(
    val activityId: String,
    val functionalCategory: FunctionalCategory = FunctionalCategory.Unknown,
    val functionalIntent: FunctionalIntent = FunctionalIntent.Unknown,
    val revision: Int = 1,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    init {
        require(activityId.isNotBlank()) { "Activity ID must not be blank." }
        require(revision >= 1) { "Revision must be at least 1." }
    }
}

/**
 * Computes the single current canonical occurrence date for an active rule on [today] without
 * generating stacked overdue backfill. Returns null if [today] precedes the rule's anchor date.
 */
internal fun currentCanonicalOccurrenceDate(rule: RecurrenceRule, today: LocalDate): LocalDate? {
    if (rule.status != RecurrenceRuleStatus.Active) return null
    if (today.isBefore(rule.anchorDate)) return null
    val elapsedDays = ChronoUnit.DAYS.between(rule.anchorDate, today)
    val completedCycles = elapsedDays / rule.cadenceDays.toLong()
    return rule.anchorDate.plusDays(completedCycles * rule.cadenceDays.toLong())
}

// --- D1: Concrete action and observable outcome ---

internal sealed interface OutcomeEvidence {
    data class OwnerDeclaredTaskCompleted(val completedAt: Instant?) : OutcomeEvidence
    data class OwnerReportedProgress(
        val reportId: String,
        val status: ProgressExecutionStatus,
        val note: String?,
        val obstacle: ObstacleClassification?,
        val reportedAt: Instant,
    ) : OutcomeEvidence
    data class OwnerDeclaredCommitmentCompleted(
        val commitmentId: String,
        val completedAt: Instant?,
    ) : OutcomeEvidence
    data object NoRecordedOutcome : OutcomeEvidence
}

internal data class ExecutionReview(
    val taskId: String,
    val taskTitle: String,
    val taskStatus: TaskStatus,
    val taskNotes: String?,
    val estimatedMinutes: Int?,
    val linkedMissionId: String?,
    val linkedMissionStatus: DailyMissionStatus?,
    val missionCriterion: String?,
    val activeCommitmentId: String?,
    val commitmentCriteria: String?,
    val recordedActivityCount: Int,
    val recordedDurationMillis: Long,
    val hasUncertainTiming: Boolean,
    val hasActiveTimerForTask: Boolean,
    val unrelatedActiveTimerTitle: String?,
    val outcomeEvidence: List<OutcomeEvidence>,
)

internal fun deriveExecutionReview(
    task: Task,
    mission: DailyMission?,
    commitments: List<OperationalCommitment>,
    reports: List<ProgressReport>,
    activities: List<ActivityRecord>,
    activeActivity: ActivityRecord?,
    now: Instant,
    zone: ZoneId,
): ExecutionReview {
    val taskCommitments = commitments.filter { it.taskId == task.id }
    val activeCommitment = taskCommitments.firstOrNull {
        it.status == CommitmentStatus.Accepted || it.status == CommitmentStatus.InProgress
    }
    val commitmentIds = taskCommitments.map { it.id }.toSet()
    val taskReports = reports
        .filter { it.commitmentId in commitmentIds }
        .sortedByDescending { it.timestamp }

    val taskActivities = activities.filter { it.details.taskId == task.id && !it.active }
    val recordedMillis = overlapFreeDurationMillis(taskActivities)
    val hasUncertain = taskActivities.any { it.confidence == Confidence.Uncertain } ||
        (activeActivity?.details?.taskId == task.id && activeActivity.confidence == Confidence.Uncertain)

    val linkedMission = mission?.takeIf { it.taskId == task.id }
    val evidence = buildList {
        if (task.status == TaskStatus.Completed) {
            add(OutcomeEvidence.OwnerDeclaredTaskCompleted(task.completedAt))
        }
        taskCommitments
            .filter { it.status == CommitmentStatus.Completed }
            .forEach { completedCommitment ->
                add(OutcomeEvidence.OwnerDeclaredCommitmentCompleted(completedCommitment.id, completedCommitment.completed))
            }
        taskReports.forEach { report ->
            add(
                OutcomeEvidence.OwnerReportedProgress(
                    reportId = report.id,
                    status = report.executionStatus,
                    note = report.note,
                    obstacle = report.obstacle,
                    reportedAt = report.timestamp,
                ),
            )
        }
        if (isEmpty()) {
            add(OutcomeEvidence.NoRecordedOutcome)
        }
    }

    val hasActiveForTask = activeActivity?.details?.taskId == task.id
    val unrelatedActiveTitle = activeActivity?.takeIf { it.details.taskId != task.id }?.details?.title

    return ExecutionReview(
        taskId = task.id,
        taskTitle = task.details.title,
        taskStatus = task.status,
        taskNotes = task.details.description?.trim()?.takeIf { it.isNotEmpty() },
        estimatedMinutes = task.details.estimatedMinutes,
        linkedMissionId = linkedMission?.id,
        linkedMissionStatus = linkedMission?.status,
        missionCriterion = linkedMission?.completionCriterion,
        activeCommitmentId = activeCommitment?.id,
        commitmentCriteria = activeCommitment?.successCriteria,
        recordedActivityCount = taskActivities.size,
        recordedDurationMillis = recordedMillis,
        hasUncertainTiming = hasUncertain,
        hasActiveTimerForTask = hasActiveForTask,
        unrelatedActiveTimerTitle = unrelatedActiveTitle,
        outcomeEvidence = evidence,
    )
}

private fun overlapFreeDurationMillis(records: List<ActivityRecord>): Long {
    val intervals = records
        .mapNotNull { record ->
            val end = record.accountedEnd() ?: return@mapNotNull null
            if (end > record.start) record.start to end else null
        }
        .sortedWith(compareBy<Pair<Long, Long>> { it.first }.thenBy { it.second })
    var total = 0L
    var cursor = Long.MIN_VALUE
    for ((start, end) in intervals) {
        val from = maxOf(start, cursor)
        if (end > from) {
            total += end - from
            cursor = end
        }
    }
    return total
}

// --- D2: Maintenance and recurrence (read-only over schema 9 TaskPlanning.recurrenceDays) ---

internal enum class MaintenanceState {
    ReviewDue,
    UnknownCadenceAnchor,
    UpToDate,
    Deferred,
    CompletedOnce,
}

internal data class MaintenanceItem(
    val taskId: String,
    val title: String,
    val taskStatus: TaskStatus,
    val recurrenceDays: Int,
    val lastAnchorDate: LocalDate?,
    val nextReviewDate: LocalDate?,
    val canonicalOccurrenceKey: String?,
    val state: MaintenanceState,
    val explanation: String,
)

internal data class MaintenanceOverview(
    val evaluatedDate: LocalDate,
    val zoneId: ZoneId,
    val items: List<MaintenanceItem>,
    val durableOccurrencesSupported: Boolean = false,
)

internal fun canonicalOccurrenceKey(
    ruleId: String,
    scheduledDate: LocalDate,
    zoneId: ZoneId,
): String = "$ruleId|${scheduledDate}|${zoneId.id}"

internal fun deriveMaintenanceOverview(
    tasks: List<Task>,
    metadata: Map<String, TaskPlanning>,
    now: Instant,
    zone: ZoneId,
): MaintenanceOverview {
    val today = now.atZone(zone).toLocalDate()
    val items = tasks
        .filter { it.status != TaskStatus.Cancelled }
        .mapNotNull { task ->
            val days = metadata[task.id]?.recurrenceDays ?: return@mapNotNull null
            val anchorInstant = metadata[task.id]?.lastProgress ?: task.completedAt
            val anchorDate = anchorInstant?.atZone(zone)?.toLocalDate()
            val nextDate = anchorDate?.plusDays(days.toLong())
            val state = when {
                task.status == TaskStatus.Deferred -> MaintenanceState.Deferred
                task.status == TaskStatus.Completed -> MaintenanceState.CompletedOnce
                anchorDate == null -> MaintenanceState.UnknownCadenceAnchor
                !today.isBefore(nextDate) -> MaintenanceState.ReviewDue
                else -> MaintenanceState.UpToDate
            }
            val explanation = when (state) {
                MaintenanceState.ReviewDue ->
                    "Cadence every $days day(s); last recorded $anchorDate. Ready for review without stacked missed debt."
                MaintenanceState.UnknownCadenceAnchor ->
                    "Cadence every $days day(s); last occurrence is unknown (not classified as missed debt)."
                MaintenanceState.UpToDate ->
                    "Cadence every $days day(s); next review on $nextDate."
                MaintenanceState.Deferred ->
                    "Deferred by owner; cadence ($days day(s)) paused until reopened."
                MaintenanceState.CompletedOnce ->
                    "Marked completed on $anchorDate. Schema 9 has no automatic occurrence table; reopen manually if needed again."
            }
            val key = nextDate?.let { canonicalOccurrenceKey(task.id, it, zone) }
            MaintenanceItem(
                taskId = task.id,
                title = task.details.title,
                taskStatus = task.status,
                recurrenceDays = days,
                lastAnchorDate = anchorDate,
                nextReviewDate = nextDate,
                canonicalOccurrenceKey = key,
                state = state,
                explanation = explanation,
            )
        }
        .sortedWith(
            compareBy<MaintenanceItem> {
                when (it.state) {
                    MaintenanceState.ReviewDue -> 0
                    MaintenanceState.UnknownCadenceAnchor -> 1
                    MaintenanceState.UpToDate -> 2
                    MaintenanceState.Deferred -> 3
                    MaintenanceState.CompletedOnce -> 4
                }
            }.thenBy { it.recurrenceDays }.thenBy { it.taskId },
        )

    return MaintenanceOverview(
        evaluatedDate = today,
        zoneId = zone,
        items = items,
        durableOccurrencesSupported = false,
    )
}

// --- D3: Recovery, recreation and optional explicit functional context ---

internal enum class FunctionalCategory(val label: String) {
    Development("Development"),
    Execution("Execution"),
    Maintenance("Maintenance"),
    Connection("Connection"),
    Recovery("Recovery"),
    Recreation("Recreation"),
    Exploration("Exploration"),
    Displacement("Displacement"),
    Unknown("Unknown"),
}

internal enum class FunctionalIntent(val label: String) {
    Deliberate("Deliberate"),
    Habitual("Habitual"),
    Unplanned("Unplanned"),
    Unknown("Unknown"),
}

internal sealed interface TimerResumptionState {
    data object None : TimerResumptionState
    data class MeasurableOnCurrentBoot(
        val activityId: String,
        val title: String,
        val elapsedMillis: Long,
    ) : TimerResumptionState
    data class UncertainAfterRestartOrReboot(
        val activityId: String,
        val title: String,
        val fallbackElapsedMillis: Long,
    ) : TimerResumptionState
}

internal fun assessTimerResumption(
    active: ActivityRecord?,
    reading: Reading,
): TimerResumptionState {
    if (active == null || !active.active) return TimerResumptionState.None
    val (elapsed, confidence) = active.timing(reading)
    return if (confidence == Confidence.Measured) {
        TimerResumptionState.MeasurableOnCurrentBoot(active.id, active.details.title, elapsed)
    } else {
        TimerResumptionState.UncertainAfterRestartOrReboot(active.id, active.details.title, elapsed)
    }
}

internal data class LegacyActivityContext(
    val activityId: String,
    val title: String,
    val legacyCategory: String,
    val functionalCategory: FunctionalCategory,
    val functionalIntent: FunctionalIntent,
)

/**
 * Legacy schema-9 activities do not carry Directive 002 functional category or intent.
 * Never infer displacement, recovery, or motive from title, app name, duration, or unplanned status.
 */
internal fun projectLegacyActivityContext(record: ActivityRecord): LegacyActivityContext =
    LegacyActivityContext(
        activityId = record.id,
        title = record.details.title,
        legacyCategory = record.details.category,
        functionalCategory = FunctionalCategory.Unknown,
        functionalIntent = FunctionalIntent.Unknown,
    )

internal data class RecoveryAndRecreationSummary(
    val protectedRecoveryCount: Int,
    val recreationBudgetMinutes: Int,
    val recreationRecordedMinutes: Long,
    val timerResumption: TimerResumptionState,
)

internal fun deriveRecoveryAndRecreationSummary(
    settings: PlanningSettings,
    records: List<ActivityRecord>,
    active: ActivityRecord?,
    reading: Reading,
    now: Instant,
    zone: ZoneId,
): RecoveryAndRecreationSummary {
    val today = now.atZone(zone).toLocalDate()
    val allocated = records.allocation(today, zone, until = now.toEpochMilli())
    val recreationMillis = allocated["Entertainment and recreation"] ?: 0L
    val recoveryBlocks = settings.commitments.count {
        it.kind == BlockKind.Recovery && (it.date == null || it.date == today)
    }
    return RecoveryAndRecreationSummary(
        protectedRecoveryCount = recoveryBlocks,
        recreationBudgetMinutes = settings.recreationMinutes,
        recreationRecordedMinutes = Duration.ofMillis(recreationMillis).toMinutes(),
        timerResumption = assessTimerResumption(active, reading),
    )
}
