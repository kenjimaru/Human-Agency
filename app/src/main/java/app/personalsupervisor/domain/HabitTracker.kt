package app.personalsupervisor.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

enum class HabitCadenceType(val storageValue: String) {
    DAILY("DAILY"),
    WEEKLY_TARGET("WEEKLY_TARGET");

    companion object {
        fun fromStorage(value: String): HabitCadenceType =
            entries.firstOrNull { it.storageValue == value } ?: DAILY
    }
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
)

/**
 * Computes factual, non-gamified progress for [habit] as of [today]:
 * - [lastSevenDays]: chronological 7-day dot grid ending on [today].
 * - [completedThisWeek]: count of completed days within the ISO week (Mon..Sun) containing [today].
 * - [currentStreakDays]: consecutive completed local days ending on [today] (or [yesterday] if today is not yet checked).
 */
fun computeHabitProgress(
    habit: Habit,
    checkIns: List<HabitCheckIn>,
    today: LocalDate,
): HabitProgress {
    val completedDates = checkIns
        .filter { it.habitId == habit.id }
        .mapTo(mutableSetOf()) { it.localDate }

    val completedToday = today in completedDates
    val lastSeven = (6 downTo 0).map { offset ->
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

    return HabitProgress(
        habit = habit,
        completedToday = completedToday,
        lastSevenDays = lastSeven,
        completedThisWeek = thisWeekCount,
        currentStreakDays = streak,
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
