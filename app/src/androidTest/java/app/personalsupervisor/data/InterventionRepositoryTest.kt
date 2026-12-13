package app.personalsupervisor.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.domain.*
import org.json.JSONObject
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
            repo.insert(id, identity(id).copy(type = InterventionType.PriorityReview), null, now.plusSeconds(3600))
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

    private suspend fun InterventionRepository.assignment(
        id: String,
        taskId: String = "fixture-task",
        trigger: SupervisionTrigger = SupervisionTrigger.WorkingDayBegins,
    ) {
        val proposal = JSONObject().put("objective", "Synthetic assignment")
            .put("start", now.toString()).put("durationMinutes", 60)
            .put("stoppingPoint", now.plusSeconds(3600).toString())
        insert(id, identity(id).copy(trigger = trigger, taskId = taskId, commitmentId = "unrelated",
            planRevisionId = "accepted-plan"), proposal.toString(), now.plusSeconds(600))
    }

    private suspend fun InterventionRepository.accept(id: String) =
        acceptAssignment(AcceptInterventionAssignment(id), ZoneOffset.UTC, PlanningSettings())

    @Test fun explicitAcceptancePersistsOutcomeAndPreservesApplicationRecords() = runBlocking {
        val database = open()
        val repo = InterventionRepository(database, clock)
        val accountability = AccountabilityRepository(database, clock)
        val tasks = RoomTaskRepository(database)
        val task = tasks.create(TaskDetails("Fixture", deadline = now.plusSeconds(7200)))
        val plan = PlanRevision("accepted-plan", "2026-03-28", now.toEpochMilli(), 2, "Accepted", "{}")
        database.planning().insert(plan)
        val activity = RoomActivityRepository(database, ActivityClock { Reading(now.toEpochMilli(), 200, 1) }) { "fixture" }
        activity.start(ActivityDetails("Unrelated activity", "Education", null, 30, null,
            Intention.Planned, null, null), "timer")
        val unrelated = accountability.propose(OperationalCommitment("unrelated", "different-task", null,
            "Unrelated commitment", null, now, null, 30, null, CommitmentStatus.Proposed,
            CommitmentOrigin.Manual, now, null, now, null))
        val beforeTasks = tasks.observeTasks().first()
        val beforeActivities = activity.observe().first()
        repo.assignment("proposal", task)
        assertTrue(runCatching { repo.transition("proposal", InterventionStatus.Accepted, now) }.isFailure)
        val id = repo.accept("proposal")
        val result = accountability.commitments.first().single { it.id == id }
        assertEquals(CommitmentStatus.Accepted, result.status)
        assertEquals(task, result.taskId)
        assertEquals(plan.id, result.planRevisionId)
        assertEquals("Accepted", repo.find("proposal")?.status)
        assertEquals(id, repo.find("proposal")?.resultingCommitmentId)
        val checkpoints = accountability.checkpoints.first()
        assertTrue(checkpoints.isNotEmpty())
        assertTrue(checkpoints.all { it.commitmentId == id })
        assertEquals(id, repo.accept("proposal"))
        assertEquals(checkpoints, accountability.checkpoints.first())
        repo.assignment("separate-request", task, SupervisionTrigger.ExplicitRequest)
        assertTrue(runCatching { repo.accept("separate-request") }.exceptionOrNull() is IllegalStateException)
        assertEquals("Proposed", repo.find("separate-request")?.status)
        assertEquals(checkpoints, accountability.checkpoints.first())
        assertEquals(unrelated, accountability.commitments.first().single { it.id == unrelated.id })
        assertEquals(beforeTasks, tasks.observeTasks().first())
        assertEquals(beforeActivities, activity.observe().first())
        assertEquals(plan, database.planning().revision(plan.id))
        database.close()

        val reopened = open()
        val later = Clock.fixed(now.plusSeconds(601), ZoneOffset.UTC)
        assertEquals(id, InterventionRepository(reopened, later).accept("proposal"))
        assertEquals(2, AccountabilityRepository(reopened, later).commitments.first().size)
        assertEquals(checkpoints, AccountabilityRepository(reopened, later).checkpoints.first())
    }

    @Test fun concurrentAcceptanceCreatesOneCommitmentAndOneCheckpointSet() = runBlocking {
        val database = open()
        val first = InterventionRepository(database, clock)
        first.assignment("race")
        val other = TaskDatabase.open(context, name)
        try {
            val results = race(first, InterventionRepository(other, clock)) { repo, _ -> repo.accept("race") }
            val id = results.distinct().single()
            val accountability = AccountabilityRepository(database, clock)
            assertEquals(id, accountability.commitments.first().single().id)
            val points = accountability.checkpoints.first()
            assertTrue(points.isNotEmpty())
            assertEquals(points.size, points.map { it.scheduled }.distinct().size)
            assertEquals(id, first.find("race")?.resultingCommitmentId)
        } finally {
            other.close()
        }
    }

    @Test fun expiredAndTerminalAssignmentsCannotCreateCommitments() = runBlocking {
        val database = open()
        val repo = InterventionRepository(database, clock, SupervisionPolicy(cooldownMinutes = 0))
        for (status in listOf(InterventionStatus.Declined, InterventionStatus.Superseded, InterventionStatus.Dismissed)) {
            repo.assignment(status.name)
            repo.transition(status.name, status, now)
            assertTrue(runCatching { repo.accept(status.name) }.exceptionOrNull() is IllegalStateException)
        }
        repo.assignment("expired")
        val later = Clock.fixed(now.plusSeconds(600), ZoneOffset.UTC)
        assertTrue(runCatching { InterventionRepository(database, later).accept("expired") }
            .exceptionOrNull() is IllegalStateException)
        assertTrue(AccountabilityRepository(database, clock).commitments.first().isEmpty())
    }

    @Test fun failedFinalLinkRollsBackCommitmentAndCheckpoints() = runBlocking {
        val database = open()
        val repo = InterventionRepository(database, clock)
        repo.assignment("rollback")
        val sql = database.openHelper.writableDatabase
        sql.execSQL("""
            CREATE TRIGGER reject_intervention_acceptance BEFORE UPDATE ON interventions
            WHEN NEW.resultingCommitmentId IS NOT NULL
            BEGIN
                SELECT RAISE(ABORT, 'fixture link failure');
            END
        """.trimIndent())
        val failure = runCatching { repo.accept("rollback") }.exceptionOrNull()
        assertTrue(failure?.message.orEmpty().contains("fixture link failure"))
        val accountability = AccountabilityRepository(database, clock)
        assertTrue(accountability.commitments.first().isEmpty())
        assertTrue(accountability.checkpoints.first().isEmpty())
        assertEquals("Proposed", repo.find("rollback")?.status)
        assertNull(repo.find("rollback")?.resultingCommitmentId)
        sql.execSQL("DROP TRIGGER reject_intervention_acceptance")
        assertEquals(repo.accept("rollback"), accountability.commitments.first().single().id)
    }
}
