package app.personalsupervisor.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SleepAnalyticsTest {
    private val zone = ZoneOffset.UTC

    @Test
    fun overnightWrapAroundCalculatesLatencyAndDurationCorrectly() {
        val wakeDate = LocalDate.of(2026, 12, 16)
        val (bedMs, sleepMs, wakeMs) = resolveOvernightSleepWindow(
            wakeDate = wakeDate,
            bedtime = LocalTime.of(23, 30),
            sleepTime = LocalTime.of(0, 10),
            wakeTime = LocalTime.of(7, 20),
            zone = zone,
        )
        val log = SleepLog(
            id = 1L,
            localDate = wakeDate,
            bedtimeEpochMillis = bedMs,
            sleepEpochMillis = sleepMs,
            wakeEpochMillis = wakeMs,
            note = null,
            createdAtEpochMillis = wakeMs,
        )
        assertEquals(40L, log.latencyMinutes)
        assertEquals(430L, log.durationMinutes)
        assertEquals("7h 10m", formatSleepDuration(log.durationMinutes))
        assertEquals("40m", formatSleepDuration(log.latencyMinutes))
    }

    @Test
    fun sevenDayAnalysisComputesAveragesAndHandlesEmptyOrPartialWeeks() {
        val today = LocalDate.of(2026, 12, 16)
        val empty = computeSleepAnalysis(emptyList(), today, zone, days = 7)
        assertEquals(0, empty.loggedNights)
        assertNull(empty.averageDurationMinutes)
        assertNull(empty.averageLatencyMinutes)

        val (b1, s1, w1) = resolveOvernightSleepWindow(
            today.minusDays(1),
            LocalTime.of(23, 30),
            LocalTime.of(0, 0),
            LocalTime.of(7, 0),
            zone,
        )
        val (b2, s2, w2) = resolveOvernightSleepWindow(
            today,
            LocalTime.of(0, 10),
            LocalTime.of(0, 30),
            LocalTime.of(7, 30),
            zone,
        )
        val outOfWindow = resolveOvernightSleepWindow(
            today.minusDays(10),
            LocalTime.of(22, 0),
            LocalTime.of(22, 15),
            LocalTime.of(5, 0),
            zone,
        )
        val logs = listOf(
            SleepLog(1L, today.minusDays(1), b1, s1, w1, null, w1),
            SleepLog(2L, today, b2, s2, w2, null, w2),
            SleepLog(3L, today.minusDays(10), outOfWindow.first, outOfWindow.second, outOfWindow.third, null, outOfWindow.third),
        )

        val analysis = computeSleepAnalysis(logs, today, zone, days = 7)
        assertEquals(7, analysis.daysRequested)
        assertEquals(2, analysis.loggedNights)
        // Both nights are 7h 00m = 420m; latencies 30m and 20m -> avg 25m
        assertEquals(420L, analysis.averageDurationMinutes)
        assertEquals(25L, analysis.averageLatencyMinutes)
        // Bedtimes 23:30 (-30m) and 00:10 (+10m) -> avg 23:50 (1430m), spread 40m
        assertEquals(23 * 60 + 50, analysis.averageBedtimeMinutesFromMidnight)
        assertEquals(40, analysis.bedtimeSpreadMinutes)
        // Wake times 07:00 and 07:30 -> avg 07:15 (435m), spread 30m
        assertEquals(7 * 60 + 15, analysis.averageWakeMinutesFromMidnight)
        assertEquals(30, analysis.wakeSpreadMinutes)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWakeNotAfterSleep() {
        validateSleepTimestamps(
            bedtimeEpochMillis = 1_000L,
            sleepEpochMillis = 2_000L,
            wakeEpochMillis = 2_000L,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsSleepBeforeBedtime() {
        validateSleepTimestamps(
            bedtimeEpochMillis = 2_000L,
            sleepEpochMillis = 1_000L,
            wakeEpochMillis = 5_000L,
        )
    }
}
