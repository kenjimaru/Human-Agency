package app.personalsupervisor.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.withTransaction
import app.personalsupervisor.domain.*
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

@Entity(tableName = "commitments", indices = [Index("taskId"), Index("planRevisionId"), Index("status")])
internal data class CommitmentRow(
    @PrimaryKey val id: String,
    val taskId: String?,
    val planRevisionId: String?,
    val objective: String,
    val successCriteria: String?,
    val proposedStart: Long?,
    val acceptedStart: Long?,
    val expectedDurationMinutes: Int?,
    val targetCompletion: Long?,
    val status: String,
    val origin: String,
    val created: Long,
    val accepted: Long?,
    val updated: Long,
    val completed: Long?,
)

@Entity(tableName = "progress_checkpoints", indices = [Index("commitmentId"), Index("scheduled"), Index("status")])
internal data class ProgressCheckpointRow(
    @PrimaryKey val id: String,
    val commitmentId: String,
    val scheduled: Long,
    val purpose: String,
    val expectedReportType: String,
    val responseWindowMinutes: Int,
    val status: String,
    val created: Long,
    val resolved: Long?,
    val reportId: String?,
)

@Entity(tableName = "progress_reports", indices = [Index("commitmentId"), Index("checkpointId"), Index("timestamp")])
internal data class ProgressReportRow(
    @PrimaryKey val id: String,
    val commitmentId: String,
    val checkpointId: String?,
    val timestamp: Long,
    val executionStatus: String,
    val progressPercent: Int?,
    val remainingMinutes: Int?,
    val obstacle: String?,
    val revisedCompletion: Long?,
    val note: String?,
)

@Entity(tableName = "accountability_policy")
internal data class AccountabilityPolicyRow(
    @PrimaryKey val id: Int = 1,
    val assistanceEnabled: Boolean,
    val level: String,
    val preferredCheckpointFrequencyMinutes: Int,
    val responseWindowMinutes: Int,
    val maximumReminderFrequencyMinutes: Int,
    val permittedStartHour: Int,
    val permittedEndHour: Int,
    val quietStartHour: Int,
    val quietEndHour: Int,
    val temporarySuspensionUntil: Long?,
    val preferredDirectness: Int,
)

@Dao
internal interface AccountabilityDao {
    @Query("SELECT * FROM commitments ORDER BY created DESC")
    fun commitments(): Flow<List<CommitmentRow>>

    @Query("SELECT EXISTS(SELECT 1 FROM commitments WHERE taskId = :taskId AND status IN ('Proposed','Accepted','InProgress'))")
    suspend fun hasOpenCommitment(taskId: String): Boolean

    @Query("SELECT * FROM commitments WHERE id = :id")
    suspend fun commitment(id: String): CommitmentRow?

    @Query("SELECT * FROM progress_checkpoints WHERE commitmentId = :commitmentId ORDER BY scheduled")
    fun checkpoints(commitmentId: String): Flow<List<ProgressCheckpointRow>>

    @Query("SELECT * FROM progress_checkpoints WHERE id = :id")
    suspend fun checkpoint(id: String): ProgressCheckpointRow?

    @Query("SELECT * FROM progress_checkpoints ORDER BY scheduled")
    fun allCheckpoints(): Flow<List<ProgressCheckpointRow>>

    @Query("SELECT * FROM progress_reports WHERE commitmentId = :commitmentId ORDER BY timestamp DESC")
    fun reports(commitmentId: String): Flow<List<ProgressReportRow>>

    @Query("SELECT * FROM progress_reports WHERE id = :id")
    suspend fun reportById(id: String): ProgressReportRow?

    @Query("SELECT * FROM accountability_policy WHERE id = 1")
    fun policy(): Flow<AccountabilityPolicyRow?>

    @Insert
    suspend fun insertCommitment(row: CommitmentRow)

    @Update
    suspend fun updateCommitment(row: CommitmentRow)

    @Insert
    suspend fun insertCheckpoints(rows: List<ProgressCheckpointRow>)

    @Update
    suspend fun updateCheckpoint(row: ProgressCheckpointRow)

    @Insert
    suspend fun insertReport(row: ProgressReportRow)

    @Upsert
    suspend fun savePolicy(row: AccountabilityPolicyRow)

    @Query("DELETE FROM progress_reports")
    suspend fun deleteReports(): Int

    @Query("DELETE FROM progress_checkpoints")
    suspend fun deleteCheckpoints(): Int

    @Query("DELETE FROM commitments")
    suspend fun deleteCommitments(): Int

    @Query("SELECT * FROM commitments WHERE COALESCE(acceptedStart, accepted, proposedStart, created) >= :from AND COALESCE(acceptedStart, accepted, proposedStart, created) < :to")
    suspend fun commitmentsInRange(from: Long, to: Long): List<CommitmentRow>

    @Query("SELECT * FROM progress_checkpoints WHERE scheduled >= :from AND scheduled < :to")
    suspend fun checkpointsInRange(from: Long, to: Long): List<ProgressCheckpointRow>

    @Query("SELECT * FROM progress_reports WHERE timestamp >= :from AND timestamp < :to")
    suspend fun reportsInRange(from: Long, to: Long): List<ProgressReportRow>

    @Query("SELECT * FROM progress_reports WHERE id IN (:ids)")
    suspend fun reportsByIds(ids: List<String>): List<ProgressReportRow>
}

internal class AccountabilityRepository(
    private val database: TaskDatabase,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val dao = database.accountability()

    val commitments = dao.commitments().map { rows -> rows.map(CommitmentRow::domain) }
    val checkpoints = dao.allCheckpoints().map { rows -> rows.map(ProgressCheckpointRow::domain) }
    val policy = dao.policy().map { row -> row?.domain ?: AccountabilityPolicy() }

    suspend fun propose(commitment: OperationalCommitment): OperationalCommitment =
        database.withTransaction {
            val existing = dao.commitments().first().firstOrNull {
                it.taskId == commitment.taskId &&
                    it.objective == commitment.objective &&
                    it.status !in setOf("Cancelled", "Declined", "Completed", "Superseded", "Deferred")
            }
            if (existing != null) return@withTransaction existing.domain()
            dao.insertCommitment(commitment.row())
            commitment
        }

    suspend fun accept(id: String, terms: CommitmentTerms? = null,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
        settings: PlanningSettings = PlanningSettings(),
    ): OperationalCommitment = database.withTransaction {
        val current = checkNotNull(dao.commitment(id)).domain()
        if (current.status in setOf(CommitmentStatus.Accepted, CommitmentStatus.InProgress)) return@withTransaction current
        val accepted = CommitmentTransitions.accept(current.withTerms(terms), clock.instant())
        dao.updateCommitment(accepted.row())
        schedule(accepted, terms?.checkpointTimes, zone, settings)
        accepted
    }

    /** Called within the intervention write transaction. The proposal belongs to that intervention. */
    suspend fun acceptInterventionProposal(
        proposal: OperationalCommitment,
        terms: CommitmentTerms,
        zone: java.time.ZoneId,
        settings: PlanningSettings,
    ): OperationalCommitment = database.withTransaction {
        check(!dao.hasOpenCommitment(requireNotNull(proposal.taskId))) {
            "This task already has an open commitment."
        }
        dao.insertCommitment(proposal.row())
        val command = AccountabilityCommand.Accept(proposal.id, terms)
        accept(command.id, command.terms, zone, settings)
    }

    suspend fun revise(id: String, replacementId: String, terms: CommitmentTerms,
        zone: java.time.ZoneId, settings: PlanningSettings): OperationalCommitment = database.withTransaction {
        dao.commitment(replacementId)?.let { return@withTransaction it.domain() }
        val current = checkNotNull(dao.commitment(id)).domain()
        val now = clock.instant()
        dao.updateCommitment(current.withStatus(CommitmentStatus.Superseded, now).row())
        cancelPending(id, now)
        val replacement = current.withTerms(terms).copy(id = replacementId, status = CommitmentStatus.Accepted,
            acceptedStart = terms.start, accepted = now, created = now, updated = now, completed = null)
        dao.insertCommitment(replacement.row())
        schedule(replacement, terms.checkpointTimes, zone, settings)
        replacement
    }

    private fun OperationalCommitment.withTerms(terms: CommitmentTerms?): OperationalCommitment =
        if (terms == null) this else copy(proposedStart = terms.start, expectedDurationMinutes = terms.duration,
            targetCompletion = terms.target, successCriteria = terms.criteria)

    private suspend fun schedule(commitment: OperationalCommitment, explicit: List<Instant>?,
        zone: java.time.ZoneId, settings: PlanningSettings) {
        val now = clock.instant()
        val policy = policy.first()
        if (policy.isSuspended(now) || policy.level == AccountabilityLevel.Level0Disabled) {
            require(explicit.isNullOrEmpty()) { "Resume assistance before setting checkpoints." }
            return
        }
        val start = commitment.acceptedStart ?: commitment.proposedStart
        val target = commitment.targetCompletion
        val generated = if (explicit == null) ProgressCheckpointRules.generate(commitment, policy, clock)
        else explicit.mapIndexed { index, time ->
            require(time >= now && (start == null || time >= start) &&
                (target == null || time <= target) && permitted(time, zone, settings, policy)) {
                "Checkpoints must be within the commitment and permitted, unprotected time."
            }
            ProgressCheckpoint("${commitment.id}-checkpoint-${index + 1}", commitment.id, time,
                CheckpointPurpose.IntermediateProgress, ProgressExecutionStatus.Progressing,
                policy.responseWindowMinutes, CheckpointStatus.Scheduled, now, null, null)
        }
        dao.insertCheckpoints(generated.filter {
            (target == null || it.scheduled <= target) && permitted(it.scheduled, zone, settings, policy)
        }.map(ProgressCheckpoint::row))
    }

    private fun permitted(time: Instant, zone: java.time.ZoneId, settings: PlanningSettings,
        policy: AccountabilityPolicy): Boolean = policy.permits(time, zone) &&
        DailyPlanner(clock).protected(time.atZone(zone).toLocalDate(), zone, settings).none {
            time >= it.window.start && time < it.window.end
        }

    private suspend fun cancelPending(id: String, now: Instant) {
        dao.checkpoints(id).first().map(ProgressCheckpointRow::domain).filter {
            it.derivedStatus(now) in setOf(CheckpointStatus.Scheduled, CheckpointStatus.Snoozed,
                CheckpointStatus.AwaitingResponse)
        }.forEach { dao.updateCheckpoint(it.copy(status = CheckpointStatus.Cancelled, resolved = now).row()) }
    }

    suspend fun snooze(id: String, minutes: Int, zone: java.time.ZoneId,
        settings: PlanningSettings): Unit = database.withTransaction {
        val checkpoint = checkNotNull(dao.checkpoint(id)).domain()
        val now = clock.instant()
        val policy = policy.first()
        val commitment = checkNotNull(dao.commitment(checkpoint.commitmentId)).domain()
        val until = maxOf(now, checkpoint.scheduled).plusSeconds(minutes * 60L)
        check(!policy.isSuspended(now)) { "Resume assistance before snoozing." }
        require(minutes in 1..minOf(policy.responseWindowMinutes, checkpoint.responseWindowMinutes)) {
            "Snooze must fit the configured response window."
        }
        check(checkpoint.status != CheckpointStatus.Snoozed &&
            checkpoint.derivedStatus(now) in setOf(CheckpointStatus.Scheduled, CheckpointStatus.AwaitingResponse)) {
            "Only an open checkpoint can be snoozed once."
        }
        check(permitted(until, zone, settings, policy) &&
            (commitment.targetCompletion == null || until <= commitment.targetCompletion)) {
            "Choose a time within permitted accountability hours and before the target."
        }
        dao.updateCheckpoint(checkpoint.copy(scheduled = until, status = CheckpointStatus.Snoozed).row())
    }

    suspend fun dismiss(id: String): Unit = database.withTransaction {
        val checkpoint = checkNotNull(dao.checkpoint(id)).domain()
        check(checkpoint.status !in setOf(CheckpointStatus.Responded, CheckpointStatus.Cancelled)) {
            "This checkpoint is already closed."
        }
        dao.updateCheckpoint(checkpoint.copy(status = CheckpointStatus.Cancelled, resolved = clock.instant()).row())
    }

    suspend fun transition(id: String, status: CommitmentStatus): OperationalCommitment =
        database.withTransaction {
            if (status == CommitmentStatus.Accepted) return@withTransaction accept(id)
            val current = checkNotNull(dao.commitment(id)).domain()
            if (current.status == status) return@withTransaction current
            val now = clock.instant()
            val next = when (status) {
                CommitmentStatus.Accepted -> CommitmentTransitions.accept(current, now)
                CommitmentStatus.InProgress -> current.withStatus(status, now)
                CommitmentStatus.Completed -> CommitmentTransitions.complete(current, now)
                CommitmentStatus.Deferred -> CommitmentTransitions.defer(current, now)
                CommitmentStatus.Declined -> CommitmentTransitions.decline(current, now)
                CommitmentStatus.Cancelled -> CommitmentTransitions.cancel(current, now)
                CommitmentStatus.Superseded -> current.withStatus(status, now)
                CommitmentStatus.Proposed -> current
            }
            dao.updateCommitment(next.row())
            if (next.status !in setOf(CommitmentStatus.Accepted, CommitmentStatus.InProgress, CommitmentStatus.Proposed))
                cancelPending(id, now)
            next
        }

    fun checkpoints(commitmentId: String) =
        dao.checkpoints(commitmentId).map { rows -> rows.map(ProgressCheckpointRow::domain) }

    val allCheckpoints =
        dao.allCheckpoints().map { rows -> rows.map(ProgressCheckpointRow::domain) }

    fun reports(commitmentId: String) =
        dao.reports(commitmentId).map { rows -> rows.map(ProgressReportRow::domain) }

    suspend fun report(report: ProgressReport): ProgressReport = database.withTransaction {
        dao.reportById(report.id)?.let {
            check(it.commitmentId == report.commitmentId && it.checkpointId == report.checkpointId)
            return@withTransaction it.domain()
        }
        val commitment = checkNotNull(dao.commitment(report.commitmentId)).domain()
        check(commitment.status in setOf(CommitmentStatus.Accepted, CommitmentStatus.InProgress)) {
            "Accept the commitment before submitting a report."
        }
        val checkpoint = report.checkpointId?.let {
            checkNotNull(dao.checkpoint(it)).domain().also { row ->
                check(row.commitmentId == commitment.id && row.reportId == null &&
                    row.status !in setOf(CheckpointStatus.Responded, CheckpointStatus.Cancelled)) {
                    "This checkpoint cannot accept another report."
                }
            }
        }
        dao.insertReport(report.row())
        checkpoint?.let { dao.updateCheckpoint(it.expireOrRespond(report.timestamp, report.id).row()) }
        val next = when {
            report.executionStatus == ProgressExecutionStatus.Completed -> CommitmentStatus.Completed
            commitment.status == CommitmentStatus.Accepted && report.executionStatus in
                setOf(ProgressExecutionStatus.Started, ProgressExecutionStatus.Progressing) -> CommitmentStatus.InProgress
            else -> null
        }
        if (next != null) transition(commitment.id, next)
        report
    }

    suspend fun savePolicy(policy: AccountabilityPolicy) =
        dao.savePolicy(policy.row())

    suspend fun deleteHistory() = database.withTransaction {
        val removed = dao.deleteReports() + dao.deleteCheckpoints() + dao.deleteCommitments()
        if (removed > 0) {
            database.interventions().saveRestriction(
                InterventionRestriction(ACCOUNTABILITY_HISTORY_DELETED_KEY, clock.millis()),
            )
        }
    }

    suspend fun evaluate(
        commitment: OperationalCommitment?,
        active: ActivityRecord?,
        acceptedPlanStale: Boolean,
        unresolvedPrerequisites: List<String>,
        availableMinutes: Int,
        inProtectedPeriod: Boolean,
        reading: Reading? = null,
    ): AccountabilityRecommendation {
        val policy = dao.policy().first()?.domain ?: AccountabilityPolicy()
        val checkpoints = if (commitment == null) emptyList()
        else dao.checkpoints(commitment.id).first().map(ProgressCheckpointRow::domain)
        val reports = if (commitment == null) emptyList()
        else dao.reports(commitment.id).first().map(ProgressReportRow::domain)
        return AccountabilityEvaluator.evaluate(
            AccountabilityEvaluationContext(
                commitment,
                clock.instant(),
                checkpoints,
                reports,
                active,
                policy,
                unresolvedPrerequisites,
                availableMinutes,
                inProtectedPeriod,
                acceptedPlanStale,
                reading,
            ),
        )
    }
}

internal fun CommitmentRow.domain() = OperationalCommitment(
    id, taskId, planRevisionId, objective, successCriteria,
    proposedStart?.let(Instant::ofEpochMilli),
    acceptedStart?.let(Instant::ofEpochMilli),
    expectedDurationMinutes,
    targetCompletion?.let(Instant::ofEpochMilli),
    CommitmentStatus.valueOf(status),
    CommitmentOrigin.valueOf(origin),
    Instant.ofEpochMilli(created),
    accepted?.let(Instant::ofEpochMilli),
    Instant.ofEpochMilli(updated),
    completed?.let(Instant::ofEpochMilli),
)

private fun OperationalCommitment.row() = CommitmentRow(
    id, taskId, planRevisionId, objective, successCriteria,
    proposedStart?.toEpochMilli(), acceptedStart?.toEpochMilli(),
    expectedDurationMinutes, targetCompletion?.toEpochMilli(), status.name,
    origin.name, created.toEpochMilli(), accepted?.toEpochMilli(),
    updated.toEpochMilli(), completed?.toEpochMilli(),
)

internal fun ProgressCheckpointRow.domain() = ProgressCheckpoint(
    id, commitmentId, Instant.ofEpochMilli(scheduled),
    CheckpointPurpose.valueOf(purpose),
    ProgressExecutionStatus.valueOf(expectedReportType),
    responseWindowMinutes, CheckpointStatus.valueOf(status),
    Instant.ofEpochMilli(created), resolved?.let(Instant::ofEpochMilli), reportId,
)

private fun ProgressCheckpoint.row() = ProgressCheckpointRow(
    id, commitmentId, scheduled.toEpochMilli(), purpose.name,
    expectedReportType.name, responseWindowMinutes, status.name,
    created.toEpochMilli(), resolved?.toEpochMilli(), reportId,
)

internal fun ProgressReportRow.domain() = ProgressReport(
    id, commitmentId, checkpointId, Instant.ofEpochMilli(timestamp),
    ProgressExecutionStatus.valueOf(executionStatus),
    progressPercent, remainingMinutes,
    obstacle?.let(ObstacleClassification::valueOf),
    revisedCompletion?.let(Instant::ofEpochMilli),
    note,
)

private fun ProgressReport.row() = ProgressReportRow(
    id, commitmentId, checkpointId, timestamp.toEpochMilli(),
    executionStatus.name, progressPercent, remainingMinutes,
    obstacle?.name, revisedCompletion?.toEpochMilli(), note,
)

private val AccountabilityPolicyRow.domain
    get() = AccountabilityPolicy(
        assistanceEnabled, AccountabilityLevel.valueOf(level),
        preferredCheckpointFrequencyMinutes, responseWindowMinutes,
        maximumReminderFrequencyMinutes, permittedStartHour, permittedEndHour,
        quietStartHour, quietEndHour, temporarySuspensionUntil?.let(Instant::ofEpochMilli),
        preferredDirectness,
    )

private fun AccountabilityPolicy.row() = AccountabilityPolicyRow(
    1, assistanceEnabled, level.name, preferredCheckpointFrequencyMinutes,
    responseWindowMinutes, maximumReminderFrequencyMinutes, permittedStartHour,
    permittedEndHour, quietStartHour, quietEndHour,
    temporarySuspensionUntil?.toEpochMilli(), preferredDirectness,
)
