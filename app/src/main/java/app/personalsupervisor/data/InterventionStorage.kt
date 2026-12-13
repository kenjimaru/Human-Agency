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
import java.time.ZoneId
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

@Entity(tableName = "intervention_restrictions")
internal data class InterventionRestriction(@PrimaryKey val key: String, val recordedAt: Long)

@Dao
internal interface InterventionDao {
    @androidx.room.Upsert
    suspend fun saveRestriction(restriction: InterventionRestriction)

    @Query("SELECT recordedAt FROM intervention_restrictions WHERE `key` = :key")
    suspend fun restrictionTime(key: String): Long?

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

internal const val INTERVENTION_COOLDOWN_KEY = "cooldown"

private const val UNRESOLVED_INTERVENTION_STATES = "('Proposed','Presented','Snoozed','Accepted','Modified')"

internal class UnsolicitedAssignmentPending(val interventionId: String) :
    IllegalStateException("An unresolved unsolicited assignment already exists.")

internal class DeclinedIntervention : IllegalStateException("An equivalent intervention was declined.")

internal class InterventionCooldown(val until: Instant) :
    IllegalStateException("The intervention cooldown is active.")

internal enum class AssignmentRejection {
    Unavailable, InvalidProposal, IneligibleTask, UnresolvedPrerequisite, InsufficientTime,
    ProtectedPeriod, CommitmentConflict, Obsolete, Policy,
}

internal class AssignmentRejected(val reason: AssignmentRejection) : IllegalStateException(reason.name)

internal class InterventionRepository(
    private val database: TaskDatabase,
    private val clock: Clock = Clock.systemUTC(),
    private val policy: SupervisionPolicy = SupervisionPolicy(),
    activityClock: ActivityClock? = null,
) {
    private val dao = database.interventions()
    private val contextProvider = SupervisionContextProvider(database, clock, activityClock, policy)

    suspend fun supervisionContext(triggers: Set<SupervisionTrigger>, zone: ZoneId): SupervisionSnapshot =
        contextProvider.snapshot(triggers, zone)

    suspend fun generateAssignment(id: String, triggers: Set<SupervisionTrigger>, zone: ZoneId): InterventionRow? =
        database.withTransaction {
            val snapshot = contextProvider.snapshot(triggers, zone)
            val engine = SupervisionEngine(Clock.fixed(snapshot.now, zone))
            var context = snapshot.context
            var decision = engine.evaluate(context)
            while (decision.assignment != null) {
                val offer = checkNotNull(decision.assignment)
                val trigger = SupervisionTrigger.ExplicitRequest.takeIf { it in triggers } ?: decision.trigger
                val task = context.tasks.first { it.id == offer.taskId }
                val identity = InterventionIdentity(decision.type, trigger, task.id, null,
                    snapshot.acceptedPlan?.id, snapshot.fingerprint(task), 1)
                try {
                    val payload = JSONObject().put("objective", offer.objective).put("start", offer.start.toString())
                        .put("durationMinutes", offer.durationMinutes).put("stoppingPoint", offer.stoppingPoint.toString())
                    return@withTransaction insertAt(id, identity, payload.toString(),
                        minOf(offer.expires, offer.start), snapshot.now)
                } catch (_: DeclinedIntervention) {
                    context = context.copy(declinedTaskIds = context.declinedTaskIds + task.id)
                    decision = engine.evaluate(context)
                }
            }
            null
        }


    suspend fun insert(id: String, identity: InterventionIdentity, proposal: String?, expires: Instant): InterventionRow =
        database.withTransaction { insertAt(id, identity, proposal, expires, clock.instant()) }

    private suspend fun insertAt(id: String, identity: InterventionIdentity, proposal: String?, expires: Instant,
        evaluated: Instant): InterventionRow {
        require(id.isNotBlank())
        proposal?.let { JSONObject(it) }
        val key = identity.equivalenceKey()
        val now = evaluated.toEpochMilli()
        dao.activeEquivalent(key, now)?.let { return it }
        val expiration = expires.toEpochMilli()
        require(expiration > now) { "A new intervention must expire in the future." }
        val unsolicited = identity.trigger != SupervisionTrigger.ExplicitRequest
        if (unsolicited) {
            if (dao.restrictionTime(key) != null) throw DeclinedIntervention()
            val last = dao.restrictionTime(INTERVENTION_COOLDOWN_KEY)
            if (last != null && policy.cooldownMinutes > 0) {
                val until = Instant.ofEpochMilli(last).plusSeconds(policy.cooldownMinutes * 60)
                if (Instant.ofEpochMilli(now) < until) throw InterventionCooldown(until)
            }
        }
        val isAssignment = identity.type == InterventionType.InitialAssignment ||
            identity.type == InterventionType.NextAssignment
        if (isAssignment && unsolicited) {
            dao.activeUnsolicitedAssignmentId(now)?.let { throw UnsolicitedAssignmentPending(it) }
        }
        val row = InterventionRow(id, identity.type.name, identity.trigger?.name, identity.taskId,
            identity.commitmentId, identity.planRevisionId, proposal, key, identity.policyVersion, now,
            expiration, InterventionStatus.Proposed.name, null, null, null)
        dao.insert(row)
        if (unsolicited) {
            val last = dao.restrictionTime(INTERVENTION_COOLDOWN_KEY)
            dao.saveRestriction(InterventionRestriction(INTERVENTION_COOLDOWN_KEY, maxOf(now, last ?: now)))
        }
        return row
    }

    suspend fun find(id: String) = dao.find(id)
    suspend fun unresolved() = dao.unresolved()
    fun observeUnresolved() = dao.observeUnresolved()
    suspend fun resolved() = dao.resolved()
    suspend fun deleteResolved() = dao.deleteResolved()

    suspend fun acceptAssignment(
        command: AcceptInterventionAssignment,
        zone: ZoneId,
    ): String = database.withTransaction {
        val row = dao.find(command.interventionId) ?: throw AssignmentRejected(AssignmentRejection.Unavailable)
        if (!row.isAssignment()) throw AssignmentRejected(AssignmentRejection.InvalidProposal)
        val now = clock.instant()
        val lifecycle = row.lifecycle()
        if (lifecycle.status in setOf(InterventionStatus.Accepted, InterventionStatus.Resolved)) {
            return@withTransaction checkNotNull(row.resultingCommitmentId) { "Assignment has no recorded outcome." }
        }
        if (!lifecycle.eligible(now)) throw AssignmentRejected(AssignmentRejection.Unavailable)
        val accepted = lifecycle.transition(InterventionStatus.Accepted, now)
        val payload = runCatching { JSONObject(requireNotNull(row.proposal)) }
            .getOrElse { throw AssignmentRejected(AssignmentRejection.InvalidProposal) }
        val terms = runCatching {
            CommitmentTerms(Instant.parse(payload.getString("start")), payload.getInt("durationMinutes"),
                Instant.parse(payload.getString("stoppingPoint")), null)
        }.getOrElse { throw AssignmentRejected(AssignmentRejection.InvalidProposal) }
        val objective = payload.optString("objective")
        if (objective.isBlank()) throw AssignmentRejected(AssignmentRejection.InvalidProposal)
        val snapshot = contextProvider.snapshot(emptySet(), zone, now)
        validateAssignment(row, snapshot, Window(checkNotNull(terms.start), checkNotNull(terms.target)),
            checkNotNull(terms.duration), objective)
        val settings = snapshot.context.settings
        val commitment = OperationalCommitment(
            id = "intervention:" + row.id,
            taskId = requireNotNull(row.taskId) { "Assignment task is missing." },
            planRevisionId = row.planRevisionId,
            objective = objective,
            successCriteria = terms.criteria,
            proposedStart = terms.start,
            acceptedStart = null,
            expectedDurationMinutes = terms.duration,
            targetCompletion = terms.target,
            status = CommitmentStatus.Proposed,
            origin = CommitmentOrigin.Planner,
            created = now,
            accepted = null,
            updated = now,
            completed = null,
        )
        val accountability = AccountabilityRepository(database, Clock.fixed(now, zone))
        val outcome = accountability.acceptInterventionProposal(commitment, terms, zone, settings)
        dao.update(row.copy(status = accepted.status.name, snoozedUntil = null,
            resultingCommitmentId = outcome.id))
        outcome.id
    }

    private suspend fun validateAssignment(row: InterventionRow, snapshot: SupervisionSnapshot,
        window: Window, minutes: Int, objective: String) {
        fun reject(reason: AssignmentRejection): Nothing = throw AssignmentRejected(reason)
        val context = snapshot.context
        val task = context.tasks.firstOrNull { it.id == row.taskId } ?: reject(AssignmentRejection.IneligibleTask)
        if (task.id in context.blockedTaskIds) reject(AssignmentRejection.UnresolvedPrerequisite)
        if (snapshot.openCommitments.any {
                val start = it.acceptedStart
                val end = it.targetCompletion
                it.taskId == task.id || it.status == CommitmentStatus.InProgress ||
                    start == null || end == null || window.intersect(Window(start, end)) != null
            } || database.accountability().hasOpenCommitment(task.id) || context.activeActivity != null) {
            reject(AssignmentRejection.CommitmentConflict)
        }
        val settings = context.settings
        val actualPolicy = context.policy.accountability
        if (settings.paused || !actualPolicy.permits(snapshot.now, context.zone)) reject(AssignmentRejection.Policy)
        if (snapshot.protectedBlocks.any {
                it.window.intersect(window) != null || snapshot.now in it.window.start..<it.window.end
            } || snapshot.requiredBreak?.window?.intersect(window) != null) reject(AssignmentRejection.ProtectedPeriod)
        val duration = java.time.Duration.between(window.start, window.end)
        if (window.start < snapshot.now || window.end <= window.start || minutes > settings.maxSession ||
            minutes > context.availableMinutes || duration > java.time.Duration.ofMinutes(minutes.toLong()) ||
            duration <= java.time.Duration.ofMinutes(minutes - 1L) ||
            task.details.deadline?.let { window.end > it } == true ||
            window.end.atZone(context.zone).toLocalTime() > settings.workEnd ||
            window.start.atZone(context.zone).toLocalTime() < settings.workStart) {
            reject(AssignmentRejection.InsufficientTime)
        }
        if (!assignmentWindowPermitted(window, context.zone, settings, actualPolicy)) reject(AssignmentRejection.Policy)
        if (snapshot.acceptedBlocks.orEmpty().any {
                it.kind == BlockKind.Work && it.taskId != task.id && it.window.intersect(window) != null
            }) reject(AssignmentRejection.CommitmentConflict)
        if (snapshot.acceptedPlan?.id != row.planRevisionId || objective != task.details.title ||
            snapshot.acceptedPlan != null && snapshot.acceptedBlocks.orEmpty().none {
                it.kind == BlockKind.Work && it.taskId == task.id &&
                    window.start >= it.window.start && window.end <= it.window.end
            }) reject(AssignmentRejection.Obsolete)
        val identity = InterventionIdentity(InterventionType.valueOf(row.type),
            row.trigger?.let(SupervisionTrigger::valueOf), row.taskId, row.commitmentId, row.planRevisionId,
            snapshot.fingerprint(task), row.policyVersion)
        if (identity.equivalenceKey() != row.equivalenceKey) reject(AssignmentRejection.Obsolete)
    }

    private fun InterventionRow.isAssignment() =
        type == InterventionType.InitialAssignment.name || type == InterventionType.NextAssignment.name

    private fun InterventionRow.lifecycle() =
        InterventionLifecycle(InterventionStatus.valueOf(status), Instant.ofEpochMilli(expires),
            resolved?.let(Instant::ofEpochMilli), snoozedUntil?.let(Instant::ofEpochMilli))

    suspend fun transition(id: String, next: InterventionStatus, now: Instant,
        snoozeUntil: Instant? = null, resultingCommitmentId: String? = null): InterventionRow =
        database.withTransaction {
            val row = requireNotNull(dao.find(id)) { "Intervention not found." }
            require(!row.isAssignment() || next !in setOf(InterventionStatus.Accepted, InterventionStatus.Modified)) {
                "Assignments require the explicit acceptance command."
            }
            val current = row.lifecycle()
            val updated = current.transition(next, now, snoozeUntil)
            if (resultingCommitmentId != null) {
                require(next in setOf(InterventionStatus.Accepted, InterventionStatus.Modified))
                require(resultingCommitmentId.isNotBlank())
                require(row.resultingCommitmentId == null || row.resultingCommitmentId == resultingCommitmentId)
            }
            val result = row.copy(status = updated.status.name,
                snoozedUntil = updated.snoozedUntil?.toEpochMilli(), resolved = updated.resolved?.toEpochMilli(),
                resultingCommitmentId = resultingCommitmentId ?: row.resultingCommitmentId)
            if (result != row) {
                dao.update(result)
                if (next == InterventionStatus.Declined && row.trigger != SupervisionTrigger.ExplicitRequest.name) {
                    dao.saveRestriction(InterventionRestriction(row.equivalenceKey, now.toEpochMilli()))
                }
            }
            result
        }
}
