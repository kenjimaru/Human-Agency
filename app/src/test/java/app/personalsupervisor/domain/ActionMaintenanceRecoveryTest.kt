package app.personalsupervisor.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionMaintenanceRecoveryTest {

    private val utc = ZoneId.of("UTC")
    private val berlin = ZoneId.of("Europe/Berlin")
    private val now = Instant.parse("2026-12-15T10:00:00Z")

    private fun task(
        id: String = "t-1",
        title: String = "Write summary",
        status: TaskStatus = TaskStatus.Pending,
        description: String? = "First paragraph outline",
        completedAt: Instant? = null,
    ) = Task(
        id = id,
        details = TaskDetails(title = title, description = description, estimatedMinutes = 25),
        status = status,
        createdAt = Instant.parse("2026-12-10T08:00:00Z"),
        updatedAt = now,
        completedAt = completedAt,
    )

    private fun activity(
        id: String,
        taskId: String?,
        category: String = "Education",
        start: Long,
        end: Long?,
        actual: Long?,
        confidence: Confidence = Confidence.Measured,
        active: Boolean = false,
        elapsedAtStart: Long? = null,
        boot: Int? = null,
        intention: Intention = Intention.Unplanned,
    ) = ActivityRecord(
        id = id,
        details = ActivityDetails(
            title = "Session $id",
            category = category,
            taskId = taskId,
            plannedMinutes = 25,
            description = null,
            intention = intention,
            evaluation = null,
            notes = null,
        ),
        start = start,
        end = end,
        actual = actual,
        method = if (active) Recording.Timer else Recording.Manual,
        confidence = confidence,
        active = active,
        deviceId = "dev-1",
        created = start,
        updated = end ?: start,
        elapsedAtStart = elapsedAtStart,
        boot = boot,
    )

    @Test
    fun d1SeparatesSessionDurationFromOutcomeAndNeverInfersMissionCompletionFromTask() {
        val t = task(status = TaskStatus.Completed, completedAt = now)
        val mission = DailyMission(
            id = "m-1",
            localDate = LocalDate.of(2026, 12, 15),
            zoneId = "UTC",
            intention = "Finish section 1",
            completionCriterion = "Reviewed draft ready",
            objectiveId = null,
            taskId = t.id,
            status = DailyMissionStatus.Selected,
            revision = 1,
            createdAt = now.minusSeconds(3600),
            updatedAt = now.minusSeconds(3600),
        )
        // Two overlapping sessions on the same task: 09:00-09:30 and 09:15-09:45 -> 45 min overlap-free, not 60.
        val s1 = activity(
            id = "a-1",
            taskId = t.id,
            start = Instant.parse("2026-12-15T09:00:00Z").toEpochMilli(),
            end = Instant.parse("2026-12-15T09:30:00Z").toEpochMilli(),
            actual = 30 * 60_000L,
        )
        val s2 = activity(
            id = "a-2",
            taskId = t.id,
            start = Instant.parse("2026-12-15T09:15:00Z").toEpochMilli(),
            end = Instant.parse("2026-12-15T09:45:00Z").toEpochMilli(),
            actual = 30 * 60_000L,
            confidence = Confidence.Uncertain,
        )
        val unrelatedTimer = activity(
            id = "a-live",
            taskId = "other-task",
            start = Instant.parse("2026-12-15T09:50:00Z").toEpochMilli(),
            end = null,
            actual = null,
            active = true,
            elapsedAtStart = 10_000L,
            boot = 3,
        )

        val review = deriveExecutionReview(
            task = t,
            mission = mission,
            commitments = emptyList(),
            reports = emptyList(),
            activities = listOf(s1, s2),
            activeActivity = unrelatedTimer,
            now = now,
            zone = utc,
        )

        assertEquals(45 * 60_000L, review.recordedDurationMillis)
        assertTrue(review.hasUncertainTiming)
        assertFalse(review.hasActiveTimerForTask)
        assertEquals("Session a-live", review.unrelatedActiveTimerTitle)
        assertEquals(DailyMissionStatus.Selected, review.linkedMissionStatus)
        assertTrue(review.outcomeEvidence.any { it is OutcomeEvidence.OwnerDeclaredTaskCompleted })
        assertFalse(review.outcomeEvidence.any { it is OutcomeEvidence.OwnerDeclaredCommitmentCompleted })

        // A pending task with recorded activity still has NoRecordedOutcome (duration != completion).
        val pendingReview = deriveExecutionReview(
            task = task(status = TaskStatus.Pending),
            mission = null,
            commitments = emptyList(),
            reports = emptyList(),
            activities = listOf(s1),
            activeActivity = null,
            now = now,
            zone = utc,
        )
        assertEquals(listOf(OutcomeEvidence.NoRecordedOutcome), pendingReview.outcomeEvidence)
    }

    @Test
    fun d2MaintenanceProjectionAvoidsArtificialDebtAndKeepsStableOccurrenceKeysAcrossDst() {
        val reviewDueTask = task(id = "t-due", title = "Backup check")
        val unknownAnchorTask = task(id = "t-unk", title = "Filter clean")
        val deferredTask = task(id = "t-def", title = "Desk tidy", status = TaskStatus.Deferred)
        val upToDateTask = task(id = "t-ok", title = "Budget review")

        val meta = mapOf(
            "t-due" to TaskPlanning(recurrenceDays = 7, lastProgress = Instant.parse("2026-12-01T10:00:00Z")),
            "t-unk" to TaskPlanning(recurrenceDays = 14, lastProgress = null),
            "t-def" to TaskPlanning(recurrenceDays = 3, lastProgress = Instant.parse("2026-12-01T10:00:00Z")),
            "t-ok" to TaskPlanning(recurrenceDays = 7, lastProgress = Instant.parse("2026-12-13T10:00:00Z")),
        )

        val overview = deriveMaintenanceOverview(
            tasks = listOf(upToDateTask, deferredTask, unknownAnchorTask, reviewDueTask),
            metadata = meta,
            now = now,
            zone = berlin,
        )

        assertFalse(overview.durableOccurrencesSupported)
        assertEquals(listOf("t-due", "t-unk", "t-ok", "t-def"), overview.items.map { it.taskId })
        assertEquals(MaintenanceState.ReviewDue, overview.items[0].state)
        assertEquals(MaintenanceState.UnknownCadenceAnchor, overview.items[1].state)
        assertNull(overview.items[1].canonicalOccurrenceKey)
        assertEquals(MaintenanceState.UpToDate, overview.items[2].state)
        assertEquals(MaintenanceState.Deferred, overview.items[3].state)

        // Canonical occurrence key is deterministic across repeated evaluations on DST transition day.
        val dstDay = LocalDate.of(2026, 3, 29) // Europe/Berlin spring-forward
        val k1 = canonicalOccurrenceKey("t-due", dstDay, berlin)
        val k2 = canonicalOccurrenceKey("t-due", dstDay, berlin)
        assertEquals(k1, k2)
        assertEquals("t-due|2026-03-29|Europe/Berlin", k1)
    }

    @Test
    fun d3RecoveryTimerResumptionAndLegacyFunctionalContextAreHonestAndNonInferential() {
        val active = activity(
            id = "a-timer",
            taskId = "t-1",
            start = now.minusSeconds(600).toEpochMilli(),
            end = null,
            actual = null,
            active = true,
            elapsedAtStart = 50_000L,
            boot = 4,
            intention = Intention.Unplanned,
        )

        val sameBoot = assessTimerResumption(active, Reading(wall = now.toEpochMilli(), elapsed = 650_000L, boot = 4))
        assertTrue(sameBoot is TimerResumptionState.MeasurableOnCurrentBoot)
        assertEquals(600_000L, (sameBoot as TimerResumptionState.MeasurableOnCurrentBoot).elapsedMillis)

        val afterReboot = assessTimerResumption(active, Reading(wall = now.toEpochMilli(), elapsed = 20_000L, boot = 5))
        assertTrue(afterReboot is TimerResumptionState.UncertainAfterRestartOrReboot)
        assertEquals(600_000L, (afterReboot as TimerResumptionState.UncertainAfterRestartOrReboot).fallbackElapsedMillis)

        // Legacy unplanned activity never becomes Displacement; both category & intent stay Unknown.
        val legacy = projectLegacyActivityContext(active)
        assertEquals(FunctionalCategory.Unknown, legacy.functionalCategory)
        assertEquals(FunctionalIntent.Unknown, legacy.functionalIntent)
        assertNotEquals(FunctionalCategory.Displacement, legacy.functionalCategory)

        val settings = PlanningSettings(
            commitments = listOf(
                Commitment("c-rec", "Afternoon rest", LocalTime.of(14, 0), LocalTime.of(14, 30), BlockKind.Recovery),
            ),
            recreationMinutes = 60,
        )
        val recActivity = activity(
            id = "a-rec",
            taskId = null,
            category = "Entertainment and recreation",
            start = Instant.parse("2026-12-15T08:00:00Z").toEpochMilli(),
            end = Instant.parse("2026-12-15T08:20:00Z").toEpochMilli(),
            actual = 20 * 60_000L,
        )
        val summary = deriveRecoveryAndRecreationSummary(
            settings = settings,
            records = listOf(recActivity),
            active = active,
            reading = Reading(wall = now.toEpochMilli(), elapsed = 650_000L, boot = 4),
            now = now,
            zone = utc,
        )
        assertEquals(1, summary.protectedRecoveryCount)
        assertEquals(60, summary.recreationBudgetMinutes)
        assertEquals(20L, summary.recreationRecordedMinutes)
    }

    @Test
    fun p1CanonicalOccurrenceDateStepsWithoutBackfillAndRespectsStatus() {
        val rule = RecurrenceRule(
            id = "r-1",
            label = "Weekly backup",
            cadenceDays = 7,
            anchorDate = LocalDate.of(2026, 3, 15),
            zoneId = "Europe/Berlin",
            status = RecurrenceRuleStatus.Active,
            createdAt = now,
            updatedAt = now,
        )
        assertNull(currentCanonicalOccurrenceDate(rule, LocalDate.of(2026, 3, 14)))
        assertEquals(LocalDate.of(2026, 3, 15), currentCanonicalOccurrenceDate(rule, LocalDate.of(2026, 3, 15)))
        assertEquals(LocalDate.of(2026, 3, 15), currentCanonicalOccurrenceDate(rule, LocalDate.of(2026, 3, 21)))
        // DST spring-forward week (2026-03-29): steps cleanly by 7 local calendar days without duplicate debt.
        assertEquals(LocalDate.of(2026, 3, 29), currentCanonicalOccurrenceDate(rule, LocalDate.of(2026, 3, 29)))
        assertEquals(LocalDate.of(2026, 3, 29), currentCanonicalOccurrenceDate(rule, LocalDate.of(2026, 4, 2)))
        assertNull(currentCanonicalOccurrenceDate(rule.copy(status = RecurrenceRuleStatus.Paused), LocalDate.of(2026, 3, 29)))
        assertNull(currentCanonicalOccurrenceDate(rule.copy(status = RecurrenceRuleStatus.Archived), LocalDate.of(2026, 3, 29)))
    }
}
