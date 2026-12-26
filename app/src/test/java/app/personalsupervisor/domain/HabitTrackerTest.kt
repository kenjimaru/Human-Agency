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

    @Test
    fun sixtySixDayCurveReachesStrongHabitAndSingleMissDoesNotReset() {
        val today = LocalDate.of(2026, 12, 24)
        val full66 = (65 downTo 0).mapIndexed { i, offset ->
            HabitCheckIn(i.toLong() + 1L, 1L, today.minusDays(offset.toLong()), 100L)
        }
        val strong = computeHabitProgress(dailyHabit, full66, today)
        assertTrue("Expected >= 90% at 66 days, got ${strong.strengthPercent}%", strong.strengthPercent >= 90)
        assertEquals(HabitStage.STRONG, strong.stage)
        assertEquals(null, strong.estimatedDaysToStrong)
        assertEquals(66, strong.longestStreakDays)
        assertEquals(100, strong.consistency30dPercent)
        assertEquals(30, strong.lastThirtyDays.size)

        // Missing a single day should only apply a gentle dip, never reset to zero.
        val withSingleMiss = full66.filter { it.localDate != today.minusDays(1) }
        val afterMiss = computeHabitProgress(dailyHabit, withSingleMiss, today)
        assertTrue("Single miss should stay strong (>85%), got ${afterMiss.strengthPercent}%", afterMiss.strengthPercent >= 85)
        assertEquals(HabitStage.STRONG, afterMiss.stage)
    }

    @Test
    fun freshHabitReportsEstimatedDaysToStrong() {
        val today = LocalDate.of(2026, 12, 24)
        val p = computeHabitProgress(dailyHabit, emptyList(), today)
        assertEquals(0, p.strengthPercent)
        assertEquals(HabitStage.STARTING, p.stage)
        assertTrue((p.estimatedDaysToStrong ?: 0) in 30..45)
    }

    @Test
    fun adjustableTargetFormationDaysScalesCurveAccurately() {
        val today = LocalDate.of(2026, 12, 24)
        val simple21 = (20 downTo 0).mapIndexed { i, offset ->
            HabitCheckIn(i.toLong() + 1L, 1L, today.minusDays(offset.toLong()), 100L)
        }
        val simpleResult = computeHabitProgress(dailyHabit, simple21, today, targetFormationDays = 21)
        assertEquals(21, simpleResult.targetFormationDays)
        assertTrue("21-day target should reach >= 90% at 21 days, got ${simpleResult.strengthPercent}%", simpleResult.strengthPercent >= 90)

        val complex90 = computeHabitProgress(dailyHabit, simple21, today, targetFormationDays = 90)
        assertEquals(90, complex90.targetFormationDays)
        assertTrue("90-day target should be lower than 21-day target after 21 days", complex90.strengthPercent < simpleResult.strengthPercent)
    }

    @Test
    fun dailyPulseBlendsFocusHabitsAndSleepCleanly() {
        val fresh = computeDailyPulse(0L, 0, 2, null)
        assertEquals(0, fresh.overallPercent)
        assertEquals("Fresh start", fresh.headline)

        val peak = computeDailyPulse(
            focusMillisToday = 180L * 60_000L,
            habitsDoneToday = 3,
            totalActiveHabits = 3,
            latestSleepMinutes = 450L,
        )
        assertEquals(100, peak.overallPercent)
        assertEquals("Peak flow", peak.headline)
    }
}
