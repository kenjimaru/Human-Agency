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

    @Query("DELETE FROM intervention_restrictions WHERE `key` = :key")
    suspend fun deleteRestriction(key: String): Int

    @Query("DELETE FROM intervention_restrictions WHERE `key` = :key AND recordedAt = :recordedAt")
    suspend fun deleteRestrictionIfTimestamp(key: String, recordedAt: Long): Int

    @Query("SELECT recordedAt FROM intervention_restrictions WHERE `key` LIKE 'supervision:notified:%' AND recordedAt > :since")
    suspend fun recentNotificationTimes(since: Long): List<Long>

    @Query("SELECT recordedAt FROM intervention_restrictions WHERE `key` LIKE 'supervision:claiming:%' AND recordedAt > :since")
    suspend fun activeClaimTimes(since: Long): List<Long>

    @Query("""
        DELETE FROM intervention_restrictions
        WHERE (
            (`key` LIKE 'supervision:notified:%' AND substr(`key`, 22) NOT IN (SELECT id FROM interventions WHERE status IN $UNRESOLVED_INTERVENTION_STATES))
            OR (`key` LIKE 'supervision:dismissed:%' AND substr(`key`, 23) NOT IN (SELECT id FROM interventions WHERE status IN $UNRESOLVED_INTERVENTION_STATES))
            OR `key` LIKE 'supervision:claiming:%'
        ) AND recordedAt < :cutoff
    """)
    suspend fun pruneNotificationMetadata(cutoff: Long): Int

    @Query("SELECT COUNT(*) FROM intervention_restrictions")
    suspend fun restrictionCount(): Int

    @Query("SELECT * FROM interventions WHERE created >= :from AND created < :to ORDER BY created, id")
    suspend fun interventionsInRange(from: Long, to: Long): List<InterventionRow>

    @Query("SELECT COUNT(*) FROM intervention_restrictions WHERE `key` LIKE 'supervision:notified:%' AND recordedAt >= :from AND recordedAt < :to")
    suspend fun supervisionNotificationCountInRange(from: Long, to: Long): Int

    @Query("SELECT COUNT(*) FROM intervention_restrictions WHERE length(`key`) = 64 AND `key` NOT LIKE '%:%'")
    suspend fun declineRestrictionCount(): Int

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
internal const val SUPERVISION_PAUSED_KEY = "supervision:paused"
internal const val SUPERVISION_RESUMED_KEY = "supervision:resumed"
internal const val SUPERVISION_LAST_NOTIFIED_KEY = "supervision:last-notified"
internal const val SUPERVISION_HISTORY_DELETED_KEY = "supervision:history-deleted"
internal const val ACCOUNTABILITY_HISTORY_DELETED_KEY = "accountability:history-deleted"

internal const val SUPERVISION_CLAIM_TTL_MILLIS = 60_000L
private val supervisionLastClaimTokens = java.util.concurrent.ConcurrentHashMap<String, Long>()

private fun notifiedRestrictionKey(id: String) = "supervision:notified:$id"
private fun dismissedRestrictionKey(id: String) = "supervision:dismissed:$id"
private fun claimingRestrictionKey(id: String) = "supervision:claiming:$id"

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

internal enum class ReconciliationState { Ready, Snoozed, Suppressed, Expired, Superseded }

internal data class ReconciledIntervention(
    val id: String,
    val state: ReconciliationState,
    val reason: AssignmentRejection? = null,
)

internal class InterventionRepository(
    private val database: TaskDatabase,
    private val clock: Clock = Clock.systemUTC(),
    private val policy: SupervisionPolicy = SupervisionPolicy(),
    activityClock: ActivityClock? = null,
) {
    private val dao = database.interventions()
    private val contextProvider = SupervisionContextProvider(database, clock, activityClock, policy)

    suspend fun supervisionContext(triggers: Set<SupervisionTrigger>?, zone: ZoneId): SupervisionSnapshot =
        contextProvider.snapshot(triggers, zone)

    suspend fun evaluateProactive(id: String, zone: ZoneId): InterventionRow? =
        database.withTransaction {
            val now = clock.instant()
            reconcileAt(zone, now)
            val snapshot = contextProvider.snapshot(null, zone, now)
            val engine = SupervisionEngine(Clock.fixed(snapshot.now, zone))
            var context = snapshot.context
            var decision = engine.evaluate(context)
            if (decision.type == InterventionType.NoIntervention) return@withTransaction null

            if (decision.assignment != null) {
                while (decision.assignment != null) {
                    val offer = checkNotNull(decision.assignment)
                    val expires = minOf(offer.expires, offer.start)
                    if (!hasSufficientReviewWindow(snapshot.now, expires)) {
                        context = context.copy(declinedTaskIds = context.declinedTaskIds + offer.taskId)
                        decision = engine.evaluate(context)
                        continue
                    }
                    val trigger = decision.trigger?.takeUnless { it == SupervisionTrigger.ExplicitRequest }
                    val task = context.tasks.first { it.id == offer.taskId }
                    val identity = InterventionIdentity(decision.type, trigger, task.id, null,
                        snapshot.acceptedPlan?.id, snapshot.fingerprint(task, version = 2), 2)
                    val priorKey = identity.copy(contextFingerprint = snapshot.fingerprint(task), policyVersion = 1)
                        .equivalenceKey()
                    dao.activeEquivalent(priorKey, snapshot.now.toEpochMilli())?.let { return@withTransaction it }
                    try {
                        if (dao.restrictionTime(priorKey) != null) throw DeclinedIntervention()
                        val payload = JSONObject().put("objective", offer.objective).put("start", offer.start.toString())
                            .put("durationMinutes", offer.durationMinutes).put("stoppingPoint", offer.stoppingPoint.toString())
                            .put("reason", offer.reason).put("deadline", offer.deadline?.toString())
                            .put("constraints", org.json.JSONArray(offer.constraints))
                            .put("uncertainty", org.json.JSONArray(offer.uncertainty))
                        return@withTransaction insertAt(id, identity, payload.toString(), expires, snapshot.now)
                    } catch (_: DeclinedIntervention) {
                        context = context.copy(declinedTaskIds = context.declinedTaskIds + task.id)
                        decision = engine.evaluate(context)
                    } catch (_: InterventionCooldown) {
                        return@withTransaction null
                    } catch (_: UnsolicitedAssignmentPending) {
                        return@withTransaction null
                    }
                }
                return@withTransaction null
            }

            val storedTrigger = when {
                decision.trigger == SupervisionTrigger.ExplicitRequest &&
                    decision.type == InterventionType.ProgressInquiry -> SupervisionTrigger.MissedCheckpoint
                decision.trigger == SupervisionTrigger.ExplicitRequest &&
                    decision.type == InterventionType.CompletionConfirmation -> SupervisionTrigger.CommitmentCompleted
                decision.trigger == SupervisionTrigger.ExplicitRequest -> null
                else -> decision.trigger
            }
            val commitmentId = snapshot.context.currentCommitment?.id
            val taskId = when (decision.type) {
                InterventionType.PriorityReview -> {
                    val horizon = snapshot.now.plusSeconds(DEFAULT_DEADLINE_LEAD_MINUTES * 60L)
                    snapshot.context.tasks
                        .filter { it.details.deadline?.let { d -> d.isAfter(snapshot.now) && !d.isAfter(horizon) } == true }
                        .minByOrNull { it.details.deadline ?: Instant.MAX }?.id
                        ?: snapshot.context.currentCommitment?.taskId
                }
                else -> snapshot.context.currentCommitment?.taskId ?: snapshot.context.activeActivity?.details?.taskId
            }
            val expires = snapshot.now.plusSeconds(policy.proposalLifetimeMinutes * 60L)
            if (!hasSufficientReviewWindow(snapshot.now, expires)) return@withTransaction null
            val identity = InterventionIdentity(
                type = decision.type,
                trigger = storedTrigger,
                taskId = taskId,
                commitmentId = commitmentId,
                planRevisionId = snapshot.acceptedPlan?.id,
                contextFingerprint = snapshot.advisoryFingerprint(decision.type, storedTrigger, taskId, commitmentId),
                policyVersion = 2,
            )
            val payload = JSONObject()
                .put("explanation", decision.explanation)
                .put("urgency", interventionUrgency(decision.type).name)
            return@withTransaction try {
                insertAt(id, identity, payload.toString(), expires, snapshot.now)
            } catch (_: DeclinedIntervention) {
                null
            } catch (_: InterventionCooldown) {
                null
            }
        }

    suspend fun isNotified(interventionId: String): Boolean =
        dao.restrictionTime(notifiedRestrictionKey(interventionId)) != null

    suspend fun isNotificationDismissed(interventionId: String): Boolean =
        dao.restrictionTime(dismissedRestrictionKey(interventionId)) != null

    suspend fun markNotificationDismissed(interventionId: String, at: Instant = clock.instant()) {
        dao.saveRestriction(InterventionRestriction(dismissedRestrictionKey(interventionId), at.toEpochMilli()))
    }

    suspend fun recordNotificationPosted(interventionId: String, at: Instant = clock.instant()) =
        database.withTransaction {
            val epoch = at.toEpochMilli()
            dao.saveRestriction(InterventionRestriction(notifiedRestrictionKey(interventionId), epoch))
            val last = dao.restrictionTime(SUPERVISION_LAST_NOTIFIED_KEY)
            dao.saveRestriction(InterventionRestriction(SUPERVISION_LAST_NOTIFIED_KEY, maxOf(epoch, last ?: epoch)))
        }

    suspend fun tryClaimNotificationDelivery(
        interventionId: String,
        at: Instant = clock.instant(),
        ttlMillis: Long = SUPERVISION_CLAIM_TTL_MILLIS,
    ): Long? = database.withTransaction {
        if (dao.restrictionTime(notifiedRestrictionKey(interventionId)) != null) return@withTransaction null
        if (dao.restrictionTime(dismissedRestrictionKey(interventionId)) != null) return@withTransaction null
        val claimKey = claimingRestrictionKey(interventionId)
        val existing = dao.restrictionTime(claimKey)
        val nowMillis = at.toEpochMilli()
        if (existing != null && nowMillis - existing < ttlMillis) return@withTransaction null
        val token = supervisionLastClaimTokens.compute(interventionId) { _, prev ->
            maxOf(nowMillis, (existing ?: Long.MIN_VALUE) + 1L, (prev ?: Long.MIN_VALUE) + 1L)
        }!!
        dao.saveRestriction(InterventionRestriction(claimKey, token))
        token
    }

    suspend fun completeNotificationDelivery(
        interventionId: String,
        claimToken: Long,
        at: Instant = clock.instant(),
    ): Boolean = database.withTransaction {
        val claimKey = claimingRestrictionKey(interventionId)
        val currentClaim = dao.restrictionTime(claimKey)
        if (currentClaim != claimToken) return@withTransaction false
        if (dao.restrictionTime(notifiedRestrictionKey(interventionId)) != null) {
            dao.deleteRestrictionIfTimestamp(claimKey, claimToken)
            return@withTransaction false
        }
        val epoch = at.toEpochMilli()
        dao.saveRestriction(InterventionRestriction(notifiedRestrictionKey(interventionId), epoch))
        val last = dao.restrictionTime(SUPERVISION_LAST_NOTIFIED_KEY)
        dao.saveRestriction(InterventionRestriction(SUPERVISION_LAST_NOTIFIED_KEY, maxOf(epoch, last ?: epoch)))
        dao.deleteRestrictionIfTimestamp(claimKey, claimToken)
        true
    }

    suspend fun holdsNotificationClaim(interventionId: String, claimToken: Long): Boolean =
        dao.restrictionTime(claimingRestrictionKey(interventionId)) == claimToken

    suspend fun activeClaimTimes(
        at: Instant = clock.instant(),
        ttlMillis: Long = SUPERVISION_CLAIM_TTL_MILLIS,
    ): List<Instant> = dao.activeClaimTimes(at.toEpochMilli() - ttlMillis).map(Instant::ofEpochMilli)

    suspend fun releaseNotificationDeliveryClaim(interventionId: String, claimToken: Long): Boolean =
        database.withTransaction {
            dao.deleteRestrictionIfTimestamp(claimingRestrictionKey(interventionId), claimToken) > 0
        }

    suspend fun hasActiveNotificationClaim(
        interventionId: String,
        at: Instant = clock.instant(),
        ttlMillis: Long = SUPERVISION_CLAIM_TTL_MILLIS,
    ): Boolean {
        val recorded = dao.restrictionTime(claimingRestrictionKey(interventionId)) ?: return false
        return at.toEpochMilli() - recorded < ttlMillis
    }

    suspend fun lastNotificationTime(): Instant? =
        dao.restrictionTime(SUPERVISION_LAST_NOTIFIED_KEY)?.let(Instant::ofEpochMilli)

    suspend fun recordAssistancePauseState(paused: Boolean, at: Instant = clock.instant()) =
        database.withTransaction {
            val nowMillis = at.toEpochMilli()
            val pausedAt = dao.restrictionTime(SUPERVISION_PAUSED_KEY) ?: 0L
            val resumedAt = dao.restrictionTime(SUPERVISION_RESUMED_KEY) ?: 0L
            val currentlyPaused = pausedAt > resumedAt
            if (paused && !currentlyPaused) {
                dao.saveRestriction(InterventionRestriction(SUPERVISION_PAUSED_KEY, nowMillis))
            } else if (!paused && currentlyPaused) {
                dao.saveRestriction(InterventionRestriction(SUPERVISION_RESUMED_KEY, nowMillis))
            }
        }

    suspend fun lastResumedAt(): Instant? =
        dao.restrictionTime(SUPERVISION_RESUMED_KEY)?.takeIf { it > 0L }?.let(Instant::ofEpochMilli)

    suspend fun recentNotificationTimes(since: Instant): List<Instant> =
        dao.recentNotificationTimes(since.toEpochMilli()).map(Instant::ofEpochMilli)

    suspend fun pruneNotificationMetadata(cutoff: Instant = clock.instant().minusSeconds(7200)): Int =
        dao.pruneNotificationMetadata(cutoff.toEpochMilli())

    suspend fun restrictionCount(): Int = dao.restrictionCount()

    suspend fun supersedeIfInsufficientReviewWindow(id: String, zone: ZoneId): Boolean =
        database.withTransaction {
            val now = clock.instant()
            val row = dao.find(id) ?: return@withTransaction false
            if (row.status !in setOf("Proposed", "Presented", "Snoozed")) return@withTransaction false
            val expires = Instant.ofEpochMilli(row.expires)
            if (hasSufficientReviewWindow(now, expires)) return@withTransaction false
            val neverDelivered = row.status == InterventionStatus.Proposed.name &&
                dao.restrictionTime(notifiedRestrictionKey(row.id)) == null
            val next = if (!now.isBefore(expires)) InterventionStatus.Expired else InterventionStatus.Superseded
            transition(row.id, next, now)
            // If delayed execution prevented an un-notified proposal from ever being offered,
            // release the cooldown it alone recorded so a subsequent eligible evaluation is not blocked.
            if (neverDelivered && dao.restrictionTime(INTERVENTION_COOLDOWN_KEY) == row.created) {
                dao.deleteRestriction(INTERVENTION_COOLDOWN_KEY)
            }
            true
        }

    suspend fun generateAssignment(
        id: String, triggers: Set<SupervisionTrigger>, zone: ZoneId, excludingTask: String? = null,
    ): InterventionRow? =
        database.withTransaction {
            val snapshot = contextProvider.snapshot(triggers, zone)
            val engine = SupervisionEngine(Clock.fixed(snapshot.now, zone))
            var context = snapshot.context.copy(tasks = snapshot.context.tasks.filter { it.id != excludingTask })
            var decision = engine.evaluate(context)
            while (decision.assignment != null) {
                val offer = checkNotNull(decision.assignment)
                val trigger = SupervisionTrigger.ExplicitRequest.takeIf { it in triggers } ?: decision.trigger
                val task = context.tasks.first { it.id == offer.taskId }
                val identity = InterventionIdentity(decision.type, trigger, task.id, null,
                    snapshot.acceptedPlan?.id, snapshot.fingerprint(task, version = 2), 2)
                val priorKey = identity.copy(contextFingerprint = snapshot.fingerprint(task), policyVersion = 1)
                    .equivalenceKey()
                dao.activeEquivalent(priorKey, snapshot.now.toEpochMilli())?.let { return@withTransaction it }
                try {
                    if (trigger != SupervisionTrigger.ExplicitRequest && dao.restrictionTime(priorKey) != null) {
                        throw DeclinedIntervention()
                    }
                    val payload = JSONObject().put("objective", offer.objective).put("start", offer.start.toString())
                        .put("durationMinutes", offer.durationMinutes).put("stoppingPoint", offer.stoppingPoint.toString())
                        .put("reason", offer.reason).put("deadline", offer.deadline?.toString())
                        .put("constraints", org.json.JSONArray(offer.constraints))
                        .put("uncertainty", org.json.JSONArray(offer.uncertainty))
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
    suspend fun deleteResolved(): Int = database.withTransaction {
        val deleted = dao.deleteResolved()
        if (deleted > 0) {
            dao.saveRestriction(InterventionRestriction(SUPERVISION_HISTORY_DELETED_KEY, clock.millis()))
        }
        dao.pruneNotificationMetadata(clock.instant().minusSeconds(7200).toEpochMilli())
        deleted
    }

    suspend fun setPaused(paused: Boolean) = database.withTransaction {
        val planning = PlanningRepository(database, clock)
        planning.save(planning.currentSettings().copy(paused = paused))
        recordAssistancePauseState(paused, clock.instant())
    }

    suspend fun modifyAssignment(id: String, minutes: Int, zone: ZoneId) = database.withTransaction {
        val now = clock.instant()
        val row = dao.find(id) ?: throw AssignmentRejected(AssignmentRejection.Unavailable)
        if (!row.isAssignment() || !row.lifecycle().eligible(now)) throw AssignmentRejected(AssignmentRejection.Unavailable)
        val (objective, terms) = row.assignmentTerms()
        if (minutes !in 1..checkNotNull(terms.duration)) throw AssignmentRejected(AssignmentRejection.InsufficientTime)
        val start = checkNotNull(terms.start)
        val end = minOf(checkNotNull(terms.target), start.plusSeconds(minutes * 60L))
        validateAssignment(row, contextProvider.snapshot(emptySet(), zone, now), Window(start, end),
            minutes, objective, arrangementOnly = false)
        val payload = JSONObject(checkNotNull(row.proposal))
            .put("durationMinutes", minutes).put("stoppingPoint", end.toString())
        dao.update(row.copy(proposal = payload.toString()))
    }

    suspend fun declineAssignment(id: String, zone: ZoneId) = database.withTransaction {
        val now = clock.instant()
        val row = dao.find(id) ?: throw AssignmentRejected(AssignmentRejection.Unavailable)
        if (row.status == InterventionStatus.Declined.name) return@withTransaction
        if (!row.isAssignment() || !row.lifecycle().eligible(now)) throw AssignmentRejected(AssignmentRejection.Unavailable)
        transition(id, InterventionStatus.Declined, now)
        if (row.trigger == SupervisionTrigger.ExplicitRequest.name) {
            val snapshot = contextProvider.snapshot(emptySet(), zone, now)
            val task = snapshot.context.tasks.firstOrNull { it.id == row.taskId } ?: return@withTransaction
            val fingerprint = snapshot.fingerprint(task, row.policyVersion)
            val identity = InterventionIdentity(InterventionType.valueOf(row.type), SupervisionTrigger.ExplicitRequest,
                task.id, row.commitmentId, row.planRevisionId, fingerprint, row.policyVersion)
            if (identity.equivalenceKey() == row.equivalenceKey) {
                for (trigger in listOf(SupervisionTrigger.WorkingDayBegins, SupervisionTrigger.NoActiveCommitment,
                    SupervisionTrigger.CommitmentCompleted)) {
                    val type = if (trigger == SupervisionTrigger.WorkingDayBegins) InterventionType.InitialAssignment
                        else InterventionType.NextAssignment
                    dao.saveRestriction(InterventionRestriction(identity.copy(type = type, trigger = trigger)
                        .equivalenceKey(), now.toEpochMilli()))
                }
            }
        }
    }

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
        val (objective, terms) = row.assignmentTerms()
        val snapshot = contextProvider.snapshot(emptySet(), zone, now)
        validateAssignment(row, snapshot, Window(checkNotNull(terms.start), checkNotNull(terms.target)),
            checkNotNull(terms.duration), objective, arrangementOnly = false)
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

    suspend fun reconcile(zone: ZoneId): List<ReconciledIntervention> = database.withTransaction {
        reconcileAt(zone, clock.instant())
    }

    private suspend fun reconcileAt(zone: ZoneId, now: Instant): List<ReconciledIntervention> {
        val rows = dao.unresolved().filter {
            it.status in setOf("Proposed", "Presented", "Snoozed")
        }
        if (rows.isEmpty()) return emptyList()
        val snapshot = contextProvider.snapshot(emptySet(), zone, now)
        return rows.map { row ->
            val lifecycle = row.lifecycle()
            if (now >= lifecycle.expires) {
                transition(row.id, InterventionStatus.Expired, now)
                ReconciledIntervention(row.id, ReconciliationState.Expired)
            } else {
                val reason = reconciliationRejection(row, snapshot)
                when {
                    reason != null -> {
                        transition(row.id, InterventionStatus.Superseded, now)
                        ReconciledIntervention(row.id, ReconciliationState.Superseded, reason)
                    }
                    !lifecycle.eligible(now) -> ReconciledIntervention(row.id, ReconciliationState.Snoozed)
                    else -> {
                        val suppression = temporaryRestriction(row, snapshot)
                        if (suppression == null) ReconciledIntervention(row.id, ReconciliationState.Ready)
                        else ReconciledIntervention(row.id, ReconciliationState.Suppressed, suppression)
                    }
                }
            }
        }
    }

    private suspend fun reconciliationRejection(row: InterventionRow, snapshot: SupervisionSnapshot): AssignmentRejection? {
        if (row.isAssignment()) {
            return try {
                val (objective, terms) = row.assignmentTerms()
                val window = Window(checkNotNull(terms.start), checkNotNull(terms.target))
                validateAssignment(row, snapshot, window, checkNotNull(terms.duration), objective,
                    arrangementOnly = true)
                null
            } catch (rejection: AssignmentRejected) {
                rejection.reason
            }
        }
        if (row.taskId != null && snapshot.context.tasks.none { it.id == row.taskId }) {
            return AssignmentRejection.IneligibleTask
        }
        if (row.taskId in snapshot.context.blockedTaskIds) return AssignmentRejection.UnresolvedPrerequisite
        if (row.planRevisionId != null && row.planRevisionId != snapshot.acceptedPlan?.id ||
            row.commitmentId != null && snapshot.openCommitments.none { it.id == row.commitmentId } ||
            !row.equivalenceKey.matches(Regex("[0-9a-f]{64}"))) return AssignmentRejection.Obsolete
        return null
    }

    private fun temporaryRestriction(row: InterventionRow, snapshot: SupervisionSnapshot): AssignmentRejection? {
        val context = snapshot.context
        if (context.settings.paused || !context.policy.accountability.permits(snapshot.now, context.zone)) {
            return AssignmentRejection.Policy
        }
        if (snapshot.protectedBlocks.any { snapshot.now in it.window.start..<it.window.end }) {
            return AssignmentRejection.ProtectedPeriod
        }
        if (row.isAssignment() && context.activeActivity != null) return AssignmentRejection.CommitmentConflict
        return null
    }

    private fun InterventionRow.assignmentTerms(): Pair<String, CommitmentTerms> {
        val payload = runCatching { JSONObject(requireNotNull(proposal)) }
            .getOrElse { throw AssignmentRejected(AssignmentRejection.InvalidProposal) }
        val terms = runCatching {
            CommitmentTerms(Instant.parse(payload.getString("start")), payload.getInt("durationMinutes"),
                Instant.parse(payload.getString("stoppingPoint")), null)
        }.getOrElse { throw AssignmentRejected(AssignmentRejection.InvalidProposal) }
        val objective = payload.optString("objective")
        if (objective.isBlank()) throw AssignmentRejected(AssignmentRejection.InvalidProposal)
        return objective to terms
    }

    private suspend fun validateAssignment(row: InterventionRow, snapshot: SupervisionSnapshot,
        window: Window, minutes: Int, objective: String, arrangementOnly: Boolean) {
        fun reject(reason: AssignmentRejection): Nothing = throw AssignmentRejected(reason)
        val context = snapshot.context
        val task = context.tasks.firstOrNull { it.id == row.taskId } ?: reject(AssignmentRejection.IneligibleTask)
        if (task.id in context.blockedTaskIds) reject(AssignmentRejection.UnresolvedPrerequisite)
        if (snapshot.openCommitments.any {
                val start = it.acceptedStart
                val end = it.targetCompletion
                it.taskId == task.id || it.status == CommitmentStatus.InProgress ||
                    start == null || end == null || window.intersect(Window(start, end)) != null
            } || database.accountability().hasOpenCommitment(task.id)) {
            reject(AssignmentRejection.CommitmentConflict)
        }
        val settings = context.settings
        val actualPolicy = context.policy.accountability
        if (snapshot.protectedBlocks.any {
                it.window.intersect(window) != null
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
        // The schedule's quiet hours remain binding while assistance is temporarily paused.
        val windowPolicy = actualPolicy.copy(assistanceEnabled = true, temporarySuspensionUntil = null,
            level = AccountabilityLevel.Level1Advisory)
        if (!assignmentWindowPermitted(window, context.zone, settings, windowPolicy)) reject(AssignmentRejection.Policy)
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
            snapshot.fingerprint(task, row.policyVersion), row.policyVersion)
        val temporary = temporaryRestriction(row, snapshot)
        if (temporary != null && !arrangementOnly) reject(temporary)
        if (identity.equivalenceKey() != row.equivalenceKey &&
            !(row.policyVersion == 1 && temporary == AssignmentRejection.Policy &&
                row.equivalenceKey.matches(Regex("[0-9a-f]{64}")))) reject(AssignmentRejection.Obsolete)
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
