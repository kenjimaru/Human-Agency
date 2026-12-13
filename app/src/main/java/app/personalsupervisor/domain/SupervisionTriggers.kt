package app.personalsupervisor.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal const val MIN_PROPOSAL_REVIEW_SECONDS = 300L
internal const val DEFAULT_DEADLINE_LEAD_MINUTES = 120L
internal const val COMMITMENT_COMPLETED_RECENCY_SECONDS = 1800L

internal enum class SupervisionUrgency { Routine, TimeSensitive }

internal fun interventionUrgency(type: InterventionType): SupervisionUrgency = when (type) {
    InterventionType.PriorityReview,
    InterventionType.DurationReview,
    InterventionType.TransitionRecommendation,
    InterventionType.CompletionConfirmation,
    InterventionType.ClarificationRequest,
    InterventionType.ObstacleResolution -> SupervisionUrgency.TimeSensitive
    else -> SupervisionUrgency.Routine
}

internal fun interventionChannel(type: InterventionType): ReminderChannel = when (type) {
    InterventionType.InitialAssignment,
    InterventionType.NextAssignment,
    InterventionType.StartConfirmation -> ReminderChannel.Assignments
    InterventionType.ProgressInquiry,
    InterventionType.ClarificationRequest -> ReminderChannel.Checkpoints
    else -> ReminderChannel.Reviews
}

internal fun hasSufficientReviewWindow(
    now: Instant,
    expires: Instant,
    minSeconds: Long = MIN_PROPOSAL_REVIEW_SECONDS,
): Boolean = expires.toEpochMilli() >= now.toEpochMilli() + minSeconds * 1000L

internal data class TriggerDerivationInput(
    val now: Instant,
    val zone: ZoneId,
    val settings: PlanningSettings,
    val availableMinutes: Int,
    val plannerBlocks: List<PlanBlock>,
    val tasks: List<Task>,
    val blockedTaskIds: Set<String>,
    val openCommitments: List<OperationalCommitment>,
    val recentlyCompletedCommitment: Boolean,
    val openCheckpoints: List<ProgressCheckpoint>,
    val activeActivity: ActivityRecord?,
    val activeElapsedMillis: Long?,
    val acceptedPlanStale: Boolean,
    val acceptedPlanUnreadable: Boolean,
    val reportedObstacle: ObstacleClassification?,
    val immediateConflict: Boolean,
    val hasWorkedToday: Boolean,
    val deadlineLeadMinutes: Long = DEFAULT_DEADLINE_LEAD_MINUTES,
)

/**
 * Derives supervision triggers strictly from authoritative persistent records.
 * Never infers distraction, avoidance or inactivity from missing activity records.
 */
internal fun selectSupervisionTriggers(input: TriggerDerivationInput): Set<SupervisionTrigger> = buildSet {
    val active = input.activeActivity
    val plannedMinutes = active?.details?.plannedMinutes
    if (active != null && plannedMinutes != null && input.activeElapsedMillis != null &&
        input.activeElapsedMillis > plannedMinutes * 60_000L) {
        add(SupervisionTrigger.ActivityOverrun)
    }

    if (input.openCheckpoints.any { it.derivedStatus(input.now) == CheckpointStatus.Missed }) {
        add(SupervisionTrigger.MissedCheckpoint)
    }

    if (input.reportedObstacle != null) {
        add(SupervisionTrigger.ReportedObstacle)
    }

    if (input.acceptedPlanStale || input.acceptedPlanUnreadable) {
        add(SupervisionTrigger.StaleOrInfeasiblePlan)
    }

    if (input.immediateConflict) {
        add(SupervisionTrigger.ChangedAvailability)
    }

    val horizon = input.now.plusSeconds(input.deadlineLeadMinutes * 60L)
    val openTaskIds = input.openCommitments.mapNotNull { it.taskId }.toSet()
    val approachingCommitmentDeadline = input.openCommitments.any { commitment ->
        commitment.targetCompletion?.let { it.isAfter(input.now) && !it.isAfter(horizon) } == true
    }
    val approachingTaskDeadline = input.tasks.any { task ->
        task.status in setOf(TaskStatus.Pending, TaskStatus.InProgress) &&
            task.id !in input.blockedTaskIds &&
            task.id !in openTaskIds &&
            task.details.deadline?.let { it.isAfter(input.now) && !it.isAfter(horizon) } == true
    }
    if (approachingCommitmentDeadline || approachingTaskDeadline) {
        add(SupervisionTrigger.ApproachingDeadline)
    }

    if (input.openCommitments.isEmpty() && active == null && input.availableMinutes > 0) {
        val eligibleTaskIds = input.tasks.asSequence()
            .filter { it.status in setOf(TaskStatus.Pending, TaskStatus.InProgress) && it.id !in input.blockedTaskIds }
            .map { it.id }
            .toSet()
        val hasPlannedWork = input.plannerBlocks.any { block ->
            block.kind == BlockKind.Work && block.taskId != null && block.taskId in eligibleTaskIds
        }
        if (hasPlannedWork) {
            when {
                input.recentlyCompletedCommitment -> add(SupervisionTrigger.CommitmentCompleted)
                !input.hasWorkedToday -> add(SupervisionTrigger.WorkingDayBegins)
                else -> add(SupervisionTrigger.NoActiveCommitment)
            }
        } else if (eligibleTaskIds.isNotEmpty()) {
            add(SupervisionTrigger.NoActiveCommitment)
        }
    }
}

internal fun nextSupervisionEvaluationTime(
    now: Instant,
    zone: ZoneId,
    settings: PlanningSettings,
    policy: SupervisionPolicy,
    openCommitments: List<OperationalCommitment>,
    openCheckpoints: List<ProgressCheckpoint>,
    activeActivity: ActivityRecord?,
    activeTimingCertain: Boolean,
    plannedBlocks: List<PlanBlock>,
    snoozeWakeTimes: List<Instant>,
    expirationTimes: List<Instant>,
    lastIntervention: Instant?,
): Instant? {
    val candidates = mutableListOf<Instant>()
    fun consider(instant: Instant?) {
        if (instant != null && instant.isAfter(now)) candidates += instant
    }

    val account = policy.accountability
    val suspendedUntil = account.temporarySuspensionUntil?.takeIf { it.isAfter(now) }
    if (suspendedUntil != null) {
        consider(suspendedUntil)
        expirationTimes.forEach(::consider)
        val maxHorizon = now.plusSeconds(24 * 3600L)
        return candidates.filter { !it.isAfter(maxHorizon) }.minOrNull()
    }
    if (lastIntervention != null && policy.cooldownMinutes > 0) {
        consider(lastIntervention.plusSeconds(policy.cooldownMinutes * 60L))
    }

    val today = now.atZone(zone).toLocalDate()
    fun localAt(date: LocalDate, time: LocalTime): Instant = date.atTime(time).atZone(zone).toInstant()
    consider(localAt(today, settings.workStart))
    consider(localAt(today.plusDays(1), settings.workStart))
    consider(localAt(today, LocalTime.of(account.permittedStartHour, 0)))
    consider(localAt(today.plusDays(1), LocalTime.of(account.permittedStartHour, 0)))
    consider(localAt(today, LocalTime.of(account.quietEndHour, 0)))
    consider(localAt(today.plusDays(1), LocalTime.of(account.quietEndHour, 0)))

    for (commitment in openCommitments) {
        consider(commitment.acceptedStart)
        consider(commitment.targetCompletion)
    }
    for (checkpoint in openCheckpoints) {
        consider(checkpoint.scheduled)
        consider(checkpoint.scheduled.plusSeconds(checkpoint.responseWindowMinutes * 60L))
    }
    if (activeActivity != null && activeTimingCertain && activeActivity.details.plannedMinutes != null) {
        consider(Instant.ofEpochMilli(activeActivity.start + activeActivity.details.plannedMinutes * 60_000L + 1L))
    }
    for (block in plannedBlocks) {
        if (block.kind == BlockKind.Work) {
            consider(block.window.start.minusSeconds(MIN_PROPOSAL_REVIEW_SECONDS))
        }
    }
    snoozeWakeTimes.forEach(::consider)
    expirationTimes.forEach(::consider)

    val maxHorizon = now.plusSeconds(24 * 3600L)
    return candidates.filter { !it.isAfter(maxHorizon) }.minOrNull()
}
