package app.personalsupervisor.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class SleepLog(
    val id: Long,
    val localDate: LocalDate,
    val bedtimeEpochMillis: Long,
    val sleepEpochMillis: Long,
    val wakeEpochMillis: Long,
    val note: String?,
    val createdAtEpochMillis: Long,
) {
    val latencyMinutes: Long
        get() = ((sleepEpochMillis - bedtimeEpochMillis).coerceAtLeast(0L)) / 60_000L

    val durationMinutes: Long
        get() = ((wakeEpochMillis - sleepEpochMillis).coerceAtLeast(0L)) / 60_000L
}

data class SleepPeriodAnalysis(
    val daysRequested: Int,
    val loggedNights: Int,
    val averageDurationMinutes: Long?,
    val averageLatencyMinutes: Long?,
    val averageBedtimeMinutesFromMidnight: Int?,
    val averageWakeMinutesFromMidnight: Int?,
    val bedtimeSpreadMinutes: Int?,
    val wakeSpreadMinutes: Int?,
)

fun validateSleepTimestamps(
    bedtimeEpochMillis: Long,
    sleepEpochMillis: Long,
    wakeEpochMillis: Long,
) {
    require(sleepEpochMillis >= bedtimeEpochMillis) {
        "Fell asleep time cannot be earlier than bedtime."
    }
    require(wakeEpochMillis > sleepEpochMillis) {
        "Wake-up time must be after fell asleep time."
    }
}

/**
 * Resolves overnight wrap-around timestamps anchored to the morning/wake [wakeDate].
 * Example: wakeDate=2026-12-16, bedtime=23:30, sleep=00:10, wake=07:20 ->
 * bedtime is 2026-12-15T23:30, sleep is 2026-12-16T00:10, wake is 2026-12-16T07:20.
 */
fun resolveOvernightSleepWindow(
    wakeDate: LocalDate,
    bedtime: LocalTime,
    sleepTime: LocalTime,
    wakeTime: LocalTime,
    zone: ZoneId,
): Triple<Long, Long, Long> {
    val wakeInstant = wakeDate.atTime(wakeTime).atZone(zone).toInstant()
    val sleepDate = if (sleepTime.isAfter(wakeTime)) wakeDate.minusDays(1) else wakeDate
    val sleepInstant = sleepDate.atTime(sleepTime).atZone(zone).toInstant()
    val bedtimeDate = if (bedtime.isAfter(sleepTime)) sleepDate.minusDays(1) else sleepDate
    val bedtimeInstant = bedtimeDate.atTime(bedtime).atZone(zone).toInstant()
    val bMs = bedtimeInstant.toEpochMilli()
    val sMs = sleepInstant.toEpochMilli()
    val wMs = wakeInstant.toEpochMilli()
    validateSleepTimestamps(bMs, sMs, wMs)
    return Triple(bMs, sMs, wMs)
}

fun computeSleepAnalysis(
    logs: List<SleepLog>,
    today: LocalDate,
    zone: ZoneId,
    days: Int = 7,
): SleepPeriodAnalysis {
    val start = today.minusDays((days - 1).coerceAtLeast(0).toLong())
    val inWindow = logs.filter { !it.localDate.isBefore(start) && !it.localDate.isAfter(today) }
    if (inWindow.isEmpty()) {
        return SleepPeriodAnalysis(
            daysRequested = days,
            loggedNights = 0,
            averageDurationMinutes = null,
            averageLatencyMinutes = null,
            averageBedtimeMinutesFromMidnight = null,
            averageWakeMinutesFromMidnight = null,
            bedtimeSpreadMinutes = null,
            wakeSpreadMinutes = null,
        )
    }
    val loggedNights = inWindow.map { it.localDate }.distinct().size
    val avgDuration = inWindow.map { it.durationMinutes }.average().roundToLong()
    val avgLatency = inWindow.map { it.latencyMinutes }.average().roundToLong()

    // Anchor bedtime around 18:00 (-360..+1079 relative to midnight) so 23:30 (-30) and 00:10 (+10) average cleanly.
    val bedtimeOffsets = inWindow.map { log ->
        val t = Instant.ofEpochMilli(log.bedtimeEpochMillis).atZone(zone).toLocalTime()
        val mins = t.hour * 60 + t.minute
        if (mins >= 18 * 60) mins - 24 * 60 else mins
    }
    val wakeOffsets = inWindow.map { log ->
        val t = Instant.ofEpochMilli(log.wakeEpochMillis).atZone(zone).toLocalTime()
        t.hour * 60 + t.minute
    }

    val avgBedtime = Math.floorMod(bedtimeOffsets.average().roundToInt(), 24 * 60)
    val avgWake = Math.floorMod(wakeOffsets.average().roundToInt(), 24 * 60)
    val bedtimeSpread = (bedtimeOffsets.max() - bedtimeOffsets.min()).coerceAtLeast(0)
    val wakeSpread = (wakeOffsets.max() - wakeOffsets.min()).coerceAtLeast(0)

    return SleepPeriodAnalysis(
        daysRequested = days,
        loggedNights = loggedNights,
        averageDurationMinutes = avgDuration,
        averageLatencyMinutes = avgLatency,
        averageBedtimeMinutesFromMidnight = avgBedtime,
        averageWakeMinutesFromMidnight = avgWake,
        bedtimeSpreadMinutes = bedtimeSpread,
        wakeSpreadMinutes = wakeSpread,
    )
}

fun formatSleepDuration(minutes: Long): String {
    val safe = minutes.coerceAtLeast(0L)
    val h = safe / 60L
    val m = safe % 60L
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}

fun formatMinutesOfDay(minutesFromMidnight: Int, twelveHour: Boolean): String {
    val normalized = Math.floorMod(minutesFromMidnight, 24 * 60)
    val time = LocalTime.of(normalized / 60, normalized % 60)
    val pattern = if (twelveHour) "h:mm a" else "HH:mm"
    return time.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
}
