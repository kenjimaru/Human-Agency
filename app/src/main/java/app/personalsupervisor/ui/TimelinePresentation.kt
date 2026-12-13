package app.personalsupervisor.ui

import app.personalsupervisor.data.PlanRevision
import app.personalsupervisor.data.StoredPlan
import app.personalsupervisor.data.plan
import app.personalsupervisor.domain.ActivityRecord
import app.personalsupervisor.domain.BlockKind
import app.personalsupervisor.domain.Confidence
import app.personalsupervisor.domain.Reading
import app.personalsupervisor.domain.Task
import app.personalsupervisor.domain.accountedEnd
import app.personalsupervisor.domain.allocationBetween
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal enum class TimelineTrack { Planned, Actual }

internal data class TimelineEvent(
    val id: String,
    val track: TimelineTrack,
    val title: String,
    val category: String?,
    val start: Instant,
    val end: Instant,
    val status: String,
    val taskTitle: String?,
    val confidence: Confidence?,
    val method: String?,
    val evaluation: Int?,
    val detail: String? = null,
)

internal data class TimelineSummary(
    val plannedWorkingMs: Long,
    val actualWorkingMs: Long,
    val plannedRecreationMs: Long,
    val actualRecreationMs: Long,
    val recordedMs: Long,
    val unrecordedMs: Long,
    val completedPlanned: Int,
    val uncompletedPlanned: Int,
    val measuredMs: Long,
    val estimatedMs: Long,
    val uncertainMs: Long,
)

internal data class DailyTimeline(
    val date: LocalDate,
    val planned: List<TimelineEvent>,
    val actual: List<TimelineEvent>,
    val summary: TimelineSummary,
    val revision: PlanRevision?,
    val stale: Boolean,
    val planState: String?,
)

internal fun buildDailyTimeline(
    date: LocalDate,
    zone: ZoneId,
    revision: PlanRevision?,
    activities: List<ActivityRecord>,
    tasks: List<Task>,
    reading: Reading,
): DailyTimeline {
    val dayStart = date.atStartOfDay(zone).toInstant()
    val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant()
    val plan: StoredPlan? = revision?.takeIf {
        it.state in listOf("Accepted", "Proposed", "Completed")
    }?.let { runCatching { it.plan() }.getOrNull() }
    val stale = revision?.state == "Accepted" &&
        (revision.date != date.toString() || revision.evaluated < dayStart.toEpochMilli())

    val taskTitles = tasks.associate { it.id to it.details.title }
    val planned = plan?.blocks.orEmpty().mapNotNull { block ->
        val startMs = maxOf(block.window.start.toEpochMilli(), dayStart.toEpochMilli())
        val endMs = minOf(block.window.end.toEpochMilli(), dayEnd.toEpochMilli())
        if (endMs <= startMs) null
        else TimelineEvent(
            id = "planned-${block.kind}-${block.taskId ?: block.title}-${startMs}",
            track = TimelineTrack.Planned,
            title = block.title,
            category = block.kind.name,
            start = Instant.ofEpochMilli(startMs),
            end = Instant.ofEpochMilli(endMs),
            status = when (block.kind) {
                BlockKind.Sleep, BlockKind.Commitment, BlockKind.Recovery -> "Protected"
                BlockKind.Recreation -> "Recreation"
                BlockKind.Break, BlockKind.Buffer -> block.kind.name
                else -> "Scheduled"
            },
            taskTitle = block.taskId?.let(taskTitles::get),
            confidence = null,
            method = null,
            evaluation = null,
            detail = block.reason.takeIf(String::isNotBlank),
        )
    }.sortedWith(compareBy<TimelineEvent> { it.start }.thenBy { it.title })

    val actual = activities.mapNotNull { record ->
        val originalStart = record.start
        val originalEnd = if (record.active) {
            val timing = record.timing(reading)
            record.start + timing.first
        } else {
            record.accountedEnd() ?: record.end
        } ?: return@mapNotNull null
        val startMs = maxOf(originalStart, dayStart.toEpochMilli())
        val endMs = minOf(originalEnd, dayEnd.toEpochMilli())
        if (endMs <= startMs) null
        else {
            val originalWindowEnd = record.end ?: originalEnd
            val detail = if (!record.active &&
                record.method.name == "Manual" &&
                record.actual != null &&
                originalWindowEnd - originalStart > record.actual
            ) {
                "Estimated duration placed at the start of the recorded time window."
            } else null
            val timingConfidence = if (record.active) record.timing(reading).second else record.confidence
            TimelineEvent(
                id = record.id,
                track = TimelineTrack.Actual,
                title = record.details.title,
                category = record.details.category,
                start = Instant.ofEpochMilli(startMs),
                end = Instant.ofEpochMilli(endMs),
                status = when {
                    record.active -> "Active"
                    record.details.taskId != null -> "Recorded"
                    else -> "Recorded"
                },
                taskTitle = record.details.taskId?.let(taskTitles::get),
                confidence = timingConfidence,
                method = record.method.name,
                evaluation = record.details.evaluation,
                detail = detail,
            )
        }
    }.sortedWith(compareBy<TimelineEvent> { it.start }.thenBy { it.id })

    val recorded = activities.allocationBetween(dayStart.toEpochMilli(), dayEnd.toEpochMilli())
        .values.sum()
    val plannedWorkingMs = planned.filter { it.category == BlockKind.Work.name }
        .sumOf { it.end.toEpochMilli() - it.start.toEpochMilli() }
    val plannedRecreationMs = planned.filter { it.category == BlockKind.Recreation.name }
        .sumOf { it.end.toEpochMilli() - it.start.toEpochMilli() }
    val actualAllocation = activities.allocationBetween(dayStart.toEpochMilli(), dayEnd.toEpochMilli())
    val actualRecordedWorkingMs = actualAllocation.values.sum()
    val actualRecreationMs = actualAllocation
        .filterKeys { it.contains("recreation", ignoreCase = true) }.values.sum()
    val nowMs = reading.wall
    val elapsedLimit = when {
        date.isAfter(Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()) -> 0L
        date.isBefore(Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()) ->
            dayEnd.toEpochMilli() - dayStart.toEpochMilli()
        else -> (nowMs - dayStart.toEpochMilli()).coerceIn(0L, dayEnd.toEpochMilli() - dayStart.toEpochMilli())
    }
    val unrecordedMs = (elapsedLimit - recorded).coerceAtLeast(0)

    val workTaskIds = plan?.blocks
        ?.filter { it.kind == BlockKind.Work }
        ?.mapNotNull { it.taskId }
        ?.distinct().orEmpty()
    val completed = tasks.count { it.id in workTaskIds && it.status == app.personalsupervisor.domain.TaskStatus.Completed }
    val uncompleted = workTaskIds.count { id ->
        tasks.firstOrNull { it.id == id }?.status != app.personalsupervisor.domain.TaskStatus.Completed
    }

    val measuredMs = actualAllocationRecordMs(activities, dayStart, dayEnd, Confidence.Measured, reading)
    val estimatedMs = actualAllocationRecordMs(activities, dayStart, dayEnd, Confidence.Estimated, reading)
    val uncertainMs = actualAllocationRecordMs(activities, dayStart, dayEnd, Confidence.Uncertain, reading)

    return DailyTimeline(
        date,
        planned,
        actual,
        TimelineSummary(
            plannedWorkingMs,
            actualRecordedWorkingMs,
            plannedRecreationMs,
            actualRecreationMs,
            recorded,
            unrecordedMs,
            completed,
            uncompleted,
            measuredMs,
            estimatedMs,
            uncertainMs,
        ),
        revision,
        stale,
        revision?.state,
    )
}

private fun actualAllocationRecordMs(
    activities: List<ActivityRecord>,
    dayStart: Instant,
    dayEnd: Instant,
    confidence: Confidence,
    reading: Reading,
): Long {
    var usedUntil = dayStart.toEpochMilli()
    var total = 0L
    for (record in activities.sortedWith(compareBy<ActivityRecord> { it.start }.thenBy { it.id })) {
        val recordConfidence = record.confidence
        val end = if (record.active) {
            record.start + record.timing(reading).first
        } else {
            record.accountedEnd()
        }
        val from = maxOf(record.start, usedUntil)
        val to = minOf(end ?: record.start, dayEnd.toEpochMilli())
        if (to > from) {
            if (recordConfidence == confidence) total += to - from
            usedUntil = to
        }
    }
    return total
}
