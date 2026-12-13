package app.personalsupervisor.domain

import java.time.Clock
import java.time.Instant

enum class CommitmentStatus {
    Proposed, Accepted, InProgress, Completed, Deferred, Declined, Cancelled, Superseded,
}

enum class CommitmentOrigin { Manual, Planner, Recovery }

data class OperationalCommitment(
    val id: String,
    val taskId: String?,
    val planRevisionId: String?,
    val objective: String,
    val successCriteria: String?,
    val proposedStart: Instant?,
    val acceptedStart: Instant?,
    val expectedDurationMinutes: Int?,
    val targetCompletion: Instant?,
    val status: CommitmentStatus,
    val origin: CommitmentOrigin,
    val created: Instant,
    val accepted: Instant?,
    val updated: Instant,
    val completed: Instant?,
) {
    fun canTransition(next: CommitmentStatus): Boolean = when (status) {
        CommitmentStatus.Proposed -> next in setOf(
            CommitmentStatus.Accepted,
            CommitmentStatus.Deferred,
            CommitmentStatus.Declined,
            CommitmentStatus.Cancelled,
        )
        CommitmentStatus.Accepted -> next in setOf(
            CommitmentStatus.InProgress,
            CommitmentStatus.Completed,
            CommitmentStatus.Deferred,
            CommitmentStatus.Cancelled,
            CommitmentStatus.Superseded,
        )
        CommitmentStatus.InProgress -> next in setOf(
            CommitmentStatus.Completed,
            CommitmentStatus.Deferred,
            CommitmentStatus.Cancelled,
            CommitmentStatus.Superseded,
        )
        CommitmentStatus.Completed,
        CommitmentStatus.Deferred,
        CommitmentStatus.Declined,
        CommitmentStatus.Cancelled,
        CommitmentStatus.Superseded -> false
    }

    fun withStatus(next: CommitmentStatus, now: Instant): OperationalCommitment {
        require(canTransition(next)) { "Invalid commitment transition: $status -> $next." }
        return copy(
            status = next,
            accepted = if (next == CommitmentStatus.Accepted) now else accepted,
            acceptedStart = if (next == CommitmentStatus.Accepted) proposedStart else acceptedStart,
            updated = now,
            completed = if (next == CommitmentStatus.Completed) now else completed,
        )
    }

    fun isOverdue(now: Instant): Boolean =
        status in setOf(
            CommitmentStatus.Accepted,
            CommitmentStatus.InProgress,
        ) && targetCompletion?.isBefore(now) == true
}

enum class CheckpointStatus {
    Scheduled, Due, AwaitingResponse, Responded, Snoozed, Missed, Cancelled,
}

enum class CheckpointPurpose {
    StartConfirmation,
    IntermediateProgress,
    PlannedStoppingPoint,
    ExpectedCompletionReview,
    OverrunReview,
}

enum class ProgressExecutionStatus {
    NotStarted,
    Started,
    Progressing,
    Blocked,
    Interrupted,
    Completed,
    NeedsRescheduling,
    NoLongerApplicable,
}

enum class ObstacleClassification {
    MissingInformation,
    UnresolvedPrerequisite,
    UnexpectedInterruption,
    InsufficientAvailableTime,
    UnderestimatedWorkload,
    DifficultyInitiating,
    Distraction,
    ReducedCapacity,
    ChangedPriorities,
    Other,
    Unspecified,
}

data class ProgressCheckpoint(
    val id: String,
    val commitmentId: String,
    val scheduled: Instant,
    val purpose: CheckpointPurpose,
    val expectedReportType: ProgressExecutionStatus,
    val responseWindowMinutes: Int,
    val status: CheckpointStatus,
    val created: Instant,
    val resolved: Instant?,
    val reportId: String?,
) {
    fun derivedStatus(now: Instant): CheckpointStatus = when (status) {
        CheckpointStatus.Cancelled,
        CheckpointStatus.Responded -> status
        CheckpointStatus.Snoozed -> if (now.isBefore(scheduled)) status else responseState(now)
        CheckpointStatus.Scheduled,
        CheckpointStatus.Due,
        CheckpointStatus.AwaitingResponse,
        CheckpointStatus.Missed -> responseState(now)
    }

    private fun responseState(now: Instant): CheckpointStatus {
        val deadline = scheduled.plusSeconds(responseWindowMinutes * 60L)
        return when {
            now.isBefore(scheduled) -> CheckpointStatus.Scheduled
            now.isBefore(deadline) -> CheckpointStatus.AwaitingResponse
            else -> CheckpointStatus.Missed
        }
    }

    fun expireOrRespond(now: Instant, reportId: String?): ProgressCheckpoint =
        copy(
            status = if (reportId != null) CheckpointStatus.Responded else derivedStatus(now),
            resolved = if (reportId != null) now else resolved,
            reportId = reportId ?: this.reportId,
        )
}

data class ProgressReport(
    val id: String,
    val commitmentId: String,
    val checkpointId: String?,
    val timestamp: Instant,
    val executionStatus: ProgressExecutionStatus,
    val progressPercent: Int?,
    val remainingMinutes: Int?,
    val obstacle: ObstacleClassification?,
    val revisedCompletion: Instant?,
    val note: String?,
) {
    init {
        require(progressPercent == null || progressPercent in 0..100)
        require(remainingMinutes == null || remainingMinutes >= 0)
        require(note == null || note.length <= 500) { "Keep the note to 500 characters." }
    }
}

enum class AccountabilityLevel { Level0Disabled, Level1Advisory, Level2Structured, Level3High }

data class AccountabilityPolicy(
    val assistanceEnabled: Boolean = true,
    val level: AccountabilityLevel = AccountabilityLevel.Level1Advisory,
    val preferredCheckpointFrequencyMinutes: Int = 60,
    val responseWindowMinutes: Int = 30,
    val maximumReminderFrequencyMinutes: Int = 120,
    val permittedStartHour: Int = 7,
    val permittedEndHour: Int = 22,
    val quietStartHour: Int = 22,
    val quietEndHour: Int = 7,
    val temporarySuspensionUntil: Instant? = null,
    val preferredDirectness: Int = 2,
) {
    init {
        require(preferredCheckpointFrequencyMinutes in 5..1440)
        require(responseWindowMinutes in 1..1440)
        require(maximumReminderFrequencyMinutes in 1..1440)
        require(permittedStartHour in 0..23 && permittedEndHour in 0..23)
        require(quietStartHour in 0..23 && quietEndHour in 0..23)
        require(preferredDirectness in 1..3)
    }

    fun isSuspended(now: Instant): Boolean =
        !assistanceEnabled || temporarySuspensionUntil?.isAfter(now) == true
}

enum class AccountabilityResponse {
    RequestStartConfirmation,
    RequestProgressReport,
    ContinueCurrentObjective,
    ReviewApproachingStoppingPoint,
    RequestUpdatedEstimate,
    SuggestShortActivation,
    ResolvePrerequisite,
    SuggestRescheduling,
    SuggestLegitimateRecovery,
    RequestCompletionConfirmation,
    NoInterventionRequired,
}

data class AccountabilityRecommendation(
    val response: AccountabilityResponse,
    val explanation: String,
    val commitmentId: String?,
    val checkpointId: String?,
)

internal data class AccountabilityEvaluationContext(
    val commitment: OperationalCommitment?,
    val now: Instant,
    val checkpoints: List<ProgressCheckpoint>,
    val reports: List<ProgressReport>,
    val activeActivity: ActivityRecord?,
    val policy: AccountabilityPolicy,
    val unresolvedPrerequisites: List<String>,
    val availableMinutes: Int,
    val inProtectedPeriod: Boolean,
    val planStale: Boolean,
    val reading: Reading? = null,
)

object CommitmentTransitions {
    fun accept(commitment: OperationalCommitment, now: Instant): OperationalCommitment =
        commitment.withStatus(CommitmentStatus.Accepted, now)

    fun start(commitment: OperationalCommitment, now: Instant): OperationalCommitment =
        commitment.withStatus(CommitmentStatus.InProgress, now)

    fun complete(commitment: OperationalCommitment, now: Instant): OperationalCommitment =
        commitment.withStatus(CommitmentStatus.Completed, now)

    fun decline(commitment: OperationalCommitment, now: Instant): OperationalCommitment =
        commitment.withStatus(CommitmentStatus.Declined, now)

    fun defer(commitment: OperationalCommitment, now: Instant): OperationalCommitment =
        commitment.withStatus(CommitmentStatus.Deferred, now)

    fun cancel(commitment: OperationalCommitment, now: Instant): OperationalCommitment =
        commitment.withStatus(CommitmentStatus.Cancelled, now)
}

object ProgressCheckpointRules {
    fun generate(
        commitment: OperationalCommitment,
        policy: AccountabilityPolicy,
        clock: Clock,
    ): List<ProgressCheckpoint> {
        if (policy.isSuspended(clock.instant()) || policy.level == AccountabilityLevel.Level0Disabled ||
            commitment.status != CommitmentStatus.Accepted) return emptyList()
        val now = clock.instant()
        val duration = commitment.expectedDurationMinutes ?: 0
        if (duration < 15) return emptyList()
        val start = commitment.acceptedStart ?: commitment.proposedStart ?: now
        val response = policy.responseWindowMinutes
        val count = when (policy.level) {
            AccountabilityLevel.Level0Disabled -> 0
            AccountabilityLevel.Level1Advisory -> if (duration >= 30) 1 else 0
            AccountabilityLevel.Level2Structured -> if (duration >= 60) 2 else 1
            AccountabilityLevel.Level3High -> if (duration >= 45) 3 else 1
        }
        return (1..count).map { index ->
            val offset = minOf(duration * 60L * index / (count + 1),
                policy.preferredCheckpointFrequencyMinutes * 60L * index)
            val scheduled = start.plusSeconds(offset)
            ProgressCheckpoint(
                id = "${commitment.id}-checkpoint-$index",
                commitmentId = commitment.id,
                scheduled = scheduled,
                purpose = if (index == count && duration >= 30)
                    CheckpointPurpose.PlannedStoppingPoint
                else CheckpointPurpose.IntermediateProgress,
                expectedReportType = ProgressExecutionStatus.Progressing,
                responseWindowMinutes = response,
                status = if (scheduled.isAfter(now)) CheckpointStatus.Scheduled
                else CheckpointStatus.AwaitingResponse,
                created = now,
                resolved = null,
                reportId = null,
            )
        }
    }
}

internal object AccountabilityEvaluator {
    fun evaluate(context: AccountabilityEvaluationContext): AccountabilityRecommendation {
        val commitment = context.commitment
            ?: return AccountabilityRecommendation(
                AccountabilityResponse.NoInterventionRequired,
                "No operational commitment is currently active.",
                null,
                null,
            )
        if (context.policy.isSuspended(context.now) || context.policy.level == AccountabilityLevel.Level0Disabled) {
            return AccountabilityRecommendation(
                AccountabilityResponse.NoInterventionRequired,
                "Accountability assistance is paused or suspended.",
                commitment.id,
                null,
            )
        }
        if (commitment.status == CommitmentStatus.Deferred ||
            commitment.status == CommitmentStatus.Declined ||
            commitment.status == CommitmentStatus.Cancelled ||
            commitment.status == CommitmentStatus.Completed || commitment.status == CommitmentStatus.Superseded) {
            return AccountabilityRecommendation(
                AccountabilityResponse.NoInterventionRequired,
                "The commitment is no longer active.",
                commitment.id,
                null,
            )
        }
        if (context.unresolvedPrerequisites.isNotEmpty()) {
            return AccountabilityRecommendation(
                AccountabilityResponse.ResolvePrerequisite,
                "An unresolved prerequisite must be addressed before execution.",
                commitment.id,
                null,
            )
        }
        if (context.inProtectedPeriod) {
            return AccountabilityRecommendation(
                AccountabilityResponse.SuggestLegitimateRecovery,
                "The protected period remains reserved and should not be interrupted.",
                commitment.id,
                null,
            )
        }
        val report = context.reports.maxWithOrNull(compareBy<ProgressReport> { it.timestamp }.thenBy { it.id })
        report?.let {
            val response = when {
                it.obstacle == ObstacleClassification.ReducedCapacity -> AccountabilityResponse.SuggestLegitimateRecovery
                it.obstacle == ObstacleClassification.UnresolvedPrerequisite -> AccountabilityResponse.ResolvePrerequisite
                it.executionStatus == ProgressExecutionStatus.NeedsRescheduling -> AccountabilityResponse.SuggestRescheduling
                it.obstacle in setOf(ObstacleClassification.InsufficientAvailableTime,
                    ObstacleClassification.UnderestimatedWorkload) -> AccountabilityResponse.RequestUpdatedEstimate
                it.executionStatus == ProgressExecutionStatus.NotStarted -> AccountabilityResponse.SuggestShortActivation
                it.executionStatus == ProgressExecutionStatus.Blocked -> AccountabilityResponse.ResolvePrerequisite
                it.executionStatus == ProgressExecutionStatus.Interrupted -> AccountabilityResponse.SuggestRescheduling
                else -> null
            }
            if (response != null) return AccountabilityRecommendation(response, when (response) {
                AccountabilityResponse.SuggestLegitimateRecovery -> "Review capacity and consider a recovery period."
                AccountabilityResponse.ResolvePrerequisite -> "Review the reported obstacle and consider resolving it or asking for assistance."
                AccountabilityResponse.RequestUpdatedEstimate -> "Review the remaining estimate and available working time."
                AccountabilityResponse.SuggestShortActivation -> "Consider a short first step when you are ready."
                else -> "Review whether to resume the objective or revise the commitment."
            }, commitment.id, it.checkpointId)
        }
        val due = context.checkpoints
            .map { it.expireOrRespond(context.now, null) }
            .filter { it.derivedStatus(context.now) == CheckpointStatus.AwaitingResponse ||
                it.derivedStatus(context.now) == CheckpointStatus.Missed }
            .sortedBy { it.scheduled }
            .firstOrNull()
        if (due != null) {
            val missed = due.derivedStatus(context.now) == CheckpointStatus.Missed
            return AccountabilityRecommendation(
                if (missed) AccountabilityResponse.RequestProgressReport
                else AccountabilityResponse.RequestProgressReport,
                if (missed)
                    "The response window elapsed without a report. No reason is assumed."
                else "A progress report is due for the checkpoint.",
                commitment.id,
                due.id,
            )
        }
        if (context.activeActivity != null && commitment.taskId != null &&
            context.activeActivity.details.taskId == commitment.taskId) {
            val elapsed = context.activeActivity.timing(
                context.reading ?: Reading(context.now.toEpochMilli(), 0L, null)
            ).first
            val planned = context.activeActivity.details.plannedMinutes
            if (planned != null && elapsed > planned * 60_000L) {
                return AccountabilityRecommendation(
                    AccountabilityResponse.ReviewApproachingStoppingPoint,
                    "The associated activity exceeds its planned duration.",
                    commitment.id,
                    null,
                )
            }
            return AccountabilityRecommendation(
                AccountabilityResponse.ContinueCurrentObjective,
                "Continue the current objective and review the next checkpoint.",
                commitment.id,
                null,
            )
        }
        if (commitment.status == CommitmentStatus.Accepted) {
            val duration = commitment.expectedDurationMinutes
            val response = if (duration != null && duration <= 10)
                AccountabilityResponse.SuggestShortActivation
            else AccountabilityResponse.RequestStartConfirmation
            return AccountabilityRecommendation(
                response,
                if (duration != null && duration <= 10)
                    "Use a short activation session before completing the objective."
                else "Confirm whether to begin the accepted objective.",
                commitment.id,
                null,
            )
        }
        if (context.planStale) {
            return AccountabilityRecommendation(
                AccountabilityResponse.SuggestRescheduling,
                "The associated plan changed and this commitment should be reviewed.",
                commitment.id,
                null,
            )
        }
        if (context.availableMinutes <= 0) {
            return AccountabilityRecommendation(
                AccountabilityResponse.SuggestRescheduling,
                "No usable working time is currently identified.",
                commitment.id,
                null,
            )
        }
        if (report?.executionStatus == ProgressExecutionStatus.Progressing) {
            return AccountabilityRecommendation(AccountabilityResponse.ContinueCurrentObjective,
                "Continue the objective and review the next checkpoint.", commitment.id, null)
        }
        return AccountabilityRecommendation(
            AccountabilityResponse.RequestCompletionConfirmation,
            "Confirm the objective status or report remaining work.",
            commitment.id,
            null,
        )
    }

}

internal data class CommitmentTerms(
    val start: Instant?, val duration: Int?, val target: Instant?, val criteria: String?,
    val checkpointTimes: List<Instant>? = null,
) {
    init {
        require(duration == null || duration in 1..10080) { "Enter a duration from 1 to 10080 minutes." }
        require(start == null || target == null || target >= start) { "Target must follow the start." }
        require(checkpointTimes == null || checkpointTimes.size <= 12 &&
            checkpointTimes == checkpointTimes.distinct().sorted()) { "Enter up to 12 checkpoints in time order." }
    }
}

internal sealed interface AccountabilityCommand {
    data class Accept(val id: String, val terms: CommitmentTerms? = null) : AccountabilityCommand
    data class ChangeStatus(val id: String, val status: CommitmentStatus) : AccountabilityCommand
    data class Revise(val id: String, val replacementId: String, val terms: CommitmentTerms) : AccountabilityCommand
    data class Report(val value: ProgressReport) : AccountabilityCommand
    data class Snooze(val id: String, val minutes: Int) : AccountabilityCommand
    data class Dismiss(val id: String) : AccountabilityCommand
    data class UpdatePolicy(val value: AccountabilityPolicy) : AccountabilityCommand
    data object RequestNextObjective : AccountabilityCommand
    data object DeleteHistory : AccountabilityCommand
}

internal fun AccountabilityPolicy.permits(time: Instant, zone: java.time.ZoneId): Boolean {
    val hour = time.atZone(zone).hour
    fun includes(from: Int, to: Int): Boolean = if (from <= to) hour in from until to
        else hour >= from || hour < to
    return !isSuspended(time) && level != AccountabilityLevel.Level0Disabled &&
        (permittedStartHour == permittedEndHour || includes(permittedStartHour, permittedEndHour)) &&
        !includes(quietStartHour, quietEndHour)
}
