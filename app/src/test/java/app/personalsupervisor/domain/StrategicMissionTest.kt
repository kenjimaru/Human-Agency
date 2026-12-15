package app.personalsupervisor.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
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

    @Test
    fun missionDayIdentityPreservesOriginatingZoneAcrossMidnightDstAndTravelWithoutCarryover() {
        val berlin = ZoneId.of("Europe/Berlin")
        val tokyo = ZoneId.of("Asia/Tokyo")
        val beforeMidnight = Instant.parse("2026-03-28T22:55:00Z") // 2026-03-28 23:55 CET in Berlin
        val afterDstRollover = Instant.parse("2026-03-29T01:30:00Z") // 2026-03-29 03:30 CEST (spring-forward)

        val day1 = beforeMidnight.atZone(berlin).toLocalDate()
        val day2 = afterDstRollover.atZone(berlin).toLocalDate()
        assertEquals(LocalDate.of(2026, 3, 28), day1)
        assertEquals(LocalDate.of(2026, 3, 29), day2)

        val savedDay1 = DailyMission(
            id = "m-dst",
            localDate = day1,
            zoneId = berlin.id,
            intention = "Complete review before travel",
            createdAt = beforeMidnight,
            updatedAt = beforeMidnight,
        )
        val missions = listOf(savedDay1)

        // Next day after DST rollover has no silent carryover.
        assertNull(missions.firstOrNull { it.localDate == day2 })
        // Yesterday remains attributable to day1 with its originating zone intact even when viewed from Tokyo.
        val viewedInTokyo = afterDstRollover.atZone(tokyo).toLocalDate()
        assertEquals(LocalDate.of(2026, 3, 29), viewedInTokyo)
        assertNull(missions.firstOrNull { it.localDate == viewedInTokyo })
        assertEquals("Europe/Berlin", savedDay1.zoneId)
    }
}
