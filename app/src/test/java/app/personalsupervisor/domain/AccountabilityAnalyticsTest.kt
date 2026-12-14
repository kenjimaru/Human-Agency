package app.personalsupervisor.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class AccountabilityAnalyticsTest {
    private val utc = ZoneOffset.UTC
    private val evaluatedAt = Instant.parse("2026-03-29T15:00:00Z")
    private val range = AnalyticsDateRange(
        startDate = LocalDate.of(2026, 3, 23),
        endDate = LocalDate.of(2026, 3, 29),
        zone = utc,
        evaluatedAt = evaluatedAt,
    )

    private fun commitment(
        id: String,
        status: CommitmentStatus,
        start: Instant,
        target: Instant? = start.plusSeconds(3600),
        completed: Instant? = null,
        taskId: String? = "task-$id",
        expectedMinutes: Int? = 60,
    ) = OperationalCommitment(
        id = id,
        taskId = taskId,
        planRevisionId = null,
        objective = "Objective $id",
        successCriteria = null,
        proposedStart = start,
        acceptedStart = if (status == CommitmentStatus.Proposed) null else start,
        expectedDurationMinutes = expectedMinutes,
        targetCompletion = target,
        status = status,
        origin = CommitmentOrigin.Manual,
        created = start.minusSeconds(300),
        accepted = if (status == CommitmentStatus.Proposed) null else start.minusSeconds(120),
        updated = completed ?: start,
        completed = completed,
    )

    @Test
    fun commitmentOutcomesDenominatorsOnTimeAndDelaysAreExact() {
        val t1 = Instant.parse("2026-03-28T09:00:00Z")
        val t2 = Instant.parse("2026-03-28T11:00:00Z")
        val t3 = Instant.parse("2026-03-28T13:00:00Z")
        val t4 = Instant.parse("2026-03-29T10:00:00Z") // open & overdue (target 11:00 < 15:00)
        val t5 = Instant.parse("2026-03-29T16:00:00Z") // open & not overdue

        val commitments = listOf(
            // Completed on time (completed 09:50 <= target 10:00)
            commitment("c1", CommitmentStatus.Completed, t1, t1.plusSeconds(3600), t1.plusSeconds(3000)),
            // Completed late (completed 12:15 > target 12:00)
            commitment("c2", CommitmentStatus.Completed, t2, t2.plusSeconds(3600), t2.plusSeconds(4500)),
            // Cancelled (finalized non-completion)
            commitment("c3", CommitmentStatus.Cancelled, t3),
            // Open overdue (must NOT be in completion denominator!)
            commitment("c4", CommitmentStatus.InProgress, t4, t4.plusSeconds(3600)),
            // Open not overdue (must NOT be in completion denominator!)
            commitment("c5", CommitmentStatus.Accepted, t5, t5.plusSeconds(3600)),
            // Proposed (not accepted)
            commitment("c6", CommitmentStatus.Proposed, t1),
        )
        // Recorded activity for c1 starting 5 min late (09:05) and ending at completion (09:50) = 45 min (planned 60 -> delta -15)
        val activities = listOf(
            ActivityRecord(
                id = "a1",
                details = ActivityDetails("Work c1", "Education", "task-c1", 60, null, Intention.Planned, null, null),
                start = t1.plusSeconds(300).toEpochMilli(),
                end = t1.plusSeconds(3000).toEpochMilli(),
                actual = 45 * 60_000L,
                method = Recording.Timer,
                confidence = Confidence.Measured,
                active = false,
                deviceId = "d1",
                created = t1.toEpochMilli(),
                updated = t1.plusSeconds(3000).toEpochMilli(),
            ),
        )

        val report = AccountabilityAnalyticsEngine.compute(
            range,
            AnalyticsDataset(commitments = commitments, activities = activities),
        )
        val c = report.commitments
        assertEquals(5, c.acceptedCount)
        assertEquals(2, c.completedCount)
        assertEquals(1, c.cancelledCount)
        assertEquals(0, c.supersededCount)
        assertEquals(2, c.outstandingCount)
        assertEquals(1, c.overdueCount)
        // Denominator = 2 completed + 1 cancelled = 3 (excludes 2 open!)
        assertEquals(2, c.completionRate.numerator)
        assertEquals(3, c.completionRate.denominator)
        assertEquals(66.666, c.completionRate.percentage!!, 0.01)
        // On-time = 1 / 2 = 50%
        assertEquals(1, c.onTimeCompletedCount)
        assertEquals(1, c.lateCompletedCount)
        assertEquals(50.0, c.onTimeCompletionRate.percentage!!, 0.01)
        // Start delay: 1 sample, 5 min
        assertEquals(1, c.startDelay.sampleCount)
        assertEquals(5.0, c.startDelay.averageMinutes!!, 0.01)
        assertEquals(5L, c.startDelay.maxMinutes)
        // Planned vs actual: c1 planned 60, actual 45 (delta -15)
        assertEquals(1, c.plannedVsActual.comparableCount)
        assertEquals(60L, c.plannedVsActual.totalPlannedMinutes)
        assertEquals(45L, c.plannedVsActual.totalActualMinutes)
        assertEquals(-15.0, c.plannedVsActual.averageDeltaMinutes!!, 0.01)
    }

    @Test
    fun progressCheckpointsAndReportingComplianceClassifyCorrectly() {
        val t1 = Instant.parse("2026-03-28T10:00:00Z")
        val t2 = Instant.parse("2026-03-28T12:00:00Z")
        val t3 = Instant.parse("2026-03-28T14:00:00Z")
        val t4 = Instant.parse("2026-03-28T16:00:00Z")
        val t5 = Instant.parse("2026-03-29T17:00:00Z") // not yet due at 15:00

        val checkpoints = listOf(
            // Responded on time (10 min after scheduled, window 30 min)
            ProgressCheckpoint("cp1", "c1", t1, CheckpointPurpose.IntermediateProgress, ProgressExecutionStatus.Progressing, 30, CheckpointStatus.Responded, t1, t1.plusSeconds(600), "r1"),
            // Responded late (40 min after scheduled, window 30 min)
            ProgressCheckpoint("cp2", "c1", t2, CheckpointPurpose.IntermediateProgress, ProgressExecutionStatus.Progressing, 30, CheckpointStatus.Responded, t2, t2.plusSeconds(2400), "r2"),
            // Missed (scheduled 14:00 yesterday, window 30 min -> Missed at 2026-03-29T15:00)
            ProgressCheckpoint("cp3", "c1", t3, CheckpointPurpose.IntermediateProgress, ProgressExecutionStatus.Progressing, 30, CheckpointStatus.Scheduled, t3, null, null),
            // Cancelled (must NOT count as missed!)
            ProgressCheckpoint("cp4", "c1", t4, CheckpointPurpose.IntermediateProgress, ProgressExecutionStatus.Progressing, 30, CheckpointStatus.Cancelled, t4, t4, null),
            // Not yet due (scheduled 17:00 > 15:00 -> must NOT count as missed!)
            ProgressCheckpoint("cp5", "c1", t5, CheckpointPurpose.IntermediateProgress, ProgressExecutionStatus.Progressing, 30, CheckpointStatus.Scheduled, t5, null, null),
        )
        val reports = listOf(
            ProgressReport("r1", "c1", "cp1", t1.plusSeconds(600), ProgressExecutionStatus.Progressing, 50, 30, null, null, null),
            ProgressReport("r2", "c1", "cp2", t2.plusSeconds(2400), ProgressExecutionStatus.Blocked, 60, 20, ObstacleClassification.UnexpectedInterruption, null, null),
        )

        val report = AccountabilityAnalyticsEngine.compute(
            range,
            AnalyticsDataset(checkpoints = checkpoints, reports = reports),
        )
        val r = report.reporting
        assertEquals(5, r.scheduledCheckpointsCount)
        assertEquals(2, r.submittedReportsCount)
        assertEquals(2, r.respondedCount)
        assertEquals(1, r.onTimeResponsesCount)
        assertEquals(1, r.lateResponsesCount)
        assertEquals(1, r.missedCount)
        assertEquals(1, r.cancelledCount)
        assertEquals(1, r.openOrNotYetDueCount)
        // Compliance = 2 responded / (2 responded + 1 missed) = 66.67%
        assertEquals(2, r.complianceRate.numerator)
        assertEquals(3, r.complianceRate.denominator)
        assertEquals(66.666, r.complianceRate.percentage!!, 0.01)
        // Response delay: (10 + 40) / 2 = 25 min, max 40 min
        assertEquals(2, r.responseDelay.sampleCount)
        assertEquals(25.0, r.responseDelay.averageMinutes!!, 0.01)
        assertEquals(40L, r.responseDelay.maxMinutes)
        assertEquals(mapOf(ObstacleClassification.UnexpectedInterruption to 1), r.obstacles)
    }

    @Test
    fun supervisionOutcomesSeparateUnsolicitedAndOwnerRequestedAndFlagDeletedHistory() {
        val t = Instant.parse("2026-03-28T10:00:00Z")
        val interventions = listOf(
            InterventionSnapshotRecord("i1", InterventionType.InitialAssignment, SupervisionTrigger.WorkingDayBegins, t, t.plusSeconds(600), InterventionStatus.Accepted, null, null, "intervention:i1"),
            InterventionSnapshotRecord("i2", InterventionType.NextAssignment, SupervisionTrigger.NoActiveCommitment, t.plusSeconds(60), t.plusSeconds(660), InterventionStatus.Declined, null, t.plusSeconds(120), null),
            InterventionSnapshotRecord("i3", InterventionType.NextAssignment, SupervisionTrigger.NoActiveCommitment, t.plusSeconds(120), t.plusSeconds(720), InterventionStatus.Expired, null, t.plusSeconds(720), null),
            InterventionSnapshotRecord("i4", InterventionType.InitialAssignment, SupervisionTrigger.ExplicitRequest, t.plusSeconds(180), t.plusSeconds(780), InterventionStatus.Accepted, null, null, "intervention:i4"),
            InterventionSnapshotRecord("i5", InterventionType.NextAssignment, SupervisionTrigger.ExplicitRequest, t.plusSeconds(240), t.plusSeconds(840), InterventionStatus.Snoozed, t.plusSeconds(300), null, null),
        )
        val report = AccountabilityAnalyticsEngine.compute(
            range,
            AnalyticsDataset(interventions = interventions, retainedSupervisionNotificationCount = 2, retainedReminderPostedCount = 4),
        )
        val s = report.supervision
        assertEquals(5, s.all.generatedCount)
        assertEquals(3, s.unsolicited.generatedCount)
        assertEquals(2, s.ownerRequested.generatedCount)
        // Unsolicited acceptance = 1 / 3 (i1 accepted, i2 declined, i3 expired)
        assertEquals(1, s.unsolicited.acceptanceRate.numerator)
        assertEquals(3, s.unsolicited.acceptanceRate.denominator)
        // Owner-requested acceptance = 1 / 1 (i4 accepted; i5 still open/snoozed excluded!)
        assertEquals(1, s.ownerRequested.acceptanceRate.numerator)
        assertEquals(1, s.ownerRequested.acceptanceRate.denominator)
        assertEquals(1, s.ownerRequested.snoozedCount)
        assertEquals(2, s.retainedSupervisionNotificationCount)
        assertEquals(4, s.retainedReminderPostedCount)
        assertFalse(s.historyMayBeIncomplete)

        // Deleted history safeguard: decline restrictions exist but 0 declined rows in history.
        val deletedReport = AccountabilityAnalyticsEngine.compute(
            range,
            AnalyticsDataset(interventions = emptyList(), retainedDeclineRestrictionCount = 3),
        )
        assertTrue(deletedReport.supervision.historyMayBeIncomplete)
        assertEquals(EvidenceState.ZeroObservations, deletedReport.supervision.all.acceptanceRate.state)
    }

    @Test
    fun overlappingActivitiesPreserveConfidenceAndDoNotDoubleCount() {
        val base = Instant.parse("2026-03-28T10:00:00Z")
        val a1 = ActivityRecord(
            id = "a1",
            details = ActivityDetails("Study", "Education", null, 60, null, Intention.Planned, null, null),
            start = base.toEpochMilli(),
            end = base.plusSeconds(3600).toEpochMilli(),
            actual = 60 * 60_000L,
            method = Recording.Timer,
            confidence = Confidence.Measured,
            active = false,
            deviceId = "d1",
            created = base.toEpochMilli(),
            updated = base.plusSeconds(3600).toEpochMilli(),
        )
        // Overlaps a1 from 10:30 to 11:00 (30 min overlap) and extends 11:00 to 11:30 (30 min non-overlap).
        val a2 = ActivityRecord(
            id = "a2",
            details = ActivityDetails("Notes", "Education", null, 45, null, Intention.Unplanned, null, null),
            start = base.plusSeconds(1800).toEpochMilli(),
            end = base.plusSeconds(5400).toEpochMilli(),
            actual = 60 * 60_000L,
            method = Recording.Manual,
            confidence = Confidence.Uncertain,
            active = false,
            deviceId = "d1",
            created = base.plusSeconds(1800).toEpochMilli(),
            updated = base.plusSeconds(5400).toEpochMilli(),
        )
        val plans = listOf(
            PlanDayRecord(LocalDate.of(2026, 3, 28), base.minusSeconds(3600), "Superseded", 120),
            PlanDayRecord(LocalDate.of(2026, 3, 28), base.minusSeconds(1800), "Accepted", 90),
        )

        val report = AccountabilityAnalyticsEngine.compute(
            range,
            AnalyticsDataset(activities = listOf(a1, a2), planRevisions = plans),
        )
        val p = report.planning
        // Overlap-free total = 60 min (a1 Measured) + 30 min (a2 Uncertain) = 90 min (NOT 120 min!)
        assertEquals(90L, p.recordedTotalMinutes)
        assertEquals(60L, p.recordedMeasuredMinutes)
        assertEquals(0L, p.recordedEstimatedMinutes)
        assertEquals(30L, p.recordedUncertainMinutes)
        assertEquals(1, p.daysWithAcceptedPlan)
        assertEquals(1, p.daysWithMultipleRevisions)
        assertEquals(120L, p.originalPlannedMinutes)
        assertEquals(90L, p.latestAcceptedPlannedMinutes)
        assertEquals(0L, p.planVsRecordedDeltaMinutes)
        assertEquals(1, p.activityDeviations.uncertainCount)
    }

    @Test
    fun periodResolutionMidnightAndDstBoundariesAreExact() {
        val prague = ZoneId.of("Europe/Prague")
        // 2026-03-29 is DST spring-forward in Europe/Prague (23-hour local day!).
        val springDay = resolveAnalyticsRange(
            AnalyticsPeriodKind.Today,
            prague,
            Instant.parse("2026-03-29T12:00:00Z"),
        )
        assertEquals(LocalDate.of(2026, 3, 29), springDay.startDate)
        assertEquals(LocalDate.of(2026, 3, 29), springDay.endDate)
        assertEquals(23L * 3600L, springDay.endExclusiveInstant.epochSecond - springDay.startInstant.epochSecond)
        assertTrue(springDay.isIncomplete)

        // 2026-10-25 is DST fall-back in Europe/Prague (25-hour local day!).
        val fallDay = resolveAnalyticsRange(
            AnalyticsPeriodKind.Today,
            prague,
            Instant.parse("2026-10-25T12:00:00Z"),
        )
        assertEquals(25L * 3600L, fallDay.endExclusiveInstant.epochSecond - fallDay.startInstant.epochSecond)

        // Local midnight attribution: 2026-03-28 23:30 UTC is 2026-03-29 00:30 CET (belongs to March 29 in Prague!).
        assertTrue(springDay.contains(Instant.parse("2026-03-28T23:30:00Z")))
        assertFalse(springDay.contains(Instant.parse("2026-03-28T22:59:59Z")))

        // Equivalent previous period for Last 7 days has exact same dayCount = 7.
        val last7 = resolveAnalyticsRange(AnalyticsPeriodKind.Last7Days, utc, evaluatedAt)
        val prev7 = previousEquivalentRange(last7)
        assertEquals(7L, last7.dayCount)
        assertEquals(7L, prev7.dayCount)
        assertEquals(last7.startDate.minusDays(1), prev7.endDate)

        // Current week & previous week are Monday..Sunday (7 days each).
        val curWeek = resolveAnalyticsRange(AnalyticsPeriodKind.CurrentWeek, utc, evaluatedAt)
        val prevWeek = resolveAnalyticsRange(AnalyticsPeriodKind.PreviousWeek, utc, evaluatedAt)
        assertEquals(LocalDate.of(2026, 3, 23), curWeek.startDate)
        assertEquals(LocalDate.of(2026, 3, 29), curWeek.endDate)
        assertEquals(LocalDate.of(2026, 3, 16), prevWeek.startDate)
        assertEquals(LocalDate.of(2026, 3, 22), prevWeek.endDate)
    }

    @Test
    fun emptyDatasetProducesZeroObservationsAndNoFabricatedPercentages() {
        val report = AccountabilityAnalyticsEngine.compute(range, AnalyticsDataset())
        assertFalse(report.hasAnyObservation)
        assertEquals(EvidenceState.ZeroObservations, report.commitments.completionRate.state)
        assertNull(report.commitments.completionRate.percentage)
        assertEquals(EvidenceState.ZeroObservations, report.reporting.complianceRate.state)
        assertNull(report.reporting.complianceRate.percentage)
        assertEquals(EvidenceState.ZeroObservations, report.supervision.all.acceptanceRate.state)
        assertNull(report.supervision.all.acceptanceRate.percentage)
        assertNull(report.planning.planVsRecordedDeltaMinutes)
    }

    @Test
    fun multipleCommitmentsSameTaskDoNotDoubleCountAndCrossMidnightClipsCleanly() {
        val t1 = Instant.parse("2026-03-28T09:00:00Z")
        val t2 = Instant.parse("2026-03-28T10:00:00Z")
        // Two completed commitments referencing the SAME task with overlapping windows [09:00,11:00] and [10:00,12:00].
        val c1 = commitment("c1", CommitmentStatus.Completed, t1, t1.plusSeconds(7200), t1.plusSeconds(7200), taskId = "shared-task", expectedMinutes = 60)
        val c2 = commitment("c2", CommitmentStatus.Completed, t2, t2.plusSeconds(7200), t2.plusSeconds(7200), taskId = "shared-task", expectedMinutes = 60)
        // Third completed commitment with NO matching recorded activity -> must NOT enter comparableCount!
        val c3 = commitment("c3", CommitmentStatus.Completed, t1, t1.plusSeconds(3600), t1.plusSeconds(3600), taskId = "no-activity-task", expectedMinutes = 30)

        // Single 60-minute activity running 10:00-11:00 (inside BOTH c1 and c2 windows!)
        val sharedActivity = ActivityRecord(
            id = "a-shared",
            details = ActivityDetails("Shared work", "Education", "shared-task", 60, null, Intention.Planned, null, null),
            start = t2.toEpochMilli(),
            end = t2.plusSeconds(3600).toEpochMilli(),
            actual = 60 * 60_000L,
            method = Recording.Timer,
            confidence = Confidence.Measured,
            active = false,
            deviceId = "d1",
            created = t2.toEpochMilli(),
            updated = t2.plusSeconds(3600).toEpochMilli(),
        )
        // Cross-midnight activity: 2026-03-29 23:30 UTC to 2026-03-30 00:30 UTC (60 min total, only 30 min inside March 29 if evaluated at 23:59)
        val lateEval = Instant.parse("2026-03-30T01:00:00Z")
        val midnightRange = AnalyticsDateRange(LocalDate.of(2026, 3, 29), LocalDate.of(2026, 3, 29), utc, lateEval)
        val crossMidnight = ActivityRecord(
            id = "a-midnight",
            details = ActivityDetails("Late study", "Education", null, 60, null, Intention.Planned, null, null),
            start = Instant.parse("2026-03-29T23:30:00Z").toEpochMilli(),
            end = Instant.parse("2026-03-30T00:30:00Z").toEpochMilli(),
            actual = 60 * 60_000L,
            method = Recording.Manual,
            confidence = Confidence.Estimated,
            active = false,
            deviceId = "d1",
            created = Instant.parse("2026-03-29T23:30:00Z").toEpochMilli(),
            updated = Instant.parse("2026-03-30T00:30:00Z").toEpochMilli(),
        )

        val report = AccountabilityAnalyticsEngine.compute(
            range,
            AnalyticsDataset(commitments = listOf(c1, c2, c3), activities = listOf(sharedActivity)),
        )
        // Only c1 claims the 60-min shared activity; c2 gets 0 (no double-counting!), c3 has no activity -> comparableCount == 1, totalActual == 60!
        assertEquals(1, report.commitments.plannedVsActual.comparableCount)
        assertEquals(60L, report.commitments.plannedVsActual.totalActualMinutes)

        val midnightReport = AccountabilityAnalyticsEngine.compute(
            midnightRange,
            AnalyticsDataset(activities = listOf(crossMidnight)),
        )
        // Only the 30 min before 2026-03-30T00:00:00Z belong to March 29!
        assertEquals(30L, midnightReport.planning.recordedTotalMinutes)
        assertEquals(30L, midnightReport.planning.recordedEstimatedMinutes)
    }

    @Test
    fun deletedNonDeclinedHistoryFlagsIncompletenessAndFutureRangeIsMarked() {
        // History deleted at 2026-03-28T12:00Z with ZERO decline restrictions -> still flagged incomplete!
        val deletedOnlyDismissed = AccountabilityAnalyticsEngine.compute(
            range,
            AnalyticsDataset(
                interventions = emptyList(),
                retainedDeclineRestrictionCount = 0,
                interventionHistoryDeletedAt = Instant.parse("2026-03-28T12:00:00Z"),
            ),
        )
        assertTrue(deletedOnlyDismissed.supervision.historyMayBeIncomplete)

        // Future custom range is marked isFuture = true and isIncomplete = true, with 0 unrecorded elapsed time.
        val futureRange = resolveAnalyticsRange(
            AnalyticsPeriodKind.Custom,
            utc,
            evaluatedAt,
            customStart = LocalDate.of(2026, 4, 1),
            customEnd = LocalDate.of(2026, 4, 7),
        )
        assertTrue(futureRange.isFuture)
        assertTrue(futureRange.isIncomplete)
        val futureReport = AccountabilityAnalyticsEngine.compute(futureRange, AnalyticsDataset())
        assertEquals(0L, futureReport.planning.unrecordedElapsedMinutes)
    }

    @Test
    fun nestedAndSeparateSameTaskActivitiesAttributeAccuratelyWithoutDoubleCounting() {
        val t0 = Instant.parse("2026-03-28T09:00:00Z")
        // Case A: Nested windows [09:00,12:00] and [10:00,11:00] with one shared 60m activity [10:00,11:00]
        val outer = commitment("outer", CommitmentStatus.Completed, t0, t0.plusSeconds(10800), t0.plusSeconds(10800), taskId = "t-nested", expectedMinutes = 60)
        val inner = commitment("inner", CommitmentStatus.Completed, t0.plusSeconds(3600), t0.plusSeconds(7200), t0.plusSeconds(7200), taskId = "t-nested", expectedMinutes = 60)
        val nestedAct = ActivityRecord(
            id = "a-nested",
            details = ActivityDetails("Nested", "Education", "t-nested", 60, null, Intention.Planned, null, null),
            start = t0.plusSeconds(3600).toEpochMilli(),
            end = t0.plusSeconds(7200).toEpochMilli(),
            actual = 60 * 60_000L,
            method = Recording.Timer,
            confidence = Confidence.Measured,
            active = false,
            deviceId = "d1",
            created = t0.plusSeconds(3600).toEpochMilli(),
            updated = t0.plusSeconds(7200).toEpochMilli(),
        )
        val nestedReport = AccountabilityAnalyticsEngine.compute(
            range,
            AnalyticsDataset(commitments = listOf(outer, inner), activities = listOf(nestedAct)),
        )
        assertEquals(1, nestedReport.commitments.plannedVsActual.comparableCount)
        assertEquals(60L, nestedReport.commitments.plannedVsActual.totalActualMinutes)

        // Case B: Overlapping windows [09:00,11:00] and [10:00,12:00] with two DISTINCT activities [09:00,09:30] and [11:00,11:45]
        val first = commitment("first", CommitmentStatus.Completed, t0, t0.plusSeconds(7200), t0.plusSeconds(7200), taskId = "t-sep", expectedMinutes = 30)
        val second = commitment("second", CommitmentStatus.Completed, t0.plusSeconds(3600), t0.plusSeconds(10800), t0.plusSeconds(10800), taskId = "t-sep", expectedMinutes = 45)
        val act1 = nestedAct.copy(id = "a-sep-1", details = nestedAct.details.copy(taskId = "t-sep"),
            start = t0.toEpochMilli(), end = t0.plusSeconds(1800).toEpochMilli(), actual = 30 * 60_000L)
        val act2 = nestedAct.copy(id = "a-sep-2", details = nestedAct.details.copy(taskId = "t-sep"),
            start = t0.plusSeconds(7200).toEpochMilli(), end = t0.plusSeconds(9900).toEpochMilli(), actual = 45 * 60_000L)
        val sepReport = AccountabilityAnalyticsEngine.compute(
            range,
            AnalyticsDataset(commitments = listOf(first, second), activities = listOf(act1, act2)),
        )
        assertEquals(2, sepReport.commitments.plannedVsActual.comparableCount)
        assertEquals(75L, sepReport.commitments.plannedVsActual.totalActualMinutes)
    }

    @Test
    fun accountabilityHistoryDeletionFlagsCommitmentAndReportingIncompleteness() {
        val deletedInRange = AccountabilityAnalyticsEngine.compute(
            range,
            AnalyticsDataset(accountabilityHistoryDeletedAt = Instant.parse("2026-03-28T12:00:00Z")),
        )
        assertTrue(deletedInRange.commitments.historyMayBeIncomplete)
        assertTrue(deletedInRange.reporting.historyMayBeIncomplete)

        val deletedBeforeRange = AccountabilityAnalyticsEngine.compute(
            range,
            AnalyticsDataset(accountabilityHistoryDeletedAt = Instant.parse("2026-03-20T12:00:00Z")),
        )
        assertFalse(deletedBeforeRange.commitments.historyMayBeIncomplete)
        assertFalse(deletedBeforeRange.reporting.historyMayBeIncomplete)
    }
}
