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
    suspend fun deleteReports()

    @Query("DELETE FROM progress_checkpoints")
    suspend fun deleteCheckpoints()

    @Query("DELETE FROM commitments")
    suspend fun deleteCommitments()
}

internal class AccountabilityRepository(
    private val database: TaskDatabase,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val dao = database.accountability()

    val commitments = dao.commitments().map { rows -> rows.map(CommitmentRow::domain) }
    val policy = dao.policy().map { row -> row?.domain ?: AccountabilityPolicy() }

    suspend fun propose(commitment: OperationalCommitment): OperationalCommitment =
        database.withTransaction {
            val existing = dao.commitments().first().firstOrNull {
                it.taskId == commitment.taskId &&
                    it.objective == commitment.objective &&
                    it.status !in setOf("Cancelled", "Declined", "Completed", "Superseded")
            }
            if (existing != null) return@withTransaction existing.domain()
            dao.insertCommitment(commitment.row())
            commitment
        }

    suspend fun accept(id: String): OperationalCommitment = database.withTransaction {
        val current = checkNotNull(dao.commitment(id)).domain()
        val accepted = CommitmentTransitions.accept(current, clock.instant())
        dao.updateCommitment(accepted.row())
        generateCheckpoints(accepted)
        accepted
    }

    suspend fun transition(id: String, status: CommitmentStatus): OperationalCommitment =
        database.withTransaction {
            val current = checkNotNull(dao.commitment(id)).domain()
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
            next
        }

    fun checkpoints(commitmentId: String) =
        dao.checkpoints(commitmentId).map { rows -> rows.map(ProgressCheckpointRow::domain) }

    val allCheckpoints =
        dao.allCheckpoints().map { rows -> rows.map(ProgressCheckpointRow::domain) }

    fun reports(commitmentId: String) =
        dao.reports(commitmentId).map { rows -> rows.map(ProgressReportRow::domain) }

    suspend fun generateCheckpoints(commitment: OperationalCommitment): List<ProgressCheckpoint> =
        database.withTransaction {
            generateMissingCheckpoints(commitment)
        }

    private suspend fun generateMissingCheckpoints(
        commitment: OperationalCommitment,
    ): List<ProgressCheckpoint> {
        val policy = dao.policy().first()?.domain ?: AccountabilityPolicy()
        val existing = dao.checkpoints(commitment.id).first()
        val generated = ProgressCheckpointRules.generate(commitment, policy, clock)
            .filter { candidate -> existing.none { it.id == candidate.id } }
        dao.insertCheckpoints(generated.map(ProgressCheckpoint::row))
        return existing.map(ProgressCheckpointRow::domain) + generated
    }

    suspend fun report(report: ProgressReport): ProgressReport = database.withTransaction {
        dao.insertReport(report.row())
        if (report.checkpointId != null) {
            dao.checkpoint(report.checkpointId)?.let { row ->
                val resolved = row.domain().expireOrRespond(report.timestamp, report.id)
                dao.updateCheckpoint(resolved.row())
            }
        }
        report
    }

    suspend fun savePolicy(policy: AccountabilityPolicy) =
        dao.savePolicy(policy.row())

    suspend fun deleteHistory() = database.withTransaction {
        dao.deleteReports()
        dao.deleteCheckpoints()
        dao.deleteCommitments()
    }

    suspend fun evaluate(
        commitment: OperationalCommitment?,
        active: ActivityRecord?,
        acceptedPlanStale: Boolean,
        unresolvedPrerequisites: List<String>,
        availableMinutes: Int,
        inProtectedPeriod: Boolean,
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
            ),
        )
    }
}

private fun CommitmentRow.domain() = OperationalCommitment(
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

private fun ProgressCheckpointRow.domain() = ProgressCheckpoint(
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

private fun ProgressReportRow.domain() = ProgressReport(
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
