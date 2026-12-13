package app.personalsupervisor.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.domain.*
import app.personalsupervisor.platform.*
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReminderIntegrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val utc = ZoneOffset.UTC
    private val allHours = AccountabilityPolicy(permittedStartHour = 0, permittedEndHour = 0,
        quietStartHour = 0, quietEndHour = 0, maximumReminderFrequencyMinutes = 15)
    private val planning = PlanningSettings(wake = LocalTime.MIDNIGHT, bedtime = LocalTime.MAX)

    @Test
    fun fakeQueueReconcilesSnoozeRevisionPolicyAndPermissionChanges() = runBlocking {
        val name = "reminder-test-${UUID.randomUUID()}"
        val db = TaskDatabase.open(context, name)
        try {
            val clock = AdjustableClock(Instant.parse("2026-03-29T10:00:00Z"))
            val queue = FakeQueue()
            val sink = FakeDelivery()
            val options = MutableStateFlow(ReminderPreferences(enabled = true))
            val repo = AccountabilityRepository(db, clock)
            PlanningRepository(db).save(planning)
            repo.savePolicy(allHours)
            val scheduler = ReminderCoordinator(ActivityClock { Reading(clock.millis(), 0, null) },
                db, options, queue, sink, clock) { utc }
            val due = clock.instant().plusSeconds(120)
            accept(repo, "a", clock.instant(), listOf(due), utc)
            scheduler.reconcile()
            val id = queue.idAt(due)
            val count = queue.jobs.size
            scheduler.reconcile()
            assertEquals(count, queue.jobs.size)
            assertTrue(scheduler.deliver(id))
            assertTrue(sink.posts.isEmpty())
            clock.value = due.plusSeconds(5)
            assertFalse(scheduler.deliver(id))
            assertFalse(scheduler.deliver(id))
            assertEquals(listOf(id), sink.posts)
            scheduler.reconcile()
            val followUp = queue.idAt(clock.value.plusSeconds(900))
            val point = repo.checkpoints("a").first().single()
            repo.snooze(point.id, 16, utc, planning)
            scheduler.reconcile()
            assertEquals(DeliveryState.Snoozed.name, db.reminders().find(id)?.state)
            assertNull(scheduler.open(id, true))
            assertFalse(queue.jobs.containsKey(followUp))
            val snoozed = repo.checkpoints("a").first().single()
            val revisedId = queue.idAt(snoozed.scheduled)
            clock.value = snoozed.scheduled
            sink.blocked = true
            scheduler.deliver(revisedId)
            assertEquals(DeliveryState.Suppressed.name, db.reminders().find(revisedId)?.state)
            sink.blocked = false
            val replacementDue = clock.value.plusSeconds(120)
            repo.revise("a", "b", CommitmentTerms(clock.value, 45, null, null, listOf(replacementDue)), utc, planning)
            scheduler.reconcile()
            val replacementId = queue.idAt(replacementDue)
            clock.value = replacementDue
            repo.savePolicy(allHours.copy(assistanceEnabled = false))
            scheduler.deliver(replacementId)
            assertEquals(DeliveryState.Suppressed.name, db.reminders().find(replacementId)?.state)
            assertEquals(1, sink.posts.size)
            repo.transition("b", CommitmentStatus.Completed)
            scheduler.reconcile()
            assertNull(scheduler.open(replacementId, true))
            repo.deleteHistory()
            scheduler.reconcile()
            assertTrue(db.reminders().visible().first().isEmpty())
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun seedDeliveryOnlyOnExplicitlySelectedDisposableEmulator(): Unit = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("seed007c") == "true")
        assumeTrue(android.os.Build.MODEL.contains("sdk", ignoreCase = true))
        val app = context.applicationContext as SupervisorApplication
        check(app.reminderOptions.value.enabled)
        val local = ZoneId.systemDefault()
        val now = Instant.now()
        val prefix = checkNotNull(arguments.getString("fixture"))
        val delay = arguments.getString("delaySeconds")?.toLong() ?: 35L
        val due = now.plusSeconds(delay)
        app.planning.save(planning)
        app.accountability.savePolicy(allHours)
        accept(app.accountability, prefix, now, listOf(due), local)
        app.accountability.transition(prefix, CommitmentStatus.InProgress)
        val revised = if (arguments.getString("mode") == "snooze") {
            val point = app.accountability.checkpoints(prefix).first().single()
            app.reminders.reconcile()
            app.accountability.snooze(point.id, 1, local, planning)
            app.accountability.checkpoints(prefix).first().single().scheduled
        } else due
        if (arguments.getString("pause") == "true") {
            app.accountability.savePolicy(allHours.copy(assistanceEnabled = false))
        }
        app.reminders.reconcile()
        println("007C_TARGET ${revised.toEpochMilli()} $prefix")
    }

    private suspend fun accept(repo: AccountabilityRepository, id: String, now: Instant,
        checkpoints: List<Instant>, zone: ZoneId) {
        repo.propose(OperationalCommitment(id, "task-$id", null, "Synthetic private worksheet", "Synthetic criteria",
            now, null, 45, null, CommitmentStatus.Proposed, CommitmentOrigin.Manual, now, null, now, null))
        repo.accept(id, CommitmentTerms(now, 45, null, null, checkpoints), zone, planning)
    }

    private class AdjustableClock(var value: Instant) : Clock() {
        override fun instant() = value
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = fixed(value, zone)
    }

    private class FakeQueue : ReminderQueue {
        val jobs = mutableMapOf<String, Instant>()
        override fun schedule(id: String, due: Instant) { jobs.putIfAbsent(id, due) }
        override fun cancel(id: String) { jobs.remove(id) }
        fun idAt(time: Instant) = jobs.entries.single { it.value.toEpochMilli() == time.toEpochMilli() }.key
    }

    private class FakeDelivery : ReminderDelivery {
        var blocked = false
        val posts = mutableListOf<String>()
        val active = mutableSetOf<String>()
        override fun restriction(channel: ReminderChannel) = if (blocked) "Android channel disabled" else null
        override fun isActive(id: String) = id in active
        override fun post(id: String, purpose: CheckpointPurpose, expires: Instant) {
            posts += id
            active += id
        }
        override fun cancel(id: String) { active -= id }
    }
}
