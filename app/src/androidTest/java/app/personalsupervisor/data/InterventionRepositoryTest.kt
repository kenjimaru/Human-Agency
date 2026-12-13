package app.personalsupervisor.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.domain.InterventionStatus
import app.personalsupervisor.domain.InterventionIdentity
import app.personalsupervisor.domain.InterventionType
import app.personalsupervisor.domain.SupervisionTrigger
import app.personalsupervisor.domain.SupervisionPolicy
import java.time.Clock
import java.time.ZoneOffset
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InterventionRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "intervention-${UUID.randomUUID()}.db"
    private val now = Instant.parse("2026-03-28T10:00:00Z")
    private var db: TaskDatabase? = null
    private fun open() = TaskDatabase.open(context, name).also { db = it }
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private fun identity(fingerprint: String) = InterventionIdentity(
        InterventionType.InitialAssignment, SupervisionTrigger.ExplicitRequest, "task", null,
        "plan", fingerprint, 1)
    private suspend fun InterventionRepository.add(id: String) =
        insert(id, identity(id), """{"objective":"Synthetic"}""", now.plusSeconds(3600))

    @After fun cleanup() { db?.close(); context.deleteDatabase(name) }

    @Test fun persistenceTransitionsHistoryAndReopen() = runBlocking {
        var database = open()
        var repo = InterventionRepository(database, clock, SupervisionPolicy(cooldownMinutes = 0))
        val unrelated = RoomTaskRepository(database).create(app.personalsupervisor.domain.TaskDetails("Fixture"))
        val initial = repo.add("open")
        assertEquals(initial, repo.find("open"))
        assertEquals(listOf("open"), repo.observeUnresolved().first().map { it.id })

        for (status in InterventionStatus.entries) {
            val id = "state-${status.name}"
            repo.add(id)
            if (status == InterventionStatus.Resolved) {
                repo.transition(id, InterventionStatus.Accepted, now, resultingCommitmentId = "accepted")
            }
            if (status != InterventionStatus.Proposed) {
                val snooze = if (status == InterventionStatus.Snoozed) now.plusSeconds(300) else null
                val result = repo.transition(id, status, now, snooze)
                assertEquals(result, repo.transition(id, status, now.plusSeconds(1), snooze))
            }
        }
        assertTrue(runCatching { repo.transition("state-Declined", InterventionStatus.Accepted, now) }.isFailure)
        assertEquals(initial, repo.add("open"))
        assertTrue(runCatching {
            repo.insert("open", identity("different"), null, now.plusSeconds(60))
        }.isFailure)
        database.close()
        db = null
        database = open()
        repo = InterventionRepository(database, clock, SupervisionPolicy(cooldownMinutes = 0))
        for (status in InterventionStatus.entries) {
            assertEquals(status.name, repo.find("state-${status.name}")?.status)
        }
        assertEquals(now.plusSeconds(300).toEpochMilli(), repo.find("state-Snoozed")?.snoozedUntil)
        assertEquals(now.plusSeconds(3600).toEpochMilli(), repo.find("state-Snoozed")?.expires)
        assertEquals(now.toEpochMilli(), repo.find("state-Resolved")?.resolved)
        assertEquals("accepted", repo.find("state-Resolved")?.resultingCommitmentId)
        assertEquals(5, repo.resolved().size)
        assertEquals(5, repo.deleteResolved())
        assertNotNull(repo.find("open"))
        assertNotNull(repo.find("state-Accepted"))
        assertTrue(RoomTaskRepository(database).observeTasks().first().any { it.id == unrelated })
    }

    @Test fun equivalentInsertReturnsOriginalAfterReopen() = runBlocking {
        val database = open()
        val tasks = RoomTaskRepository(database)
        tasks.create(app.personalsupervisor.domain.TaskDetails("Unrelated fixture"))
        val before = tasks.observeTasks().first()
        val repo = InterventionRepository(database, clock, SupervisionPolicy(cooldownMinutes = 0))
        val original = repo.add("original")
        val keyInputs = identity("original")
        assertEquals(original, repo.insert("retry", keyInputs, null, now.plusSeconds(60)))
        assertNull(repo.find("retry"))
        database.close()

        val reopened = open()
        val laterClock = Clock.fixed(now.plusSeconds(10), ZoneOffset.UTC)
        val reopenedRepo = InterventionRepository(reopened, laterClock, SupervisionPolicy(cooldownMinutes = 0))
        assertEquals(original, reopenedRepo.insert("after-reopen", keyInputs, null, now.plusSeconds(60)))
        assertEquals(listOf(original), reopenedRepo.unresolved())
        assertEquals(before, RoomTaskRepository(reopened).observeTasks().first())
    }

    @Test fun concurrentEquivalentInsertsAcrossDatabaseHandlesReturnOneRecord() = runBlocking {
        val first = InterventionRepository(open(), clock, SupervisionPolicy(cooldownMinutes = 0))
        val other = TaskDatabase.open(context, name)
        try {
            val second = InterventionRepository(other, clock, SupervisionPolicy(cooldownMinutes = 0))
            val keyInputs = unsolicited("same")
            val results = race(first, second) { repo, id ->
                repo.insert(id, keyInputs, null, now.plusSeconds(600))
            }
            assertEquals(results[0], results[1])
            assertEquals(listOf(results[0]), first.unresolved())
        } finally {
            other.close()
        }
    }

    @Test fun concurrentDifferentUnsolicitedAssignmentsShareOneSlot() = runBlocking {
        val first = InterventionRepository(open(), clock, SupervisionPolicy(cooldownMinutes = 0))
        val other = TaskDatabase.open(context, name)
        try {
            val results = race(first, InterventionRepository(other, clock, SupervisionPolicy(cooldownMinutes = 0))) { repo, id ->
                runCatching { repo.insert(id, unsolicited(id), null, now.plusSeconds(600)) }
            }
            val winner = results.single { it.isSuccess }.getOrThrow()
            val conflict = results.single { it.isFailure }.exceptionOrNull() as UnsolicitedAssignmentPending
            assertEquals(winner.id, conflict.interventionId)
            assertEquals(listOf(winner), first.unresolved())
        } finally {
            other.close()
        }
    }

    @Test fun explicitAndMateriallyDifferentRequestsRemainDistinct() = runBlocking {
        val repo = InterventionRepository(open(), clock, SupervisionPolicy(cooldownMinutes = 0))
        val unsolicited = repo.insert("auto", unsolicited("same"), null, now.plusSeconds(600))
        val explicit = repo.insert("owner", identity("same"), null, now.plusSeconds(600))
        val changed = repo.insert("changed", identity("different"), null, now.plusSeconds(600))
        assertEquals("WorkingDayBegins", unsolicited.trigger)
        assertEquals("ExplicitRequest", explicit.trigger)
        assertEquals(3, listOf(unsolicited, explicit, changed).map { it.equivalenceKey }.toSet().size)
        assertEquals(3, repo.unresolved().size)
    }

    @Test fun terminalAndExpiredRowsReleaseBothCreationChecks() = runBlocking {
        val database = open()
        val repo = InterventionRepository(database, clock, SupervisionPolicy(cooldownMinutes = 0))
        val inputs = unsolicited("same")
        val expires = now.plusSeconds(600)
        repo.insert("old", inputs, null, expires)
        repo.transition("old", InterventionStatus.Dismissed, now)
        val pending = repo.insert("pending", inputs, null, expires)
        assertEquals("pending", pending.id)
        val atExpiration = InterventionRepository(database, Clock.fixed(expires, ZoneOffset.UTC), SupervisionPolicy(cooldownMinutes = 0))
        val replacement = atExpiration.insert("replacement", inputs, null, expires.plusSeconds(60))
        assertEquals("replacement", replacement.id)
        assertEquals("Proposed", repo.find("pending")?.status)
        assertEquals("Dismissed", repo.find("old")?.status)
    }

    private fun unsolicited(fingerprint: String) =
        identity(fingerprint).copy(trigger = SupervisionTrigger.WorkingDayBegins)

    private suspend fun <T> race(first: InterventionRepository, second: InterventionRepository,
        request: suspend (InterventionRepository, String) -> T): List<T> = coroutineScope {
        val ready = List(2) { CompletableDeferred<Unit>() }
        val start = CompletableDeferred<Unit>()
        val requests = listOf(first, second).mapIndexed { index, repo ->
            async(Dispatchers.IO) {
                ready[index].complete(Unit)
                start.await()
                request(repo, "request-$index")
            }
        }
        ready.forEach { it.await() }
        start.complete(Unit)
        requests.awaitAll()
    }

    @Test fun declineSurvivesHistoryDeletionAndReopen() = runBlocking {
        val database = open()
        val repo = InterventionRepository(database, clock)
        val inputs = unsolicited("declined")
        val end = now.plusSeconds(600)
        val tasks = RoomTaskRepository(database)
        tasks.create(app.personalsupervisor.domain.TaskDetails("Unrelated"))
        val before = tasks.observeTasks().first()
        repo.insert("decline", inputs, null, end)
        repo.transition("decline", InterventionStatus.Declined, now)
        assertEquals(1, repo.deleteResolved())
        assertNull(repo.find("decline"))
        database.close()

        val reopened = open()
        val atBoundary = Clock.fixed(now.plusSeconds(120 * 60L), ZoneOffset.UTC)
        val after = InterventionRepository(reopened, atBoundary)
        val laterEnd = atBoundary.instant().plusSeconds(600)
        assertTrue(runCatching { after.insert("retry", inputs, null, laterEnd) }
            .exceptionOrNull() is DeclinedIntervention)
        assertEquals("owner", after.insert("owner", inputs.copy(trigger = SupervisionTrigger.ExplicitRequest),
            null, laterEnd).id)
        assertEquals("changed", after.insert("changed", unsolicited("new context"), null, laterEnd).id)
        assertEquals(before, RoomTaskRepository(reopened).observeTasks().first())
    }

    @Test fun dismissalRetainsOnlyCooldownAndAllowsRetryAtBoundary() = runBlocking {
        val database = open()
        val inputs = unsolicited("dismissed")
        val options = SupervisionPolicy(cooldownMinutes = 5)
        val repo = InterventionRepository(database, clock, options)
        val expiry = now.plusSeconds(600)
        repo.insert("dismiss", inputs, null, expiry)
        repo.transition("dismiss", InterventionStatus.Dismissed, now)
        repo.deleteResolved()
        database.close()

        val reopened = open()
        val before = InterventionRepository(reopened, Clock.fixed(now.plusSeconds(299), ZoneOffset.UTC), options)
        for (request in listOf(inputs, unsolicited("changed"))) {
            val failure = runCatching { before.insert("early", request, null, expiry) }.exceptionOrNull()
            assertEquals(now.plusSeconds(300), (failure as InterventionCooldown).until)
        }
        before.insert("explicit", inputs.copy(trigger = SupervisionTrigger.ExplicitRequest), null, expiry)
        val at = InterventionRepository(reopened, Clock.fixed(now.plusSeconds(300), ZoneOffset.UTC), options)
        assertEquals("retry", at.insert("retry", inputs, null, expiry).id)
    }

    @Test fun concurrentUnsolicitedReviewsCannotBypassCooldown() = runBlocking {
        val first = InterventionRepository(open(), clock)
        val other = TaskDatabase.open(context, name)
        try {
            val results = race(first, InterventionRepository(other, clock)) { repo, id ->
                val inputs = unsolicited(id).copy(type = InterventionType.PriorityReview)
                runCatching { repo.insert(id, inputs, null, now.plusSeconds(600)) }
            }
            assertEquals(1, results.count { it.isSuccess })
            assertTrue(results.single { it.isFailure }.exceptionOrNull() is InterventionCooldown)
            assertEquals(1, first.unresolved().size)
        } finally {
            other.close()
        }
    }
}
