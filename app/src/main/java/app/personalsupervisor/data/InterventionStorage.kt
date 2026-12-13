package app.personalsupervisor.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.withTransaction
import app.personalsupervisor.domain.*
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject

@Entity(tableName = "interventions", indices = [Index("status"), Index("equivalenceKey"),
    Index("taskId"), Index("commitmentId"), Index("planRevisionId")])
internal data class InterventionRow(
    @PrimaryKey val id: String,
    val type: String,
    val trigger: String?,
    val taskId: String?,
    val commitmentId: String?,
    val planRevisionId: String?,
    val proposal: String?,
    val equivalenceKey: String,
    val policyVersion: Int,
    val created: Long,
    val expires: Long,
    val status: String,
    val snoozedUntil: Long?,
    val resolved: Long?,
    val resultingCommitmentId: String?,
)

@Dao
internal interface InterventionDao {
    @Insert
    suspend fun insert(row: InterventionRow)

    @Query("""
        SELECT * FROM interventions
        WHERE equivalenceKey = :key AND expires > :now AND status IN $UNRESOLVED_INTERVENTION_STATES
        ORDER BY created, id LIMIT 1
    """)
    suspend fun activeEquivalent(key: String, now: Long): InterventionRow?

    @Query("""
        SELECT id FROM interventions
        WHERE type IN ('InitialAssignment','NextAssignment')
          AND (trigger IS NULL OR trigger != 'ExplicitRequest')
          AND expires > :now AND status IN $UNRESOLVED_INTERVENTION_STATES
        ORDER BY created, id LIMIT 1
    """)
    suspend fun activeUnsolicitedAssignmentId(now: Long): String?

    @Query("SELECT * FROM interventions WHERE id = :id")
    suspend fun find(id: String): InterventionRow?

    @Query("SELECT * FROM interventions WHERE status IN $UNRESOLVED_INTERVENTION_STATES ORDER BY created, id")
    suspend fun unresolved(): List<InterventionRow>

    @Query("SELECT * FROM interventions WHERE status IN $UNRESOLVED_INTERVENTION_STATES ORDER BY created, id")
    fun observeUnresolved(): Flow<List<InterventionRow>>

    @Query("SELECT * FROM interventions WHERE status IN ('Declined','Dismissed','Expired','Superseded','Resolved') ORDER BY created DESC, id")
    suspend fun resolved(): List<InterventionRow>

    @Update
    suspend fun update(row: InterventionRow)

    @Query("DELETE FROM interventions WHERE status IN ('Declined','Dismissed','Expired','Superseded','Resolved')")
    suspend fun deleteResolved(): Int
}

private const val UNRESOLVED_INTERVENTION_STATES = "('Proposed','Presented','Snoozed','Accepted','Modified')"

internal class UnsolicitedAssignmentPending(val interventionId: String) :
    IllegalStateException("An unresolved unsolicited assignment already exists.")

internal class InterventionRepository(
    private val database: TaskDatabase,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val dao = database.interventions()

    suspend fun insert(id: String, identity: InterventionIdentity, proposal: String?, expires: Instant): InterventionRow {
        require(id.isNotBlank())
        proposal?.let { JSONObject(it) }
        val key = identity.equivalenceKey()
        return database.withTransaction {
            val now = clock.millis()
            dao.activeEquivalent(key, now)?.let { return@withTransaction it }
            val expiration = expires.toEpochMilli()
            require(expiration > now) { "A new intervention must expire in the future." }
            val isAssignment = identity.type == InterventionType.InitialAssignment ||
                identity.type == InterventionType.NextAssignment
            if (isAssignment && identity.trigger != SupervisionTrigger.ExplicitRequest) {
                dao.activeUnsolicitedAssignmentId(now)?.let { throw UnsolicitedAssignmentPending(it) }
            }
            val row = InterventionRow(id, identity.type.name, identity.trigger?.name, identity.taskId,
                identity.commitmentId, identity.planRevisionId, proposal, key, identity.policyVersion, now,
                expiration, InterventionStatus.Proposed.name, null, null, null)
            dao.insert(row)
            row
        }
    }

    suspend fun find(id: String) = dao.find(id)
    suspend fun unresolved() = dao.unresolved()
    fun observeUnresolved() = dao.observeUnresolved()
    suspend fun resolved() = dao.resolved()
    suspend fun deleteResolved() = dao.deleteResolved()

    suspend fun transition(id: String, next: InterventionStatus, now: Instant,
        snoozeUntil: Instant? = null, resultingCommitmentId: String? = null): InterventionRow =
        database.withTransaction {
            val row = requireNotNull(dao.find(id)) { "Intervention not found." }
            val current = InterventionLifecycle(InterventionStatus.valueOf(row.status),
                Instant.ofEpochMilli(row.expires), row.resolved?.let(Instant::ofEpochMilli),
                row.snoozedUntil?.let(Instant::ofEpochMilli))
            val updated = current.transition(next, now, snoozeUntil)
            if (resultingCommitmentId != null) {
                require(next in setOf(InterventionStatus.Accepted, InterventionStatus.Modified))
                require(resultingCommitmentId.isNotBlank())
                require(row.resultingCommitmentId == null || row.resultingCommitmentId == resultingCommitmentId)
            }
            val result = row.copy(status = updated.status.name,
                snoozedUntil = updated.snoozedUntil?.toEpochMilli(), resolved = updated.resolved?.toEpochMilli(),
                resultingCommitmentId = resultingCommitmentId ?: row.resultingCommitmentId)
            if (result != row) dao.update(result)
            result
        }
}
