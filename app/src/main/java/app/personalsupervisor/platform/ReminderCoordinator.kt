package app.personalsupervisor.platform

import androidx.room.withTransaction
import app.personalsupervisor.data.AccountabilityRepository
import app.personalsupervisor.data.PlanningRepository
import app.personalsupervisor.data.ReminderRow
import app.personalsupervisor.data.SUPERVISION_CLAIM_TTL_MILLIS
import app.personalsupervisor.data.TaskDatabase
import app.personalsupervisor.domain.*
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class ReminderPreferences(
    val enabled: Boolean = false,
    val channels: Set<ReminderChannel> = ReminderChannel.entries.toSet(),
    val limits: ReminderLimits = ReminderLimits(),
)

internal interface ReminderQueue {
    fun schedule(id: String, due: Instant)
    fun cancel(id: String)
    fun reschedule(id: String, due: Instant) = schedule(id, due)
}

internal interface ReminderDelivery {
    fun restriction(channel: ReminderChannel): String?
    fun isActive(id: String): Boolean
    fun post(id: String, purpose: CheckpointPurpose, expires: Instant)
    fun cancel(id: String)
}

internal data class ReminderTarget(val commitment: String, val checkpoint: String?, val report: Boolean)

internal fun reminderActionAllowed(state: DeliveryState, expires: Long, now: Long, current: Boolean) =
    state == DeliveryState.Posted && now < expires && current

internal class ReminderCoordinator(
    private val activityClock: ActivityClock,
    private val db: TaskDatabase,
    private val preferences: StateFlow<ReminderPreferences>,
    private val queue: ReminderQueue,
    private val delivery: ReminderDelivery,
    private val clock: Clock = Clock.systemUTC(),
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val lock = Mutex()
    private val dao = db.reminders()
    private val accountability = AccountabilityRepository(db, clock)
    private val planning = PlanningRepository(db)
    val history = dao.visible()

    private suspend fun slots(policy: AccountabilityPolicy): List<ReminderSlot> {
        val active = db.activities().active()
        val reading = activityClock.read()
        return AccountabilityEvaluator.reminderSlots(accountability.commitments.first(),
            accountability.checkpoints.first(), overrun = { commitment ->
                active?.takeIf {
                    commitment.taskId != null && it.taskId == commitment.taskId && it.boot != null &&
                        it.boot == reading.boot && it.elapsedAtStart != null
                }?.let {
                    val planned = it.plannedMinutes
                    if (planned == null) null else Instant.ofEpochMilli(
                        it.start + planned * 60_000L + 1
                    )
                }
            }, responseMinutes = policy.responseWindowMinutes)
    }

    private fun subject(slot: ReminderSlot) = hash(slot.commitmentId, slot.checkpointId.orEmpty(), slot.purpose.name)
    private fun key(slot: ReminderSlot, followUp: Boolean) =
        hash(subject(slot), slot.due.toEpochMilli().toString(), followUp.toString())

    private fun hash(vararg parts: String) = MessageDigest.getInstance("SHA-256")
        .digest(parts.joinToString("\u0000").toByteArray()).joinToString("") { "%02x".format(it) }

    private fun ReminderRow.state() = DeliveryState.valueOf(state)
    private fun ReminderRow.pending() = state() in setOf(DeliveryState.Scheduled, DeliveryState.Eligible)
    private fun ReminderRow.matches(slot: ReminderSlot) = id == key(slot, followUp)

    private suspend fun ReminderRow.record(state: DeliveryState, reason: String? = null, posted: Long? = this.posted) {
        dao.update(copy(state = state.name, updated = clock.millis(), reason = reason, posted = posted))
    }

    suspend fun reconcile(clockChanged: Boolean = false) = lock.withLock {
        val now = clock.instant()
        val policy = accountability.policy.first()
        val options = preferences.value
        val available = slots(policy)
        val planning = planning.settings.first()
        val rows = dao.current(now.minusSeconds(7200).toEpochMilli())
        for (row in rows.filter { it.pending() || it.state() == DeliveryState.Posted }) {
            val current = available.firstOrNull { row.matches(it) }
            val state = when {
                current == null && available.any {
                    it.checkpointId != null && it.checkpointId == row.checkpointId
                } -> DeliveryState.Snoozed
                current == null -> DeliveryState.Cancelled
                row.expires <= now.toEpochMilli() -> DeliveryState.Expired
                row.followUp && row.pending() && rows.none {
                    !it.followUp && it.matches(current) && it.state() == DeliveryState.Posted
                } -> DeliveryState.Cancelled
                !options.enabled || current.channel !in options.channels ||
                    row.followUp && options.limits.followUps == 0 -> DeliveryState.Suppressed
                (row.state() == DeliveryState.Posted || row.due <= now.toEpochMilli()) && (
                    policy.level == AccountabilityLevel.Level0Disabled || policy.isSuspended(now) ||
                    planning.paused || delivery.restriction(current.channel) != null) -> DeliveryState.Suppressed
                else -> null
            }
            if (state != null) {
                row.record(state)
                queue.cancel(row.id)
                delivery.cancel(row.id)
            } else if (row.pending()) {
                val due = Instant.ofEpochMilli(row.due)
                if (clockChanged) queue.reschedule(row.id, due) else queue.schedule(row.id, due)
            }
        }
        if (options.enabled) {
            for (slot in available.filter { it.expires > now && it.channel in options.channels }) {
                val initial = rows.firstOrNull { !it.followUp && it.matches(slot) }
                if (initial == null && slot.due >= now.minusSeconds(60)) {
                    val lastPost = rows.filter { it.subject == subject(slot) }.mapNotNull { it.posted }.maxOrNull()
                    val due = if (slot.snoozed && lastPost != null)
                        maxOf(slot.due, Instant.ofEpochMilli(lastPost).plusSeconds(options.limits.gap(policy)))
                    else slot.due
                    if (due < slot.expires) {
                        enqueue(slot, false, due, now)
                    } else {
                        dao.insert(rowFor(slot, false, due, now).copy(
                            state = DeliveryState.Suppressed.name, reason = "Snooze exceeds the reminder frequency limit"))
                    }
                } else if (initial?.state() == DeliveryState.Suppressed && initial.posted == null &&
                    initial.due > now.toEpochMilli()) {
                    initial.record(DeliveryState.Scheduled)
                    queue.schedule(initial.id, Instant.ofEpochMilli(initial.due))
                } else if (initial?.state() == DeliveryState.Posted && initial.posted != null &&
                    options.limits.followUps == 1 && rows.none { it.followUp && it.subject == subject(slot) }) {
                    val due = Instant.ofEpochMilli(initial.posted).plusSeconds(options.limits.gap(policy))
                    if (due < slot.expires) enqueue(slot, true, due, now)
                }
            }
        }
        dao.deleteOrphans()
        dao.prune(now.minusSeconds(7200).toEpochMilli())
    }

    private suspend fun enqueue(slot: ReminderSlot, followUp: Boolean, due: Instant, now: Instant) {
        val row = rowFor(slot, followUp, due, now)
        if (dao.insert(row) != -1L) queue.schedule(row.id, due)
    }

    private fun rowFor(slot: ReminderSlot, followUp: Boolean, due: Instant, now: Instant) =
        ReminderRow(key(slot, followUp), subject(slot), slot.commitmentId, slot.checkpointId, slot.purpose.name,
            due.toEpochMilli(), slot.expires.toEpochMilli(), followUp, DeliveryState.Scheduled.name, now.toEpochMilli())

    /** True means the wall-clock target was moved into the future and work must be retried. */
    suspend fun deliver(id: String): Boolean = lock.withLock {
        val initial = dao.find(id)?.takeIf { it.pending() } ?: return@withLock false
        if (clock.millis() < initial.due) return@withLock true
        // Commit the attempt first. A retry can recover a notification already registered with Android.
        initial.record(DeliveryState.Eligible)
        NotificationDeliveryLock.mutex.withLock {
        db.withTransaction {
            val row = dao.find(id) ?: return@withTransaction false
            val now = clock.instant()
            val policy = accountability.policy.first()
            val slot = slots(policy).firstOrNull { row.matches(it) }
            if (slot == null) {
                delivery.cancel(id)
                row.record(DeliveryState.Cancelled, "Commitment or checkpoint changed")
                return@withTransaction false
            }
            if (now.toEpochMilli() >= row.expires || now >= slot.expires) {
                delivery.cancel(id)
                row.record(DeliveryState.Expired)
                return@withTransaction false
            }
            if (now.toEpochMilli() < row.due) return@withTransaction true
            val options = preferences.value
            val restrictions = delivery.restriction(slot.channel)
            val active = if (slot.purpose == CheckpointPurpose.OverrunReview) db.activities().active() else null
            val reading = activityClock.read()
            if (active != null && reading.elapsed - checkNotNull(active.elapsedAtStart) <=
                checkNotNull(active.plannedMinutes) * 60_000L) return@withTransaction true
            val lookbackSeconds = maxOf(7200L, options.limits.gap(policy))
            val posts = dao.current(now.minusSeconds(lookbackSeconds).toEpochMilli())
            val parent = posts.firstOrNull { !it.followUp && it.matches(slot) }
            val followUpAllowed = !row.followUp || options.limits.followUps > 0 &&
                parent?.state() == DeliveryState.Posted
            val supervisionPosts = (
                db.interventions().recentNotificationTimes(now.minusSeconds(lookbackSeconds).toEpochMilli()) +
                    db.interventions().activeClaimTimes(now.toEpochMilli() - SUPERVISION_CLAIM_TTL_MILLIS) +
                    listOfNotNull(NotificationDeliveryLock.liveSupervisionPostAt?.toEpochMilli())
                ).map { "supervision" to Instant.ofEpochMilli(it) }
            val reason = reminderRestriction(slot, now, clock, zone(), planning.settings.first(), policy,
                options.enabled && slot.channel in options.channels && restrictions == null && followUpAllowed,
                options.limits, posts.mapNotNull { item ->
                    item.posted?.let { item.subject to Instant.ofEpochMilli(it) }
                } + supervisionPosts, row.subject, followUp = row.followUp)
            if (reason != null) {
                delivery.cancel(id)
                row.record(DeliveryState.Suppressed, restrictions ?: reason)
                return@withTransaction false
            }
            if (!delivery.isActive(id)) delivery.post(id, slot.purpose, slot.expires)
            row.record(DeliveryState.Posted, posted = now.toEpochMilli())
            false
        }
        }
    }

    suspend fun fail(id: String) = lock.withLock {
        dao.find(id)?.takeIf { it.pending() }?.record(DeliveryState.Failure, "Android delivery failed")
    }

    suspend fun open(id: String, report: Boolean): ReminderTarget? = lock.withLock {
        val row = dao.find(id) ?: return@withLock null
        if (!reminderActionAllowed(row.state(), row.expires, clock.millis(),
                slots(accountability.policy.first()).any { row.matches(it) })) return@withLock null
        row.record(DeliveryState.Opened)
        delivery.cancel(id)
        ReminderTarget(row.commitmentId, row.checkpointId, report)
    }

    suspend fun dismiss(id: String) = lock.withLock {
        dao.find(id)?.takeIf { it.state() == DeliveryState.Posted }?.record(DeliveryState.Dismissed)
    }

    suspend fun deleteHistory() = lock.withLock {
        dao.hideHistory()
        dao.prune(clock.millis() - 7_200_000)
    }
}
