package app.personalsupervisor.domain

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrategicDecisionSupportTest {
    private val utc = ZoneOffset.UTC
    private val now = Instant.parse("2026-12-14T10:00:00Z")
    private val daySettings = PlanningSettings(
        wake = LocalTime.of(7, 0),
        bedtime = LocalTime.of(23, 0),
        workStart = LocalTime.of(9, 0),
        workEnd = LocalTime.of(18, 0),
    )

    private fun task(
        id: String,
        title: String,
        importance: Int = 5,
        estimatedMinutes: Int? = 30,
        deadline: Instant? = null,
        status: TaskStatus = TaskStatus.Pending,
        createdAt: Instant = Instant.parse("2026-12-14T08:00:00Z"),
        description: String? = null,
        goalId: String? = null,
    ) = Task(
        id = id,
        details = TaskDetails(
            title = title,
            description = description,
            category = "Work",
            goalId = goalId,
            importance = importance,
            estimatedMinutes = estimatedMinutes,
            deadline = deadline,
        ),
        status = status,
        createdAt = createdAt,
        updatedAt = createdAt,
        completedAt = null,
    )

    @Test
    fun c02_returnsUpToThreeDistinctFeasibleOptionsWithStableTieBreaks() {
        val t1 = task("b-id", "Tie B", importance = 6, estimatedMinutes = 30, createdAt = Instant.parse("2026-12-14T08:00:00Z"))
        val t2 = task("a-id", "Tie A", importance = 6, estimatedMinutes = 30, createdAt = Instant.parse("2026-12-14T08:00:00Z"))
        val t3 = task("c-id", "High Priority", importance = 9, estimatedMinutes = 20, description = "Open draft")
        val t4 = task("d-id", "Low Priority", importance = 1, estimatedMinutes = 20)
        val t5 = task("e-id", "Mid Priority", importance = 4, estimatedMinutes = 20)

        val snap1 = deriveStrategicDecisionSupport(now, utc, listOf(t1, t2, t3, t4, t5), settings = daySettings)
        val snap2 = deriveStrategicDecisionSupport(now, utc, listOf(t5, t4, t2, t1, t3), settings = daySettings)

        assertEquals(DECISION_SUPPORT_VERSION, snap1.version)
        assertEquals(3, snap1.options.size)
        assertEquals(listOf("c-id", "a-id", "b-id"), snap1.options.map { it.taskId })
        assertEquals(snap1.options.map { it.taskId }, snap2.options.map { it.taskId })
        assertEquals("Open draft", snap1.options.first().smallestStep)
    }

    @Test
    fun c02_c03_unknownEstimateIsConditionalAndBlockedOrCapacityTasksAreExcluded() {
        val noEstimate = task("no-est", "Clarify scope", estimatedMinutes = null)
        val blocked = task("blocked", "Submit filing", estimatedMinutes = 20)
        val prereq = task("prereq", "Gather receipts", estimatedMinutes = 15, importance = 8)
        val deferred = task("def", "Deferred chore", status = TaskStatus.Deferred, estimatedMinutes = 15)
        val heavy = task("heavy", "Deep refactor", estimatedMinutes = 30)

        val meta = mapOf(
            "blocked" to TaskPlanning(prerequisites = setOf("prereq")),
            "heavy" to TaskPlanning(effort = 9),
        )
        val snap = deriveStrategicDecisionSupport(
            now = now,
            zone = utc,
            tasks = listOf(noEstimate, blocked, prereq, deferred, heavy),
            metadata = meta,
            settings = daySettings.copy(energy = 4),
        )

        assertEquals(listOf("prereq"), snap.options.map { it.taskId })
        assertEquals(listOf("no-est"), snap.conditionalOptions.map { it.taskId })
        assertEquals(setOf("blocked", "def", "heavy"), snap.excludedTasks.map { it.taskId }.toSet())
        assertEquals(4, snap.knownCapacity)

        val unknownCap = deriveStrategicDecisionSupport(now, utc, listOf(heavy), metadata = meta, settings = daySettings.copy(energy = null))
        assertNull(unknownCap.knownCapacity)
        assertEquals(listOf("heavy"), unknownCap.options.map { it.taskId })
    }

    @Test
    fun c03_c05_protectedRecoveryAndUnrelatedActiveTimerPreserved() {
        val protectedRest = Commitment(
            id = "rest-1",
            title = "Protected recovery",
            start = LocalTime.of(9, 30),
            end = LocalTime.of(18, 0),
            kind = BlockKind.Recovery,
        )
        val liveTimer = ActivityRecord(
            id = "act-1",
            details = ActivityDetails("Walking outside", "Recovery", "other-task", 20, null, Intention.Planned, null, null),
            start = now.minusSeconds(600).toEpochMilli(),
            end = null,
            actual = null,
            method = Recording.Timer,
            confidence = Confidence.Measured,
            active = true,
            deviceId = "dev-1",
            created = now.minusSeconds(600).toEpochMilli(),
            updated = now.minusSeconds(600).toEpochMilli(),
        )
        val snap = deriveStrategicDecisionSupport(
            now = now,
            zone = utc,
            tasks = listOf(task("t1", "Write memo", estimatedMinutes = 30)),
            settings = daySettings.copy(commitments = listOf(protectedRest)),
            active = liveTimer,
            acceptedPlanTitle = "Write memo",
            acceptedPlanTaskId = "t1",
        )

        assertTrue(snap.insideProtectedPeriod)
        assertEquals(0L, snap.availableMinutes)
        assertTrue(snap.options.isEmpty())
        assertNotNull(snap.neutralGuidance)
        assertNotNull(snap.authority.currentAction)
        assertNotNull(snap.authority.endorsedDecision)
        assertEquals(ActionRelationship.UnrelatedToEndorsed, snap.authority.currentAction!!.relationship)
    }

    @Test
    fun c07_greedyCounterexampleAndCompetingDeadlinesAreExposed() {
        // 60-minute window 10:00..11:00; Task A (45 min, high importance, 18:00 due) vs Task B (20 min, 10:30 due).
        val shortWindowSettings = daySettings.copy(workStart = LocalTime.of(9, 0), workEnd = LocalTime.of(11, 0))
        val taskA = task("task-a", "High-importance deck", importance = 10, estimatedMinutes = 45, deadline = Instant.parse("2026-12-14T18:00:00Z"))
        val taskB = task("task-b", "Urgent form", importance = 5, estimatedMinutes = 20, deadline = Instant.parse("2026-12-14T10:30:00Z"))

        val snap = deriveStrategicDecisionSupport(now, utc, listOf(taskA, taskB), settings = shortWindowSettings)
        assertEquals(60L, snap.availableMinutes)
        assertEquals(2, snap.options.size)
        assertNotNull(snap.competingDeadlineWarning)
        assertTrue(snap.competingDeadlineWarning!!.contains("Competing deadlines"))
    }

    @Test
    fun c03_emptyTasksProducesNeutralGuidance() {
        val snap = deriveStrategicDecisionSupport(now, utc, emptyList(), settings = daySettings)
        assertTrue(snap.options.isEmpty())
        assertTrue(snap.conditionalOptions.isEmpty())
        assertNotNull(snap.neutralGuidance)
    }

    @Test
    fun c03_dstSpringForwardComputesExactRealAvailableMinutes() {
        val prague = ZoneId.of("Europe/Prague")
        val dstNow = Instant.parse("2026-03-29T00:00:00Z") // 01:00 CET; 02:00 jumps to 03:00 CEST
        val dstSettings = PlanningSettings(
            wake = LocalTime.of(0, 30),
            bedtime = LocalTime.of(23, 0),
            workStart = LocalTime.of(1, 0),
            workEnd = LocalTime.of(4, 0),
        )
        val snap = deriveStrategicDecisionSupport(dstNow, prague, listOf(task("t-dst", "DST task", estimatedMinutes = 30)), settings = dstSettings)
        assertEquals(120L, snap.availableMinutes)
    }
}
