package app.personalsupervisor.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.domain.InterventionStatus
import java.time.Instant
import java.util.UUID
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
    private fun row(id: String) = InterventionRow(id, "InitialAssignment", "WorkingDayBegins", "task", null,
        "plan", """{"objective":"Synthetic"}""", "equivalence-$id", 1, now.toEpochMilli(),
        now.plusSeconds(3600).toEpochMilli(), "Proposed", null, null, null)

    @After fun cleanup() { db?.close(); context.deleteDatabase(name) }

    @Test fun persistenceTransitionsHistoryAndReopen() = runBlocking {
        var database = open()
        var repo = InterventionRepository(database)
        val unrelated = RoomTaskRepository(database).create(app.personalsupervisor.domain.TaskDetails("Fixture"))
        repo.insert(row("open"))
        assertEquals(row("open"), repo.find("open"))
        assertEquals(listOf("open"), repo.observeUnresolved().first().map { it.id })

        for (status in InterventionStatus.entries) {
            val id = "state-${status.name}"
            repo.insert(row(id))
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
        assertTrue(runCatching { repo.insert(row("bad").copy(status = "Accepted")) }.isFailure)
        assertTrue(runCatching { repo.insert(row("open")) }.isFailure)
        database.close()
        db = null
        database = open()
        repo = InterventionRepository(database)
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
}
