package app.personalsupervisor.domain

import kotlin.math.roundToInt

data class DailyPulseSnapshot(
    val overallPercent: Int,
    val focusPercent: Int,
    val habitsPercent: Int,
    val sleepPercent: Int,
    val headline: String,
)

/**
 * Deterministic daily productivity pulse (0..100%) combining:
 * - Focus time logged today (target: 180 min / 3h)
 * - Active habits completed today
 * - Latest recorded sleep duration (target: 420 min / 7h)
 */
fun computeDailyPulse(
    focusMillisToday: Long,
    habitsDoneToday: Int,
    totalActiveHabits: Int,
    latestSleepMinutes: Long?,
    focusTargetMinutes: Int = 180,
): DailyPulseSnapshot {
    val focusMin = (focusMillisToday.coerceAtLeast(0L) / 60_000.0)
    val focusScore = (focusMin / focusTargetMinutes.coerceAtLeast(30)).coerceIn(0.0, 1.0)
    val habitsScore = if (totalActiveHabits > 0) {
        (habitsDoneToday.coerceAtLeast(0).toDouble() / totalActiveHabits.toDouble()).coerceIn(0.0, 1.0)
    } else null
    val sleepScore = latestSleepMinutes?.let { (it.coerceAtLeast(0L) / 420.0).coerceIn(0.0, 1.0) }

    var weighted = 0.0
    var weightSum = 0.0
    weighted += focusScore * 0.45
    weightSum += 0.45
    if (habitsScore != null) {
        weighted += habitsScore * 0.35
        weightSum += 0.35
    }
    if (sleepScore != null) {
        weighted += sleepScore * 0.20
        weightSum += 0.20
    }
    val overall = if (weightSum > 0.0) ((weighted / weightSum) * 100.0).roundToInt().coerceIn(0, 100) else 0
    val headline = when {
        overall >= 80 -> "Peak flow"
        overall >= 55 -> "Strong momentum"
        overall >= 25 -> "Building pace"
        else -> "Fresh start"
    }
    return DailyPulseSnapshot(
        overallPercent = overall,
        focusPercent = (focusScore * 100.0).roundToInt().coerceIn(0, 100),
        habitsPercent = ((habitsScore ?: 0.0) * 100.0).roundToInt().coerceIn(0, 100),
        sleepPercent = ((sleepScore ?: 0.0) * 100.0).roundToInt().coerceIn(0, 100),
        headline = headline,
    )
}
