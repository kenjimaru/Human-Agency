package app.personalsupervisor.data

import androidx.room.withTransaction
import app.personalsupervisor.domain.*
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import java.security.MessageDigest

internal data class SupervisionSnapshot(
    val now: Instant,
    val context: SupervisionContext,
    val acceptedPlan: PlanRevision?,
    val acceptedPlanStale: Boolean,
    val openCommitments: List<OperationalCommitment>,
    val openCheckpoints: List<ProgressCheckpoint>,
    val activeTiming: Pair<Long, Confidence>?,
    val protectedBlocks: List<PlanBlock>,
    val requiredBreak: PlanBlock?,
    val acceptedBlocks: List<PlanBlock>?,
    val metadata: Map<String, TaskPlanning>,
    val prerequisites: Map<String, List<String>>,
) {
    fun fingerprint(task: Task, version: Int = 1): String {
        val settings = context.settings
        val policy = context.policy.accountability
        val fields = listOf(
            context.zone.id, now.atZone(context.zone).toLocalDate(), acceptedPlan?.id,
            task.id, task.status, task.details.title, task.details.deadline,
            task.details.estimatedMinutes, metadata[task.id]?.remaining, metadata[task.id]?.effort,
            JSONArray(metadata[task.id]?.prerequisites.orEmpty().sorted()),
            JSONArray(prerequisites[task.id].orEmpty()),
            settings.workStart, settings.workEnd, settings.maxSession, settings.breakMinutes, settings.energy,
            settings.paused.takeIf { version == 1 }, policy.assistanceEnabled.takeIf { version == 1 },
            policy.level, policy.permittedStartHour, policy.permittedEndHour, policy.quietStartHour,
            policy.quietEndHour, policy.temporarySuspensionUntil.takeIf { version == 1 },
            JSONArray(protectedBlocks.map { "${it.kind}/${it.window.start}/${it.window.end}" }.sorted()),
        )
        return MessageDigest.getInstance("SHA-256")
            .digest(JSONArray(fields.map { if (it is JSONArray) it else it?.toString() }).toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    fun advisoryFingerprint(
        type: InterventionType,
        trigger: SupervisionTrigger?,
        taskId: String?,
        commitmentId: String?,
    ): String {
        val settings = context.settings
        val policy = context.policy.accountability
        val commitment = openCommitments.firstOrNull { it.id == commitmentId }
        val relevantCheckpoints = openCheckpoints
            .filter { commitmentId == null || it.commitmentId == commitmentId }
            .map { "${it.id}/${it.derivedStatus(now)}/${it.scheduled}" }
            .sorted()
        val fields = listOf(
            context.zone.id, now.atZone(context.zone).toLocalDate(), acceptedPlan?.id, acceptedPlanStale,
            type, trigger, taskId, commitmentId, commitment?.status, commitment?.acceptedStart,
            commitment?.targetCompletion, context.activeActivity?.id, context.activeActivity?.details?.plannedMinutes,
            context.timingCertain, context.reportedObstacle, context.immediateConflict,
            JSONArray(relevantCheckpoints),
            policy.level, settings.workStart, settings.workEnd,
        )
        return MessageDigest.getInstance("SHA-256")
            .digest(JSONArray(fields.map { if (it is JSONArray) it else it?.toString() }).toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}

internal class SupervisionContextProvider(
    private val db: TaskDatabase,
    private val clock: Clock,
    private val activityClock: ActivityClock?,
    private val policy: SupervisionPolicy,
) {
    suspend fun snapshot(triggers: Set<SupervisionTrigger>?, zone: ZoneId, now: Instant = clock.instant()): SupervisionSnapshot =
        db.withTransaction {
            val fixed = Clock.fixed(now, zone)
            val date = now.atZone(zone).toLocalDate()
            val planner = DailyPlanner(fixed)
            val planning = PlanningRepository(db, fixed)
            val settings = planning.currentSettings()
            val allTasks = RoomTaskRepository(db, fixed).observeTasks().first()
            val tasks = allTasks.filter { it.status in setOf(TaskStatus.Pending, TaskStatus.InProgress) }
            val metadata = planning.metadata()
            val byId = allTasks.associateBy { it.id }
            val prerequisites = tasks.associate { it.id to unresolvedPrerequisites(metadata[it.id] ?: TaskPlanning(), byId) }
            val accepted = db.planning().acceptedOn(date.toString())
            val stored = accepted?.let { runCatching { it.plan() }.getOrNull() }
            val stale = accepted != null && accepted.id in planning.staleIds(zone, allTasks)
            // Allow time for the owner to review a proposal before its work window starts.
            val earliest = now.plusSeconds(MIN_PROPOSAL_REVIEW_SECONDS)
            val preview = planning.evaluate(zone, allTasks, null, earliest, date)
            val protected = planner.protected(date, zone, settings)
            val recentActivities = db.activities().recentForPlanning()
            val requiredBreak = planner.requiredBreak(date, zone, settings,
                recentActivities.map(ActivityRow::record))
            val accountability = AccountabilityRepository(db, fixed)
            val actualPolicy = accountability.policy.first()
            val allCommitments = accountability.commitments.first()
            val commitments = allCommitments.filter {
                it.status in setOf(CommitmentStatus.Accepted, CommitmentStatus.InProgress)
            }
            val reserved = commitments.mapNotNull {
                val start = it.acceptedStart ?: return@mapNotNull null
                val end = it.targetCompletion ?: return@mapNotNull null
                if (start >= end) null else PlanBlock("Operational commitment", Window(start, end), BlockKind.Commitment)
            }
            val free = planner.opportunities(date, zone, settings, now, protected + reserved + listOfNotNull(requiredBreak))
            val available = free.sumOf { it.minutes }.toInt()
            val current = commitments.sortedWith(compareBy<OperationalCommitment> {
                it.status != CommitmentStatus.InProgress
            }.thenBy { it.acceptedStart ?: Instant.MIN }.thenBy { it.id }).firstOrNull()
            val points = accountability.checkpoints.first().filter { point ->
                commitments.any { it.id == point.commitmentId } &&
                    point.status !in setOf(CheckpointStatus.Responded, CheckpointStatus.Cancelled)
            }
            val active = db.activities().active()?.record()
            val reading = active?.let {
                activityClock?.read()?.copy(wall = now.toEpochMilli()) ?: Reading(now.toEpochMilli(), 0, null)
            }
            val timing = active?.let { it.timing(checkNotNull(reading)) }
            val inProtectedPeriod = protected.any { now >= it.window.start && now < it.window.end }
            val conflict = reserved.withIndex().any { (index, block) ->
                protected.any { it.window.intersect(block.window) != null } ||
                    reserved.drop(index + 1).any { it.window.intersect(block.window) != null }
            }
            val recommendation = accountability.evaluate(current, active, stale,
                prerequisites[current?.taskId].orEmpty(), available, inProtectedPeriod, reading)
            val latestReport = current?.let { accountability.reports(it.id).first().maxByOrNull { report -> report.timestamp } }
            val blocks = if (accepted == null) preview.blocks else stored?.blocks.orEmpty()
            val candidateBlocks = blocks.mapNotNull { block ->
                if (block.window.end <= earliest) null
                else block.copy(window = Window(maxOf(block.window.start, earliest), block.window.end))
            }.filter { block ->
                requiredBreak?.window?.intersect(block.window) == null
            }
            val blockedTaskIds = prerequisites.filterValues { it.isNotEmpty() }.keys
            val todayStart = date.atStartOfDay(zone).toInstant()
            val completionCutoff = maxOf(todayStart, now.minusSeconds(COMMITMENT_COMPLETED_RECENCY_SECONDS))
            val latestCompletedToday = allCommitments
                .filter {
                    it.status == CommitmentStatus.Completed && it.completed != null &&
                        !it.completed.isBefore(todayStart) && !it.completed.isAfter(now)
                }
                .maxByOrNull { checkNotNull(it.completed) }
            val latestCompletedAt = latestCompletedToday?.completed
            val activityStartedAfterCompletion = latestCompletedAt != null &&
                recentActivities.any { it.start > latestCompletedAt.toEpochMilli() }
            val recentlyCompletedCommitment = latestCompletedAt != null &&
                !latestCompletedAt.isBefore(completionCutoff) &&
                !activityStartedAfterCompletion
            val hasWorkedToday = latestCompletedAt != null ||
                recentActivities.any { it.end != null && it.end >= todayStart.toEpochMilli() }
            val effectiveTriggers = triggers ?: selectSupervisionTriggers(TriggerDerivationInput(
                now = now,
                zone = zone,
                settings = settings,
                availableMinutes = available,
                plannerBlocks = candidateBlocks,
                tasks = tasks,
                blockedTaskIds = blockedTaskIds,
                openCommitments = commitments,
                recentlyCompletedCommitment = recentlyCompletedCommitment,
                openCheckpoints = points,
                activeActivity = active,
                activeElapsedMillis = timing?.first,
                acceptedPlanStale = stale,
                acceptedPlanUnreadable = accepted != null && stored == null,
                reportedObstacle = latestReport?.obstacle,
                immediateConflict = conflict,
                hasWorkedToday = hasWorkedToday,
            ))
            val context = SupervisionContext(
                effectiveTriggers, zone, settings, policy.copy(accountability = actualPolicy), available,
                candidateBlocks, tasks, blockedTaskIds,
                current, active, timingCertain = timing?.second == Confidence.Measured,
                reportedObstacle = latestReport?.obstacle, accountabilityResponse = recommendation.response,
                immediateConflict = conflict, checkpointDue = points.any { it.derivedStatus(now) == CheckpointStatus.AwaitingResponse },
                conflictingAcceptedObjective = active != null && commitments.any {
                    it.taskId != active.details.taskId && it.acceptedStart?.let { start -> start <= now } == true
                },
                completionDue = current?.targetCompletion?.let { it <= now } == true,
                lastIntervention = db.interventions().restrictionTime(INTERVENTION_COOLDOWN_KEY)?.let(Instant::ofEpochMilli),
                uncertainty = preview.uncertainty + if (accepted != null && stored == null)
                    listOf("Accepted plan is unreadable.") else emptyList(),
            )
            SupervisionSnapshot(now, context, accepted, stale, commitments, points, timing, protected, requiredBreak, stored?.blocks,
                metadata, prerequisites)
        }
}
