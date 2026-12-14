package app.personalsupervisor.domain

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.min

internal const val DECISION_SUPPORT_VERSION = 1

internal data class DecisionCandidate(
    val taskId: String,
    val title: String,
    val reason: String,
    val estimatedMinutes: Int,
    val estimateUncertainty: String,
    val deadline: Instant?,
    val constraints: List<String>,
    val smallestStep: String?,
    val goalId: String?,
    val score: Double,
)

internal data class ConditionalCandidate(
    val taskId: String,
    val title: String,
    val missingInfoReason: String,
    val deadline: Instant?,
)

internal data class ExcludedCandidate(
    val taskId: String,
    val title: String,
    val reason: String,
)

internal data class StrategicDecisionSnapshot(
    val version: Int = DECISION_SUPPORT_VERSION,
    val evaluatedAt: Instant,
    val date: LocalDate,
    val zone: ZoneId,
    val availableMinutes: Long,
    val knownCapacity: Int?,
    val paused: Boolean,
    val insideProtectedPeriod: Boolean,
    val authority: DecisionAuthoritySnapshot,
    val options: List<DecisionCandidate>,
    val conditionalOptions: List<ConditionalCandidate>,
    val excludedTasks: List<ExcludedCandidate>,
    val competingDeadlineWarning: String?,
    val neutralGuidance: String?,
)

internal fun deriveStrategicDecisionSupport(
    now: Instant,
    zone: ZoneId,
    tasks: List<Task>,
    metadata: Map<String, TaskPlanning> = emptyMap(),
    settings: PlanningSettings = PlanningSettings(),
    recentActivities: List<ActivityRecord> = emptyList(),
    active: ActivityRecord? = null,
    acceptedPlanTitle: String? = null,
    acceptedPlanTaskId: String? = null,
    acceptedPlanStale: Boolean = false,
    proposedPlanTitle: String? = null,
    endorsedCommitment: OperationalCommitment? = null,
    proposedCommitment: OperationalCommitment? = null,
    maxOptions: Int = 3,
): StrategicDecisionSnapshot {
    val date = now.atZone(zone).toLocalDate()
    val planner = DailyPlanner(Clock.fixed(now, zone))
    val protectedBlocks = planner.protected(date, zone, settings) +
        listOfNotNull(planner.requiredBreak(date, zone, settings, recentActivities))
    val insideProtected = protectedBlocks.any { !now.isBefore(it.window.start) && now.isBefore(it.window.end) }
    val slots = planner.opportunities(date, zone, settings, now, protectedBlocks)
    val availableMinutes = slots.sumOf { it.minutes }

    val authority = deriveDecisionAuthority(
        active = active,
        acceptedPlanTitle = acceptedPlanTitle,
        acceptedPlanTaskId = acceptedPlanTaskId,
        acceptedPlanStale = acceptedPlanStale,
        proposedPlanTitle = proposedPlanTitle,
        endorsedCommitment = endorsedCommitment,
        proposedCommitment = proposedCommitment,
    )

    val byId = tasks.associateBy { it.id }
    val domains = settings.domains.filter { it.enabled }.associateBy { it.id }
    val activeTasks = tasks.filter { it.isActive }
    val feasibleScored = mutableListOf<Pair<Task, DecisionCandidate>>()
    val conditional = mutableListOf<ConditionalCandidate>()
    val excluded = mutableListOf<ExcludedCandidate>()

    for (task in tasks) {
        if (!task.isActive) continue
        if (task.status == TaskStatus.Deferred) {
            excluded += ExcludedCandidate(task.id, task.details.title, "Task is deferred by owner.")
            continue
        }
        val info = metadata[task.id] ?: TaskPlanning()
        val missingPrereqs = unresolvedPrerequisites(info, byId)
        if (missingPrereqs.isNotEmpty()) {
            val names = missingPrereqs.joinToString { id -> byId[id]?.details?.title ?: "Deleted task" }
            excluded += ExcludedCandidate(task.id, task.details.title, "Blocked by prerequisite: $names.")
            continue
        }
        val energy = settings.energy
        val effort = info.effort
        if (energy != null && effort != null && effort > energy) {
            excluded += ExcludedCandidate(
                task.id,
                task.details.title,
                "Reported effort ($effort/10) exceeds reported capacity ($energy/10).",
            )
            continue
        }
        val remaining = info.remaining ?: task.details.estimatedMinutes
        if (remaining == null || remaining <= 0) {
            conditional += ConditionalCandidate(
                taskId = task.id,
                title = task.details.title,
                missingInfoReason = if (remaining == null) {
                    "Duration estimate missing — clarify estimate before treating as feasible."
                } else {
                    "Zero-minute estimate — confirm scope or complete manually."
                },
                deadline = task.details.deadline,
            )
            continue
        }
        val deadline = task.details.deadline
        if (deadline != null && !deadline.isAfter(now)) {
            excluded += ExcludedCandidate(
                task.id,
                task.details.title,
                "Deadline already passed; consider explicit rescheduling or recovery.",
            )
            continue
        }
        if (availableMinutes <= 0L) {
            excluded += ExcludedCandidate(
                task.id,
                task.details.title,
                if (insideProtected) "Inside protected rest/commitment window; no work time open."
                else "No remaining working window available today.",
            )
            continue
        }
        val availableBeforeDeadline = if (deadline != null) {
            slots.sumOf { slot ->
                val cappedEnd = minOf(slot.end, deadline)
                if (cappedEnd.isAfter(slot.start)) Duration.between(slot.start, cappedEnd).toMinutes() else 0L
            }
        } else {
            availableMinutes
        }
        if (deadline != null && availableBeforeDeadline <= 0L) {
            excluded += ExcludedCandidate(
                task.id,
                task.details.title,
                "No available working time remains before deadline.",
            )
            continue
        }

        // Reuse PLANNER_VERSION = 2 7-factor weighted score (transparent, deterministic).
        val domainId = info.domain ?: defaultCategoryDomains[task.details.category]
        val domainImportance = domains[domainId]?.importance ?: 5
        val importance = (0.7 * task.details.importance + 0.3 * domainImportance) / 10.0
        val urgency = if (deadline == null) {
            0.0
        } else {
            val slack = (availableBeforeDeadline - remaining).coerceAtLeast(0L)
            (1.0 - slack.toDouble() / (remaining * 3.0)).coerceIn(0.0, 1.0)
        }
        val consequence = (info.consequence ?: 0) / 10.0
        val ageDays = Duration.between(info.lastProgress ?: task.createdAt, now).toHours().coerceAtLeast(0L) / 24.0
        val neglect = (ageDays / (info.recurrenceDays ?: 30) * 0.7 + info.postponements / 10.0 * 0.3).coerceIn(0.0, 1.0)
        val progress = (info.progress ?: 0) / 100.0
        val fit = (availableMinutes.toDouble() / remaining.toDouble()).coerceIn(0.0, 1.0)
        val unlocks = activeTasks.count { other ->
            other.id != task.id && unresolvedPrerequisites(metadata[other.id] ?: TaskPlanning(), byId) == listOf(task.id)
        }
        val dependency = min(3, unlocks) / 3.0
        val w = settings.weights
        val weightSum = (w.importance + w.deadline + w.consequence + w.neglect + w.progress + w.fit + w.dependency)
            .coerceAtLeast(1)
        val score = (
            importance * w.importance +
                urgency * w.deadline +
                consequence * w.consequence +
                neglect * w.neglect +
                progress * w.progress +
                fit * w.fit +
                dependency * w.dependency
            ) / weightSum.toDouble()

        val reasons = buildList {
            if (deadline != null) add("approaching deadline")
            if (task.details.importance >= 7) add("high owner priority (${task.details.importance}/10)")
            if (unlocks > 0) add("unlocks $unlocks dependent task${if (unlocks == 1) "" else "s"}")
            if (remaining <= availableMinutes) add("fits remaining $availableMinutes min window")
            else add("partial session possible ($availableMinutes min available of $remaining min)")
            if (!task.details.goalId.isNullOrBlank()) add("linked objective: ${task.details.goalId}")
        }
        val constraints = buildList {
            if (remaining > availableMinutes) add("Exceeds remaining work time ($remaining min vs $availableMinutes min available)")
            if (deadline != null && remaining > availableBeforeDeadline) {
                add("Tight deadline: $remaining min needed, $availableBeforeDeadline min available before due")
            }
            if (settings.energy == null) add("Capacity unknown (not reported)")
            if (endorsedCommitment != null && endorsedCommitment.taskId != null && endorsedCommitment.taskId != task.id) {
                add("Separate from current endorsed commitment")
            }
        }
        val uncertainty = if (info.remaining != null) {
            "Owner-updated remaining estimate ($remaining min)"
        } else {
            "Initial task estimate ($remaining min; actual duration may vary)"
        }
        feasibleScored += task to DecisionCandidate(
            taskId = task.id,
            title = task.details.title,
            reason = "Ranked by planner v2 weights: ${reasons.joinToString(", ")}.",
            estimatedMinutes = remaining,
            estimateUncertainty = uncertainty,
            deadline = deadline,
            constraints = constraints,
            smallestStep = task.details.description?.trim()?.takeIf { it.isNotEmpty() },
            goalId = task.details.goalId?.takeIf { it.isNotBlank() },
            score = score,
        )
    }

    val ordered = feasibleScored.sortedWith(
        compareByDescending<Pair<Task, DecisionCandidate>> { it.second.score }
            .thenBy { it.first.details.deadline ?: Instant.MAX }
            .thenBy { it.first.createdAt }
            .thenBy { it.first.id },
    ).map { it.second }

    val selectedOptions = ordered.take(maxOptions.coerceIn(0, 3))

    // Detect competing deadlines & greedy counterexample honestly without claiming global optimization.
    val deadlineCandidates = ordered.filter { it.deadline != null }
    val competingDeadlineWarning = if (deadlineCandidates.size >= 2) {
        val totalNeeded = deadlineCandidates.sumOf { it.estimatedMinutes.toLong() }
        val earliest = deadlineCandidates.minBy { it.deadline!! }
        val top = ordered.first()
        when {
            top.taskId != earliest.taskId &&
                (top.estimatedMinutes + earliest.estimatedMinutes) > availableMinutes ->
                "Competing deadlines: '${top.title}' ranks higher by weights, but '${earliest.title}' has an earlier deadline; greedy ordering is not globally optimal—choose order explicitly."
            totalNeeded > availableMinutes ->
                "Competing deadlines: ${deadlineCandidates.size} tasks with deadlines need $totalNeeded min total vs $availableMinutes min available today."
            else -> null
        }
    } else {
        null
    }

    val neutralGuidance = when {
        insideProtected -> "Inside a protected rest or commitment window. Recovery time is protected; choose rest, planning, or manual action only if you decide to override."
        selectedOptions.isEmpty() && conditional.isNotEmpty() -> "No tasks have confirmed duration fit. Clarify estimates below, plan manually, or take no action."
        selectedOptions.isEmpty() && availableMinutes <= 0L -> "No working window remains today. Protected time stays intact; you may plan for tomorrow, rest, or act manually."
        selectedOptions.isEmpty() -> "No feasible tasks are available right now. Create a task, clarify priorities, rest, or take no action."
        else -> null
    }

    return StrategicDecisionSnapshot(
        evaluatedAt = now,
        date = date,
        zone = zone,
        availableMinutes = availableMinutes,
        knownCapacity = settings.energy,
        paused = settings.paused,
        insideProtectedPeriod = insideProtected,
        authority = authority,
        options = selectedOptions,
        conditionalOptions = conditional,
        excludedTasks = excluded,
        competingDeadlineWarning = competingDeadlineWarning,
        neutralGuidance = neutralGuidance,
    )
}
