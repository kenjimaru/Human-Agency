package app.personalsupervisor.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.domain.*
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AnalyticsRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val utc = ZoneOffset.UTC
    private val now = Instant.parse("2026-03-29T15:00:00Z")
    private val settings = PlanningSettings(
        wake = LocalTime.of(7, 0),
        bedtime = LocalTime.of(23, 0),
        workStart = LocalTime.of(8, 0),
        workEnd = LocalTime.of(18, 0),
    )

    @Test
    fun aggregatesPersistentRecordsAcrossRangesAndHandlesDeletedHistory() = runBlocking {
        val name = "analytics-repo-${UUID.randomUUID()}.db"
        val db = TaskDatabase.open(context, name)
        try {
            val clock = Clock.fixed(now, utc)
            val tasks = RoomTaskRepository(db, clock)
            val planning = PlanningRepository(db, clock)
            val accountability = AccountabilityRepository(db, clock)
            val interventions = InterventionRepository(db, clock, SupervisionPolicy(cooldownMinutes = 0))
            val analytics = AnalyticsRepository(db, clock)

            planning.save(settings)
            val taskId = tasks.create(TaskDetails("Synthetic analytics task", estimatedMinutes = 45, deadline = now.plusSeconds(3600)))
            tasks.setStatus(taskId, TaskStatus.Completed)

            // Current-period commitment completed on time
            val cStart = Instant.parse("2026-03-28T10:00:00Z")
            val pastAccountability = AccountabilityRepository(db, Clock.fixed(cStart, utc))
            val c1 = OperationalCommitment("c-cur", taskId, null, "Current objective", null,
                cStart, null, 45, cStart.plusSeconds(3600), CommitmentStatus.Proposed, CommitmentOrigin.Manual,
                cStart.minusSeconds(60), null, cStart, null)
            pastAccountability.propose(c1)
            pastAccountability.accept("c-cur", CommitmentTerms(cStart, 45, cStart.plusSeconds(3600), null, listOf(cStart.plusSeconds(1800))), utc, settings)
            val cp = pastAccountability.checkpoints("c-cur").first().single()
            AccountabilityRepository(db, Clock.fixed(cStart.plusSeconds(2100), utc)).report(
                ProgressReport("r-cur", "c-cur", cp.id, cStart.plusSeconds(2100),
                    ProgressExecutionStatus.Progressing, 60, 15, ObstacleClassification.UnderestimatedWorkload, null, null))
            AccountabilityRepository(db, Clock.fixed(cStart.plusSeconds(3000), utc)).transition("c-cur", CommitmentStatus.Completed)

            // Prior-period commitment cancelled (2026-03-20, falls in previous 7-day window 03-16..03-22)
            val prevStart = Instant.parse("2026-03-20T10:00:00Z")
            val prevAccountability = AccountabilityRepository(db, Clock.fixed(prevStart, utc))
            val cPrev = OperationalCommitment("c-prev", null, null, "Prior objective", null,
                prevStart, null, 30, prevStart.plusSeconds(1800), CommitmentStatus.Proposed, CommitmentOrigin.Manual,
                prevStart.minusSeconds(60), null, prevStart, null)
            prevAccountability.propose(cPrev)
            prevAccountability.accept("c-prev", CommitmentTerms(prevStart, 30, prevStart.plusSeconds(1800), null), utc, settings)
            prevAccountability.transition("c-prev", CommitmentStatus.Cancelled)

            // Unsolicited declined intervention then deleted history -> historyMayBeIncomplete = true
            val declinedId = "int-declined"
            interventions.insert(
                declinedId,
                InterventionIdentity(InterventionType.InitialAssignment, SupervisionTrigger.WorkingDayBegins, taskId, null, null, "fp-1", 2),
                """{"objective":"Synthetic analytics task"}""",
                now.plusSeconds(600),
            )
            interventions.transition(declinedId, InterventionStatus.Declined, now)
            interventions.recordNotificationPosted(declinedId, now.minusSeconds(60))
            assertEquals(1, interventions.deleteResolved())

            // Activity inside range
            db.activities().insert(ActivityRow(
                id = "act-1", title = "Synthetic analytics task", category = "Education", taskId = taskId,
                plannedMinutes = 45, description = null, intention = "Planned", evaluation = null, notes = null,
                start = cStart.toEpochMilli(), end = cStart.plusSeconds(2400).toEpochMilli(), actual = 40 * 60_000L,
                method = "Timer", confidence = "Measured", activeSlot = null, deviceId = "dev-1",
                created = cStart.toEpochMilli(), updated = cStart.plusSeconds(2400).toEpochMilli(),
                elapsedAtStart = null, boot = null,
            ))

            val startNs = System.nanoTime()
            val comparison = analytics.comparison(AnalyticsPeriodKind.Last7Days, utc)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            println("007E_ANALYTICS_PERF elapsedMs=$elapsedMs")

            val cur = comparison.current
            val prev = comparison.previous
            assertEquals(1, cur.commitments.completedCount)
            assertEquals(100.0, cur.commitments.completionRate.percentage!!, 0.01)
            assertEquals(1, cur.reporting.respondedCount)
            assertEquals(1, cur.reporting.onTimeResponsesCount)
            assertEquals(mapOf(ObstacleClassification.UnderestimatedWorkload to 1), cur.reporting.obstacles)
            assertTrue(cur.supervision.historyMayBeIncomplete)
            assertEquals(1, cur.supervision.retainedSupervisionNotificationCount)
            assertEquals(40L, cur.planning.recordedTotalMinutes)
            assertEquals(40L, cur.planning.recordedMeasuredMinutes)
            assertEquals(1, cur.planning.taskCompletions.completedCount)
            assertEquals(1, cur.planning.taskCompletions.onTimeCount)

            assertEquals(1, prev.commitments.cancelledCount)
            assertEquals(0, prev.commitments.completedCount)
            assertEquals(100.0, comparison.commitmentCompletionRateDelta!!, 0.01)
            assertEquals(1, comparison.completedCommitmentsDelta)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
