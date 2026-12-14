package app.personalsupervisor.domain

import java.time.Clock
import java.time.Instant
import java.time.ZoneId

internal enum class ReminderChannel { Assignments, Checkpoints, Reviews }
internal enum class DeliveryState {
    Scheduled, Eligible, Posted, Opened, Dismissed, Snoozed, Suppressed, Expired, Cancelled, Failure,
}

internal data class ReminderSlot(
    val commitmentId: String,
    val checkpointId: String?,
    val purpose: CheckpointPurpose,
    val due: Instant,
    val expires: Instant,
    val snoozed: Boolean = false,
) {
    val channel get() = when (purpose) {
        CheckpointPurpose.StartConfirmation -> ReminderChannel.Assignments
        CheckpointPurpose.IntermediateProgress -> ReminderChannel.Checkpoints
        else -> ReminderChannel.Reviews
    }
}

internal fun AccountabilityEvaluator.reminderSlots(
    commitments: List<OperationalCommitment>,
    checkpoints: List<ProgressCheckpoint>,
    overrun: (OperationalCommitment) -> Instant?,
    responseMinutes: Int,
): List<ReminderSlot> = buildList {
    for (commitment in commitments) {
        if (commitment.status !in setOf(CommitmentStatus.Accepted, CommitmentStatus.InProgress)) continue
        fun review(purpose: CheckpointPurpose, due: Instant?) {
            if (due != null) add(ReminderSlot(commitment.id, null, purpose, due,
                due.plusSeconds(responseMinutes * 60L)))
        }
        if (commitment.status == CommitmentStatus.Accepted) {
            review(CheckpointPurpose.StartConfirmation, commitment.acceptedStart)
        }
        review(CheckpointPurpose.ExpectedCompletionReview, commitment.targetCompletion)
        if (commitment.status == CommitmentStatus.InProgress) {
            review(CheckpointPurpose.OverrunReview, overrun(commitment))
        }
        checkpoints.filter {
            it.commitmentId == commitment.id && it.reportId == null &&
                it.status !in setOf(CheckpointStatus.Cancelled, CheckpointStatus.Responded)
        }.forEach {
            add(ReminderSlot(it.commitmentId, it.id, it.purpose, it.scheduled,
                it.scheduled.plusSeconds(it.responseWindowMinutes * 60L), it.status == CheckpointStatus.Snoozed))
        }
    }
}

internal data class ReminderLimits(val followUps: Int = 1, val gapMinutes: Int = 15, val hourly: Int = 3) {
    init {
        require(followUps in 0..1 && gapMinutes in 15..120 && hourly in 1..3)
    }

    fun gap(policy: AccountabilityPolicy) = maxOf(gapMinutes, policy.maximumReminderFrequencyMinutes) * 60L
}

internal fun reminderRestriction(
    slot: ReminderSlot,
    now: Instant,
    clock: Clock,
    zone: ZoneId,
    settings: PlanningSettings,
    policy: AccountabilityPolicy,
    capable: Boolean,
    limits: ReminderLimits,
    posts: List<Pair<String, Instant>>,
    subject: String,
    followUp: Boolean = false,
): String? {
    if (!capable) return "Notification delivery disabled"
    if (settings.paused || !policy.permits(now, zone) || !policy.permits(slot.due, zone)) {
        return "Paused, suspended or outside permitted hours"
    }
    val planner = DailyPlanner(clock)
    fun protected(at: Instant) = planner.protected(at.atZone(zone).toLocalDate(), zone, settings)
        .any { at >= it.window.start && at < it.window.end }
    if (protected(now) || protected(slot.due)) return "Protected time"
    if (posts.count { it.second > now.minusSeconds(3600) } >= limits.hourly ||
        posts.any { it.second > now.minusSeconds(60) } ||
        posts.any { it.first == subject && it.second > now.minusSeconds(limits.gap(policy)) } ||
        (followUp && posts.any { it.second > now.minusSeconds(limits.gap(policy)) })) {
        return "Reminder frequency limit"
    }
    return null
}
