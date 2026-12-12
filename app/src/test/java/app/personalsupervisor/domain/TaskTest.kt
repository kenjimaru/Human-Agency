package app.personalsupervisor.domain

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskTest {
    private val now = Instant.parse("2026-12-13T00:15:00Z")

    @Test
    fun rejectsInvalidInputAndPreservesZeroDuration() {
        assertThrows(IllegalArgumentException::class.java) { TaskDetails("   ") }
        assertThrows(IllegalArgumentException::class.java) { TaskDetails("Practice", importance = 11) }
        assertThrows(IllegalArgumentException::class.java) { TaskDetails("Practice", importance = -1) }
        assertThrows(IllegalArgumentException::class.java) { TaskDetails("Practice", estimatedMinutes = -1) }
        assertEquals(0, TaskDetails("Practice", estimatedMinutes = 0).estimatedMinutes)
        assertNull(TaskDetails("Practice").estimatedMinutes)
    }

    @Test
    fun overdueIsDerivedForActiveTasksWithPastDeadlines() {
        assertTrue(task("past", now.minusSeconds(1)).isOverdue(now))
        assertFalse(task("due", now).isOverdue(now))
        assertFalse(task("future", now.plusSeconds(1)).isOverdue(now))
        assertFalse(task("unscheduled", null).isOverdue(now))
        assertTrue(task("deferred", now.minusSeconds(1)).withStatus(TaskStatus.Deferred, now).isOverdue(now))
        assertFalse(task("done", now.minusSeconds(1)).withStatus(TaskStatus.Completed, now).isOverdue(now))
        assertFalse(task("cancelled", now.minusSeconds(1)).withStatus(TaskStatus.Cancelled, now).isOverdue(now))
    }

    @Test
    fun completionUsesLocalCalendarDateAndReopeningClearsTimestamp() {
        val completed = task("completed", null).withStatus(TaskStatus.Completed, now.minusSeconds(1800))
        val tasks = listOf(completed, task("pending", now.plusSeconds(60)), task("past", now.minusSeconds(1)))
        val local = tasks.summarize(now, ZoneId.of("Europe/Prague"))
        assertEquals(1, local.completedToday)
        assertEquals(0, tasks.summarize(now, ZoneId.of("UTC")).completedToday)
        assertEquals(2, local.pendingCount)
        assertEquals(listOf("pending"), local.upcoming.map { it.id })
        assertEquals(listOf("past"), local.overdue.map { it.id })
        assertEquals(completed, completed.withStatus(TaskStatus.Completed, now))
        assertNull(completed.withStatus(TaskStatus.InProgress, now).completedAt)
    }

    @Test
    fun filtersByStatusAndSortsByDeadlineOrImportance() {
        val tasks = listOf(
            task("late", now.plusSeconds(60), 8),
            task("early", now, 2),
            task("none", null, 10),
            task("done", now, 5).withStatus(TaskStatus.Completed, now),
        )
        assertEquals(listOf("early", "late", "none"),
            tasks.forDisplay(TaskStatus.Pending, TaskSort.Deadline).map { it.id })
        assertEquals(listOf("none", "late", "done", "early"),
            tasks.forDisplay(null, TaskSort.Importance).map { it.id })
        assertEquals(listOf("done"), tasks.forDisplay(TaskStatus.Completed, TaskSort.Deadline).map { it.id })
    }

    @Test
    fun rejectsSpringGapAndChoosesEarlierFallOccurrence() {
        val prague = ZoneId.of("Europe/Prague")
        assertNull(LocalDateTime.parse("2026-03-29T02:30:00").resolveDeadline(prague))
        val deadline = LocalDateTime.parse("2026-10-25T02:30:00").resolveDeadline(prague)
        assertEquals(Instant.parse("2026-10-25T00:30:00Z"), deadline)
        assertEquals(LocalDateTime.parse("2026-10-24T20:30:00"),
            deadline?.atZone(ZoneId.of("America/New_York"))?.toLocalDateTime())
    }

    private fun task(id: String, deadline: Instant?, importance: Int = 0) = Task(
        id, TaskDetails(id, importance = importance, deadline = deadline),
        TaskStatus.Pending, now.minusSeconds(3600), now.minusSeconds(3600), null,
    )
}
