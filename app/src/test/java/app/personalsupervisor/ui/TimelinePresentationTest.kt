package app.personalsupervisor.ui

import app.personalsupervisor.data.PlanRevision
import app.personalsupervisor.domain.ActivityDetails
import app.personalsupervisor.domain.ActivityRecord
import app.personalsupervisor.domain.Confidence
import app.personalsupervisor.domain.Intention
import app.personalsupervisor.domain.Reading
import app.personalsupervisor.domain.Recording
import app.personalsupervisor.domain.Task
import app.personalsupervisor.domain.TaskDetails
import app.personalsupervisor.domain.TaskStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelinePresentationTest {
    private val utc = ZoneOffset.UTC
    private val now = Instant.parse("2026-12-13T12:00:00Z")
    private val reading = Reading(now.toEpochMilli(), 3_600_000L, 7)

    @Test
    fun emptyTimelineHasMeaningfulState() {
        val timeline = buildDailyTimeline(
            LocalDate.parse("2026-12-13"), utc, null, emptyList(), emptyList(), reading,
        )
        assertTrue(timeline.planned.isEmpty())
        assertTrue(timeline.actual.isEmpty())
        assertEquals(0L, timeline.summary.recordedMs)
    }

    @Test
    fun midnightCrossingActivityIsClippedToSelectedDay() {
        val start = Instant.parse("2026-12-12T23:30:00Z").toEpochMilli()
        val end = Instant.parse("2026-12-13T00:30:00Z").toEpochMilli()
        val record = record("midnight", start, end, 60 * 60_000L)
        val timeline = buildDailyTimeline(
            LocalDate.parse("2026-12-13"), utc, null, listOf(record), emptyList(), reading,
        )
        assertEquals(1, timeline.actual.size)
        assertEquals(30 * 60_000L, timeline.actual.first().end.toEpochMilli() -
            timeline.actual.first().start.toEpochMilli())
        assertEquals(30 * 60_000L, timeline.summary.recordedMs)
    }

    @Test
    fun overlappingActivitiesDoNotInflateTotalRecordedTime() {
        val start = Instant.parse("2026-12-13T09:00:00Z").toEpochMilli()
        val end = start + 30 * 60_000L
        val first = record("first", start, end, 30 * 60_000L)
        val second = record("second", start + 15 * 60_000L, end + 15 * 60_000L, 30 * 60_000L)
        val timeline = buildDailyTimeline(
            LocalDate.parse("2026-12-13"), utc, null, listOf(second, first), emptyList(), reading,
        )
        assertEquals(2, timeline.actual.size)
        assertEquals(45 * 60_000L, timeline.summary.recordedMs)
    }

    @Test
    fun manualShortDurationPlacementIsExplained() {
        val start = Instant.parse("2026-12-13T09:00:00Z").toEpochMilli()
        val windowEnd = start + 90 * 60_000L
        val record = record("manual", start, windowEnd, 30 * 60_000L)
        val timeline = buildDailyTimeline(
            LocalDate.parse("2026-12-13"), utc, null, listOf(record), emptyList(), reading,
        )
        assertTrue(timeline.actual.first().detail.orEmpty().contains("placed at the start"))
    }

    @Test
    fun activeMeasuredAndUncertainTimersAreRepresented() {
        val measured = ActivityRecord(
            "measured", ActivityDetails("Measured", "Education", null, 30, null,
                Intention.Planned, null, null),
            now.minusSeconds(900).toEpochMilli(), null, null, Recording.Timer,
            Confidence.Measured, true, "test", now.toEpochMilli(), now.toEpochMilli(),
        )
        val uncertain = measured.copy(
            id = "uncertain",
            details = measured.details.copy(title = "Uncertain"),
            confidence = Confidence.Uncertain,
            elapsedAtStart = null,
        )
        val timeline = buildDailyTimeline(
            LocalDate.parse("2026-12-13"), utc, null, listOf(measured, uncertain),
            emptyList(), reading,
        )
        assertTrue(timeline.actual.any { it.status == "Active" && it.title == "Measured" })
        assertTrue(timeline.actual.all { it.confidence != null })
    }

    @Test
    fun futureDateHasNoActualTimeAndNoFutureActualRecords() {
        val record = record(
            "past",
            Instant.parse("2026-12-13T09:00:00Z").toEpochMilli(),
            Instant.parse("2026-12-13T09:30:00Z").toEpochMilli(),
            30 * 60_000L,
        )
        val timeline = buildDailyTimeline(
            LocalDate.parse("2026-12-14"), utc, null, listOf(record), emptyList(), reading,
        )
        assertTrue(timeline.actual.isEmpty())
        assertEquals(0L, timeline.summary.unrecordedMs)
    }

    @Test
    fun daylightSaving23HourDayUsesLocalBoundaries() {
        val zone = ZoneId.of("Europe/Prague")
        val timeline = buildDailyTimeline(
            LocalDate.parse("2026-03-29"), zone, null, emptyList(), emptyList(),
            Reading(Instant.parse("2026-03-30T12:00:00Z").toEpochMilli(), 0L, 1),
        )
        assertEquals(23 * 60 * 60_000L, timeline.summary.unrecordedMs)
    }

    @Test
    fun proposedAndAcceptedRevisionStatesRemainDistinct() {
        val proposed = PlanRevision("p", "2026-12-13",
            now.toEpochMilli(), 2, "Proposed", "{}")
        val accepted = proposed.copy(id = "a", state = "Accepted")
        val proposedTimeline = buildDailyTimeline(
            LocalDate.parse("2026-12-13"), utc, proposed, emptyList(), emptyList(), reading,
        )
        val acceptedTimeline = buildDailyTimeline(
            LocalDate.parse("2026-12-13"), utc, accepted, emptyList(), emptyList(), reading,
        )
        assertEquals("Proposed", proposedTimeline.planState)
        assertEquals("Accepted", acceptedTimeline.planState)
        assertFalse(proposedTimeline.stale)
        assertFalse(acceptedTimeline.stale)
        assertTrue(proposedTimeline.planned.isEmpty())
    }

    private fun record(
        id: String,
        start: Long,
        end: Long,
        actual: Long,
    ) = ActivityRecord(
        id,
        ActivityDetails(id, "Education", null, 30, null, Intention.Unspecified, null, null),
        start,
        end,
        actual,
        Recording.Manual,
        Confidence.Estimated,
        false,
        "test",
        start,
        start,
    )

}
