package app.personalsupervisor.domain

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class PlanningTest {
    private val now = Instant.parse("2026-03-28T09:00:00Z")
    private val zone = ZoneOffset.UTC
    private val planner = DailyPlanner(Clock.fixed(now, zone))
    private val settings = PlanningSettings(recreationMinutes = 0, buffer = 0)

    @Test
    fun urgentAssignmentBeatsAttractiveProjectAndRankingIsStable() {
        val project = task("project", 10, 90)
        val school = task("assignment", 8, 120, now.plusSeconds(3 * 3600))
        val first = planner.generate(zone, settings, listOf(project, school), emptyMap(), emptyList(), null)
        val second = planner.generate(zone, settings, listOf(school, project), emptyMap(), emptyList(), null)
        assertEquals(first, second)
        assertEquals("assignment", first.next.taskId)
        assertTrue(first.next.reason.contains("deadline slack"))
        assertEquals(first.next.window.end, first.checkpoint)
        val ties = planner.generate(zone, settings, listOf(task("z"), task("a")), emptyMap(), emptyList(), null)
        assertEquals(listOf("a", "z"), ties.alternatives.map { it.task.id })
    }

    @Test
    fun urgentWorkCannotDisplaceSleepRecoveryAndFixedCommitments() {
        val night = Instant.parse("2026-03-28T23:15:00Z")
        val plan = DailyPlanner(Clock.fixed(night, zone)).generate(zone, settings,
            listOf(task("urgent", due = night.plusSeconds(1200))), emptyMap(), emptyList(), null)
        assertEquals(BlockKind.Sleep, plan.next.kind)
        assertTrue(plan.issues.any { it.reason.contains("Insufficient") })
        val committed = settings.copy(commitments = listOf(
            Commitment("a", "Class", LocalTime.of(9, 0), LocalTime.of(10, 0), BlockKind.Commitment),
            Commitment("b", "Lunch", LocalTime.NOON, LocalTime.of(13, 0), BlockKind.Meal),
            Commitment("c", "Recovery", LocalTime.of(14, 0), LocalTime.of(15, 0), BlockKind.Recovery),
        ))
        val day = planner.generate(zone, committed, listOf(task("work", minutes = 400)),
            emptyMap(), emptyList(), null)
        assertEquals(BlockKind.Commitment, day.next.kind)
        val work = day.blocks.filter { it.kind == BlockKind.Work }
        val blocks = day.blocks.filter { it.kind in setOf(BlockKind.Recovery, BlockKind.Meal, BlockKind.Commitment) }
        assertTrue(work.all { item -> item.window.minutes <= 50 && blocks.none { item.window.intersect(it.window) != null } })
        assertTrue(day.issues.any { it.reason.contains("unscheduled") })
    }

    @Test
    fun recreationBudgetUsesUnionAndRecordedEffortDoesNotImplyProgress() {
        val record = activity(now.minusSeconds(1800), 30, "work")
        val another = record.copy(id = "another", start = record.start + 600_000, actual = 20 * 60_000L)
        val result = planner.generate(zone, settings.copy(recreationMinutes = 45),
            listOf(task("work", minutes = 60)), emptyMap(), listOf(another, record), null)
        assertEquals(30, result.recordedMinutes)
        assertEquals(30, result.recreationUsed)
        assertEquals(15, result.blocks.filter { it.kind == BlockKind.Recreation }.sumOf { it.window.minutes })
        assertEquals(60, result.alternatives.single().minutes)
        assertTrue(result.uncertainty.any { it.contains("uncertain") })
        assertTrue(result.next.reason.contains("30 min recorded"))
        assertTrue(result.uncertainty.any { it.contains("Energy is unknown") })
    }

    @Test
    fun blockedAndUnestimatedTasksExplainTheirAbsence() {
        val blocked = task("blocked", due = now.minusSeconds(1))
        val prerequisite = task("prerequisite", minutes = null)
        val metadata = mapOf(blocked.id to TaskPlanning(prerequisites = setOf(prerequisite.id)))
        val result = planner.generate(zone, settings, listOf(blocked, prerequisite), metadata, emptyList(), null)
        assertTrue(result.alternatives.isEmpty())
        assertTrue(result.issues.any { it.reason.contains("prerequisite") })
        assertTrue(result.issues.any { it.reason.contains("duration estimate") })
        assertTrue(result.issues.any { it.reason == "Overdue" })
        assertThrows(IllegalArgumentException::class.java) {
            validatePrerequisites(metadata + (prerequisite.id to TaskPlanning(prerequisites = setOf(blocked.id))))
        }
    }

    @Test
    fun overrideAndReplanningRespectNewConstraints() {
        val tasks = listOf(task("urgent", due = now.plusSeconds(7200)), task("alternative"))
        val before = planner.generate(zone, settings, tasks, emptyMap(), emptyList(), null)
        val after = planner.generate(zone, settings, tasks, emptyMap(), emptyList(), null,
            preferredTask = "alternative", earliest = now.plusSeconds(3600))
        assertEquals("urgent", before.next.taskId)
        assertEquals("alternative", after.next.taskId)
        assertEquals(now.plusSeconds(3600), after.next.window.start)
        val inactive = planner.generate(zone, settings.copy(paused = true), tasks, emptyMap(), emptyList(), null)
        assertEquals("Planning paused", inactive.next.title)
        assertTrue(inactive.blocks.none { it.kind == BlockKind.Work })
    }

    @Test
    fun shortLocalDayAndDatedOvernightCommitmentUseCalendarBoundaries() {
        val date = LocalDate.parse("2026-03-29")
        val prague = ZoneId.of("Europe/Prague")
        val commitment = Commitment("night", "Protected recovery", LocalTime.of(22, 0), LocalTime.of(8, 0),
            BlockKind.Recovery, date.minusDays(1))
        val result = planner.generate(prague, settings.copy(commitments = listOf(commitment)),
            listOf(task("work")), emptyMap(), emptyList(), null, day = date)
        val rest = result.blocks.single { it.kind == BlockKind.Recovery }
        assertEquals(420L, rest.window.minutes)
        assertEquals(date, rest.window.start.atZone(prague).toLocalDate())
    }

    @Test
    fun tomorrowPlanKeepsSleepAndRecommendsTheFirstWakingAction() {
        val tomorrow = now.atZone(zone).toLocalDate().plusDays(1)
        val result = planner.generate(zone, settings, listOf(task("assignment")),
            emptyMap(), emptyList(), null, day = tomorrow)
        assertEquals("assignment", result.next.taskId)
        assertTrue(result.blocks.any { it.kind == BlockKind.Sleep })
    }

    private fun task(id: String, importance: Int = 5, minutes: Int? = 40, due: Instant? = null) =
        Task(id, TaskDetails(id, importance = importance, estimatedMinutes = minutes, deadline = due),
            TaskStatus.Pending, now.minusSeconds(86400), now, null)

    private fun activity(start: Instant, minutes: Int, task: String) = ActivityRecord("fixture",
        ActivityDetails("Recreation fixture", "Entertainment and recreation", task, null, null,
            Intention.Planned, null, null), start.toEpochMilli(), start.plusSeconds(minutes * 60L).toEpochMilli(),
        minutes * 60_000L, Recording.Manual, Confidence.Estimated, false, "fixture", start.toEpochMilli(),
        start.toEpochMilli())
}
