package app.personalsupervisor.domain

import app.personalsupervisor.ui.parseActivityTime
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class ActivityTest {
    private val zone = ZoneId.of("Europe/Prague")
    private val details = ActivityDetails("Fixture", "Education", null, 30, null,
        Intention.Unspecified, null, null)

    @Test
    fun allocatesAcrossMidnightAndShortDayWithoutDoubleCounting() {
        val start = Instant.parse("2026-03-28T22:30:00Z").toEpochMilli()
        val one = record("a", start, 3 * 3_600_000L)
        val two = record("b", start + 3_600_000L, 3_600_000)
        val records = listOf(one, two)
        assertEquals(1_800_000L, records.allocation(LocalDate.parse("2026-03-28"), zone).values.sum())
        assertEquals(9_000_000L, records.allocation(LocalDate.parse("2026-03-29"), zone).values.sum())
        val day = LocalDate.parse("2026-03-29")
        val midnight = day.atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(23 * 3_600_000L, listOf(record("c", midnight, 24 * 3_600_000L))
            .allocation(day, zone).values.sum())
    }

    @Test
    fun localInputRejectsGapsAndRequiresExplicitOverlapOffset() {
        assertThrows(IllegalArgumentException::class.java) {
            parseActivityTime("2026-03-29T02:30", zone)
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseActivityTime("2026-10-25T02:30", zone)
        }
        val early = parseActivityTime("2026-10-25T02:30+02:00", zone)
        val late = parseActivityTime("2026-10-25T02:30+01:00", zone)
        assertEquals(3_600_000L, late - early)
    }

    @Test
    fun unavailableBootIdentityDoesNotClaimMeasurement() {
        val timer = record("a", 1000, 0).copy(elapsedAtStart = 900, boot = null)
        assertEquals(4000L to Confidence.Uncertain, timer.timing(Reading(5000, 5900, null)))
    }

    private fun record(id: String, start: Long, duration: Long) = ActivityRecord(id, details,
        start, start + duration, duration, Recording.Manual, Confidence.Estimated, false, "fixture", start, start)
}
