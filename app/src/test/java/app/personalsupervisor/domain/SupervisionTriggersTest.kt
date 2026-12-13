package app.personalsupervisor.domain

import app.personalsupervisor.platform.supervisionNotificationContent
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class SupervisionTriggersTest {
    private val zone = ZoneOffset.UTC
    private val now = Instant.parse("2026-03-28T10:00:00Z")
    private val settings = PlanningSettings(workStart = LocalTime.of(8, 0), workEnd = LocalTime.of(18, 0))

    private fun task(
        id: String = "t1",
        title: String = "Synthetic task",
        status: TaskStatus = TaskStatus.Pending,
        deadline: Instant? = null,
    ) = Task(id, TaskDetails(title, estimatedMinutes = 30, deadline = deadline), status, now, now, null)

    private fun workBlock(taskId: String = "t1", start: Instant = now.plusSeconds(300), minutes: Long = 30) =
        PlanBlock("Planned work", Window(start, start.plusSeconds(minutes * 60)), BlockKind.Work, taskId, "Ranked")

    private fun baseInput(
        tasks: List<Task> = listOf(task()),
        blocks: List<PlanBlock> = listOf(workBlock()),
        availableMinutes: Int = 120,
        openCommitments: List<OperationalCommitment> = emptyList(),
        recentlyCompletedCommitment: Boolean = false,
        openCheckpoints: List<ProgressCheckpoint> = emptyList(),
        activeActivity: ActivityRecord? = null,
        activeElapsedMillis: Long? = null,
        acceptedPlanStale: Boolean = false,
        acceptedPlanUnreadable: Boolean = false,
        reportedObstacle: ObstacleClassification? = null,
        immediateConflict: Boolean = false,
        hasWorkedToday: Boolean = false,
    ) = TriggerDerivationInput(
        now = now,
        zone = zone,
        settings = settings,
        availableMinutes = availableMinutes,
        plannerBlocks = blocks,
        tasks = tasks,
        blockedTaskIds = emptySet(),
        openCommitments = openCommitments,
        recentlyCompletedCommitment = recentlyCompletedCommitment,
        openCheckpoints = openCheckpoints,
        activeActivity = activeActivity,
        activeElapsedMillis = activeElapsedMillis,
        acceptedPlanStale = acceptedPlanStale,
        acceptedPlanUnreadable = acceptedPlanUnreadable,
        reportedObstacle = reportedObstacle,
        immediateConflict = immediateConflict,
        hasWorkedToday = hasWorkedToday,
    )

    @Test
    fun derivesUpcomingPlannedWorkAndAvailableWorkingTimeTriggers() {
        val initial = selectSupervisionTriggers(baseInput(hasWorkedToday = false))
        assertTrue(SupervisionTrigger.WorkingDayBegins in initial)
        assertFalse(SupervisionTrigger.ActivityOverrun in initial)
        assertFalse(SupervisionTrigger.ReportedObstacle in initial)

        val afterWork = selectSupervisionTriggers(baseInput(hasWorkedToday = true))
        assertTrue(SupervisionTrigger.NoActiveCommitment in afterWork)
        assertFalse(SupervisionTrigger.WorkingDayBegins in afterWork)

        val afterCompletion = selectSupervisionTriggers(baseInput(recentlyCompletedCommitment = true, hasWorkedToday = true))
        assertTrue(SupervisionTrigger.CommitmentCompleted in afterCompletion)
    }

    @Test
    fun derivesOverrunMissedCheckpointObstacleDeadlineAndPlanDisruptionTriggers() {
        val active = ActivityRecord(
            id = "act-1",
            details = ActivityDetails("Synthetic work", "Education", "t1", 30, null, Intention.Planned, null, null),
            start = now.minusSeconds(35 * 60).toEpochMilli(),
            end = null,
            actual = null,
            method = Recording.Timer,
            confidence = Confidence.Measured,
            active = true,
            deviceId = "inst",
            created = now.minusSeconds(35 * 60).toEpochMilli(),
            updated = now.minusSeconds(35 * 60).toEpochMilli(),
        )
        val overrun = selectSupervisionTriggers(baseInput(
            activeActivity = active,
            activeElapsedMillis = 31 * 60_000L,
        ))
        assertTrue(SupervisionTrigger.ActivityOverrun in overrun)
        assertFalse(SupervisionTrigger.WorkingDayBegins in overrun)

        val missedCheckpoint = ProgressCheckpoint(
            id = "cp-1",
            commitmentId = "c-1",
            scheduled = now.minusSeconds(3600),
            purpose = CheckpointPurpose.IntermediateProgress,
            expectedReportType = ProgressExecutionStatus.Progressing,
            responseWindowMinutes = 30,
            status = CheckpointStatus.Scheduled,
            created = now.minusSeconds(7200),
            resolved = null,
            reportId = null,
        )
        val missed = selectSupervisionTriggers(baseInput(openCheckpoints = listOf(missedCheckpoint)))
        assertTrue(SupervisionTrigger.MissedCheckpoint in missed)

        val obstacle = selectSupervisionTriggers(baseInput(reportedObstacle = ObstacleClassification.DifficultyInitiating))
        assertTrue(SupervisionTrigger.ReportedObstacle in obstacle)

        val stale = selectSupervisionTriggers(baseInput(acceptedPlanStale = true))
        assertTrue(SupervisionTrigger.StaleOrInfeasiblePlan in stale)

        val conflict = selectSupervisionTriggers(baseInput(immediateConflict = true))
        assertTrue(SupervisionTrigger.ChangedAvailability in conflict)

        val approaching = selectSupervisionTriggers(baseInput(
            tasks = listOf(task(deadline = now.plusSeconds(60 * 60))),
        ))
        assertTrue(SupervisionTrigger.ApproachingDeadline in approaching)

        val distant = selectSupervisionTriggers(baseInput(
            tasks = listOf(task(deadline = now.plusSeconds(6 * 3600))),
        ))
        assertFalse(SupervisionTrigger.ApproachingDeadline in distant)
    }

    @Test
    fun missingActivityRecordsNeverInferDistractionOrObstacle() {
        val triggers = selectSupervisionTriggers(baseInput(
            tasks = emptyList(),
            blocks = emptyList(),
            activeActivity = null,
            activeElapsedMillis = null,
            hasWorkedToday = false,
        ))
        assertTrue(triggers.isEmpty())
    }

    @Test
    fun minimumProposalReviewWindowEnforcesFiveMinutes() {
        assertFalse(hasSufficientReviewWindow(now, now.plusSeconds(299)))
        assertTrue(hasSufficientReviewWindow(now, now.plusSeconds(300)))
        assertTrue(hasSufficientReviewWindow(now, now.plusSeconds(600)))
    }

    @Test
    fun nextEvaluationTimeSelectsEarliestFutureBoundary() {
        val policy = SupervisionPolicy(cooldownMinutes = 60)
        val next = nextSupervisionEvaluationTime(
            now = now,
            zone = zone,
            settings = settings,
            policy = policy,
            openCommitments = emptyList(),
            openCheckpoints = emptyList(),
            activeActivity = null,
            activeTimingCertain = true,
            plannedBlocks = listOf(workBlock(start = now.plusSeconds(1800))),
            snoozeWakeTimes = listOf(now.plusSeconds(600)),
            expirationTimes = listOf(now.plusSeconds(900)),
            lastIntervention = now.minusSeconds(1800),
        )
        assertEquals(now.plusSeconds(600), next)
    }

    @Test
    fun notificationContentIsPrivacyPreservingAndProportionate() {
        val sensitiveWords = listOf("worksheet", "chemistry", "secret", "medical", "note")
        for (type in InterventionType.entries) {
            val urgency = interventionUrgency(type)
            val (title, text) = supervisionNotificationContent(type, urgency)
            assertTrue(title.isNotBlank())
            assertTrue(text.isNotBlank())
            for (word in sensitiveWords) {
                assertFalse(title.contains(word, ignoreCase = true))
                assertFalse(text.contains(word, ignoreCase = true))
            }
        }
        assertEquals(SupervisionUrgency.Routine, interventionUrgency(InterventionType.InitialAssignment))
        assertEquals(SupervisionUrgency.TimeSensitive, interventionUrgency(InterventionType.PriorityReview))
        assertEquals(SupervisionUrgency.TimeSensitive, interventionUrgency(InterventionType.DurationReview))
    }
}
