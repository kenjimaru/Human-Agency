package app.personalsupervisor.data

import androidx.room.withTransaction
import app.personalsupervisor.domain.*
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class AnalyticsRepository(
    private val database: TaskDatabase,
    private val clock: Clock = Clock.systemUTC(),
    private val activityClock: ActivityClock? = null,
) {
    suspend fun report(range: AnalyticsDateRange): AccountabilityAnalyticsReport =
        withContext(Dispatchers.IO) {
            val dataset = database.withTransaction { loadDataset(range) }
            AccountabilityAnalyticsEngine.compute(range, dataset)
        }

    suspend fun comparison(
        kind: AnalyticsPeriodKind,
        zone: ZoneId,
        customStart: LocalDate? = null,
        customEnd: LocalDate? = null,
    ): AnalyticsComparison = withContext(Dispatchers.IO) {
        val now = clock.instant()
        val currentRange = resolveAnalyticsRange(kind, zone, now, customStart, customEnd)
        val previousRange = previousEquivalentRange(currentRange)
        val (currentData, previousData) = database.withTransaction {
            loadDataset(currentRange) to loadDataset(previousRange)
        }
        AnalyticsComparison(
            current = AccountabilityAnalyticsEngine.compute(currentRange, currentData),
            previous = AccountabilityAnalyticsEngine.compute(previousRange, previousData),
        )
    }

    private suspend fun loadDataset(range: AnalyticsDateRange): AnalyticsDataset {
        val from = range.startInstant.toEpochMilli()
        val to = range.endExclusiveInstant.toEpochMilli()

        val commitments = database.accountability().commitmentsInRange(from, to).map(CommitmentRow::domain)
        val checkpoints = database.accountability().checkpointsInRange(from, to).map(ProgressCheckpointRow::domain)
        val reportsInRange = database.accountability().reportsInRange(from, to).map(ProgressReportRow::domain)
        val missingReportIds = checkpoints.mapNotNull { it.reportId }
            .filter { id -> reportsInRange.none { it.id == id } }
            .distinct()
        val linkedReports = if (missingReportIds.isEmpty()) emptyList()
            else database.accountability().reportsByIds(missingReportIds).map(ProgressReportRow::domain)
        val reports = (reportsInRange + linkedReports).distinctBy { it.id }

        val interventions = database.interventions().interventionsInRange(from, to).mapNotNull { row ->
            val type = runCatching { InterventionType.valueOf(row.type) }.getOrNull() ?: return@mapNotNull null
            val status = runCatching { InterventionStatus.valueOf(row.status) }.getOrNull() ?: return@mapNotNull null
            val trigger = row.trigger?.let { runCatching { SupervisionTrigger.valueOf(it) }.getOrNull() }
            InterventionSnapshotRecord(
                id = row.id,
                type = type,
                trigger = trigger,
                created = Instant.ofEpochMilli(row.created),
                expires = Instant.ofEpochMilli(row.expires),
                status = status,
                snoozedUntil = row.snoozedUntil?.let(Instant::ofEpochMilli),
                resolved = row.resolved?.let(Instant::ofEpochMilli),
                resultingCommitmentId = row.resultingCommitmentId,
            )
        }

        // Expand activity query slightly before range start to capture commitment start delays cleanly.
        val activityFrom = from - 15 * 60_000L
        val activities = database.activities().inRange(activityFrom, to).map(ActivityRow::record)
        val activeReading = if (activities.any { it.active }) {
            activityClock?.read()?.copy(wall = range.evaluatedAt.toEpochMilli())
                ?: Reading(range.evaluatedAt.toEpochMilli(), 0, null)
        } else null

        val revisions = database.planning().revisionsInDateRange(
            range.startDate.toString(),
            range.endDate.toString(),
        ).mapNotNull { rev ->
            val date = runCatching { LocalDate.parse(rev.date) }.getOrNull() ?: return@mapNotNull null
            val plannedWorkMinutes = runCatching {
                rev.plan().blocks.filter { it.kind == BlockKind.Work }.sumOf { it.window.minutes }
            }.getOrDefault(0L)
            PlanDayRecord(
                date = date,
                evaluated = Instant.ofEpochMilli(rev.evaluated),
                state = rev.state,
                plannedWorkMinutes = plannedWorkMinutes,
            )
        }

        val tasks = database.tasks().completedInRange(from, to).map { row ->
            Task(
                id = row.id,
                details = TaskDetails(
                    title = row.title,
                    description = row.description,
                    category = row.category,
                    goalId = row.goalId,
                    importance = row.importance,
                    estimatedMinutes = row.estimatedMinutes,
                    deadline = row.deadline?.let(Instant::ofEpochMilli),
                ),
                status = TaskStatus.valueOf(row.status),
                createdAt = Instant.ofEpochMilli(row.createdAt),
                updatedAt = Instant.ofEpochMilli(row.updatedAt),
                completedAt = row.completedAt?.let(Instant::ofEpochMilli),
            )
        }

        val supervisionNotifications = database.interventions().supervisionNotificationCountInRange(from, to)
        val reminderPosts = database.reminders().postedCountInRange(from, to)
        val declineRestrictions = database.interventions().declineRestrictionCount()
        val historyDeletedAt = database.interventions().restrictionTime(SUPERVISION_HISTORY_DELETED_KEY)
            ?.let(Instant::ofEpochMilli)
        val accountabilityHistoryDeletedAt = database.interventions().restrictionTime(ACCOUNTABILITY_HISTORY_DELETED_KEY)
            ?.let(Instant::ofEpochMilli)

        return AnalyticsDataset(
            commitments = commitments,
            checkpoints = checkpoints,
            reports = reports,
            interventions = interventions,
            activities = activities,
            activeReading = activeReading,
            planRevisions = revisions,
            tasks = tasks,
            retainedSupervisionNotificationCount = supervisionNotifications,
            retainedReminderPostedCount = reminderPosts,
            retainedDeclineRestrictionCount = declineRestrictions,
            interventionHistoryDeletedAt = historyDeletedAt,
            accountabilityHistoryDeletedAt = accountabilityHistoryDeletedAt,
        )
    }
}
