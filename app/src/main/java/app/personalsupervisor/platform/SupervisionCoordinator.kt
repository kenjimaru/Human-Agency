package app.personalsupervisor.platform

import app.personalsupervisor.data.InterventionRepository
import app.personalsupervisor.data.InterventionRow
import app.personalsupervisor.data.ReconciliationState
import app.personalsupervisor.data.TaskDatabase
import app.personalsupervisor.domain.*
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal interface SupervisionQueue {
    fun ensurePeriodic()
    fun evaluate(clockChanged: Boolean = false)
    fun scheduleNext(at: Instant, replace: Boolean = true)
    fun cancelScheduled()
}

internal interface SupervisionDelivery {
    fun restriction(channel: ReminderChannel): String?
    fun isActive(tag: String): Boolean
    fun activeTags(): Set<String>
    fun post(
        tag: String,
        interventionId: String,
        type: InterventionType,
        urgency: SupervisionUrgency,
        expires: Instant,
    )
    fun cancel(tag: String)
}

internal data class SupervisionRunResult(
    val generatedId: String? = null,
    val notifiedId: String? = null,
    val reconciledCount: Int = 0,
    val nextScheduledAt: Instant? = null,
)

internal fun supervisionNotificationTag(interventionId: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest("supervision\u0000$interventionId".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    return "supervision-$digest"
}

/**
 * Process-wide locks serializing live supervisory notification delivery and shared notification-budget
 * checks across ReminderCoordinator and SupervisionCoordinator without holding any SQLite transaction
 * across supervisory OS IPC.
 * Strict acyclic lock order:
 *   coordinator.lock -> NotificationDeliveryLock.liveDeliveryMutex -> NotificationDeliveryLock.mutex -> Room transaction.
 */
internal object NotificationDeliveryLock {
    val liveDeliveryMutex = Mutex()
    val mutex = Mutex()
    @Volatile
    var liveSupervisionPostAt: Instant? = null
}

internal class SupervisionCoordinator(
    private val db: TaskDatabase,
    private val repository: InterventionRepository,
    private val preferences: StateFlow<ReminderPreferences>,
    private val queue: SupervisionQueue,
    private val delivery: SupervisionDelivery,
    private val clock: Clock = Clock.systemUTC(),
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    private val lock = Mutex()

    suspend fun evaluateAndNotify(clockChanged: Boolean = false): SupervisionRunResult = lock.withLock {
        queue.ensurePeriodic()
        val now = clock.instant()
        val currentZone = zone()
        val options = preferences.value

        val initialSnapshot = repository.supervisionContext(emptySet(), currentZone)
        val initialPolicy = initialSnapshot.context.policy.accountability
        val assistancePaused = initialSnapshot.context.settings.paused ||
            !initialPolicy.assistanceEnabled ||
            initialPolicy.level == AccountabilityLevel.Level0Disabled ||
            initialPolicy.isSuspended(now)
        repository.recordAssistancePauseState(assistancePaused, now)

        val initialReconciled = repository.reconcile(currentZone)
        val unresolvedBefore = repository.unresolved()
        for (row in unresolvedBefore) {
            if (row.status in setOf("Proposed", "Presented", "Snoozed") &&
                row.trigger != SupervisionTrigger.ExplicitRequest.name &&
                !repository.isNotified(row.id) &&
                !hasSufficientReviewWindow(now, Instant.ofEpochMilli(row.expires))) {
                repository.supersedeIfInsufficientReviewWindow(row.id, currentZone)
                delivery.cancel(supervisionNotificationTag(row.id))
            }
        }

        if (assistancePaused) {
            for (tag in delivery.activeTags()) {
                delivery.cancel(tag)
            }
            val next = computeNextBoundary(currentZone, now)
            if (next != null && !initialSnapshot.context.settings.paused && initialPolicy.assistanceEnabled &&
                initialPolicy.level != AccountabilityLevel.Level0Disabled) {
                queue.scheduleNext(next, replace = true)
            } else {
                queue.cancelScheduled()
            }
            return@withLock SupervisionRunResult(
                generatedId = null,
                notifiedId = null,
                reconciledCount = initialReconciled.size,
                nextScheduledAt = next,
            )
        }

        val generated = repository.evaluateProactive(idGenerator(), currentZone)
        val reconciledAfter = repository.reconcile(currentZone)
        val readyIds = reconciledAfter.filter { it.state == ReconciliationState.Ready }.map { it.id }.toSet()
        val unresolvedAfter = repository.unresolved()
        val readyRows = unresolvedAfter.filter {
            it.id in readyIds &&
                it.trigger != SupervisionTrigger.ExplicitRequest.name
        }
        val validActiveTags = readyRows.map { supervisionNotificationTag(it.id) }.toSet()
        for (tag in delivery.activeTags()) {
            if (!options.enabled || tag !in validActiveTags) {
                delivery.cancel(tag)
            }
        }

        val notifiedId = deliverEligible(readyRows, currentZone, now, options)
        repository.pruneNotificationMetadata(now.minusSeconds(7200))
        val next = computeNextBoundary(currentZone, now)
        if (next != null) {
            queue.scheduleNext(next, replace = true)
        } else {
            queue.cancelScheduled()
        }

        SupervisionRunResult(
            generatedId = generated?.id,
            notifiedId = notifiedId,
            reconciledCount = initialReconciled.size + reconciledAfter.size,
            nextScheduledAt = next,
        )
    }

    private suspend fun deliverEligible(
        readyRows: List<InterventionRow>,
        currentZone: ZoneId,
        now: Instant,
        options: ReminderPreferences,
    ): String? {
        if (!options.enabled || readyRows.isEmpty()) return null
        val resumedAt = repository.lastResumedAt()
        val candidates = readyRows
            .filter { row ->
                (resumedAt == null || row.created >= resumedAt.toEpochMilli()) &&
                    !repository.isNotified(row.id) &&
                    !repository.isNotificationDismissed(row.id)
            }
            .sortedByDescending { it.created }

        for (candidate in candidates) {
            val tag = supervisionNotificationTag(candidate.id)
            if (delivery.isActive(tag)) {
                repository.recordNotificationPosted(candidate.id, now)
                continue
            }
            val expires = Instant.ofEpochMilli(candidate.expires)
            if (!hasSufficientReviewWindow(now, expires)) {
                repository.supersedeIfInsufficientReviewWindow(candidate.id, currentZone)
                delivery.cancel(tag)
                continue
            }
            // Revalidate eligibility immediately before delivery.
            val freshReconciled = repository.reconcile(currentZone)
            if (freshReconciled.none { it.id == candidate.id && it.state == ReconciliationState.Ready }) {
                delivery.cancel(tag)
                continue
            }
            val freshSnapshot = repository.supervisionContext(emptySet(), currentZone)
            val freshPolicy = freshSnapshot.context.policy.accountability
            if (freshSnapshot.context.settings.paused ||
                !freshPolicy.permits(now, currentZone) ||
                freshSnapshot.protectedBlocks.any { now >= it.window.start && now < it.window.end }) {
                continue
            }
            val type = runCatching { InterventionType.valueOf(candidate.type) }.getOrNull() ?: continue
            val channel = interventionChannel(type)
            if (channel !in options.channels || delivery.restriction(channel) != null) continue
            if (!withinFrequencyLimits(now, options.limits, freshPolicy)) continue

            val urgency = interventionUrgency(type)
            val postedId = NotificationDeliveryLock.liveDeliveryMutex.withLock {
                val claimToken = NotificationDeliveryLock.mutex.withLock {
                    if (repository.isNotified(candidate.id) || delivery.isActive(tag)) {
                        repository.recordNotificationPosted(candidate.id, now)
                        return@withLock null
                    }
                    if (delivery.restriction(channel) != null || !withinFrequencyLimits(now, options.limits, freshPolicy)) {
                        return@withLock null
                    }
                    repository.tryClaimNotificationDelivery(candidate.id, now)?.also {
                        NotificationDeliveryLock.liveSupervisionPostAt = now
                    }
                } ?: return@withLock null
                if (!repository.holdsNotificationClaim(candidate.id, claimToken)) {
                    NotificationDeliveryLock.liveSupervisionPostAt = null
                    return@withLock null
                }
                try {
                    delivery.post(tag, candidate.id, type, urgency, expires)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    NotificationDeliveryLock.liveSupervisionPostAt = null
                    throw cancelled
                } catch (_: Exception) {
                    NotificationDeliveryLock.liveSupervisionPostAt = null
                    repository.releaseNotificationDeliveryClaim(candidate.id, claimToken)
                    return@withLock null
                }
                val finalized = repository.completeNotificationDelivery(candidate.id, claimToken, now)
                NotificationDeliveryLock.liveSupervisionPostAt = null
                if (finalized) candidate.id else null
            }
            if (postedId != null) return postedId
        }
        return null
    }

    private suspend fun withinFrequencyLimits(
        now: Instant,
        limits: ReminderLimits,
        policy: AccountabilityPolicy,
    ): Boolean {
        val unsolicitedIntervalSeconds = maxOf(60L, limits.gap(policy))
        val lookbackSeconds = maxOf(7200L, unsolicitedIntervalSeconds)
        val lastSupervision = repository.lastNotificationTime()
        if (lastSupervision != null && lastSupervision.isAfter(now.minusSeconds(unsolicitedIntervalSeconds))) return false
        val supervisionPosts = repository.recentNotificationTimes(now.minusSeconds(lookbackSeconds)) +
            repository.activeClaimTimes(now) +
            listOfNotNull(NotificationDeliveryLock.liveSupervisionPostAt)
        val reminderPosts = db.reminders().current(now.minusSeconds(lookbackSeconds).toEpochMilli())
            .mapNotNull { it.posted?.let(Instant::ofEpochMilli) }
        val allRecent = (reminderPosts + supervisionPosts + listOfNotNull(lastSupervision)).distinct()
        if (allRecent.any { it.isAfter(now.minusSeconds(60)) }) return false
        if (allRecent.any { it.isAfter(now.minusSeconds(unsolicitedIntervalSeconds)) }) return false
        if (allRecent.count { it.isAfter(now.minusSeconds(3600)) } >= limits.hourly) return false
        return true
    }

    private suspend fun computeNextBoundary(currentZone: ZoneId, now: Instant): Instant? {
        val snapshot = repository.supervisionContext(emptySet(), currentZone)
        val unresolved = repository.unresolved()
        return nextSupervisionEvaluationTime(
            now = now,
            zone = currentZone,
            settings = snapshot.context.settings,
            policy = snapshot.context.policy,
            openCommitments = snapshot.openCommitments,
            openCheckpoints = snapshot.openCheckpoints,
            activeActivity = snapshot.context.activeActivity,
            activeTimingCertain = snapshot.context.timingCertain,
            plannedBlocks = snapshot.acceptedBlocks ?: snapshot.context.plannerBlocks,
            snoozeWakeTimes = unresolved.mapNotNull { it.snoozedUntil?.let(Instant::ofEpochMilli) },
            expirationTimes = unresolved.map { Instant.ofEpochMilli(it.expires) },
            lastIntervention = snapshot.context.lastIntervention,
        )
    }

    suspend fun open(interventionId: String): String? = lock.withLock {
        val currentZone = zone()
        val now = clock.instant()
        delivery.cancel(supervisionNotificationTag(interventionId))
        val reconciled = repository.reconcile(currentZone)
        val row = repository.find(interventionId) ?: return@withLock null
        val expires = Instant.ofEpochMilli(row.expires)
        if (!expires.isAfter(now)) return@withLock null
        if (reconciled.none { it.id == interventionId && it.state == ReconciliationState.Ready }) {
            return@withLock null
        }
        interventionId
    }

    suspend fun dismiss(interventionId: String) = lock.withLock {
        delivery.cancel(supervisionNotificationTag(interventionId))
        repository.markNotificationDismissed(interventionId, clock.instant())
    }

    suspend fun cancelFor(interventionId: String) = lock.withLock {
        delivery.cancel(supervisionNotificationTag(interventionId))
    }
}
