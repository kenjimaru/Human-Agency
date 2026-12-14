package app.personalsupervisor.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.domain.*
import app.personalsupervisor.platform.*
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Milestone 007 final qualification: full end-to-end accountability workflow,
 * lifecycle variant verification, cross-subsystem consistency, and scaled performance benchmarks.
 */
@RunWith(AndroidJUnit4::class)
class AccountabilityEndToEndQualificationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val utc = ZoneOffset.UTC
    private val baseTime = Instant.parse("2026-03-28T09:00:00Z")
    private val settings = PlanningSettings(
        wake = LocalTime.of(7, 0),
        bedtime = LocalTime.of(23, 0),
        workStart = LocalTime.of(8, 0),
        workEnd = LocalTime.of(18, 0),
    )
    private val policy = AccountabilityPolicy(
        assistanceEnabled = true,
        level = AccountabilityLevel.Level2Structured,
        permittedStartHour = 7,
        permittedEndHour = 22,
        quietStartHour = 22,
        quietEndHour = 7,
        maximumReminderFrequencyMinutes = 15,
    )

    private class AdjustableClock(var value: Instant) : Clock() {
        override fun instant(): Instant = value
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = fixed(value, zone)
    }

    @Test
    fun fullEndToEndWorkflowFromTaskCreationThroughAnalytics() = runBlocking {
        val name = "e2e-007f-${UUID.randomUUID()}.db"
        val db = TaskDatabase.open(context, name)
        try {
            val clock = AdjustableClock(baseTime)
            var elapsedMs = 10_000L
            val activityClock = ActivityClock { Reading(clock.millis(), elapsedMs, 1) }

            val tasks = RoomTaskRepository(db, clock)
            val planning = PlanningRepository(db, clock)
            val accountability = AccountabilityRepository(db, clock)
            val activities = RoomActivityRepository(db, activityClock) { "e2e-install" }
            val interventions = InterventionRepository(db, clock, SupervisionPolicy(cooldownMinutes = 0), activityClock)
            val analytics = AnalyticsRepository(db, clock, activityClock)

            val queue = object : SupervisionQueue {
                override fun ensurePeriodic() {}
                override fun evaluate(clockChanged: Boolean) {}
                override fun scheduleNext(at: Instant, replace: Boolean) {}
                override fun cancelScheduled() {}
            }
            val posted = mutableListOf<String>()
            val activeTags = mutableSetOf<String>()
            val delivery = object : SupervisionDelivery {
                override fun restriction(channel: ReminderChannel): String? = null
                override fun isActive(tag: String): Boolean = tag in activeTags
                override fun activeTags(): Set<String> = activeTags.toSet()
                override fun post(tag: String, interventionId: String, type: InterventionType, urgency: SupervisionUrgency, expires: Instant) {
                    posted += interventionId
                    activeTags += tag
                }
                override fun cancel(tag: String) { activeTags -= tag }
            }
            val options = MutableStateFlow(ReminderPreferences(enabled = true))
            val coordinator = SupervisionCoordinator(db, interventions, options, queue, delivery, clock, { utc })

            // 1. Task creation
            planning.save(settings)
            accountability.savePolicy(policy)
            val taskId = tasks.create(TaskDetails("Synthetic capstone analysis", estimatedMinutes = 45, deadline = baseTime.plusSeconds(4 * 3600)))

            // 2. Daily planning (propose + accept)
            val plan = planning.propose(utc, tasks.observeTasks().first(), day = LocalDate.of(2026, 3, 28))
            planning.accept(plan.id)

            // 3. Supervisor recommendation (proactive background evaluation + notification)
            val run = coordinator.evaluateAndNotify()
            val interventionId = checkNotNull(run.notifiedId)
            assertEquals(listOf(interventionId), posted)
            assertEquals(interventionId, coordinator.open(interventionId))
            assertTrue(activeTags.isEmpty())

            // 4 & 5. Explicit assignment acceptance -> Commitment creation
            val commitmentId = interventions.acceptAssignment(AcceptInterventionAssignment(interventionId), utc)
            val commitment = checkNotNull(db.accountability().commitment(commitmentId))
            assertEquals(CommitmentStatus.Accepted.name, commitment.status)
            assertEquals(taskId, commitment.taskId)

            // 6. Progress checkpoint generation
            val checkpoints = accountability.checkpoints(commitmentId).first()
            assertTrue(checkpoints.isNotEmpty())
            val firstCheckpoint = checkpoints.first()

            // 7. Activity recording (advance to proposed start + record 40 minutes)
            val startAt = Instant.ofEpochMilli(checkNotNull(commitment.acceptedStart))
            clock.value = startAt
            accountability.transition(commitmentId, CommitmentStatus.InProgress)
            activities.start(ActivityDetails("Synthetic capstone analysis", "Education", taskId, 45, null, Intention.Planned, null, null), "e2e-act")

            // 8. Progress reporting at checkpoint
            clock.value = firstCheckpoint.scheduled.plusSeconds(120)
            elapsedMs += DurationBetween(startAt, clock.value)
            accountability.report(ProgressReport(
                id = "e2e-report",
                commitmentId = commitmentId,
                checkpointId = firstCheckpoint.id,
                timestamp = clock.value,
                executionStatus = ProgressExecutionStatus.Progressing,
                progressPercent = 60,
                remainingMinutes = 20,
                obstacle = null,
                revisedCompletion = null,
                note = null,
            ))

            // 9. Stop activity, complete commitment and task
            val finishAt = startAt.plusSeconds(40 * 60)
            elapsedMs = 10_000L + 40 * 60_000L
            clock.value = finishAt
            activities.stop("e2e-act", acceptOverlap = true)
            accountability.transition(commitmentId, CommitmentStatus.Completed)
            tasks.setStatus(taskId, TaskStatus.Completed)

            // 10. Analytics presentation
            clock.value = finishAt.plusSeconds(60)
            val comparison = analytics.comparison(AnalyticsPeriodKind.Today, utc)
            val cur = comparison.current
            assertEquals(1, cur.commitments.acceptedCount)
            assertEquals(1, cur.commitments.completedCount)
            assertEquals(100.0, cur.commitments.completionRate.percentage!!, 0.01)
            assertEquals(100.0, cur.commitments.onTimeCompletionRate.percentage!!, 0.01)
            assertEquals(1, cur.reporting.respondedCount)
            assertEquals(1, cur.reporting.onTimeResponsesCount)
            assertEquals(1, cur.supervision.unsolicited.acceptedAssignmentsCount)
            assertEquals(100.0, cur.supervision.unsolicited.acceptanceRate.percentage!!, 0.01)
            assertEquals(40L, cur.planning.recordedTotalMinutes)
            assertEquals(40L, cur.planning.recordedMeasuredMinutes)
            assertEquals(1, cur.planning.daysWithAcceptedPlan)
            assertEquals(1, cur.planning.taskCompletions.completedCount)
            assertEquals(1, cur.planning.taskCompletions.onTimeCount)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun deletedDismissedOnlyHistoryFlagsIncompletenessInRoom() = runBlocking {
        val name = "e2e-history-${UUID.randomUUID()}.db"
        val db = TaskDatabase.open(context, name)
        try {
            val clock = AdjustableClock(baseTime)
            val interventions = InterventionRepository(db, clock, SupervisionPolicy(cooldownMinutes = 0))
            val analytics = AnalyticsRepository(db, clock)

            // Insert and dismiss (NOT decline) an intervention, then delete resolved history.
            interventions.insert(
                "dismiss-only",
                InterventionIdentity(InterventionType.InitialAssignment, SupervisionTrigger.WorkingDayBegins, "t1", null, null, "fp-d", 2),
                """{"objective":"Dismissed task"}""",
                baseTime.plusSeconds(600),
            )
            interventions.transition("dismiss-only", InterventionStatus.Dismissed, baseTime.plusSeconds(10))
            assertEquals(1, interventions.deleteResolved())

            // Even with 0 decline restrictions, historyMayBeIncomplete MUST be true!
            val report = analytics.comparison(AnalyticsPeriodKind.Today, utc).current
            assertEquals(0, report.supervision.retainedDeclineRestrictionCount)
            assertTrue(report.supervision.historyMayBeIncomplete)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun accountabilityHistoryDeletionRecordsMarkerOnlyWhenRowsRemovedAndPreservesActiveTimer() = runBlocking {
        val name = "e2e-acc-del-${UUID.randomUUID()}.db"
        val db = TaskDatabase.open(context, name)
        try {
            val clock = AdjustableClock(baseTime)
            val activityClock = ActivityClock { Reading(clock.millis(), 50_000L, 1) }
            val accountability = AccountabilityRepository(db, clock)
            val activities = RoomActivityRepository(db, activityClock) { "del-install" }
            val planning = PlanningRepository(db, clock)
            val analytics = AnalyticsRepository(db, clock, activityClock)
            planning.save(settings)

            // Deleting when empty must NOT write a history-deleted marker!
            accountability.deleteHistory()
            assertNull(db.interventions().restrictionTime(ACCOUNTABILITY_HISTORY_DELETED_KEY))
            val beforeReport = analytics.comparison(AnalyticsPeriodKind.Today, utc).current
            assertFalse(beforeReport.commitments.historyMayBeIncomplete)
            assertFalse(beforeReport.reporting.historyMayBeIncomplete)

            // Seed a commitment, accepted plan, and active timer.
            val taskId = RoomTaskRepository(db, clock).create(TaskDetails("Synthetic active work", estimatedMinutes = 30))
            val plan = planning.propose(utc, RoomTaskRepository(db, clock).observeTasks().first(), day = LocalDate.of(2026, 3, 28))
            planning.accept(plan.id)
            activities.start(ActivityDetails("Synthetic active work", "Education", taskId, 30, null, Intention.Planned, null, null), "active-keep")
            accountability.propose(OperationalCommitment("c-del", taskId, plan.id, "Synthetic objective", null,
                baseTime, null, 30, baseTime.plusSeconds(1800), CommitmentStatus.Proposed, CommitmentOrigin.Manual,
                baseTime, null, baseTime, null))
            accountability.accept("c-del", CommitmentTerms(baseTime, 30, baseTime.plusSeconds(1800), null), utc, settings)

            // Delete accountability history -> records timestamp, preserves active timer and accepted plan!
            clock.value = baseTime.plusSeconds(60)
            accountability.deleteHistory()
            val deletedAt = checkNotNull(db.interventions().restrictionTime(ACCOUNTABILITY_HISTORY_DELETED_KEY))
            assertEquals(clock.millis(), deletedAt)
            assertNotNull(db.activities().active())
            assertEquals(plan.id, db.planning().acceptedOn("2026-03-28")?.id)

            // Repeated deleteHistory when already empty must NOT overwrite the recorded timestamp.
            clock.value = baseTime.plusSeconds(120)
            accountability.deleteHistory()
            assertEquals(deletedAt, db.interventions().restrictionTime(ACCOUNTABILITY_HISTORY_DELETED_KEY))

            // Analytics flags both commitment and reporting history as potentially incomplete.
            val afterReport = analytics.comparison(AnalyticsPeriodKind.Today, utc).current
            assertTrue(afterReport.commitments.historyMayBeIncomplete)
            assertTrue(afterReport.reporting.historyMayBeIncomplete)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun recoveryWorkflowAndRecommendationDismissalPreserveAcceptedPlanCommitmentAndActiveTimer() = runBlocking {
        val name = "e2e-recovery-${UUID.randomUUID()}.db"
        val db = TaskDatabase.open(context, name)
        try {
            val clock = AdjustableClock(baseTime)
            val activityClock = ActivityClock { Reading(clock.millis(), 50_000L, 1) }
            val tasks = RoomTaskRepository(db, clock)
            val planning = PlanningRepository(db, clock)
            val accountability = AccountabilityRepository(db, clock)
            val activities = RoomActivityRepository(db, activityClock) { "rec-install" }
            val interventions = InterventionRepository(db, clock, SupervisionPolicy(cooldownMinutes = 0), activityClock)
            planning.save(settings)
            accountability.savePolicy(policy)

            val taskId = tasks.create(TaskDetails("Synthetic recovery task", estimatedMinutes = 45))
            val allTasks = tasks.observeTasks().first()
            val plan = planning.propose(utc, allTasks, day = LocalDate.of(2026, 3, 28))
            planning.accept(plan.id)
            accountability.propose(OperationalCommitment("c-keep", taskId, plan.id, "Keep commitment", null,
                baseTime, null, 45, baseTime.plusSeconds(2700), CommitmentStatus.Proposed, CommitmentOrigin.Manual,
                baseTime, null, baseTime, null))
            accountability.accept("c-keep", CommitmentTerms(baseTime, 45, baseTime.plusSeconds(2700), null), utc, settings)
            activities.start(ActivityDetails("Synthetic recovery task", "Education", taskId, 45, null, Intention.Planned, null, null), "timer-keep")

            val planBefore = db.planning().acceptedOn("2026-03-28")
            val commitmentBefore = db.accountability().commitment("c-keep")
            val activeBefore = db.activities().active()

            // Run deterministic recovery engine + dismiss an intervention.
            val candidate = RecoveryCandidate(allTasks.single(), null, 45)
            val recovery = RecoveryEngine.recommend(RecoveryContext(
                reason = RecoveryReason.Directionless,
                now = baseTime,
                active = activeBefore?.record(),
                acceptedTaskId = taskId,
                acceptedTitle = "Synthetic recovery task",
                recommended = candidate,
                candidates = listOf(candidate),
                availableMinutes = 120,
                protectedMinutes = 0,
                recreationUsedMinutes = 0,
                recreationBudgetMinutes = 60,
                conflicts = emptyList(),
                unresolvedDependencies = emptyList(),
                planningPaused = false,
                stalePlan = false,
                reportedCapacity = null,
            ))
            assertNotNull(recovery.strategy)
            interventions.insert(
                "dismiss-rec",
                InterventionIdentity(InterventionType.ReplanningProposal, SupervisionTrigger.ExplicitRequest, taskId, "c-keep", plan.id, "fp-rec", 2),
                """{"explanation":"Advisory"}""",
                baseTime.plusSeconds(600),
            )
            interventions.transition("dismiss-rec", InterventionStatus.Dismissed, baseTime.plusSeconds(10))

            assertEquals(planBefore, db.planning().acceptedOn("2026-03-28"))
            assertEquals(commitmentBefore, db.accountability().commitment("c-keep"))
            assertEquals(activeBefore, db.activities().active())
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun performanceBenchmarkAcrossScaledSyntheticDatasets() = runBlocking {
        for (size in listOf(20, 100, 300)) {
            val name = "perf-007f-$size-${UUID.randomUUID()}.db"
            val db = TaskDatabase.open(context, name)
            try {
                val clock = AdjustableClock(baseTime.plusSeconds(14 * 86400))
                val tasks = RoomTaskRepository(db, clock)
                val planning = PlanningRepository(db, clock)
                val interventions = InterventionRepository(db, clock, SupervisionPolicy(cooldownMinutes = 0))
                val analytics = AnalyticsRepository(db, clock)
                planning.save(settings)
                AccountabilityRepository(db, clock).savePolicy(policy)

                val dayZero = baseTime
                db.runInTransaction {
                    // Populate synthetic records spread across 14 days
                }
                for (i in 0 until size) {
                    val dayOffset = (i % 14).toLong()
                    val ts = dayZero.plusSeconds(dayOffset * 86400 + (i % 8) * 3600)
                    val tid = "perf-t-$i"
                    db.tasks().insert(TaskRow(
                        tid, "Synthetic task $i", null, "Education", null, 5, 30,
                        ts.plusSeconds(7200).toEpochMilli(),
                        if (i % 2 == 0) "Completed" else "Pending",
                        ts.toEpochMilli(), ts.toEpochMilli(),
                        if (i % 2 == 0) ts.plusSeconds(1800).toEpochMilli() else null,
                    ))
                    db.activities().insert(ActivityRow(
                        "perf-a-$i", "Synthetic work $i", "Education", tid, 30, null, "Planned",
                        null, null, ts.toEpochMilli(), ts.plusSeconds(1500).toEpochMilli(), 25 * 60_000L,
                        "Timer", "Measured", null, "perf-dev", ts.toEpochMilli(), ts.plusSeconds(1500).toEpochMilli(),
                        null, null,
                    ))
                    db.accountability().insertCommitment(CommitmentRow(
                        "perf-c-$i", tid, null, "Synthetic objective $i", null,
                        ts.toEpochMilli(), ts.toEpochMilli(), 30, ts.plusSeconds(3600).toEpochMilli(),
                        if (i % 3 == 0) "Completed" else "Cancelled", "Manual",
                        ts.toEpochMilli(), ts.toEpochMilli(), ts.toEpochMilli(),
                        if (i % 3 == 0) ts.plusSeconds(1800).toEpochMilli() else null,
                    ))
                }

                val t0 = System.nanoTime()
                val comp = analytics.comparison(AnalyticsPeriodKind.Last7Days, utc)
                val analyticsMs = (System.nanoTime() - t0) / 1_000_000L

                val t1 = System.nanoTime()
                interventions.supervisionContext(null, utc)
                val contextMs = (System.nanoTime() - t1) / 1_000_000L

                val t2 = System.nanoTime()
                interventions.reconcile(utc)
                val reconcileMs = (System.nanoTime() - t2) / 1_000_000L

                println("007F_PERF size=$size analyticsComparisonMs=$analyticsMs supervisionContextMs=$contextMs reconcileMs=$reconcileMs")
                assertTrue(comp.current.hasAnyObservation)
            } finally {
                db.close()
                context.deleteDatabase(name)
            }
        }
    }

    private fun DurationBetween(a: Instant, b: Instant): Long = (b.toEpochMilli() - a.toEpochMilli()).coerceAtLeast(0L)
}
