package app.personalsupervisor.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.domain.*
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountabilityInteractionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val zone = ZoneOffset.UTC
    private val settings = PlanningSettings()
    private val start = Instant.parse("2026-03-28T10:00:00Z")

    @Test
    fun acceptsModifiedTermsRespondsRevisesCompletesAndKeepsUnrelatedData() = runBlocking {
        withFixture { database, clock ->
            val tasks = RoomTaskRepository(database)
            val task = tasks.create(TaskDetails("Synthetic worksheet", estimatedMinutes = 45,
                deadline = start.plusSeconds(7200)))
            val activities = RoomActivityRepository(database, ActivityClock {
                Reading(clock.value.toEpochMilli(), 500, 7)
            }) { "fixture-device" }
            activities.start(ActivityDetails("Worksheet timer", "Education", task, 45, null,
                Intention.Planned, null, null), "timer")
            val repo = AccountabilityRepository(database, clock)
            val proposed = repo.propose(fixture("commit", task))
            assertEquals(proposed.id, repo.propose(proposed.copy(id = "duplicate")).id)
            val terms = CommitmentTerms(start, 35, start.plusSeconds(2100), "Solve three questions",
                listOf(start.plusSeconds(600), start.plusSeconds(900)))
            val accepted = repo.accept(proposed.id, terms, zone, settings)
            assertEquals(35, accepted.expectedDurationMinutes)
            assertEquals("Solve three questions", accepted.successCriteria)
            assertEquals(accepted, repo.accept(proposed.id, terms, zone, settings))
            assertEquals(2, repo.checkpoints(accepted.id).first().size)
            val started = repo.transition(accepted.id, CommitmentStatus.InProgress)
            assertEquals(CommitmentStatus.InProgress, started.status)
            val checkpoint = repo.checkpoints(accepted.id).first().first()
            clock.value = checkpoint.scheduled
            repo.snooze(checkpoint.id, 5, zone, settings)
            val snoozed = repo.checkpoints(accepted.id).first().single { it.id == checkpoint.id }
            assertEquals(CheckpointStatus.Snoozed, snoozed.derivedStatus(clock.value))
            clock.value = snoozed.scheduled
            assertEquals(CheckpointStatus.AwaitingResponse, snoozed.derivedStatus(clock.value))
            assertEquals(CheckpointStatus.Missed,
                snoozed.derivedStatus(clock.value.plusSeconds(snoozed.responseWindowMinutes * 60L)))
            val blocked = ProgressReport("blocked", started.id, snoozed.id, clock.value,
                ProgressExecutionStatus.Blocked, null, 20, ObstacleClassification.UnresolvedPrerequisite,
                null, "Synthetic prerequisite")
            assertEquals(blocked, repo.report(blocked))
            assertEquals(blocked, repo.report(blocked))
            assertTrue(runCatching { repo.report(blocked.copy(id = "different")) }.exceptionOrNull() is IllegalStateException)
            assertEquals(1, repo.reports(started.id).first().size)
            val followUp = repo.evaluate(started, null, false, emptyList(), 60, false)
            assertEquals(AccountabilityResponse.ResolvePrerequisite, followUp.response)
            val replacement = repo.revise(started.id, "replacement",
                CommitmentTerms(clock.value, 25, clock.value.plusSeconds(1800), "Finish worksheet"), zone, settings)
            assertEquals(CommitmentStatus.Superseded, repo.commitments.first().first { it.id == started.id }.status)
            assertEquals(CheckpointStatus.Cancelled, repo.checkpoints(started.id).first().single { it.id != snoozed.id }.status)
            assertEquals(blocked, repo.reports(started.id).first().single())
            repo.report(blocked.copy(id = "begin-revision", commitmentId = replacement.id, checkpointId = null,
                executionStatus = ProgressExecutionStatus.Started, obstacle = null, note = null))
            repo.report(blocked.copy(id = "done", commitmentId = replacement.id, checkpointId = null,
                executionStatus = ProgressExecutionStatus.Completed, obstacle = null, note = null))
            assertEquals(CommitmentStatus.Completed, repo.commitments.first().first { it.id == replacement.id }.status)
            assertEquals(start.plusSeconds(7200), tasks.observeTasks().first().single().details.deadline)
            assertEquals(TaskStatus.Pending, tasks.observeTasks().first().single().status)
            repo.deleteHistory()
            assertTrue(repo.commitments.first().isEmpty())
            assertTrue(repo.checkpoints.first().isEmpty())
            assertTrue(repo.reports(started.id).first().isEmpty())
            assertEquals(task, tasks.observeTasks().first().single().id)
            assertEquals("timer", activities.observe().first().single().id)
        }
    }

    @Test
    fun declineIsTerminalAndPolicyBlocksProtectedSnoozesAndPausedGeneration() = runBlocking {
        withFixture { database, clock ->
            val repo = AccountabilityRepository(database, clock)
            val declined = repo.propose(fixture("decline", "a"))
            assertEquals(CommitmentStatus.Declined, repo.transition(declined.id, CommitmentStatus.Declined).status)
            assertTrue(runCatching { repo.accept(declined.id, zone = zone) }.isFailure)
            val proposed = repo.propose(fixture("paused", "b"))
            repo.savePolicy(AccountabilityPolicy(assistanceEnabled = false))
            assertTrue(runCatching { repo.accept(proposed.id,
                CommitmentTerms(start, 45, null, null, listOf(start.plusSeconds(600))), zone, settings) }.isFailure)
            assertEquals(CommitmentStatus.Proposed, repo.commitments.first().first { it.id == proposed.id }.status)
            repo.accept(proposed.id, zone = zone)
            assertTrue(repo.checkpoints(proposed.id).first().isEmpty())
            repo.savePolicy(AccountabilityPolicy())
            val other = repo.propose(fixture("protected", "c"))
            repo.accept(other.id, CommitmentTerms(start, 45, null, null,
                listOf(start.plusSeconds(60))), zone, settings)
            val point = repo.checkpoints(other.id).first().single()
            clock.value = point.scheduled
            val protected = settings.copy(commitments = listOf(Commitment("rest", "Protected rest",
                LocalTime.of(10, 5), LocalTime.of(11, 0), BlockKind.Recovery)))
            assertTrue(runCatching { repo.snooze(point.id, 5, zone, protected) }.isFailure)
            repo.dismiss(point.id)
            assertEquals(CheckpointStatus.Cancelled, repo.checkpoints(other.id).first().single().status)
        }
    }

    @Test
    fun seedScreenshotsOnlyWhenExplicitlyRequestedOnDisposableEmulator(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("seed007b") == "true")
        assumeTrue(android.os.Build.FINGERPRINT.contains("generic") ||
            android.os.Build.MODEL.contains("sdk", ignoreCase = true))
        val db = TaskDatabase.open(context)
        try {
            val tasks = RoomTaskRepository(db)
            val now = Instant.now()
            val task = tasks.create(TaskDetails("Synthetic mathematics exercise",
                description = "Solve the next three problems", estimatedMinutes = 25,
                deadline = now.plusSeconds(7200)))
            val task2 = tasks.create(TaskDetails("Synthetic reading assignment", estimatedMinutes = 45))
            val localZone = ZoneId.systemDefault()
            val clock = Clock.fixed(now.minusSeconds(1200), localZone)
            val repo = AccountabilityRepository(db, clock)
            val started = fixture("screenshot-active", task).copy(objective = "Synthetic mathematics exercise",
                successCriteria = "Solve the next three problems", proposedStart = now.minusSeconds(1200),
                created = now.minusSeconds(1200), updated = now.minusSeconds(1200),
                targetCompletion = now.plusSeconds(3600))
            repo.propose(started)
            val permissive = AccountabilityPolicy(permittedStartHour = 0, permittedEndHour = 0,
                quietStartHour = 0, quietEndHour = 0)
            repo.savePolicy(permissive)
            val hours = PlanningSettings(wake = LocalTime.MIDNIGHT, bedtime = LocalTime.MAX)
            repo.accept(started.id, CommitmentTerms(now.minusSeconds(1200), 25, now.plusSeconds(3600),
                started.successCriteria, listOf(now.minusSeconds(60))), localZone, hours)
            repo.transition(started.id, CommitmentStatus.InProgress)
            repo.propose(fixture("screenshot-proposed", task2).copy(objective = "Synthetic reading assignment",
                proposedStart = now.plusSeconds(1800), targetCompletion = now.plusSeconds(5400),
                successCriteria = "Summarize two pages", created = now, updated = now))
        } finally {
            db.close()
        }
    }

    private fun fixture(id: String, task: String) = OperationalCommitment(id, task, null, "Objective $id",
        null, start, null, 45, null, CommitmentStatus.Proposed, CommitmentOrigin.Manual, start, null, start, null)

    private suspend fun withFixture(block: suspend (TaskDatabase, MutableClock) -> Unit) {
        val name = "accountability-007b-${UUID.randomUUID()}.db"
        val db = TaskDatabase.open(context, name)
        try { block(db, MutableClock(start)) }
        finally { db.close(); context.deleteDatabase(name) }
    }

    private class MutableClock(var value: Instant) : Clock() {
        override fun instant() = value
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(value, zone)
    }
}
