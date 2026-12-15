package app.personalsupervisor.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class AgencyFeedbackTest {
    private val utc = ZoneId.of("UTC")
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun task(
        id: String,
        status: TaskStatus = TaskStatus.Pending,
        completedAt: Instant? = null,
    ) = Task(
        id = id,
        details = TaskDetails("Task $id", estimatedMinutes = 30),
        status = status,
        createdAt = Instant.parse("2026-12-01T08:00:00Z"),
        updatedAt = completedAt ?: Instant.parse("2026-12-15T08:00:00Z"),
        completedAt = completedAt,
    )

    private fun commitment(
        id: String,
        taskId: String?,
        start: Instant,
        status: CommitmentStatus,
        criteria: String? = "Verified output",
    ) = OperationalCommitment(
        id = id,
        taskId = taskId,
        planRevisionId = null,
        objective = "Objective $id",
        successCriteria = criteria,
        proposedStart = start,
        acceptedStart = start,
        expectedDurationMinutes = 30,
        targetCompletion = start.plusSeconds(3600),
        status = status,
        origin = CommitmentOrigin.Manual,
        created = start.minusSeconds(600),
        accepted = start.minusSeconds(300),
        updated = start,
        completed = if (status == CommitmentStatus.Completed) start.plusSeconds(1800) else null,
    )

    private fun activity(
        id: String,
        taskId: String?,
        start: Instant,
        minutes: Long,
        confidence: Confidence = Confidence.Measured,
    ) = ActivityRecord(
        id = id,
        details = ActivityDetails(
            title = "Act $id",
            category = "Education",
            taskId = taskId,
            plannedMinutes = minutes.toInt(),
            description = null,
            intention = Intention.Unplanned,
            evaluation = null,
            notes = null,
        ),
        start = start.toEpochMilli(),
        end = start.plusSeconds(minutes * 60).toEpochMilli(),
        actual = minutes * 60_000L,
        method = Recording.Manual,
        confidence = confidence,
        active = false,
        deviceId = "dev",
        created = start.toEpochMilli(),
        updated = start.plusSeconds(minutes * 60).toEpochMilli(),
    )

    @Test
    fun e01_e02_separatesDomainsPreventsDoubleCountingAndTreatsZeroDenominatorAsNull() {
        val now = Instant.parse("2026-12-15T23:59:59Z")
        val range = buildFeedbackRange(FeedbackPeriodKind.Daily, LocalDate.of(2026, 12, 15), now, utc)

        // Empty dataset: zero denominators must yield null (insufficient evidence), never 0% or 0 min.
        val emptySnap = deriveAgencyFeedback(
            range = range,
            tasks = emptyList(),
            missions = emptyList(),
            commitments = emptyList(),
            reports = emptyList(),
            occurrences = emptyList(),
            activities = emptyList(),
            activityContexts = emptyList(),
            settings = PlanningSettings(),
            supervisionHistoryDeletedAt = Instant.parse("2026-12-10T10:00:00Z"),
        )
        assertNull(emptySnap.initiation.medianDifferenceMinutes)
        assertNull(emptySnap.commitments.legacyCompletionRate)
        assertTrue(emptySnap.coverage.hasDeletedHistory)
        assertFalse(emptySnap.outcomes.crossDomainMilestoneTotalAvailable)
        assertFalse(emptySnap.cueProvenance.measurableInSchema10)

        // Populated dataset: 1 task + 1 completed commitment with report + 1 early activity + 1 mission + 1 occurrence.
        val t1 = task("t1", TaskStatus.Completed, Instant.parse("2026-12-15T10:30:00Z"))
        val t2 = task("t2", TaskStatus.Pending)
        val c1 = commitment("c1", "t1", Instant.parse("2026-12-15T09:00:00Z"), CommitmentStatus.Completed)
        val r1 = ProgressReport(
            id = "rep-1",
            commitmentId = "c1",
            checkpointId = null,
            timestamp = Instant.parse("2026-12-15T10:25:00Z"),
            executionStatus = ProgressExecutionStatus.Completed,
            progressPercent = 100,
            remainingMinutes = 0,
            obstacle = null,
            revisedCompletion = null,
            note = "Delivered clean draft",
        )
        val a1 = activity("a1", "t1", Instant.parse("2026-12-15T08:55:00Z"), 30) // 5 min early
        val a2 = activity("a2", "t2", Instant.parse("2026-12-15T11:00:00Z"), 20) // duration only, no outcome
        val occ1 = RecurrenceOccurrence(
            id = "occ-1",
            ruleId = "rule-1",
            scheduledLocalDate = LocalDate.of(2026, 12, 15),
            zoneId = "UTC",
            status = OccurrenceStatus.Completed,
            outcomeNote = "Desk cleared",
            resolvedAt = Instant.parse("2026-12-15T12:00:00Z"),
            createdAt = Instant.parse("2026-12-15T08:00:00Z"),
            updatedAt = Instant.parse("2026-12-15T12:00:00Z"),
        )
        val snap = deriveAgencyFeedback(
            range = range,
            tasks = listOf(t1, t2),
            missions = listOf(
                DailyMission(
                    id = "m1",
                    localDate = LocalDate.of(2026, 12, 15),
                    zoneId = "UTC",
                    intention = "Finish section",
                    taskId = "t1",
                    createdAt = Instant.parse("2026-12-15T07:00:00Z"),
                    updatedAt = Instant.parse("2026-12-15T07:00:00Z"),
                ),
            ),
            commitments = listOf(c1),
            reports = listOf(r1),
            occurrences = listOf(occ1, occ1.copy(id = "occ-dup")), // duplicate canonical key deduplicated
            activities = listOf(a1, a2),
            activityContexts = listOf(
                ActivityFunctionalContext(
                    activityId = "a1",
                    functionalCategory = FunctionalCategory.Execution,
                    functionalIntent = FunctionalIntent.Deliberate,
                    createdAt = now,
                    updatedAt = now,
                ),
            ),
            settings = PlanningSettings(),
        )

        assertEquals(1, snap.initiation.linkedPairCount)
        assertEquals(1, snap.initiation.earlyStartCount)
        assertEquals(-5L, snap.initiation.medianDifferenceMinutes)
        assertEquals(1, snap.maintenance.uniqueOccurrenceCount)
        assertEquals(1, snap.maintenance.completedOnOrBeforeScheduledDateCount)
        assertEquals(setOf("occ-1"), snap.outcomes.affirmativeOccurrenceOutcomeIds)
        assertEquals(setOf("c1"), snap.outcomes.affirmativeCommitmentOutcomeIds)
        assertEquals(0, snap.outcomes.recordedTaskCompletionsWithoutVerifiedCriterion)
        assertEquals(1, snap.outcomes.durationOnlyTaskCount) // t2 had 20m duration, no outcome
        assertEquals(30L, snap.functionalContext.categoryMinutes[FunctionalCategory.Execution])
        assertEquals(20L, snap.functionalContext.categoryMinutes[FunctionalCategory.Unknown]) // a2 legacy -> Unknown
        assertEquals(1, snap.functionalContext.classifiedActivityCount)
        assertEquals(1, snap.functionalContext.unknownActivityCount)
    }

    @Test
    fun e04_handlesDst23And25HourDaysPartialPeriodsAndFutureExclusions() {
        // Europe/Berlin spring-forward: 2026-03-29 is 23 hours long.
        val dstSpringDay = LocalDate.of(2026, 3, 29)
        val springRange = buildFeedbackRange(
            FeedbackPeriodKind.Daily,
            dstSpringDay,
            Instant.parse("2026-03-30T10:00:00Z"),
            berlin,
        )
        assertEquals(23L, Duration.between(springRange.startInstant, springRange.endInstantExclusive).toHours())
        assertTrue(springRange.isComparableToFullPeriod)
        assertFalse(springRange.isPartialPeriod)

        // Europe/Berlin fall-back: 2026-10-25 is 25 hours long.
        val dstFallDay = LocalDate.of(2026, 10, 25)
        val fallRange = buildFeedbackRange(
            FeedbackPeriodKind.Daily,
            dstFallDay,
            Instant.parse("2026-10-26T10:00:00Z"),
            berlin,
        )
        assertEquals(25L, Duration.between(fallRange.startInstant, fallRange.endInstantExclusive).toHours())

        // Partial today + future date exclusion.
        val midday = Instant.parse("2026-12-15T12:00:00Z")
        val partialWeek = buildFeedbackRange(FeedbackPeriodKind.Weekly, LocalDate.of(2026, 12, 15), midday, utc)
        assertTrue(partialWeek.isPartialPeriod)
        assertFalse(partialWeek.isComparableToFullPeriod)
        assertEquals(7, partialWeek.dayCount)

        val futureRange = buildFeedbackRange(FeedbackPeriodKind.Daily, LocalDate.of(2026, 12, 20), midday, utc)
        assertTrue(futureRange.containsFutureDates)
        assertFalse(futureRange.isComparableToFullPeriod)
    }

    @Test
    fun e07_syntheticLargeVolumeProjectionCompletesDeterministically() {
        val now = Instant.parse("2026-12-15T18:00:00Z")
        val range = buildFeedbackRange(FeedbackPeriodKind.Weekly, LocalDate.of(2026, 12, 15), now, utc)
        val tasks = (1..200).map { i -> task("t-$i", if (i % 3 == 0) TaskStatus.Completed else TaskStatus.Pending, now.minusSeconds(i * 60L)) }
        val activities = (1..500).map { i ->
            activity("a-$i", "t-${(i % 200) + 1}", Instant.parse("2026-12-09T08:00:00Z").plusSeconds(i * 900L), 10)
        }
        val t0 = System.nanoTime()
        val snap = deriveAgencyFeedback(
            range = range,
            tasks = tasks,
            missions = emptyList(),
            commitments = emptyList(),
            reports = emptyList(),
            occurrences = emptyList(),
            activities = activities,
            activityContexts = emptyList(),
            settings = PlanningSettings(),
        )
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        assertEquals(AGENCY_FEEDBACK_VERSION, snap.coverage.feedbackVersion)
        assertTrue(snap.functionalContext.recordedMinutesTotal > 0L)
        assertTrue("Expected fast in-memory projection (<2000ms), got ${elapsedMs}ms", elapsedMs < 2000L)
    }
}
