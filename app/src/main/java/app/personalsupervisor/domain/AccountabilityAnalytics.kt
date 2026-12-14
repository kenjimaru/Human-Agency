package app.personalsupervisor.domain

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToLong

internal enum class AnalyticsPeriodKind(val label: String) {
    Today("Today"),
    Last7Days("Last 7 days"),
    Last30Days("Last 30 days"),
    CurrentWeek("Current week"),
    PreviousWeek("Previous week"),
    Custom("Custom range"),
}

internal data class AnalyticsDateRange(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val zone: ZoneId,
    val evaluatedAt: Instant,
) {
    init {
        require(!endDate.isBefore(startDate)) { "End date must not precede start date." }
    }

    val startInstant: Instant get() = startDate.atStartOfDay(zone).toInstant()
    val endExclusiveInstant: Instant get() = endDate.plusDays(1).atStartOfDay(zone).toInstant()
    val elapsedEndInstant: Instant get() = minOf(evaluatedAt, endExclusiveInstant)
    val dayCount: Long get() = ChronoUnit.DAYS.between(startDate, endDate) + 1L
    val isIncomplete: Boolean get() = evaluatedAt.isBefore(endExclusiveInstant)
    val isFuture: Boolean get() = evaluatedAt.isBefore(startInstant)

    fun contains(instant: Instant): Boolean =
        !instant.isBefore(startInstant) && instant.isBefore(endExclusiveInstant)
}

internal fun resolveAnalyticsRange(
    kind: AnalyticsPeriodKind,
    zone: ZoneId,
    evaluatedAt: Instant,
    customStart: LocalDate? = null,
    customEnd: LocalDate? = null,
): AnalyticsDateRange {
    val today = evaluatedAt.atZone(zone).toLocalDate()
    val (start, end) = when (kind) {
        AnalyticsPeriodKind.Today -> today to today
        AnalyticsPeriodKind.Last7Days -> today.minusDays(6) to today
        AnalyticsPeriodKind.Last30Days -> today.minusDays(29) to today
        AnalyticsPeriodKind.CurrentWeek -> {
            val monday = today.with(DayOfWeek.MONDAY)
            monday to monday.plusDays(6)
        }
        AnalyticsPeriodKind.PreviousWeek -> {
            val monday = today.with(DayOfWeek.MONDAY).minusWeeks(1)
            monday to monday.plusDays(6)
        }
        AnalyticsPeriodKind.Custom -> {
            val s = customStart ?: today.minusDays(6)
            val e = customEnd ?: today
            if (e.isBefore(s)) e to s else s to e
        }
    }
    return AnalyticsDateRange(start, end, zone, evaluatedAt)
}

internal fun previousEquivalentRange(range: AnalyticsDateRange): AnalyticsDateRange {
    val prevEnd = range.startDate.minusDays(1)
    val prevStart = prevEnd.minusDays(range.dayCount - 1L)
    return AnalyticsDateRange(prevStart, prevEnd, range.zone, range.evaluatedAt)
}

internal enum class EvidenceState {
    ZeroObservations,
    InsufficientEvidence,
    Available,
}

internal data class RateMetric(
    val numerator: Int,
    val denominator: Int,
    val definition: String,
) {
    val state: EvidenceState
        get() = if (denominator == 0) EvidenceState.ZeroObservations else EvidenceState.Available

    val percentage: Double?
        get() = if (denominator == 0) null else (numerator.toDouble() / denominator) * 100.0
}

internal data class DelaySummary(
    val sampleCount: Int,
    val averageMinutes: Double?,
    val maxMinutes: Long?,
) {
    val state: EvidenceState
        get() = if (sampleCount == 0) EvidenceState.ZeroObservations else EvidenceState.Available
}

internal data class DurationComparisonSummary(
    val comparableCount: Int,
    val totalPlannedMinutes: Long,
    val totalActualMinutes: Long,
    val averageDeltaMinutes: Double?,
    val averageAbsErrorMinutes: Double?,
    val uncertainSampleCount: Int,
) {
    val state: EvidenceState
        get() = if (comparableCount == 0) EvidenceState.ZeroObservations else EvidenceState.Available
}

internal data class CommitmentAnalytics(
    val acceptedCount: Int,
    val completedCount: Int,
    val cancelledCount: Int,
    val supersededCount: Int,
    val deferredCount: Int,
    val outstandingCount: Int,
    val overdueCount: Int,
    val completionRate: RateMetric,
    val onTimeCompletedCount: Int,
    val lateCompletedCount: Int,
    val onTimeCompletionRate: RateMetric,
    val startDelay: DelaySummary,
    val plannedVsActual: DurationComparisonSummary,
    val historyMayBeIncomplete: Boolean = false,
)

internal data class ProgressReportingAnalytics(
    val scheduledCheckpointsCount: Int,
    val submittedReportsCount: Int,
    val respondedCount: Int,
    val onTimeResponsesCount: Int,
    val lateResponsesCount: Int,
    val missedCount: Int,
    val cancelledCount: Int,
    val openOrNotYetDueCount: Int,
    val complianceRate: RateMetric,
    val responseDelay: DelaySummary,
    val obstacles: Map<ObstacleClassification, Int>,
    val historyMayBeIncomplete: Boolean = false,
)

internal data class InterventionSnapshotRecord(
    val id: String,
    val type: InterventionType,
    val trigger: SupervisionTrigger?,
    val created: Instant,
    val expires: Instant,
    val status: InterventionStatus,
    val snoozedUntil: Instant?,
    val resolved: Instant?,
    val resultingCommitmentId: String?,
) {
    val isOwnerRequested: Boolean get() = trigger == SupervisionTrigger.ExplicitRequest
    val isAssignment: Boolean
        get() = type == InterventionType.InitialAssignment || type == InterventionType.NextAssignment
}

internal data class SupervisionOutcomeBreakdown(
    val generatedCount: Int,
    val acceptedAssignmentsCount: Int,
    val declinedCount: Int,
    val dismissedCount: Int,
    val snoozedCount: Int,
    val expiredCount: Int,
    val supersededCount: Int,
    val resolvedCount: Int,
    val openCount: Int,
    val acceptanceRate: RateMetric,
)

internal data class SupervisionAnalytics(
    val all: SupervisionOutcomeBreakdown,
    val unsolicited: SupervisionOutcomeBreakdown,
    val ownerRequested: SupervisionOutcomeBreakdown,
    val retainedSupervisionNotificationCount: Int,
    val retainedReminderPostedCount: Int,
    val retainedDeclineRestrictionCount: Int,
    val historyMayBeIncomplete: Boolean,
)

internal data class PlanDayRecord(
    val date: LocalDate,
    val evaluated: Instant,
    val state: String,
    val plannedWorkMinutes: Long,
)

internal data class ActivityDeviationSummary(
    val comparableCount: Int,
    val averageDeviationMinutes: Double?,
    val overPlannedCount: Int,
    val underPlannedCount: Int,
    val exactCount: Int,
    val uncertainCount: Int,
) {
    val state: EvidenceState
        get() = if (comparableCount == 0) EvidenceState.ZeroObservations else EvidenceState.Available
}

internal data class TaskCompletionSummary(
    val completedCount: Int,
    val onTimeCount: Int,
    val lateCount: Int,
    val noDeadlineCount: Int,
)

internal data class PlanningExecutionAnalytics(
    val daysWithAcceptedPlan: Int,
    val totalPlanRevisions: Int,
    val daysWithMultipleRevisions: Int,
    val originalPlannedMinutes: Long,
    val latestAcceptedPlannedMinutes: Long,
    val recordedTotalMinutes: Long,
    val recordedMeasuredMinutes: Long,
    val recordedEstimatedMinutes: Long,
    val recordedUncertainMinutes: Long,
    val unrecordedElapsedMinutes: Long,
    val planVsRecordedDeltaMinutes: Long?,
    val commitmentDurationAccuracy: DurationComparisonSummary,
    val activityDeviations: ActivityDeviationSummary,
    val taskCompletions: TaskCompletionSummary,
)

internal data class AccountabilityAnalyticsReport(
    val range: AnalyticsDateRange,
    val commitments: CommitmentAnalytics,
    val reporting: ProgressReportingAnalytics,
    val supervision: SupervisionAnalytics,
    val planning: PlanningExecutionAnalytics,
) {
    val hasAnyObservation: Boolean
        get() = commitments.acceptedCount > 0 ||
            reporting.scheduledCheckpointsCount > 0 ||
            reporting.submittedReportsCount > 0 ||
            supervision.all.generatedCount > 0 ||
            planning.recordedTotalMinutes > 0 ||
            planning.daysWithAcceptedPlan > 0 ||
            planning.taskCompletions.completedCount > 0
}

internal data class AnalyticsComparison(
    val current: AccountabilityAnalyticsReport,
    val previous: AccountabilityAnalyticsReport,
) {
    val commitmentCompletionRateDelta: Double?
        get() {
            val c = current.commitments.completionRate.percentage ?: return null
            val p = previous.commitments.completionRate.percentage ?: return null
            return c - p
        }

    val reportingComplianceDelta: Double?
        get() {
            val c = current.reporting.complianceRate.percentage ?: return null
            val p = previous.reporting.complianceRate.percentage ?: return null
            return c - p
        }

    val recordedMinutesDelta: Long
        get() = current.planning.recordedTotalMinutes - previous.planning.recordedTotalMinutes

    val completedCommitmentsDelta: Int
        get() = current.commitments.completedCount - previous.commitments.completedCount
}

internal data class AnalyticsDataset(
    val commitments: List<OperationalCommitment> = emptyList(),
    val checkpoints: List<ProgressCheckpoint> = emptyList(),
    val reports: List<ProgressReport> = emptyList(),
    val interventions: List<InterventionSnapshotRecord> = emptyList(),
    val activities: List<ActivityRecord> = emptyList(),
    val activeReading: Reading? = null,
    val planRevisions: List<PlanDayRecord> = emptyList(),
    val tasks: List<Task> = emptyList(),
    val retainedSupervisionNotificationCount: Int = 0,
    val retainedReminderPostedCount: Int = 0,
    val retainedDeclineRestrictionCount: Int = 0,
    val interventionHistoryDeletedAt: Instant? = null,
    val accountabilityHistoryDeletedAt: Instant? = null,
)

internal object AccountabilityAnalyticsEngine {
    fun compute(range: AnalyticsDateRange, data: AnalyticsDataset): AccountabilityAnalyticsReport {
        val commitmentMetrics = computeCommitments(range, data)
        val reportingMetrics = computeReporting(range, data)
        val supervisionMetrics = computeSupervision(range, data)
        val planningMetrics = computePlanning(range, data, commitmentMetrics.plannedVsActual)
        return AccountabilityAnalyticsReport(
            range = range,
            commitments = commitmentMetrics,
            reporting = reportingMetrics,
            supervision = supervisionMetrics,
            planning = planningMetrics,
        )
    }

    private fun computeCommitments(range: AnalyticsDateRange, data: AnalyticsDataset): CommitmentAnalytics {
        val attributed = data.commitments.filter { c ->
            val anchor = c.acceptedStart ?: c.accepted ?: c.proposedStart ?: c.created
            range.contains(anchor)
        }
        val accepted = attributed.filter {
            it.status !in setOf(CommitmentStatus.Proposed, CommitmentStatus.Declined)
        }
        val completed = accepted.filter { it.status == CommitmentStatus.Completed }
        val cancelled = accepted.count { it.status == CommitmentStatus.Cancelled }
        val superseded = accepted.count { it.status == CommitmentStatus.Superseded }
        val deferred = accepted.count { it.status == CommitmentStatus.Deferred }
        val outstanding = accepted.filter {
            it.status in setOf(CommitmentStatus.Accepted, CommitmentStatus.InProgress)
        }
        val overdue = outstanding.count { it.isOverdue(range.evaluatedAt) }

        // Unresolved (outstanding) commitments are excluded from the completion denominator.
        val finalizedDenominator = completed.size + cancelled + superseded + deferred
        val completionRate = RateMetric(
            numerator = completed.size,
            denominator = finalizedDenominator,
            definition = "Completed commitments divided by finalized accepted commitments (completed + cancelled + superseded + deferred). Open commitments are excluded.",
        )

        val completedWithTarget = completed.filter { it.targetCompletion != null && it.completed != null }
        val onTimeCompleted = completedWithTarget.count { !checkNotNull(it.completed).isAfter(checkNotNull(it.targetCompletion)) }
        val lateCompleted = completedWithTarget.size - onTimeCompleted
        val onTimeRate = RateMetric(
            numerator = onTimeCompleted,
            denominator = completedWithTarget.size,
            definition = "Completed commitments finished at or before target completion, divided by completed commitments with a recorded target.",
        )

        val startDelays = mutableListOf<Long>()
        for (c in accepted) {
            val expectedStart = c.acceptedStart ?: continue
            val taskId = c.taskId ?: continue
            val windowStart = expectedStart.minusSeconds(15 * 60).toEpochMilli()
            val windowEnd = (c.completed ?: range.elapsedEndInstant).toEpochMilli()
            val earliest = data.activities
                .filter { it.details.taskId == taskId && it.start >= windowStart && it.start <= windowEnd }
                .minByOrNull { it.start }
            if (earliest != null) {
                val delayMinutes = Duration.between(expectedStart, Instant.ofEpochMilli(earliest.start)).toMinutes()
                startDelays += delayMinutes
            }
        }
        val startDelaySummary = DelaySummary(
            sampleCount = startDelays.size,
            averageMinutes = if (startDelays.isEmpty()) null else startDelays.average(),
            maxMinutes = startDelays.maxOrNull(),
        )

        var comparableCount = 0
        var totalPlanned = 0L
        var totalActual = 0L
        val deltas = mutableListOf<Long>()
        var uncertainSamples = 0
        val usedUntilByTask = mutableMapOf<String, Long>()
        val orderedCompleted = completed.sortedWith(
            compareBy<OperationalCommitment> { (it.acceptedStart ?: it.accepted ?: it.created).toEpochMilli() }
                .thenBy { (it.completed ?: range.elapsedEndInstant).toEpochMilli() }
                .thenBy { it.id },
        )
        for (c in orderedCompleted) {
            val planned = c.expectedDurationMinutes?.toLong() ?: continue
            val taskId = c.taskId ?: continue
            val rawFrom = (c.acceptedStart ?: c.accepted ?: c.created).toEpochMilli()
            val to = (c.completed ?: range.elapsedEndInstant).toEpochMilli()
            val from = maxOf(rawFrom, usedUntilByTask[taskId] ?: Long.MIN_VALUE)
            if (to <= from) continue
            val matching = materializeActivities(data.activities.filter { it.details.taskId == taskId }, data.activeReading)
            val (allocated, lastAllocatedEnd) = allocateByRecordWithEnd(matching, from, to)
            val actualMillis = allocated.values.sum()
            if (actualMillis <= 0L) continue
            usedUntilByTask[taskId] = maxOf(usedUntilByTask[taskId] ?: Long.MIN_VALUE, lastAllocatedEnd)
            val actualMinutes = (actualMillis / 60_000.0).roundToLong()
            comparableCount++
            totalPlanned += planned
            totalActual += actualMinutes
            deltas += (actualMinutes - planned)
            val hasUncertain = matching.any { act ->
                (allocated[act.id] ?: 0L) > 0L && act.confidence == Confidence.Uncertain
            }
            if (hasUncertain) uncertainSamples++
        }
        val plannedVsActual = DurationComparisonSummary(
            comparableCount = comparableCount,
            totalPlannedMinutes = totalPlanned,
            totalActualMinutes = totalActual,
            averageDeltaMinutes = if (deltas.isEmpty()) null else deltas.average(),
            averageAbsErrorMinutes = if (deltas.isEmpty()) null else deltas.map(::abs).average(),
            uncertainSampleCount = uncertainSamples,
        )

        val accountabilityIncomplete = data.accountabilityHistoryDeletedAt != null &&
            !data.accountabilityHistoryDeletedAt.isBefore(range.startInstant)

        return CommitmentAnalytics(
            acceptedCount = accepted.size,
            completedCount = completed.size,
            cancelledCount = cancelled,
            supersededCount = superseded,
            deferredCount = deferred,
            outstandingCount = outstanding.size,
            overdueCount = overdue,
            completionRate = completionRate,
            onTimeCompletedCount = onTimeCompleted,
            lateCompletedCount = lateCompleted,
            onTimeCompletionRate = onTimeRate,
            startDelay = startDelaySummary,
            plannedVsActual = plannedVsActual,
            historyMayBeIncomplete = accountabilityIncomplete,
        )
    }

    private fun computeReporting(range: AnalyticsDateRange, data: AnalyticsDataset): ProgressReportingAnalytics {
        val checkpoints = data.checkpoints.filter { range.contains(it.scheduled) }
        val reportsInRange = data.reports.filter { range.contains(it.timestamp) }
        val reportsById = data.reports.associateBy { it.id }

        var responded = 0
        var onTime = 0
        var late = 0
        var missed = 0
        var cancelled = 0
        var openOrNotYetDue = 0
        val responseDelays = mutableListOf<Long>()

        for (cp in checkpoints) {
            val derived = cp.derivedStatus(range.evaluatedAt)
            when (derived) {
                CheckpointStatus.Responded -> {
                    responded++
                    val responseTime = cp.reportId?.let { reportsById[it]?.timestamp } ?: cp.resolved
                    if (responseTime != null) {
                        val deadline = cp.scheduled.plusSeconds(cp.responseWindowMinutes * 60L)
                        if (!responseTime.isAfter(deadline)) onTime++ else late++
                        val delayMin = Duration.between(cp.scheduled, responseTime).toMinutes().coerceAtLeast(0L)
                        responseDelays += delayMin
                    }
                }
                CheckpointStatus.Missed -> missed++
                CheckpointStatus.Cancelled -> cancelled++
                CheckpointStatus.Scheduled,
                CheckpointStatus.Due,
                CheckpointStatus.AwaitingResponse,
                CheckpointStatus.Snoozed -> openOrNotYetDue++
            }
        }

        val compliance = RateMetric(
            numerator = responded,
            denominator = responded + missed,
            definition = "Responded checkpoints divided by due checkpoints with a final response outcome (responded + missed). Cancelled and not-yet-due checkpoints are excluded.",
        )

        val obstacles = reportsInRange
            .mapNotNull { it.obstacle }
            .groupingBy { it }
            .eachCount()

        val accountabilityIncomplete = data.accountabilityHistoryDeletedAt != null &&
            !data.accountabilityHistoryDeletedAt.isBefore(range.startInstant)

        return ProgressReportingAnalytics(
            scheduledCheckpointsCount = checkpoints.size,
            submittedReportsCount = reportsInRange.size,
            respondedCount = responded,
            onTimeResponsesCount = onTime,
            lateResponsesCount = late,
            missedCount = missed,
            cancelledCount = cancelled,
            openOrNotYetDueCount = openOrNotYetDue,
            complianceRate = compliance,
            responseDelay = DelaySummary(
                sampleCount = responseDelays.size,
                averageMinutes = if (responseDelays.isEmpty()) null else responseDelays.average(),
                maxMinutes = responseDelays.maxOrNull(),
            ),
            obstacles = obstacles,
            historyMayBeIncomplete = accountabilityIncomplete,
        )
    }

    private fun computeSupervision(range: AnalyticsDateRange, data: AnalyticsDataset): SupervisionAnalytics {
        val inRange = data.interventions.filter { range.contains(it.created) }
        fun breakdown(rows: List<InterventionSnapshotRecord>): SupervisionOutcomeBreakdown {
            val accepted = rows.count {
                it.status == InterventionStatus.Accepted ||
                    (it.status == InterventionStatus.Resolved && it.resultingCommitmentId != null)
            }
            val declined = rows.count { it.status == InterventionStatus.Declined }
            val dismissed = rows.count { it.status == InterventionStatus.Dismissed }
            val snoozed = rows.count { it.status == InterventionStatus.Snoozed || it.snoozedUntil != null }
            val expired = rows.count { it.status == InterventionStatus.Expired }
            val superseded = rows.count { it.status == InterventionStatus.Superseded }
            val resolved = rows.count { it.status == InterventionStatus.Resolved }
            val open = rows.count { it.status in setOf(InterventionStatus.Proposed, InterventionStatus.Presented, InterventionStatus.Snoozed) }

            val assignments = rows.filter { it.isAssignment }
            val acceptedAssignments = assignments.count {
                it.status == InterventionStatus.Accepted ||
                    (it.status == InterventionStatus.Resolved && it.resultingCommitmentId != null)
            }
            val finalizedAssignments = assignments.count {
                it.status in setOf(
                    InterventionStatus.Accepted,
                    InterventionStatus.Declined,
                    InterventionStatus.Dismissed,
                    InterventionStatus.Expired,
                    InterventionStatus.Superseded,
                    InterventionStatus.Resolved,
                )
            }
            val acceptanceRate = RateMetric(
                numerator = acceptedAssignments,
                denominator = finalizedAssignments,
                definition = "Accepted assignment proposals divided by finalized assignment proposals (accepted, declined, dismissed, expired, superseded, resolved). Open proposals are excluded.",
            )
            return SupervisionOutcomeBreakdown(
                generatedCount = rows.size,
                acceptedAssignmentsCount = accepted,
                declinedCount = declined,
                dismissedCount = dismissed,
                snoozedCount = snoozed,
                expiredCount = expired,
                supersededCount = superseded,
                resolvedCount = resolved,
                openCount = open,
                acceptanceRate = acceptanceRate,
            )
        }

        val all = breakdown(inRange)
        val unsolicited = breakdown(inRange.filter { !it.isOwnerRequested })
        val ownerRequested = breakdown(inRange.filter { it.isOwnerRequested })
        val deletedWithinOrAfterRange = data.interventionHistoryDeletedAt != null &&
            !data.interventionHistoryDeletedAt.isBefore(range.startInstant)
        val historyIncomplete = deletedWithinOrAfterRange ||
            (data.retainedDeclineRestrictionCount > 0 && inRange.none { it.status == InterventionStatus.Declined })

        return SupervisionAnalytics(
            all = all,
            unsolicited = unsolicited,
            ownerRequested = ownerRequested,
            retainedSupervisionNotificationCount = data.retainedSupervisionNotificationCount,
            retainedReminderPostedCount = data.retainedReminderPostedCount,
            retainedDeclineRestrictionCount = data.retainedDeclineRestrictionCount,
            historyMayBeIncomplete = historyIncomplete,
        )
    }

    private fun computePlanning(
        range: AnalyticsDateRange,
        data: AnalyticsDataset,
        commitmentDurationAccuracy: DurationComparisonSummary,
    ): PlanningExecutionAnalytics {
        val revisionsInRange = data.planRevisions.filter {
            !it.date.isBefore(range.startDate) && !it.date.isAfter(range.endDate)
        }
        val byDate = revisionsInRange.groupBy { it.date }
        var daysWithAccepted = 0
        var daysWithMultiple = 0
        var originalPlanned = 0L
        var latestPlanned = 0L
        for ((_, dayRevs) in byDate) {
            if (dayRevs.size > 1) daysWithMultiple++
            val acceptedLike = dayRevs.filter { it.state == "Accepted" || it.state == "Superseded" }
                .sortedBy { it.evaluated }
            val latestAccepted = dayRevs.filter { it.state == "Accepted" }.maxByOrNull { it.evaluated }
            if (latestAccepted != null) {
                daysWithAccepted++
                latestPlanned += latestAccepted.plannedWorkMinutes
                originalPlanned += (acceptedLike.firstOrNull() ?: latestAccepted).plannedWorkMinutes
            }
        }

        val fromMs = range.startInstant.toEpochMilli()
        val toMs = range.elapsedEndInstant.toEpochMilli()
        val materialized = materializeActivities(data.activities, data.activeReading)
        val allocated = if (toMs > fromMs) {
            allocateByRecord(materialized, fromMs, toMs)
        } else emptyMap()
        val activitiesById = materialized.associateBy { it.id }

        var measuredMs = 0L
        var estimatedMs = 0L
        var uncertainMs = 0L
        for ((id, ms) in allocated) {
            if (ms <= 0L) continue
            val act = activitiesById[id] ?: continue
            when (act.confidence) {
                Confidence.Measured -> measuredMs += ms
                Confidence.Estimated -> estimatedMs += ms
                Confidence.Uncertain -> uncertainMs += ms
            }
        }
        val totalRecordedMs = measuredMs + estimatedMs + uncertainMs
        val recordedTotalMin = (totalRecordedMs / 60_000.0).roundToLong()
        val recordedMeasuredMin = (measuredMs / 60_000.0).roundToLong()
        val recordedEstimatedMin = (estimatedMs / 60_000.0).roundToLong()
        val recordedUncertainMin = (uncertainMs / 60_000.0).roundToLong()
        val elapsedTotalMs = (toMs - fromMs).coerceAtLeast(0L)
        val unrecordedElapsedMin = ((elapsedTotalMs - totalRecordedMs).coerceAtLeast(0L) / 60_000.0).roundToLong()

        val deviations = mutableListOf<Long>()
        var overCount = 0
        var underCount = 0
        var exactCount = 0
        var devUncertain = 0
        for (act in data.activities) {
            val planned = act.details.plannedMinutes?.toLong() ?: continue
            val actualMs = act.actual ?: continue
            val endMs = act.end ?: continue
            if (endMs <= fromMs || act.start >= toMs) continue
            val actualMin = (actualMs / 60_000.0).roundToLong()
            val delta = actualMin - planned
            deviations += delta
            when {
                delta > 0L -> overCount++
                delta < 0L -> underCount++
                else -> exactCount++
            }
            if (act.confidence == Confidence.Uncertain) devUncertain++
        }
        val activityDeviations = ActivityDeviationSummary(
            comparableCount = deviations.size,
            averageDeviationMinutes = if (deviations.isEmpty()) null else deviations.average(),
            overPlannedCount = overCount,
            underPlannedCount = underCount,
            exactCount = exactCount,
            uncertainCount = devUncertain,
        )

        val completedTasks = data.tasks.filter {
            it.status == TaskStatus.Completed && it.completedAt != null && range.contains(it.completedAt)
        }
        var tasksOnTime = 0
        var tasksLate = 0
        var tasksNoDeadline = 0
        for (task in completedTasks) {
            val deadline = task.details.deadline
            val completedAt = checkNotNull(task.completedAt)
            when {
                deadline == null -> tasksNoDeadline++
                !completedAt.isAfter(deadline) -> tasksOnTime++
                else -> tasksLate++
            }
        }

        return PlanningExecutionAnalytics(
            daysWithAcceptedPlan = daysWithAccepted,
            totalPlanRevisions = revisionsInRange.size,
            daysWithMultipleRevisions = daysWithMultiple,
            originalPlannedMinutes = originalPlanned,
            latestAcceptedPlannedMinutes = latestPlanned,
            recordedTotalMinutes = recordedTotalMin,
            recordedMeasuredMinutes = recordedMeasuredMin,
            recordedEstimatedMinutes = recordedEstimatedMin,
            recordedUncertainMinutes = recordedUncertainMin,
            unrecordedElapsedMinutes = unrecordedElapsedMin,
            planVsRecordedDeltaMinutes = if (daysWithAccepted > 0) recordedTotalMin - latestPlanned else null,
            commitmentDurationAccuracy = commitmentDurationAccuracy,
            activityDeviations = activityDeviations,
            taskCompletions = TaskCompletionSummary(
                completedCount = completedTasks.size,
                onTimeCount = tasksOnTime,
                lateCount = tasksLate,
                noDeadlineCount = tasksNoDeadline,
            ),
        )
    }

    private fun allocateByRecord(activities: List<ActivityRecord>, start: Long, end: Long): Map<String, Long> =
        allocateByRecordWithEnd(activities, start, end).first

    private fun allocateByRecordWithEnd(activities: List<ActivityRecord>, start: Long, end: Long): Pair<Map<String, Long>, Long> {
        val totals = linkedMapOf<String, Long>()
        var usedUntil = start
        for (record in activities.sortedWith(compareBy<ActivityRecord> { it.start }.thenBy { it.id })) {
            val from = maxOf(record.start, usedUntil)
            val to = minOf(record.accountedEnd() ?: continue, end)
            if (to > from) {
                totals[record.id] = totals.getOrDefault(record.id, 0L) + (to - from)
                usedUntil = to
            }
        }
        return totals to usedUntil
    }

    private fun materializeActivities(activities: List<ActivityRecord>, reading: Reading?): List<ActivityRecord> =
        activities.map { act ->
            if (act.active && reading != null) {
                val (elapsed, conf) = act.timing(reading)
                act.copy(end = act.start + elapsed, actual = elapsed, confidence = conf)
            } else act
        }

    private fun effectiveConfidence(activity: ActivityRecord, reading: Reading?): Confidence =
        if (activity.active && reading != null) activity.timing(reading).second else activity.confidence
}
