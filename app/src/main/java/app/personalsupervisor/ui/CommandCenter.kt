package app.personalsupervisor.ui

import app.personalsupervisor.data.PlanRevision
import app.personalsupervisor.data.StoredPlan
import app.personalsupervisor.data.plan
import app.personalsupervisor.domain.ActivityRecord
import app.personalsupervisor.domain.Task
import app.personalsupervisor.domain.TaskSummary
import app.personalsupervisor.domain.allocation
import app.personalsupervisor.domain.summarize
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal data class CommandCenterState(
    val active: ActivityRecord?,
    val revision: PlanRevision?,
    val plan: StoredPlan?,
    val stale: Boolean,
    val paused: Boolean,
    val summary: TaskSummary,
    val remainingObjectives: Int,
    val recordedMs: Long,
    val unrecordedMs: Long,
    val categoryMs: Map<String, Long>,
    val recreationUsedMs: Long,
    val recreationBudgetMs: Int,
)

internal fun deriveCommandCenterState(
    tasks: List<Task>,
    records: List<ActivityRecord>,
    revisions: List<PlanRevision>,
    settingsPaused: Boolean,
    recreationBudget: Int,
    now: Instant,
    zone: ZoneId,
): CommandCenterState {
    val today = now.atZone(zone).toLocalDate()
    val revision = acceptedPlanForHome(revisions, today)
        ?: currentPlanRevision(revisions, today, "Proposed")
    val plan = rememberStoredPlan(revision)
    val active = records.firstOrNull { it.active }
    val summary = tasks.summarize(now, zone)
    val categoryMs = records.allocation(today, zone, now.toEpochMilli())
    val recordedMs = categoryMs.values.sum()
    val elapsedToday = (now.toEpochMilli() - today.atStartOfDay(zone).toInstant().toEpochMilli()).coerceAtLeast(0)
    val unrecordedMs = (elapsedToday - recordedMs).coerceAtLeast(0)
    val recreationUsedMs = categoryMs
        .filterKeys { it.contains("recreation", ignoreCase = true) }
        .values.sum()
    val dayStart = today.atStartOfDay(zone).toInstant()
    val stale = isStaleAcceptedPlan(revision, today, dayStart)
    return CommandCenterState(
        active,
        revision,
        plan,
        stale,
        settingsPaused,
        summary,
        tasks.count { it.isActive },
        recordedMs,
        unrecordedMs,
        categoryMs,
        recreationUsedMs,
        recreationBudget,
    )
}

internal fun isStaleAcceptedPlan(
    revision: PlanRevision?,
    today: LocalDate,
    dayStart: Instant,
): Boolean = revision?.state == "Accepted" &&
    (revision.date != today.toString() || revision.evaluated < dayStart.toEpochMilli())

private fun rememberStoredPlan(revision: PlanRevision?): StoredPlan? =
    revision?.plan()

internal fun currentPlanRevision(revisions: List<PlanRevision>, day: LocalDate, state: String): PlanRevision? =
    revisions.firstOrNull { it.date == day.toString() && it.state == state }

internal fun acceptedPlanForHome(revisions: List<PlanRevision>, day: LocalDate): PlanRevision? =
    currentPlanRevision(revisions, day, "Accepted")
        ?: revisions.firstOrNull { it.state == "Accepted" && it.date < day.toString() }
