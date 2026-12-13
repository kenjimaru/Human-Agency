package app.personalsupervisor.domain

import java.time.Instant

enum class RecoveryReason(val label: String) {
    Directionless("Directionless"),
    Distracted("Distracted"),
    Avoiding("Avoiding"),
    Overengaged("Overengaged"),
    LowCapacity("Low capacity"),
    ImpracticalPlan("Impractical plan"),
    NeedRecovery("Need recovery"),
    Other("Other"),
}

enum class RecoveryStrategy { Replan, Resume, Activate, Stop, Recover, Clarify }

internal data class RecoveryCandidate(
    val task: Task,
    val deadline: Instant?,
    val remainingMinutes: Int?,
)

internal data class RecoveryContext(
    val reason: RecoveryReason,
    val now: Instant,
    val active: ActivityRecord?,
    val acceptedTaskId: String?,
    val acceptedTitle: String?,
    val recommended: RecoveryCandidate?,
    val candidates: List<RecoveryCandidate>,
    val availableMinutes: Int,
    val protectedMinutes: Int,
    val recreationUsedMinutes: Int,
    val recreationBudgetMinutes: Int,
    val conflicts: List<String>,
    val unresolvedDependencies: List<String>,
    val planningPaused: Boolean,
    val stalePlan: Boolean,
    val reportedCapacity: Int?,
)

internal data class RecoveryIntervention(
    val strategy: RecoveryStrategy,
    val title: String,
    val reason: String,
    val durationMinutes: Int?,
    val startingInstruction: String,
    val stoppingPoint: String?,
    val deadline: Instant?,
    val taskId: String?,
    val activityId: String?,
    val alternative: String?,
)

internal object RecoveryEngine {
    fun recommend(context: RecoveryContext): RecoveryIntervention =
        when (context.reason) {
            RecoveryReason.Directionless -> directionless(context)
            RecoveryReason.Distracted -> distracted(context)
            RecoveryReason.Avoiding -> avoiding(context)
            RecoveryReason.Overengaged -> overengaged(context)
            RecoveryReason.LowCapacity -> lowCapacity(context)
            RecoveryReason.ImpracticalPlan -> impractical(context)
            RecoveryReason.NeedRecovery -> needRecovery(context)
            RecoveryReason.Other -> other(context)
        }

    private fun directionless(c: RecoveryContext): RecoveryIntervention {
        val candidate = c.candidates.filter { eligible(it, c) }
            .sortedWith(compareCandidate(c)).firstOrNull()
            ?: c.recommended?.takeIf { eligible(it, c) }
        return candidate?.let {
            Intervention(
                RecoveryStrategy.Replan, it.task.details.title,
                "It is the strongest eligible next action from the current planner inputs.",
                it.remainingMinutes?.coerceIn(5, 25),
                "Open the objective and begin the next unfinished part.",
                it.remainingMinutes?.let { duration -> "Stop after $duration minutes or at the next clear checkpoint." },
                it.deadline, it.task.id, c.active?.id,
                c.candidates.firstOrNull { alt -> alt.task.id != it.task.id }?.task?.details?.title,
            )
        } ?: noEligibleAction(c)
    }

    private fun distracted(c: RecoveryContext): RecoveryIntervention {
        val accepted = c.candidates.firstOrNull { it.task.id == c.acceptedTaskId }
        val candidate = accepted?.takeIf { eligible(it, c) }
        return if (candidate != null) {
            Intervention(
                RecoveryStrategy.Resume, candidate.task.details.title,
                "Return to the previously accepted objective while it remains practical.",
                (candidate.remainingMinutes ?: 10).coerceIn(5, 25),
                "Pause the distracting activity and open the accepted objective.",
                "Stop at a practical checkpoint or before the next protected period.",
                candidate.deadline, candidate.task.id, c.active?.id,
                c.recommended?.task?.details?.title,
            )
        } else {
            Intervention(
                RecoveryStrategy.Replan, "Recalculate the next objective",
                "The previously accepted objective is not currently practical.",
                null,
                "Open Daily Plan and review changed constraints.",
                null, null, null, c.active?.id,
                c.recommended?.task?.details?.title,
            )
        }
    }

    private fun avoiding(c: RecoveryContext): RecoveryIntervention {
        val candidate = c.candidates.filter { eligible(it, c) }
            .sortedWith(compareCandidate(c)).firstOrNull()
            ?: c.recommended?.takeIf { eligible(it, c) }
        return candidate?.let {
            val duration = 5.coerceAtMost(it.remainingMinutes ?: 5).coerceAtLeast(1)
            Intervention(
                RecoveryStrategy.Activate, it.task.details.title,
                "A short starting session reduces resistance without declaring the task complete.",
                duration,
                "Open the task and begin only the first visible step for $duration minutes.",
                "Stop after $duration minutes, then reassess rather than adding work automatically.",
                it.deadline, it.task.id, c.active?.id,
                "Choose a 10-minute session if a five-minute start feels too limited.",
            )
        } ?: noEligibleAction(c)
    }

    private fun overengaged(c: RecoveryContext): RecoveryIntervention {
        val current = c.active
        val competitor = c.candidates.sortedWith(compareCandidate(c)).firstOrNull { it.task.id != null }
        val planned = current?.details?.plannedMinutes
        val stopping = if (planned != null) "Stop at the current plan checkpoint or " +
            "after a short confirmed extension; do not stop without your choice." else
            "Choose a practical stopping point and confirm before ending."
        return Intervention(
            RecoveryStrategy.Stop, current?.details?.title ?: competitor?.task?.details?.title ?: "Negotiate a stopping point",
            "The current activity may be consuming time that competes with other objectives.",
            planned ?: competitor?.remainingMinutes?.coerceIn(5, 15),
            "Review the elapsed time and choose to stop, extend deliberately or switch.",
            stopping,
            competitor?.deadline, competitor?.task?.id, current?.id,
            competitor?.takeIf { it.task.id != null }?.task?.details?.title,
        )
    }

    private fun lowCapacity(c: RecoveryContext): RecoveryIntervention {
        val lowerDemand = c.candidates.filter { eligible(it, c) }
            .sortedWith(compareCandidate(c).thenBy { it.remainingMinutes ?: Int.MAX_VALUE }).firstOrNull()
        val recoveryMinutes = c.protectedMinutes.coerceAtMost(30).takeIf { it > 0 }
        val candidate = lowerDemand
        return if (candidate != null) {
            val duration = ((c.reportedCapacity ?: 5).coerceIn(1, 10) * 3).coerceIn(5, 20)
            Intervention(
                RecoveryStrategy.Recover, candidate.task.details.title,
                "Use a reduced session based on explicitly reported capacity.",
                duration,
                "Begin a lower-demand part of the objective for $duration minutes.",
                "Stop before the next protected commitment and reassess.",
                candidate.deadline, candidate.task.id, c.active?.id,
                "Take a legitimate break instead of increasing workload.",
            )
        } else if (recoveryMinutes != null) {
            Intervention(
                RecoveryStrategy.Recover, "Legitimate recovery period",
                "No feasible lower-demand task is identified and protected time is available.",
                recoveryMinutes,
                "Take a $recoveryMinutes-minute break or recovery period.",
                "Resume only when you choose.",
                null, null, c.active?.id,
                "Rest without adding a productivity score.",
            )
        } else noEligibleAction(c)
    }

    private fun impractical(c: RecoveryContext): RecoveryIntervention =
        Intervention(
            RecoveryStrategy.Replan, "Recalculate the daily plan",
            c.conflicts.firstOrNull()?.let { "A scheduling conflict remains: $it" }
                ?: "Changed constraints make the current plan impractical.",
            null,
            "Open Daily Plan and request a revision; the accepted plan will remain unchanged.",
            null, null, c.acceptedTaskId, c.active?.id,
            c.recommended?.task?.details?.title,
        )

    private fun needRecovery(c: RecoveryContext): RecoveryIntervention {
        val duration = c.protectedMinutes.coerceIn(5, 30).takeIf { it > 0 } ?: 10
        return Intervention(
            RecoveryStrategy.Recover, "Legitimate break or recovery period",
            "Rest is preserved as its own activity rather than converted into work.",
            duration,
            "Take $duration minutes to recover without an additional task.",
            "Return when the break period or your chosen stopping point is complete.",
            null, null, c.active?.id,
            c.acceptedTitle,
        )
    }

    private fun other(c: RecoveryContext): RecoveryIntervention {
        val candidate = c.recommended?.takeIf { eligible(it, c) }
        return candidate?.let {
            Intervention(
                RecoveryStrategy.Clarify, it.task.details.title,
                "A neutral next action is available while the reason remains unspecified.",
                it.remainingMinutes?.coerceIn(5, 15),
                "Open the objective and begin the next visible part, or choose a different reason.",
                "Stop and reassess after the proposed session.",
                it.deadline, it.task.id, c.active?.id,
                "Choose a more specific recovery reason.",
            )
        } ?: noEligibleAction(c)
    }

    private fun noEligibleAction(c: RecoveryContext): RecoveryIntervention =
        Intervention(
            RecoveryStrategy.Clarify, "Choose or add a missing piece of information",
            c.unresolvedDependencies.firstOrNull()
                ?: c.conflicts.firstOrNull()
                ?: "No eligible task has a usable duration and available time.",
            null,
            "Review task duration, prerequisites or planning constraints.",
            null, null, null, c.active?.id,
            null,
        )

    private fun eligible(candidate: RecoveryCandidate, context: RecoveryContext): Boolean {
        val task = candidate.task
        val unresolved = context.unresolvedDependencies.any { it.contains(task.details.title) }
        return task.isActive &&
            !unresolved &&
            (candidate.remainingMinutes == null || candidate.remainingMinutes > 0) &&
            context.availableMinutes > 0
    }

    private fun compareCandidate(context: RecoveryContext): Comparator<RecoveryCandidate> =
        compareByDescending<RecoveryCandidate> { candidate ->
            candidate.deadline?.let { deadline ->
                if (deadline <= context.now) 1000L else 100L -
                    (deadline.toEpochMilli() - context.now.toEpochMilli()).coerceAtMost(99_000L) /
                    1_000L
            } ?: 0L
        }.thenByDescending { it.task.details.importance }
            .thenBy { it.task.details.title }

    private fun Intervention(
        strategy: RecoveryStrategy,
        title: String,
        reason: String,
        duration: Int?,
        instruction: String,
        stoppingPoint: String?,
        deadline: Instant?,
        taskId: String?,
        activityId: String?,
        alternative: String?,
    ) = RecoveryIntervention(strategy, title, reason, duration, instruction,
        stoppingPoint, deadline, taskId, activityId, alternative)
}
