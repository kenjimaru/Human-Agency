package app.personalsupervisor.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

enum class HabitCadenceType(val storageValue: String) {
    DAILY("DAILY"),
    WEEKLY_TARGET("WEEKLY_TARGET");

    companion object {
        fun fromStorage(value: String): HabitCadenceType =
            entries.firstOrNull { it.storageValue == value } ?: DAILY
    }
}

enum class HabitStage(val label: String) {
    STARTING("Starting"),
    BUILDING("Building"),
    CONSOLIDATING("Consolidating"),
    STRONG("Strong habit"),
}

data class Habit(
    val id: Long,
    val title: String,
    val cadenceType: HabitCadenceType,
    val targetPerWeek: Int,
    val archived: Boolean,
    val createdAtEpochMillis: Long,
) {
    val cadenceLabel: String
        get() = if (cadenceType == HabitCadenceType.DAILY) "Daily" else "$targetPerWeek / week"
}

data class HabitCheckIn(
    val id: Long,
    val habitId: Long,
    val localDate: LocalDate,
    val completedAtEpochMillis: Long,
)

data class HabitDayDot(
    val date: LocalDate,
    val completed: Boolean,
)

data class HabitProgress(
    val habit: Habit,
    val completedToday: Boolean,
    val lastSevenDays: List<HabitDayDot>,
    val completedThisWeek: Int,
    val currentStreakDays: Int,
    val longestStreakDays: Int = 0,
    val totalCheckIns: Int = 0,
    val consistency30dPercent: Int = 0,
    val strengthPercent: Int = 0,
    val stage: HabitStage = HabitStage.STARTING,
    val estimatedDaysToStrong: Int? = 66,
    val targetFormationDays: Int = HABIT_FORMATION_REFERENCE_DAYS,
    val lastThirtyDays: List<HabitDayDot> = emptyList(),
    val diagnosticNote: String = "Start with today's check-in to build momentum.",
)

/** Average days to automaticity plateau from Lally et al. (2009). */
const val HABIT_FORMATION_REFERENCE_DAYS = 66
val HABIT_TARGET_DAY_PRESETS = listOf(21, 45, 66, 90, 120)
private const val STRONG_HABIT_THRESHOLD = 0.80

/**
 * Computes factual, non-gamified progress and habit strength diagnostics for [habit] as of [today].
 * Uses an asymptotic curve inspired by Lally et al. (2009):
 * - Consistent completions build toward plateau (~[targetFormationDays] days; default 66).
 * - A single missed day applies only a gentle dip (does not reset to zero).
 */
fun computeHabitProgress(
    habit: Habit,
    checkIns: List<HabitCheckIn>,
    today: LocalDate,
    targetFormationDays: Int = HABIT_FORMATION_REFERENCE_DAYS,
): HabitProgress {
    val safeTargetDays = targetFormationDays.coerceIn(7, 365)
    val timeConstant = safeTargetDays / 3.0 // reaches ~95% at safeTargetDays consecutive days
    val dailyGainRate = 1.0 - exp(-1.0 / timeConstant)
    val completedDates = checkIns
        .filter { it.habitId == habit.id && !it.localDate.isAfter(today) }
        .mapTo(mutableSetOf()) { it.localDate }

    val completedToday = today in completedDates
    val lastSeven = (6 downTo 0).map { offset ->
        val day = today.minusDays(offset.toLong())
        HabitDayDot(date = day, completed = day in completedDates)
    }
    val lastThirty = (29 downTo 0).map { offset ->
        val day = today.minusDays(offset.toLong())
        HabitDayDot(date = day, completed = day in completedDates)
    }

    val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val weekEnd = weekStart.plusDays(6)
    val thisWeekCount = completedDates.count { !it.isBefore(weekStart) && !it.isAfter(weekEnd) }

    var streak = 0
    var cursor = if (completedToday) today else today.minusDays(1)
    while (cursor in completedDates) {
        streak++
        cursor = cursor.minusDays(1)
    }

    // Longest consecutive streak
    val sortedDates = completedDates.sorted()
    var longestStreak = 0
    var run = 0
    var prevDate: LocalDate? = null
    for (d in sortedDates) {
        run = if (prevDate != null && prevDate.plusDays(1) == d) run + 1 else 1
        if (run > longestStreak) longestStreak = run
        prevDate = d
    }

    // 30-day rolling consistency
    val windowStart = today.minusDays(29)
    val earliest = sortedDates.firstOrNull()
    val observedDays = if (earliest == null) {
        1
    } else {
        val start = if (earliest.isAfter(windowStart)) earliest else windowStart
        (ChronoUnit.DAYS.between(start, today).toInt() + 1).coerceIn(1, 30)
    }
    val completedLast30 = lastThirty.count { it.completed }
    val expectedLast30 = if (habit.cadenceType == HabitCadenceType.DAILY) {
        observedDays.toDouble()
    } else {
        ((observedDays / 7.0) * habit.targetPerWeek).coerceAtLeast(1.0)
    }
    val consistency30d = ((completedLast30 / expectedLast30) * 100.0).roundToInt().coerceIn(0, 100)

    // Asymptotic 66-day habit strength model
    var strength = 0.0
    var consecutiveMisses = 0
    val isDaily = habit.cadenceType == HabitCadenceType.DAILY
    val effectiveGainRate = if (isDaily) {
        dailyGainRate
    } else {
        1.0 - exp(-7.0 / (timeConstant * habit.targetPerWeek.coerceIn(1, 6)))
    }
    if (earliest != null) {
        var day: LocalDate = earliest
        while (!day.isAfter(today)) {
            if (day in completedDates) {
                strength += (1.0 - strength) * effectiveGainRate
                consecutiveMisses = 0
            } else {
                // Don't penalize "today" yet if not over
                if (day != today) {
                    val weeklyOnTrack = !isDaily && (0..6).count { day.minusDays(it.toLong()) in completedDates } >= habit.targetPerWeek
                    if (!weeklyOnTrack) {
                        consecutiveMisses++
                        val decay = if (consecutiveMisses == 1) 0.975 else 0.955
                        strength *= decay
                    }
                }
            }
            day = day.plusDays(1)
        }
    }
    val strengthPercent = (strength * 100.0).roundToInt().coerceIn(0, 100)
    val stage = when {
        strengthPercent >= 80 -> HabitStage.STRONG
        strengthPercent >= 50 -> HabitStage.CONSOLIDATING
        strengthPercent >= 20 -> HabitStage.BUILDING
        else -> HabitStage.STARTING
    }

    val estimatedDaysToStrong = if (strength >= STRONG_HABIT_THRESHOLD) {
        null
    } else {
        // Solve: 1 - (1 - s) * (1 - r)^n >= 0.80
        val ratio = (1.0 - STRONG_HABIT_THRESHOLD) / (1.0 - strength).coerceAtLeast(0.0001)
        val repsNeeded = ceil(ln(ratio) / ln(1.0 - effectiveGainRate)).toInt().coerceAtLeast(1)
        if (isDaily) {
            repsNeeded
        } else {
            ceil(repsNeeded * (7.0 / habit.targetPerWeek.coerceIn(1, 6))).toInt()
        }
    }

    val diagnosticNote = when {
        completedDates.isEmpty() -> "No check-ins yet — day 1 starts your $safeTargetDays-day curve."
        stage == HabitStage.STRONG -> "Strong habit (${consistency30d}% 30d consistency). Keep protecting the routine."
        consecutiveMisses >= 2 -> "$consecutiveMisses missed days in a row softened momentum — one check-in stabilizes it."
        consecutiveMisses == 1 -> "Single miss barely dents your curve. Resume today to keep building."
        estimatedDaysToStrong != null -> "On track — ~$estimatedDaysToStrong consistent days to reach a strong habit (80%)."
        else -> "Keep going — steady reps lock in automaticity."
    }

    return HabitProgress(
        habit = habit,
        completedToday = completedToday,
        lastSevenDays = lastSeven,
        completedThisWeek = thisWeekCount,
        currentStreakDays = streak,
        longestStreakDays = longestStreak,
        totalCheckIns = completedDates.size,
        consistency30dPercent = consistency30d,
        strengthPercent = strengthPercent,
        stage = stage,
        estimatedDaysToStrong = estimatedDaysToStrong,
        targetFormationDays = safeTargetDays,
        lastThirtyDays = lastThirty,
        diagnosticNote = diagnosticNote,
    )
}

fun validateHabitInput(title: String, cadenceType: HabitCadenceType, targetPerWeek: Int) {
    require(title.trim().isNotEmpty()) { "Habit title cannot be blank." }
    if (cadenceType == HabitCadenceType.DAILY) {
        require(targetPerWeek == 7) { "Daily habits must have a target of 7 per week." }
    } else {
        require(targetPerWeek in 1..6) { "Weekly target must be between 1 and 6." }
    }
}
