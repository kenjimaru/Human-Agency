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
        taskId: String? = null,
        trigger: SupervisionTrigger = SupervisionTrigger.WorkingDayBegins,
    ) {
        val database = checkNotNull(db)
        val actualTask = taskId ?: RoomTaskRepository(database, clock).create(
            TaskDetails("Synthetic assignment", estimatedMinutes = 45))
        val snapshot = supervisionContext(emptySet(), ZoneOffset.UTC)
        val task = snapshot.context.tasks.first { it.id == actualTask }
        val start = now.plusSeconds(180)
        val proposal = JSONObject().put("objective", task.details.title)
            .put("start", start.toString()).put("durationMinutes", 45)
            .put("stoppingPoint", start.plusSeconds(2700).toString())
        insert(id, identity(snapshot.fingerprint(task)).copy(trigger = trigger, taskId = task.id,
            planRevisionId = snapshot.acceptedPlan?.id), proposal.toString(), now.plusSeconds(600))
    }

    private suspend fun InterventionRepository.accept(id: String) =
        acceptAssignment(AcceptInterventionAssignment(id), ZoneOffset.UTC)

    @Test fun explicitAcceptancePersistsOutcomeAndPreservesApplicationRecords() = runBlocking {
        val database = open()
        val repo = InterventionRepository(database, clock)
        val accountability = AccountabilityRepository(database, clock)
        val tasks = RoomTaskRepository(database)
        val task = tasks.create(TaskDetails("Fixture", estimatedMinutes = 45, deadline = now.plusSeconds(7200)))
        val planning = PlanningRepository(database, clock)
        val planned = planning.propose(ZoneOffset.UTC, tasks.observeTasks().first(), earliest = now.plusSeconds(180))
        planning.accept(planned.id)
        val plan = checkNotNull(database.planning().revision(planned.id))
        val activity = RoomActivityRepository(database, ActivityClock { Reading(now.toEpochMilli(), 200, 1) }) { "fixture" }
        activity.save(null, ActivityDetails("Unrelated activity", "Education", null, 30, null,
            Intention.Planned, null, null), now.minusSeconds(600).toEpochMilli(), now.toEpochMilli(),
            600_000, false, "entry")
        val unrelated = accountability.propose(OperationalCommitment("unrelated", "different-task", null,
            "Unrelated commitment", null, now, null, 30, null, CommitmentStatus.Proposed,
            CommitmentOrigin.Manual, now, null, now, null))
        val beforeTasks = tasks.observeTasks().first()
        val beforeActivities = activity.observe().first()
        assertNotNull(repo.generateAssignment("proposal", setOf(SupervisionTrigger.WorkingDayBegins), ZoneOffset.UTC))
        assertTrue(runCatching { repo.transition("proposal", InterventionStatus.Accepted, now) }.isFailure)
        val id = repo.accept("proposal")
        val result = accountability.commitments.first().single { it.id == id }
        assertEquals(CommitmentStatus.Accepted, result.status)
        assertEquals(task, result.taskId)
        assertEquals(plan.id, result.planRevisionId)
        val contextAfter = repo.supervisionContext(emptySet(), ZoneOffset.UTC)
        assertEquals(id, contextAfter.context.currentCommitment?.id)
        assertEquals(plan.id, contextAfter.acceptedPlan?.id)
        assertTrue(contextAfter.openCheckpoints.any { it.commitmentId == id })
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

    @Test fun supervisionContextReadsPersistentStateAndStableMaterialInputs() = runBlocking {
        val database = open()
        val repo = InterventionRepository(database, clock, activityClock = ActivityClock {
            Reading(now.toEpochMilli(), 1_000, 7)
        })
        val tasks = RoomTaskRepository(database, clock)
        val planning = PlanningRepository(database, clock)
        val candidate = tasks.create(TaskDetails("Candidate", estimatedMinutes = 30))
        val prerequisite = tasks.create(TaskDetails("Prerequisite", estimatedMinutes = 15))
        val completed = tasks.create(TaskDetails("Completed"))
        tasks.setStatus(completed, TaskStatus.Completed)
        val cancelled = tasks.create(TaskDetails("Cancelled"))
        tasks.setStatus(cancelled, TaskStatus.Cancelled)
        planning.save(candidate, TaskPlanning(prerequisites = setOf(prerequisite)))
        val fixed = Commitment("fixed", "Fixed fixture", java.time.LocalTime.of(11, 0),
            java.time.LocalTime.of(12, 0), BlockKind.Commitment)
        planning.save(PlanningSettings(commitments = listOf(fixed)))
        val plan = planning.propose(ZoneOffset.UTC, tasks.observeTasks().first())
        planning.accept(plan.id)
        val snapshot = repo.supervisionContext(emptySet(), ZoneOffset.UTC)
        assertEquals(setOf(candidate, prerequisite), snapshot.context.tasks.map { it.id }.toSet())
        assertEquals(setOf(candidate), snapshot.context.blockedTaskIds)
        assertEquals(plan.id, snapshot.acceptedPlan?.id)
        assertTrue(snapshot.protectedBlocks.any { it.title == fixed.title })
        val key = snapshot.fingerprint(snapshot.context.tasks.first { it.id == candidate })
        tasks.edit(cancelled, TaskDetails("Unrelated edit"))
        val later = InterventionRepository(database, Clock.fixed(now.plusSeconds(20), ZoneOffset.UTC))
            .supervisionContext(emptySet(), ZoneOffset.UTC)
        assertEquals(key, later.fingerprint(later.context.tasks.first { it.id == candidate }))
        tasks.edit(candidate, TaskDetails("Candidate", estimatedMinutes = 30, deadline = now.plusSeconds(10_800)))
        val changed = repo.supervisionContext(emptySet(), ZoneOffset.UTC)
        assertNotEquals(key, changed.fingerprint(changed.context.tasks.first { it.id == candidate }))

        val activity = RoomActivityRepository(database, ActivityClock { Reading(now.toEpochMilli(), 800, 7) }) { "fixture" }
        activity.start(ActivityDetails("Fixture timer", "Education", prerequisite, 15, null,
            Intention.Planned, null, null), "timer")
        assertEquals(200L to Confidence.Measured, repo.supervisionContext(emptySet(), ZoneOffset.UTC).activeTiming)
        assertEquals(Confidence.Uncertain, InterventionRepository(database, clock)
            .supervisionContext(emptySet(), ZoneOffset.UTC).activeTiming?.second)
        val accountability = AccountabilityRepository(database, clock)
        val start = now.plusSeconds(3600)
        val end = start.plusSeconds(1800)
        accountability.propose(OperationalCommitment("conflict", prerequisite, null, "Conflict fixture",
            null, start, null, 30, end, CommitmentStatus.Proposed, CommitmentOrigin.Manual, now, null, now, null))
        accountability.accept("conflict", zone = ZoneOffset.UTC, settings = planning.currentSettings())
        val conflict = repo.supervisionContext(emptySet(), ZoneOffset.UTC)
        assertTrue(conflict.context.immediateConflict)
        assertEquals("conflict", conflict.context.currentCommitment?.id)
    }

    @Test fun authoritativeChangesRejectAcceptanceWithoutPartialRecords() = runBlocking {
        val database = open()
        val repo = InterventionRepository(database, clock, SupervisionPolicy(cooldownMinutes = 0))
        val tasks = RoomTaskRepository(database, clock)
        val planning = PlanningRepository(database, clock)
        val task = tasks.create(TaskDetails("Candidate", estimatedMinutes = 45))
        suspend fun reject(id: String, reason: AssignmentRejection) {
            val failure = runCatching { repo.accept(id) }.exceptionOrNull() as AssignmentRejected
            assertEquals(reason, failure.reason)
            assertEquals("Proposed", repo.find(id)?.status)
            repo.transition(id, InterventionStatus.Superseded, now)
        }

        repo.assignment("completed", task)
        tasks.setStatus(task, TaskStatus.Completed)
        reject("completed", AssignmentRejection.IneligibleTask)
        tasks.setStatus(task, TaskStatus.Pending)
        repo.assignment("blocked", task)
        val prerequisite = tasks.create(TaskDetails("Prerequisite"))
        planning.save(task, TaskPlanning(prerequisites = setOf(prerequisite)))
        reject("blocked", AssignmentRejection.UnresolvedPrerequisite)
        tasks.setStatus(prerequisite, TaskStatus.Completed)
        repo.assignment("availability", task)
        planning.save(PlanningSettings(workEnd = java.time.LocalTime.of(10, 30)))
        reject("availability", AssignmentRejection.InsufficientTime)
        planning.save(PlanningSettings())
        repo.assignment("protected", task)
        planning.save(PlanningSettings(commitments = listOf(Commitment("during", "Fixed fixture",
            java.time.LocalTime.of(10, 10), java.time.LocalTime.of(11, 0), BlockKind.Commitment))))
        reject("protected", AssignmentRejection.ProtectedPeriod)
        planning.save(PlanningSettings())
        repo.assignment("obsolete", task)
        tasks.edit(task, TaskDetails("Candidate", estimatedMinutes = 30))
        reject("obsolete", AssignmentRejection.Obsolete)
        repo.assignment("policy", task)
        val policies = AccountabilityRepository(database, clock)
        policies.savePolicy(AccountabilityPolicy(temporarySuspensionUntil = now.plusSeconds(600)))
        reject("policy", AssignmentRejection.Policy)
        val accountability = AccountabilityRepository(database, clock)
        assertTrue(accountability.commitments.first().isEmpty())
        assertTrue(accountability.checkpoints.first().isEmpty())
    }

    @Test fun generationUsesPersistentDeclinesAndCooldown() = runBlocking {
        val database = open()
        val plans = PlanningRepository(database, clock)
        val tasks = RoomTaskRepository(database, clock)
        val task = tasks.create(TaskDetails("Selectable", estimatedMinutes = 30))
        val options = SupervisionPolicy(cooldownMinutes = 1)
        val triggers = setOf(SupervisionTrigger.WorkingDayBegins)
        val zone = ZoneOffset.UTC
        val repo = InterventionRepository(database, clock, options)
        val first = checkNotNull(repo.generateAssignment("one", triggers, zone))
        assertEquals(task, first.taskId)
        repo.transition(first.id, InterventionStatus.Declined, now)
        repo.deleteResolved()
        assertEquals(now, repo.supervisionContext(triggers, zone).context.lastIntervention)
        assertNull(repo.generateAssignment("cooling", triggers, zone))

        val later = Clock.fixed(now.plusSeconds(60), zone)
        val after = InterventionRepository(database, later, options)
        assertNull(after.generateAssignment("declined", triggers, zone))
        assertNotNull(after.generateAssignment("owner", setOf(SupervisionTrigger.ExplicitRequest), zone))
        plans.save(task, TaskPlanning(remaining = 20))
        val changed = checkNotNull(after.generateAssignment("changed", triggers, zone))
        assertNotEquals(first.equivalenceKey, changed.equivalenceKey)
    }

    @Test fun reconciliationSurvivesReopenAndRespectsSnoozeAndExpiryBoundaries() = runBlocking {
        val database = open()
        val repo = InterventionRepository(database, clock)
        val zone = ZoneOffset.UTC
        RoomTaskRepository(database, clock).create(TaskDetails("Fixture", estimatedMinutes = 30))
        val row = checkNotNull(repo.generateAssignment("snooze", setOf(SupervisionTrigger.ExplicitRequest), zone))
        assertEquals(ReconciliationState.Ready, repo.reconcile(zone).single().state)
        repo.transition(row.id, InterventionStatus.Snoozed, now, now.plusSeconds(60))
        assertEquals(ReconciliationState.Snoozed, repo.reconcile(zone).single().state)
        database.close()

        val reopened = open()
        val awake = InterventionRepository(reopened, Clock.fixed(now.plusSeconds(60), zone))
        assertEquals(ReconciliationState.Ready, awake.reconcile(zone).single().state)
        assertEquals("Snoozed", awake.find(row.id)?.status)
        val atExpiry = InterventionRepository(reopened, Clock.fixed(Instant.ofEpochMilli(row.expires), zone))
        assertEquals(ReconciliationState.Expired, atExpiry.reconcile(zone).single().state)
        assertTrue(atExpiry.reconcile(zone).isEmpty())
    }

    @Test fun reconciliationSupersedesMaterialChangesAndKeepsRestrictions() = runBlocking {
        val database = open()
        val repo = InterventionRepository(database, clock, SupervisionPolicy(cooldownMinutes = 0))
        val tasks = RoomTaskRepository(database, clock)
        val planning = PlanningRepository(database, clock)
        val zone = ZoneOffset.UTC
        val task = tasks.create(TaskDetails("Candidate", estimatedMinutes = 45))
        val prerequisite = tasks.create(TaskDetails("Prerequisite"))
        suspend fun superseded(id: String, reason: AssignmentRejection) {
            assertEquals(ReconciledIntervention(id, ReconciliationState.Superseded, reason),
                repo.reconcile(zone).single())
            assertEquals("Superseded", repo.find(id)?.status)
            assertTrue(repo.reconcile(zone).isEmpty())
        }
        repo.assignment("declined", task)
        val declinedKey = checkNotNull(repo.find("declined")).equivalenceKey
        repo.transition("declined", InterventionStatus.Declined, now)
        repo.assignment("task", task, SupervisionTrigger.ExplicitRequest)
        tasks.setStatus(task, TaskStatus.Cancelled)
        superseded("task", AssignmentRejection.IneligibleTask)

        tasks.setStatus(task, TaskStatus.Pending)
        repo.assignment("blocked", task, SupervisionTrigger.ExplicitRequest)
        planning.save(task, TaskPlanning(prerequisites = setOf(prerequisite)))
        superseded("blocked", AssignmentRejection.UnresolvedPrerequisite)
        tasks.setStatus(prerequisite, TaskStatus.Completed)

        repo.assignment("deadline", task, SupervisionTrigger.ExplicitRequest)
        tasks.edit(task, TaskDetails("Candidate", estimatedMinutes = 45, deadline = now.plusSeconds(360)))
        superseded("deadline", AssignmentRejection.InsufficientTime)
        tasks.edit(task, TaskDetails("Candidate", estimatedMinutes = 45))
        repo.assignment("hours", task, SupervisionTrigger.ExplicitRequest)
        planning.save(PlanningSettings(workEnd = java.time.LocalTime.of(10, 30)))
        superseded("hours", AssignmentRejection.InsufficientTime)
        planning.save(PlanningSettings())
        repo.assignment("fixed", task, SupervisionTrigger.ExplicitRequest)
        planning.save(PlanningSettings(commitments = listOf(Commitment("class", "Fixture class",
            java.time.LocalTime.of(10, 15), java.time.LocalTime.of(11, 0), BlockKind.Commitment))))
        superseded("fixed", AssignmentRejection.ProtectedPeriod)
        assertNotNull(database.interventions().restrictionTime(declinedKey))
        assertEquals(now.toEpochMilli(), database.interventions().restrictionTime(INTERVENTION_COOLDOWN_KEY))
    }

    @Test fun policySuspensionIsTemporaryAndLegacyKeysRequireRegeneration() = runBlocking {
        val database = open()
        val repo = InterventionRepository(database, clock)
        val zone = ZoneOffset.UTC
        val tasks = RoomTaskRepository(database, clock)
        val task = tasks.create(TaskDetails("Candidate", estimatedMinutes = 30))
        val row = checkNotNull(repo.generateAssignment("paused", setOf(SupervisionTrigger.ExplicitRequest), zone))
        val accountability = AccountabilityRepository(database, clock)
        accountability.savePolicy(AccountabilityPolicy(temporarySuspensionUntil = now.plusSeconds(120)))
        assertEquals(ReconciliationState.Suppressed, repo.reconcile(zone).single().state)
        assertEquals(row, repo.find(row.id))
        accountability.savePolicy(AccountabilityPolicy())
        assertEquals(ReconciliationState.Ready, repo.reconcile(zone).single().state)
        repo.transition(row.id, InterventionStatus.Dismissed, now)
        database.interventions().insert(row.copy(id = "legacy", taskId = task, equivalenceKey = "old-opaque"))
        assertEquals(ReconciledIntervention("legacy", ReconciliationState.Superseded, AssignmentRejection.Obsolete),
            repo.reconcile(zone).single())
        assertEquals("old-opaque", repo.find("legacy")?.equivalenceKey)
        assertTrue(repo.reconcile(zone).isEmpty())
        assertNotNull(repo.generateAssignment("replacement", setOf(SupervisionTrigger.ExplicitRequest), zone))
    }

    @Test fun reconciliationAndAcceptanceSerializeAcrossHandles() = runBlocking {
        val database = open()
        val first = InterventionRepository(database, clock)
        first.assignment("race-reconcile")
        val other = TaskDatabase.open(context, name)
        try {
            race(first, InterventionRepository(other, clock)) { repo, id ->
                if (id == "request-0") repo.accept("race-reconcile")
                else repo.reconcile(ZoneOffset.UTC)
                Unit
            }
            assertEquals("Accepted", first.find("race-reconcile")?.status)
            val accountability = AccountabilityRepository(database, clock)
            val commitment = accountability.commitments.first().single()
            accountability.savePolicy(AccountabilityPolicy(assistanceEnabled = false))
            assertTrue(first.reconcile(ZoneOffset.UTC).isEmpty())
            assertEquals(commitment, accountability.commitments.first().single())
            assertEquals(commitment.id, first.accept("race-reconcile"))
            val afterExpiry = now.plusSeconds(601)
            first.transition("race-reconcile", InterventionStatus.Resolved, afterExpiry)
            assertEquals(commitment.id, InterventionRepository(database, Clock.fixed(afterExpiry, ZoneOffset.UTC))
                .accept("race-reconcile"))
        } finally {
            other.close()
        }
    }

    @Test fun reviewWindowRejectsTightBoundariesAndExpiresDelayedOffers() = runBlocking {
        val database = open()
        val zone = ZoneOffset.UTC
        val repo = InterventionRepository(database, clock)
        val plans = PlanningRepository(database, clock)
        RoomTaskRepository(database, clock).create(TaskDetails("Fixture", estimatedMinutes = 20))
        val triggers = setOf(SupervisionTrigger.ExplicitRequest)
        plans.save(PlanningSettings(workEnd = java.time.LocalTime.of(10, 4)))
        assertNull(repo.generateAssignment("tight", triggers, zone))
        plans.save(PlanningSettings())
        val offer = checkNotNull(repo.generateAssignment("offer", triggers, zone))
        val start = Instant.parse(JSONObject(offer.proposal!!).getString("start"))
        assertTrue(start >= now.plusSeconds(300))
        assertEquals(start.toEpochMilli(), offer.expires)
        val delayed = InterventionRepository(database, Clock.fixed(start.plusSeconds(10), zone))
        assertEquals(ReconciliationState.Expired, delayed.reconcile(zone).single().state)
        val replacement = checkNotNull(delayed.generateAssignment("later", triggers, zone))
        assertTrue(replacement.expires >= start.plusSeconds(310).toEpochMilli())
    }

    @Test fun reconciliationPreservesAcceptedPlanAndConflictingCommitment() = runBlocking {
        val database = open()
        val repo = InterventionRepository(database, clock)
        val zone = ZoneOffset.UTC
        val tasks = RoomTaskRepository(database, clock)
        val task = tasks.create(TaskDetails("Fixture", estimatedMinutes = 30))
        val planning = PlanningRepository(database, clock)
        val source = planning.propose(zone, tasks.observeTasks().first(), earliest = now.plusSeconds(600))
        planning.accept(source.id)
        assertNotNull(repo.generateAssignment("old-plan", setOf(SupervisionTrigger.ExplicitRequest), zone))
        val replacement = planning.propose(zone, tasks.observeTasks().first(), earliest = now.plusSeconds(600))
        planning.accept(replacement.id)
        assertEquals(ReconciledIntervention("old-plan", ReconciliationState.Superseded, AssignmentRejection.Obsolete),
            repo.reconcile(zone).single())
        val offer = checkNotNull(repo.generateAssignment("conflict", setOf(SupervisionTrigger.ExplicitRequest), zone))
        val payload = JSONObject(offer.proposal!!)
        val start = Instant.parse(payload.getString("start"))
        val end = Instant.parse(payload.getString("stoppingPoint"))
        val accountability = AccountabilityRepository(database, clock)
        val conflict = accountability.propose(OperationalCommitment("other", "other-task", null, "Fixed fixture",
            null, start, null, 30, end, CommitmentStatus.Proposed, CommitmentOrigin.Manual, now, null, now, null))
        val accepted = accountability.accept(conflict.id, zone = zone)
        assertEquals(ReconciledIntervention(offer.id, ReconciliationState.Superseded, AssignmentRejection.CommitmentConflict),
            repo.reconcile(zone).single())
        assertEquals(accepted, accountability.commitments.first().single())
        assertEquals("Accepted", database.planning().revision(replacement.id)?.state)
        assertEquals("Superseded", database.planning().revision(source.id)?.state)
        assertEquals(task, tasks.observeTasks().first().single().id)
    }
}
