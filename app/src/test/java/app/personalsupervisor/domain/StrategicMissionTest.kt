package app.personalsupervisor.domain

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrategicMissionTest {
    private val now = Instant.parse("2026-12-15T09:00:00Z")
    private val today = LocalDate.of(2026, 12, 15)

    private fun task(id: String, status: TaskStatus = TaskStatus.Pending) = Task(
        id = id,
        details = TaskDetails("Synthetic task $id", estimatedMinutes = 20),
        status = status,
        createdAt = now,
        updatedAt = now,
        completedAt = now.takeIf { status == TaskStatus.Completed },
    )

    private fun objective(id: String, status: ObjectiveStatus = ObjectiveStatus.Active) = StrategicObjective(
        id = id,
        label = "Synthetic objective $id",
        status = status,
        revision = 1,
        createdAt = now,
        updatedAt = now,
    )

    @Test
    fun resolveMissionLinksDetectsHealthyMissingAndInactiveTargets() {
        val activeObj = objective("o1", ObjectiveStatus.Active)
        val archivedObj = objective("o2", ObjectiveStatus.Archived)
        val activeTask = task("t1", TaskStatus.Pending)
        val doneTask = task("t2", TaskStatus.Completed)

        val healthy = DailyMission(
            id = "m1", localDate = today, zoneId = "UTC", intention = "Finish draft",
            objectiveId = "o1", taskId = "t1", createdAt = now, updatedAt = now,
        )
        val h1 = resolveMissionLinks(healthy, listOf(activeObj, archivedObj), listOf(activeTask, doneTask))
        assertFalse(h1.hasWarning)

        val missing = healthy.copy(objectiveId = "deleted-obj", taskId = "deleted-task")
        val h2 = resolveMissionLinks(missing, listOf(activeObj), listOf(activeTask))
        assertTrue(h2.hasWarning)
        assertTrue(h2.objectiveMissing)
        assertTrue(h2.taskMissing)
        assertNull(h2.objective)
        assertNull(h2.task)

        val inactive = healthy.copy(objectiveId = "o2", taskId = "t2")
        val h3 = resolveMissionLinks(inactive, listOf(activeObj, archivedObj), listOf(activeTask, doneTask))
        assertTrue(h3.hasWarning)
        assertTrue(h3.objectiveInactive)
        assertTrue(h3.taskUnavailable)
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankMissionIntentionIsRejected() {
        DailyMission(
            id = "m1", localDate = today, zoneId = "UTC", intention = "   ",
            createdAt = now, updatedAt = now,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankObjectiveLabelIsRejected() {
        StrategicObjective(id = "o1", label = "   ", createdAt = now, updatedAt = now)
    }
}
