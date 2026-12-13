package app.personalsupervisor.domain

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class WeeklyPlanningTest {
    @Test
    fun sevenSyntheticDaysKeepProtectedWindowsAndReportConflicts() {
        val zone = ZoneOffset.UTC
        val first = LocalDate.parse("2026-03-23")
        for (day in 0..6) {
            val date = first.plusDays(day.toLong())
            val now = date.atTime(9, 0).toInstant(zone)
            val planner = DailyPlanner(Clock.fixed(now, zone))
            val classTime = Commitment("class", "Class",
                LocalTime.of(10, 0), LocalTime.of(11, 0), BlockKind.Commitment)
            val settings = PlanningSettings(
                workEnd = if (day == 4) LocalTime.of(12, 0) else LocalTime.of(18, 0),
                recreationMinutes = if (day == 5) 120 else 45,
                commitments = listOf(classTime),
            )
            fun task(id: String, minutes: Int, due: Instant) = Task(
                id, TaskDetails(id, importance = 8, estimatedMinutes = minutes, deadline = due),
                TaskStatus.Pending, now.minusSeconds(86400), now, null,
            )
            val tasks = listOf(
                task("Academic", if (day == 6) 600 else 90, now.plusSeconds(5 * 3600)),
                task("Household", 45, now.plusSeconds(7 * 3600)),
            )
            val result = planner.generate(zone, settings, tasks, emptyMap(), emptyList(), null)
            val protected = result.blocks.filter {
                it.kind in setOf(BlockKind.Sleep, BlockKind.Commitment, BlockKind.Recovery)
            }
            val work = result.blocks.filter { it.kind == BlockKind.Work }
            assertTrue("day $day scheduled work in protected time",
                work.all { block -> protected.none { block.window.intersect(it.window) != null } })
            if (day == 6) assertTrue(result.issues.isNotEmpty())
            println("SYNTHETIC $date next=${result.next.title} " +
                "work=${work.sumOf { it.window.minutes }} " +
                "conflicts=${result.issues.joinToString { it.reason }}")
        }
    }
}

/** One continuous synthetic week. The owner, rather than elapsed activity, records completion. */
class ContinuousWeeklyPlanningTest {
    private val zone = java.time.ZoneId.of("Europe/Prague")
    private val monday = LocalDate.parse("2026-03-23")
    private val tasks = linkedMapOf<String, Task>()
    private val metadata = mutableMapOf<String, TaskPlanning>()
    private val activities = mutableListOf<ActivityRecord>()
    private val accepted = linkedMapOf<LocalDate, PlanResult>()
    private val recovery = Commitment("recovery", "Recovery", LocalTime.of(12, 0), LocalTime.of(13, 0),
        BlockKind.Recovery)
    private var settings = PlanningSettings(commitments = listOf(recovery))

    @Test
    fun simulatesChangesAndReplansThroughTheSameWeek() {
        add(0, "Academic", 100, at(2, 12))
        add(0, "Household", 30, at(0, 17))
        val mondayPlan = begin(0)
        assertTrue(mondayPlan.blocks.any { it.taskId == "Academic" })
        log("Household", at(0, 9), 30)
        complete("Household", at(0, 10))
        assertFalse(replan(0, at(0, 10), "household objective completed").alternatives.any { it.task.id == "Household" })

        add(1, "Competing assignment", 45, at(1, 10, 30))
        val tuesday = begin(1)
        assertEquals("Competing assignment", tuesday.next.taskId)
        log("Competing assignment", at(1, 9), 15)
        settings = settings.copy(commitments = listOf(recovery, Commitment("call", "Unexpected call",
            LocalTime.of(9, 15), LocalTime.of(10, 0), BlockKind.Commitment, date(1))))
        metadata["Competing assignment"] = TaskPlanning(remaining = 30)
        val interrupted = replan(1, at(1, 9, 15), "unexpected interruption and explicit remaining estimate")
        assertEquals("Unexpected call", interrupted.next.title)
        assertEquals(30, interrupted.alternatives.first { it.task.id == "Competing assignment" }.minutes)
        assertEquals(TaskStatus.Pending, tasks.getValue("Competing assignment").status)

        val wednesday = begin(2)
        assertTrue(wednesday.issues.any { it.task == "Competing assignment" && it.reason == "Overdue" })
        assertTrue(wednesday.alternatives.any { it.task.id == "Competing assignment" })
        log("Competing assignment", at(2, 9), 30, Confidence.Uncertain)
        assertTrue(replan(2, at(2, 10), "missed objective carried forward with uncertain effort")
            .uncertainty.any { it.contains("uncertain") })
        complete("Competing assignment", at(2, 10))

        add(3, "Missing estimate", null, at(5, 16))
        add(3, "Short errand", 20, at(3, 10))
        begin(3)
        settings = settings.copy(workEnd = LocalTime.of(10, 30), energy = 3)
        metadata["Academic"] = TaskPlanning(effort = 8)
        val reduced = replan(3, at(3, 9), "shorter working window and reported capacity")
        assertTrue(reduced.issues.any { it.task == "Academic" && it.reason.contains("energy") })
        assertTrue(reduced.issues.any { it.task == "Missing estimate" && it.reason.contains("estimate") })
        log("Short errand", at(3, 9), 20)
        complete("Short errand", at(3, 9, 20))

        settings = settings.copy(workEnd = LocalTime.of(18, 0), energy = null)
        begin(4)
        log("Recreation", at(4, 9), 85, Confidence.Estimated)
        val overBudget = replan(4, at(4, 11), "recorded recreation exceeds the 45-minute budget")
        assertEquals(85L, overBudget.recreationUsed)
        assertFalse(overBudget.blocks.any { it.kind == BlockKind.Recreation })
        assertTrue(overBudget.uncertainty.any { it.contains("Energy is unknown") })

        settings = settings.copy(workStart = LocalTime.of(11, 0), workEnd = LocalTime.of(15, 0))
        add(5, "Major objective", 120, at(6, 15))
        val saturday = begin(5, 11)
        assertTrue(saturday.blocks.any { it.taskId == "Major objective" })
        log("Major objective", at(5, 11), 25)
        complete("Major objective", at(5, 11, 25))
        val early = replan(5, at(5, 11, 25), "explicit early completion and irregular weekend hours")
        assertFalse(early.alternatives.any { it.task.id == "Major objective" })
        assertTrue(early.blocks.filter { it.kind == BlockKind.Work }.all { it.window.end <= at(5, 15) })
        log("Overnight activity", at(5, 23, 45), 30, Confidence.Estimated)
        assertEquals(40L, activities.allocation(date(5), zone).getValue("Education") / 60_000)

        add(6, "Infeasible workload", 600, at(6, 14))
        val sunday = begin(6, 11)
        assertEquals(15L, sunday.recordedMinutes)
        assertTrue(sunday.issues.any { it.task == "Infeasible workload" && it.reason.contains("unscheduled") })
        log("Infeasible workload", at(6, 11), 20)
        val final = replan(6, at(6, 11, 20), "oversized workload and overnight activity")
        assertEquals(35L, final.recordedMinutes)
        assertTrue(final.issues.any { it.reason.contains("Insufficient working time") })
        assertEquals(7, accepted.size)
    }

    @Test
    fun expiredSubMinuteCandidateDoesNotDelayAnotherFeasibleTask() {
        val now = at(0, 9)
        add(0, "Seconds left", 5, now.plusSeconds(30))
        add(0, "Fits now", 10, at(0, 11))
        val result = evaluate(now)
        assertEquals("Fits now", result.next.taskId)
        assertEquals(now, result.next.window.start)
        assertTrue(result.issues.any { it.task == "Seconds left" && it.reason.contains("unscheduled") })
    }

    @Test
    fun greedyRankingCanMissADeadlineThatAnExplicitAlternativeCanMeet() {
        settings = settings.copy(workEnd = LocalTime.of(10, 0), recreationMinutes = 0, buffer = 0)
        val now = at(0, 9)
        add(0, "High importance", 30, at(1, 17))
        add(0, "Short deadline", 10, at(0, 9, 35))
        tasks["High importance"] = tasks.getValue("High importance").let {
            it.copy(details = it.details.copy(importance = 10))
        }
        tasks["Short deadline"] = tasks.getValue("Short deadline").let {
            it.copy(details = it.details.copy(importance = 1))
        }
        val planner = DailyPlanner(Clock.fixed(now, zone))
        val automatic = planner.generate(zone, settings, tasks.values.toList(), emptyMap(), emptyList(), null)
        assertEquals("High importance", automatic.next.taskId)
        assertTrue(automatic.issues.any { it.task == "Short deadline" && it.reason.contains("unscheduled") })
        val override = planner.generate(zone, settings, tasks.values.toList(), emptyMap(), emptyList(), null,
            preferredTask = "Short deadline")
        assertEquals("Short deadline", override.next.taskId)
        assertTrue(override.issues.isEmpty())
    }

    private fun date(day: Int) = monday.plusDays(day.toLong())
    private fun at(day: Int, hour: Int, minute: Int = 0) = date(day).atTime(hour, minute).atZone(zone).toInstant()

    private fun add(day: Int, id: String, minutes: Int?, due: Instant) {
        tasks[id] = Task(id, TaskDetails(id, importance = 8, estimatedMinutes = minutes, deadline = due),
            TaskStatus.Pending, at(day, 8), at(day, 8), null)
    }

    private fun complete(id: String, time: Instant) {
        tasks[id] = tasks.getValue(id).copy(status = TaskStatus.Completed, completedAt = time, updatedAt = time)
    }

    private fun log(id: String, start: Instant, minutes: Int, confidence: Confidence = Confidence.Measured) {
        val from = start.toEpochMilli()
        val end = from + minutes * 60_000L
        val category = if (id == "Recreation") "Entertainment and recreation" else "Education"
        activities += ActivityRecord("fixture-${activities.size}",
            ActivityDetails(id, category, id.takeIf(tasks::containsKey), null, null, Intention.Planned, null, null),
            from, end, end - from, Recording.Manual, confidence, false, "synthetic", from, end)
    }

    private fun evaluate(instant: Instant): PlanResult {
        val day = instant.atZone(zone).toLocalDate()
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val recorded = activities.filter { it.end!! <= instant.toEpochMilli() }
        val today = recorded.filter { it.end!! > from && it.start < to && (it.actual ?: 0) > 0 }
        val result = DailyPlanner(Clock.fixed(instant, zone)).generate(zone, settings,
            tasks.values.toList(), metadata.toMap(), today, null, recent = recorded.takeLast(10))
        val protected = result.blocks.filter {
            it.kind in setOf(BlockKind.Sleep, BlockKind.Commitment, BlockKind.Recovery)
        }
        assertTrue(result.blocks.filter { it !in protected }.all { scheduled ->
            protected.none { scheduled.window.intersect(it.window) != null }
        })
        return result
    }

    private fun begin(day: Int, hour: Int = 9): PlanResult =
        evaluate(at(day, hour)).also { plan ->
            accepted[date(day)] = plan
            trace("accepted fixture", plan)
        }

    private fun replan(day: Int, now: Instant, reason: String): PlanResult {
        val previous = accepted.toMap()
        val proposal = evaluate(now)
        assertEquals(date(day), proposal.date)
        assertEquals(previous, accepted)
        assertNotSame(previous.getValue(date(day)), proposal)
        trace(reason, proposal)
        return proposal
    }

    private fun trace(reason: String, plan: PlanResult) {
        val work = plan.blocks.filter { it.kind == BlockKind.Work }
            .groupBy { it.title }.mapValues { (_, blocks) -> blocks.sumOf { it.window.minutes } }
        println("${plan.date} ${plan.evaluated.atZone(zone).toLocalTime()} $reason " +
            "next=${plan.next.title} work=$work recorded=${plan.recordedMinutes} issues=${plan.issues}")
    }
}
