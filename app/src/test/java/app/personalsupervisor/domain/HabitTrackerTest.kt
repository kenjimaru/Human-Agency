package app.personalsupervisor.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HabitTrackerTest {
    private val dailyHabit = Habit(
        id = 1L,
        title = "Read 20 pages",
        cadenceType = HabitCadenceType.DAILY,
        targetPerWeek = 7,
        archived = false,
        createdAtEpochMillis = 1_000L,
    )

    private val weeklyHabit = Habit(
        id = 2L,
        title = "Strength training",
        cadenceType = HabitCadenceType.WEEKLY_TARGET,
        targetPerWeek = 3,
        archived = false,
        createdAtEpochMillis = 2_000L,
    )

    @Test
    fun duplicateCheckInsOnSameDateDoNotInflateCountOrStreak() {
        val today = LocalDate.of(2026, 12, 18) // Friday
        val duplicateCheckIns = listOf(
            HabitCheckIn(1L, 1L, today, 100L),
            HabitCheckIn(2L, 1L, today, 200L),
            HabitCheckIn(3L, 1L, today.minusDays(1), 300L),
        )
        val progress = computeHabitProgress(dailyHabit, duplicateCheckIns, today)
        assertTrue(progress.completedToday)
        assertEquals(2, progress.completedThisWeek)
        assertEquals(2, progress.currentStreakDays)
        assertEquals(7, progress.lastSevenDays.size)
        assertTrue(progress.lastSevenDays[6].completed)
        assertTrue(progress.lastSevenDays[5].completed)
        assertFalse(progress.lastSevenDays[4].completed)
    }

    @Test
    fun sevenDayDotsWeeklyCountAndStreakWithGapComputeAccurately() {
        val today = LocalDate.of(2026, 12, 18) // Friday (week starts Mon 2026-12-14)
        val checkIns = listOf(
            HabitCheckIn(1L, 2L, today.minusDays(6), 10L), // Sat prior week
            HabitCheckIn(2L, 2L, today.minusDays(4), 20L), // Mon this week
            HabitCheckIn(3L, 2L, today.minusDays(2), 30L), // Wed this week
            HabitCheckIn(4L, 2L, today.minusDays(1), 40L), // Thu this week
        )
        val progress = computeHabitProgress(weeklyHabit, checkIns, today)
        assertFalse(progress.completedToday)
        assertEquals(3, progress.completedThisWeek) // Mon, Wed, Thu
        assertEquals(2, progress.currentStreakDays) // Wed, Thu (today not yet checked)
        assertEquals(
            listOf(true, false, true, false, true, true, false),
            progress.lastSevenDays.map { it.completed },
        )
    }

    @Test
    fun gapBeforeYesterdayResetsStreakToZero() {
        val today = LocalDate.of(2026, 12, 18)
        val checkIns = listOf(
            HabitCheckIn(1L, 1L, today.minusDays(2), 10L),
            HabitCheckIn(2L, 1L, today.minusDays(3), 20L),
        )
        val progress = computeHabitProgress(dailyHabit, checkIns, today)
        assertFalse(progress.completedToday)
        assertEquals(0, progress.currentStreakDays)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankHabitTitle() {
        validateHabitInput("   ", HabitCadenceType.DAILY, 7)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutOfRangeWeeklyTarget() {
        validateHabitInput("Stretch", HabitCadenceType.WEEKLY_TARGET, 7)
    }
}
