package app.personalsupervisor.domain

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

internal enum class SupervisionTrigger {
    WorkingDayBegins, CommitmentCompleted, NoActiveCommitment, ApproachingDeadline,
    ActivityOverrun, MissedCheckpoint, ReportedObstacle, StaleOrInfeasiblePlan,
    ChangedAvailability, ExplicitRequest,
}

internal enum class InterventionType {
    InitialAssignment, NextAssignment, StartConfirmation, ProgressInquiry, PriorityReview,
    DurationReview, TransitionRecommendation, ActivationSession, ObstacleResolution,
    ReplanningProposal, RecoveryRecommendation, CompletionConfirmation, ClarificationRequest,
    NoIntervention,
}

internal data class SupervisionPolicy(
    val accountability: AccountabilityPolicy = AccountabilityPolicy(),
    val cooldownMinutes: Long = 120,
    val proposalLifetimeMinutes: Long = 30,
) {
    init {
        require(cooldownMinutes in 0..1440 && proposalLifetimeMinutes in 1..1440)
    }
}

internal data class InterventionProposal(
    val objective: String,
    val taskId: String,
    val durationMinutes: Int,
    val start: Instant,
    val reason: String,
    val deadline: Instant?,
    val stoppingPoint: Instant,
    val constraints: List<String>,
    val uncertainty: List<String>,
    val expires: Instant,
)

internal data class InterventionDecision(
    val type: InterventionType,
    val explanation: String,
    val trigger: SupervisionTrigger?,
    val assignment: InterventionProposal? = null,
)

internal data class SupervisionContext(
    val triggers: Set<SupervisionTrigger>,
    val zone: ZoneId,
    val settings: PlanningSettings,
    val policy: SupervisionPolicy,
    val availableMinutes: Int,
    val plannerBlocks: List<PlanBlock> = emptyList(),
    val tasks: List<Task> = emptyList(),
    val blockedTaskIds: Set<String> = emptySet(),
    val currentCommitment: OperationalCommitment? = null,
    val activeActivity: ActivityRecord? = null,
    val timingCertain: Boolean = true,
    val reportedObstacle: ObstacleClassification? = null,
    val accountabilityResponse: AccountabilityResponse? = null,
    val immediateConflict: Boolean = false,
    val checkpointDue: Boolean = false,
    val conflictingAcceptedObjective: Boolean = false,
    val completionDue: Boolean = false,
    val declinedTaskIds: Set<String> = emptySet(),
    val lastIntervention: Instant? = null,
    val uncertainty: List<String> = emptyList(),
)

internal class SupervisionEngine(private val clock: Clock) {
    fun evaluate(context: SupervisionContext): InterventionDecision {
        val now = clock.instant()
        val explicit = SupervisionTrigger.ExplicitRequest in context.triggers
        val policy = context.policy.accountability
        fun none(reason: String) = InterventionDecision(InterventionType.NoIntervention, reason, null)
        val effectivePolicy = if (explicit && !policy.assistanceEnabled) policy.copy(assistanceEnabled = true) else policy
        val activePolicy = if (explicit && effectivePolicy.level == AccountabilityLevel.Level0Disabled)
            effectivePolicy.copy(level = AccountabilityLevel.Level1Advisory) else effectivePolicy
        if ((!explicit && context.settings.paused) || !activePolicy.permits(now, context.zone)) {
            return none("Assistance is paused or outside permitted hours.")
        }
        val protected = DailyPlanner(clock).protected(now.atZone(context.zone).toLocalDate(),
            context.zone, context.settings).any { now >= it.window.start && now < it.window.end }
        if (protected) return none("The current period is protected.")
        if (!explicit && context.lastIntervention?.plusSeconds(context.policy.cooldownMinutes * 60)?.isAfter(now) == true) {
            return none("The intervention cooldown is active.")
        }
        fun decision(type: InterventionType, reason: String, trigger: SupervisionTrigger) =
            InterventionDecision(type, reason, trigger)
        val level = if (explicit) 3 else when (policy.level) {
            AccountabilityLevel.Level0Disabled -> 0
            AccountabilityLevel.Level1Advisory -> 1
            AccountabilityLevel.Level2Structured -> 2
            AccountabilityLevel.Level3High -> 3
        }
        if (context.immediateConflict) return decision(InterventionType.ReplanningProposal,
            "The current schedule contains a conflict.", SupervisionTrigger.ChangedAvailability)
        if (level >= 2 && context.checkpointDue) return decision(
            InterventionType.ProgressInquiry, "A scheduled progress checkpoint is due.",
            SupervisionTrigger.ExplicitRequest)
        if (level >= 2 && SupervisionTrigger.MissedCheckpoint in context.triggers) return decision(
            InterventionType.ClarificationRequest, "A checkpoint has no recorded response. Its reason is unknown.",
            SupervisionTrigger.MissedCheckpoint)
        if (level >= 2 && SupervisionTrigger.ReportedObstacle in context.triggers) {
            val type = when {
                context.accountabilityResponse == AccountabilityResponse.SuggestShortActivation ||
                    context.reportedObstacle == ObstacleClassification.DifficultyInitiating -> InterventionType.ActivationSession
                context.accountabilityResponse == AccountabilityResponse.SuggestLegitimateRecovery ||
                    context.reportedObstacle == ObstacleClassification.ReducedCapacity -> InterventionType.RecoveryRecommendation
                else -> InterventionType.ObstacleResolution
            }
            return decision(type, "Review the explicitly reported obstacle and available options.",
                SupervisionTrigger.ReportedObstacle)
        }
        if (level >= 2 && SupervisionTrigger.ActivityOverrun in context.triggers && context.activeActivity != null) {
            return decision(if (!context.timingCertain) InterventionType.ClarificationRequest
                else if (level >= 3 && context.conflictingAcceptedObjective) InterventionType.TransitionRecommendation
                else InterventionType.DurationReview,
                if (context.timingCertain) "Review the activity duration and whether to continue or transition."
                else "Activity timing is uncertain. Check the duration before deciding.",
                SupervisionTrigger.ActivityOverrun)
        }
        if (context.activeActivity != null) return none("An activity is active; avoid an unnecessary interruption.")
        if (level >= 3 && context.completionDue && context.currentCommitment?.status in
            setOf(CommitmentStatus.Accepted, CommitmentStatus.InProgress)) return decision(
            InterventionType.CompletionConfirmation, "Review whether the accepted commitment is complete.",
            SupervisionTrigger.ExplicitRequest)
        if (level >= 3 && context.currentCommitment?.status == CommitmentStatus.Accepted &&
            context.currentCommitment.acceptedStart?.let { it <= now } == true) return decision(
            InterventionType.StartConfirmation, "Review the accepted commitment before starting.",
            SupervisionTrigger.NoActiveCommitment)
        if (context.currentCommitment?.status in setOf(CommitmentStatus.Accepted, CommitmentStatus.InProgress))
            return none("The current commitment remains active.")
        if (SupervisionTrigger.StaleOrInfeasiblePlan in context.triggers ||
            SupervisionTrigger.ChangedAvailability in context.triggers) {
            val trigger = if (SupervisionTrigger.StaleOrInfeasiblePlan in context.triggers)
                SupervisionTrigger.StaleOrInfeasiblePlan else SupervisionTrigger.ChangedAvailability
            return decision(InterventionType.ReplanningProposal, "Review the accepted plan against current availability.", trigger)
        }
        val assignmentTriggers = listOf(SupervisionTrigger.WorkingDayBegins, SupervisionTrigger.CommitmentCompleted,
            SupervisionTrigger.NoActiveCommitment, SupervisionTrigger.ExplicitRequest)
        if (SupervisionTrigger.ApproachingDeadline in context.triggers) return decision(
            InterventionType.PriorityReview, "Review the approaching deadline alongside current capacity.",
            SupervisionTrigger.ApproachingDeadline)
        val trigger = assignmentTriggers.firstOrNull { it in context.triggers }
            ?: return none("No applicable supervision trigger is present.")
        if (context.availableMinutes <= 0) return none("No working time is available.")
        val blocks = context.plannerBlocks.filter { it.kind == BlockKind.Work && it.taskId != null }
            .sortedWith(compareBy<PlanBlock> { it.window.start }.thenBy { it.taskId }
                .thenBy { it.window.end }.thenBy { it.reason }.thenBy { it.title })
        for (block in blocks) {
            val task = context.tasks.firstOrNull { it.id == block.taskId } ?: continue
            if (task.status !in setOf(TaskStatus.Pending, TaskStatus.InProgress) ||
                task.id in context.blockedTaskIds || (!explicit && task.id in context.declinedTaskIds)) continue
            val start = maxOf(now, block.window.start)
            val end = block.window.end
            val duration = Duration.between(start, end)
            val wholeMinutes = duration.toMinutes()
            val minutes = if (duration > Duration.ofMinutes(wholeMinutes)) wholeMinutes + 1 else wholeMinutes
            if (duration.isNegative || duration.isZero || minutes <= 0 || minutes > context.availableMinutes || minutes > Int.MAX_VALUE ||
                task.details.deadline?.let { end > it } == true) continue
            val localStart = start.atZone(context.zone)
            val localEnd = end.atZone(context.zone)
            if (localStart.toLocalDate() != localEnd.toLocalDate() ||
                localStart.toLocalTime() < context.settings.workStart ||
                localEnd.toLocalTime() > context.settings.workEnd ||
                !activePolicy.permits(start, context.zone) || !activePolicy.permits(end.minusNanos(1), context.zone)) continue
            var checkTime = start
            var permittedThroughout = true
            while (checkTime < end) {
                if (!activePolicy.permits(checkTime, context.zone)) {
                    permittedThroughout = false
                    break
                }
                checkTime = checkTime.plusSeconds(60)
            }
            if (!permittedThroughout) continue
            val protectedBlocks = DailyPlanner(clock).protected(start.atZone(context.zone).toLocalDate(),
                context.zone, context.settings) + DailyPlanner(clock).protected(end.atZone(context.zone).toLocalDate(),
                context.zone, context.settings)
            if (protectedBlocks.any { it.window.start < end && it.window.end > start }) continue
            val proposal = InterventionProposal(task.details.title, task.id, minutes.toInt(), start, block.reason,
                task.details.deadline, end, listOf("Use the existing planner work window and protected periods."),
                context.uncertainty + if (task.details.estimatedMinutes == null)
                    listOf("Task duration estimate is missing.") else emptyList(), minOf(end, now.plusSeconds(context.policy.proposalLifetimeMinutes * 60)))
            val type = if (trigger == SupervisionTrigger.WorkingDayBegins) InterventionType.InitialAssignment
                else InterventionType.NextAssignment
            return InterventionDecision(type, block.reason.ifBlank { "The planner selected this feasible work block." },
                trigger, proposal)
        }
        return none("No eligible planner work block fits the current constraints.")
    }
}
