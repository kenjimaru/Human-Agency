package app.personalsupervisor.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BehavioralObservationTest {
    private val utc = ZoneOffset.UTC
    private val day = LocalDate.of(2026, 12, 14)

    private fun commitment(
        id: String,
        taskId: String?,
        objective: String,
        acceptedStart: Instant?,
        status: CommitmentStatus = CommitmentStatus.Accepted,
        created: Instant = Instant.parse("2026-12-14T08:00:00Z"),
        proposedStart: Instant? = Instant.parse("2026-12-14T09:00:00Z"),
    ) = OperationalCommitment(
        id = id,
        taskId = taskId,
        planRevisionId = "rev-1",
        objective = objective,
        successCriteria = "Done",
        proposedStart = proposedStart,
        acceptedStart = acceptedStart,
        expectedDurationMinutes = 30,
        targetCompletion = Instant.parse("2026-12-14T11:00:00Z"),
        status = status,
        origin = CommitmentOrigin.Manual,
        created = created,
        accepted = created.takeIf { status != CommitmentStatus.Proposed && status != CommitmentStatus.Declined },
        updated = created,
        completed = Instant.parse("2026-12-14T10:30:00Z").takeIf { status == CommitmentStatus.Completed },
    )

    private fun activity(
        id: String,
        taskId: String?,
        title: String,
        start: Instant,
        end: Instant? = start.plusSeconds(1800),
        method: Recording = Recording.Timer,
        confidence: Confidence = Confidence.Measured,
        active: Boolean = false,
    ) = ActivityRecord(
        id = id,
        details = ActivityDetails(
            title = title,
            category = "Work",
            taskId = taskId,
            plannedMinutes = 30,
            description = null,
            intention = Intention.Planned,
            evaluation = null,
            notes = null,
        ),
        start = start.toEpochMilli(),
        end = end?.toEpochMilli(),
        actual = end?.let { it.toEpochMilli() - start.toEpochMilli() },
        method = method,
        confidence = confidence,
        active = active,
        deviceId = "dev-1",
        created = start.toEpochMilli(),
        updated = (end ?: start).toEpochMilli(),
        elapsedAtStart = 1000L.takeIf { method == Recording.Timer },
        boot = 1.takeIf { method == Recording.Timer },
    )

    @Test
    fun b02_b03_validLinkedPairEarlyStartAndQualifiedConfidence() {
        val intended = Instant.parse("2026-12-14T09:30:00Z")
        val earlyActual = Instant.parse("2026-12-14T09:18:00Z")
        val c1 = commitment("c1", "t1", "Prepare invoice", acceptedStart = intended, status = CommitmentStatus.Completed)
        val a1 = activity("a1", "t1", "Preparing invoice", start = earlyActual, method = Recording.Timer, confidence = Confidence.Measured)

        val summary = deriveDailyBehavioralObservations(day, utc, listOf(c1), listOf(a1))
        assertEquals(1, summary.items.size)
        val item = summary.items.single()
        assertEquals(ObservationLinkState.LinkedByTaskId, item.linkState)
        assertEquals(ObservationEvidenceSource.ExplicitOwnerReport, item.intendedActionSource)
        assertEquals(ObservationEvidenceSource.ObservedAppEvent, item.actualStartSource)
        assertEquals(-12L, item.initiationDifferenceMinutes)
        assertTrue(item.initiationDifferenceLabel.contains("Early by 12 min"))
        assertTrue(item.initiationDifferenceLabel.contains("Measured"))
        assertEquals(ObservationEvidenceSource.Unknown, item.cueSource)
        assertTrue(item.outcomeLabel.contains("Completed"))

        // Manual estimated activity is explicitly qualified and labeled ExplicitOwnerReport.
        val aManual = activity("a2", "t1", "Manual entry", start = intended.plusSeconds(600), method = Recording.Manual, confidence = Confidence.Estimated)
        val manualSummary = deriveDailyBehavioralObservations(day, utc, listOf(c1), listOf(aManual))
        val manualItem = manualSummary.items.single()
        assertEquals(ObservationEvidenceSource.ExplicitOwnerReport, manualItem.actualStartSource)
        assertEquals(10L, manualItem.initiationDifferenceMinutes)
        assertTrue(manualItem.initiationDifferenceLabel.contains("Estimated"))
    }

    @Test
    fun b03_ambiguousSameTaskCommitmentsAndNoTitleJoining() {
        val t9 = Instant.parse("2026-12-14T09:00:00Z")
        val c1 = commitment("c1", "t-shared", "Write section", acceptedStart = t9)
        val c2 = commitment("c2", "t-shared", "Write section part 2", acceptedStart = t9.plusSeconds(3600))
        val a1 = activity("a1", "t-shared", "Writing", start = t9.plusSeconds(300))

        val ambiguous = deriveDailyBehavioralObservations(day, utc, listOf(c1, c2), listOf(a1))
        assertEquals(3, ambiguous.items.size)
        assertTrue(ambiguous.items.all { it.linkState == ObservationLinkState.AmbiguousMultipleCommitments })
        assertTrue(ambiguous.items.all { it.initiationDifferenceMinutes == null })

        // Identical titles with null/different taskIds are NEVER joined.
        val cNoTask = commitment("c3", null, "Identical title", acceptedStart = t9)
        val aNoTask = activity("a2", null, "Identical title", start = t9)
        val unlinked = deriveDailyBehavioralObservations(day, utc, listOf(cNoTask), listOf(aNoTask))
        assertEquals(2, unlinked.items.size)
        assertTrue(unlinked.items.any { it.linkState == ObservationLinkState.NoTaskLink })
        assertTrue(unlinked.items.any { it.linkState == ObservationLinkState.ActivityWithoutCommitment })
        assertTrue(unlinked.items.all { it.initiationDifferenceMinutes == null })
    }

    @Test
    fun b03_missingAcceptedStartProposedExcludedAndNeutralNonCompletedOutcomes() {
        val cNoStart = commitment("c1", "t1", "Open work", acceptedStart = null, status = CommitmentStatus.Deferred)
        val cProposed = commitment("c2", "t2", "Unaccepted suggestion", acceptedStart = null, status = CommitmentStatus.Proposed)
        val a1 = activity("a1", "t1", "Worked on t1", start = Instant.parse("2026-12-14T09:10:00Z"))

        val summary = deriveDailyBehavioralObservations(day, utc, listOf(cNoStart, cProposed), listOf(a1))
        assertEquals(1, summary.items.size)
        val item = summary.items.single()
        assertNull(item.intendedStart)
        assertNull(item.initiationDifferenceMinutes)
        assertTrue(item.outcomeLabel.contains("Deferred"))
        assertTrue(item.outcomeLabel.contains("not a failure"))
    }

    @Test
    fun b03_dstSpringForwardPreservesExactUtcDifference() {
        val prague = ZoneId.of("Europe/Prague")
        val dstDay = LocalDate.of(2026, 3, 29) // 23-hour day: 02:00 jumps to 03:00
        val intended = Instant.parse("2026-03-29T00:45:00Z") // 01:45 CET
        val actual = Instant.parse("2026-03-29T01:15:00Z")   // 03:15 CEST (30 real minutes later)
        val c1 = commitment("c-dst", "t-dst", "Early morning check", acceptedStart = intended, created = intended)
        val a1 = activity("a-dst", "t-dst", "Early morning check", start = actual)

        val summary = deriveDailyBehavioralObservations(dstDay, prague, listOf(c1), listOf(a1))
        assertEquals(1, summary.items.size)
        assertEquals(30L, summary.items.single().initiationDifferenceMinutes)
    }

    @Test
    fun b02_emptyDayProducesNoObservations() {
        val summary = deriveDailyBehavioralObservations(day, utc, emptyList(), emptyList())
        assertFalse(summary.hasAnyObservation)
        assertTrue(summary.items.isEmpty())
    }
}
