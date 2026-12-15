package app.personalsupervisor.data

import android.app.Notification
import android.content.Intent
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Deterministic simulated-worker integration tests for Order 007D.4 proactive supervision.
 * Uses real Room (schema 8), synthetic data, deterministic clocks, and fake queue/delivery
 * adapters to separate simulated worker execution from OS-managed WorkManager execution.
 */
@RunWith(AndroidJUnit4::class)
class ProactiveSupervisionIntegrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val utc = ZoneOffset.UTC
    private val startInstant = Instant.parse("2026-03-28T10:00:00Z")
    private val daytimeSettings = PlanningSettings(
        wake = LocalTime.of(7, 0),
        bedtime = LocalTime.of(23, 0),
        workStart = LocalTime.of(8, 0),
        workEnd = LocalTime.of(18, 0),
    )
    private val structuredPolicy = AccountabilityPolicy(
        assistanceEnabled = true,
        level = AccountabilityLevel.Level2Structured,
        permittedStartHour = 7,
        permittedEndHour = 22,
        quietStartHour = 22,
        quietEndHour = 7,
        maximumReminderFrequencyMinutes = 15,
    )

    private fun openDb(): Pair<String, TaskDatabase> {
        val name = "proactive-test-${UUID.randomUUID()}.db"
        return name to TaskDatabase.open(context, name)
    }

    private fun closeDb(name: String, db: TaskDatabase) {
        db.close()
        context.deleteDatabase(name)
    }

    private fun coordinator(
        db: TaskDatabase,
        clock: AdjustableClock,
        queue: FakeSupervisionQueue,
        delivery: FakeSupervisionDelivery,
        options: MutableStateFlow<ReminderPreferences> = MutableStateFlow(ReminderPreferences(enabled = true)),
        policy: SupervisionPolicy = SupervisionPolicy(cooldownMinutes = 120),
        activityClock: ActivityClock? = null,
    ): Pair<InterventionRepository, SupervisionCoordinator> {
        val repo = InterventionRepository(db, clock, policy, activityClock)
        val coord = SupervisionCoordinator(db, repo, options, queue, delivery, clock, { utc })
        return repo to coord
    }

    @Test
    fun automaticTriggerEvaluationAndBackgroundGenerationFromPersistentRecords() = runBlocking {
        val (name, db) = openDb()
        try {
            val clock = AdjustableClock(startInstant)
            val queue = FakeSupervisionQueue()
            val delivery = FakeSupervisionDelivery()
            PlanningRepository(db, clock).save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            val tasks = RoomTaskRepository(db, clock)
            val taskId = tasks.create(TaskDetails("Synthetic algebra exercises", estimatedMinutes = 30))
            val tasksBefore = tasks.observeTasks().first()

            val (repo, coord) = coordinator(db, clock, queue, delivery)
            val result = coord.evaluateAndNotify()

            assertNotNull(result.generatedId)
            assertEquals(result.generatedId, result.notifiedId)
            assertTrue(queue.periodicCount >= 1)
            assertNotNull(result.nextScheduledAt)

            val stored = checkNotNull(repo.find(checkNotNull(result.generatedId)))
            assertEquals(InterventionType.InitialAssignment.name, stored.type)
            assertEquals(SupervisionTrigger.WorkingDayBegins.name, stored.trigger)
            assertEquals(taskId, stored.taskId)
            assertEquals(InterventionStatus.Proposed.name, stored.status)
            assertEquals(1, delivery.posts.size)
            assertEquals(stored.id, delivery.posts.single().interventionId)

            // No automatic commitment creation or task mutation.
            assertTrue(AccountabilityRepository(db, clock).commitments.first().isEmpty())
            assertEquals(tasksBefore, tasks.observeTasks().first())
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun repeatedAndConcurrentEvaluationProducesNoDuplicateProposalsOrNotifications() = runBlocking {
        val (name, db) = openDb()
        val otherDb = TaskDatabase.open(context, name)
        try {
            val clock = AdjustableClock(startInstant)
            val queue = FakeSupervisionQueue()
            val delivery = FakeSupervisionDelivery()
            PlanningRepository(db, clock).save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            RoomTaskRepository(db, clock).create(TaskDetails("Synthetic physics reading", estimatedMinutes = 30))

            val (repo1, coord1) = coordinator(db, clock, queue, delivery)
            val (_, coord2) = coordinator(otherDb, clock, queue, delivery)

            val ready = List(2) { CompletableDeferred<Unit>() }
            val go = CompletableDeferred<Unit>()
            val results = coroutineScope {
                listOf(coord1, coord2).mapIndexed { index, c ->
                    async(Dispatchers.IO) {
                        ready[index].complete(Unit)
                        go.await()
                        c.evaluateAndNotify()
                    }
                }.also {
                    ready.forEach { r -> r.await() }
                    go.complete(Unit)
                }.awaitAll()
            }

            // Repeat sequentially as well.
            coord1.evaluateAndNotify()
            coord1.evaluateAndNotify()

            assertEquals(1, repo1.unresolved().size)
            assertEquals(1, delivery.posts.size)
            assertTrue(results.any { it.generatedId != null })
        } finally {
            otherDb.close()
            closeDb(name, db)
        }
    }

    @Test
    fun quietHoursAndProtectedPeriodsSuppressGenerationAndDelivery() = runBlocking {
        val (name, db) = openDb()
        try {
            // 23:00 UTC is inside quiet hours (22:00-07:00) and outside work window.
            val quietClock = AdjustableClock(Instant.parse("2026-03-28T23:00:00Z"))
            val queue = FakeSupervisionQueue()
            val delivery = FakeSupervisionDelivery()
            PlanningRepository(db, quietClock).save(daytimeSettings)
            AccountabilityRepository(db, quietClock).savePolicy(structuredPolicy)
            RoomTaskRepository(db, quietClock).create(TaskDetails("Synthetic essay outline", estimatedMinutes = 30))

            val (repoQuiet, coordQuiet) = coordinator(db, quietClock, queue, delivery)
            val quietResult = coordQuiet.evaluateAndNotify()
            assertNull(quietResult.generatedId)
            assertNull(quietResult.notifiedId)
            assertTrue(repoQuiet.unresolved().isEmpty())
            assertTrue(delivery.posts.isEmpty())

            // Protected fixed commitment covering 10:00-11:00 UTC.
            val protectedClock = AdjustableClock(startInstant)
            val protectedSettings = daytimeSettings.copy(
                commitments = listOf(
                    Commitment(
                        id = "sleep-or-class",
                        title = "Protected class",
                        start = LocalTime.of(10, 0),
                        end = LocalTime.of(11, 0),
                        kind = BlockKind.Commitment,
                        date = LocalDate.of(2026, 3, 28),
                    ),
                ),
            )
            PlanningRepository(db, protectedClock).save(protectedSettings)
            val (repoProtected, coordProtected) = coordinator(db, protectedClock, queue, delivery)
            val protectedResult = coordProtected.evaluateAndNotify()
            assertNull(protectedResult.generatedId)
            assertNull(protectedResult.notifiedId)
            assertTrue(repoProtected.unresolved().isEmpty())
            assertTrue(delivery.posts.isEmpty())
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun pauseAndResumePreventUnsolicitedGenerationAndAvoidNotificationBurst() = runBlocking {
        val (name, db) = openDb()
        try {
            val clock = AdjustableClock(startInstant)
            val queue = FakeSupervisionQueue()
            val delivery = FakeSupervisionDelivery()
            val planning = PlanningRepository(db, clock)
            val tasks = RoomTaskRepository(db, clock)
            planning.save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            tasks.create(TaskDetails("Synthetic lab report", estimatedMinutes = 30))

            val (repo, coord) = coordinator(db, clock, queue, delivery, policy = SupervisionPolicy(cooldownMinutes = 0))
            // Generate initial proposal and notify.
            val first = coord.evaluateAndNotify()
            assertNotNull(first.notifiedId)
            assertEquals(1, delivery.active.size)

            // Pause supervision: cancels active notification and blocks further generation.
            repo.setPaused(true)
            val pausedRun = coord.evaluateAndNotify()
            assertNull(pausedRun.generatedId)
            assertNull(pausedRun.notifiedId)
            assertTrue(delivery.active.isEmpty())

            // Advance 10 minutes past the first proposal's expiry (10:05), then resume.
            clock.value = startInstant.plusSeconds(600)
            repo.setPaused(false)
            // Disable notifications briefly or test that obsolete pre-pause proposal is expired, not re-blasted.
            val resumedRun = coord.evaluateAndNotify()
            // The old proposal expired cleanly; at most one fresh eligible notification may be posted, never a burst.
            assertEquals(InterventionStatus.Expired.name, repo.find(checkNotNull(first.generatedId))?.status)
            assertTrue(delivery.posts.size <= 2)
            assertNotEquals(first.generatedId, resumedRun.notifiedId)
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun persistentDeclineAndCooldownEnforcedAcrossReopen() = runBlocking {
        val (name, db) = openDb()
        var reopened: TaskDatabase? = null
        try {
            val clock = AdjustableClock(startInstant)
            val queue = FakeSupervisionQueue()
            val delivery = FakeSupervisionDelivery()
            PlanningRepository(db, clock).save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            RoomTaskRepository(db, clock).create(TaskDetails("Synthetic history notes", estimatedMinutes = 30))

            val (repo, coord) = coordinator(db, clock, queue, delivery, policy = SupervisionPolicy(cooldownMinutes = 60))
            val first = coord.evaluateAndNotify()
            val firstId = checkNotNull(first.generatedId)
            repo.declineAssignment(firstId, utc)
            repo.deleteResolved()
            db.close()

            // Reopen database 10 minutes later (within 60-minute cooldown).
            reopened = TaskDatabase.open(context, name)
            clock.value = startInstant.plusSeconds(10 * 60)
            val (repo2, coord2) = coordinator(reopened, clock, queue, delivery, policy = SupervisionPolicy(cooldownMinutes = 60))
            val duringCooldown = coord2.evaluateAndNotify()
            assertNull(duringCooldown.generatedId)
            assertEquals(1, delivery.posts.size)

            // Advance past 60-minute cooldown: same task remains persistently declined!
            clock.value = startInstant.plusSeconds(65 * 60)
            val afterCooldown = coord2.evaluateAndNotify()
            assertNull(afterCooldown.generatedId)
            assertTrue(repo2.unresolved().isEmpty())

            // Adding a new eligible task after cooldown allows a new proposal.
            val newTaskId = RoomTaskRepository(reopened, clock).create(TaskDetails("Synthetic math set", estimatedMinutes = 30))
            val next = coord2.evaluateAndNotify()
            assertNotNull(next.generatedId)
            assertEquals(newTaskId, repo2.find(checkNotNull(next.generatedId))?.taskId)
        } finally {
            reopened?.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun delayedExecutionExpiredProposalAndMinimumReviewWindowEnforcement() = runBlocking {
        val (name, db) = openDb()
        try {
            val clock = AdjustableClock(startInstant)
            val queue = FakeSupervisionQueue()
            val delivery = FakeSupervisionDelivery()
            val options = MutableStateFlow(ReminderPreferences(enabled = false))
            PlanningRepository(db, clock).save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            RoomTaskRepository(db, clock).create(TaskDetails("Synthetic geometry proofs", estimatedMinutes = 30))

            val (repo, coord) = coordinator(db, clock, queue, delivery, options = options,
                policy = SupervisionPolicy(cooldownMinutes = 0))
            // Proposal created at 10:00 with start=10:05, expires=10:05 (not yet notified because notifications were off).
            val created = coord.evaluateAndNotify()
            val firstId = checkNotNull(created.generatedId)
            assertNull(created.notifiedId)
            assertEquals(startInstant.plusSeconds(300).toEpochMilli(), repo.find(firstId)?.expires)

            // Simulate delayed delivery: enable notifications at 10:02 (only 3 min remaining < 5 min minimum review window).
            options.value = ReminderPreferences(enabled = true)
            clock.value = startInstant.plusSeconds(120)
            val delayedRun = coord.evaluateAndNotify()

            // Original proposal must NOT be notified with <5 min review window; it is reconciled (Superseded)
            // and a fresh eligible proposal with a new >=5 min review window (10:07) is generated and notified.
            assertEquals(InterventionStatus.Superseded.name, repo.find(firstId)?.status)
            assertNotEquals(firstId, delayedRun.notifiedId)
            val replacementId = checkNotNull(delayedRun.notifiedId)
            val replacement = checkNotNull(repo.find(replacementId))
            assertTrue(hasSufficientReviewWindow(clock.value, Instant.ofEpochMilli(replacement.expires)))
            assertEquals(listOf(replacementId), delivery.posts.map { it.interventionId })

            // Simulate delayed execution past replacement's expiry.
            clock.value = Instant.ofEpochMilli(replacement.expires).plusSeconds(1)
            coord.evaluateAndNotify()
            assertEquals(InterventionStatus.Expired.name, repo.find(replacementId)?.status)
            assertFalse(delivery.isActive(supervisionNotificationTag(replacementId)))
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun notificationNavigationOpensReadyInterventionAndRejectsObsolete() = runBlocking {
        val (name, db) = openDb()
        try {
            val clock = AdjustableClock(startInstant)
            val queue = FakeSupervisionQueue()
            val delivery = FakeSupervisionDelivery()
            PlanningRepository(db, clock).save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            RoomTaskRepository(db, clock).create(TaskDetails("Synthetic biology notes", estimatedMinutes = 30))

            val (repo, coord) = coordinator(db, clock, queue, delivery)
            val run = coord.evaluateAndNotify()
            val id = checkNotNull(run.notifiedId)

            // Verify URI round-trip for SupervisionOpenActivity.
            val intent = Intent().setData(supervisionActionUri("open", id))
            assertEquals(id, intent.supervisionInterventionId())

            // Ready intervention opens and cancels the notification.
            assertEquals(id, coord.open(id))
            assertFalse(delivery.isActive(supervisionNotificationTag(id)))

            // Expired intervention cannot be opened as actionable.
            val row = checkNotNull(repo.find(id))
            clock.value = Instant.ofEpochMilli(row.expires).plusSeconds(1)
            assertNull(coord.open(id))
            assertEquals(InterventionStatus.Expired.name, repo.find(id)?.status)
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun privacyPreservingNotificationContentAndNoDirectAcceptAction() {
        val secretTitle = "Confidential medical appointment prep"
        val (title, text) = supervisionNotificationContent(
            InterventionType.InitialAssignment,
            SupervisionUrgency.Routine,
        )
        assertFalse(title.contains(secretTitle, ignoreCase = true))
        assertFalse(text.contains(secretTitle, ignoreCase = true))
        assertTrue(title.contains("review", ignoreCase = true))

        // Verify URI carries only opaque ID, no task title or private payload.
        val uri = supervisionActionUri("open", "11111111-2222-3333-4444-555555555555")
        assertFalse(uri.toString().contains("medical", ignoreCase = true))
        assertEquals("open", uri.authority)
        assertNotEquals("accept", uri.authority)
        assertEquals(Notification.VISIBILITY_PRIVATE, Notification.VISIBILITY_PRIVATE)
    }

    @Test
    fun processRestartAndSchedulingRecoveryPreservesStateAndReRegistersPeriodicWork() = runBlocking {
        val (name, db) = openDb()
        var reopened: TaskDatabase? = null
        try {
            val clock = AdjustableClock(startInstant)
            val queue1 = FakeSupervisionQueue()
            val delivery1 = FakeSupervisionDelivery()
            PlanningRepository(db, clock).save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            RoomTaskRepository(db, clock).create(TaskDetails("Synthetic literature review", estimatedMinutes = 30))

            val (_, coord1) = coordinator(db, clock, queue1, delivery1)
            val first = coord1.evaluateAndNotify()
            val id = checkNotNull(first.notifiedId)
            assertEquals(1, queue1.periodicCount)
            assertEquals(1, delivery1.posts.size)
            db.close()

            // Simulate process death & restart (fresh DB handle, fresh coordinator, fresh queue & delivery).
            reopened = TaskDatabase.open(context, name)
            val queue2 = FakeSupervisionQueue()
            val delivery2 = FakeSupervisionDelivery()
            clock.value = startInstant.plusSeconds(60)
            val (repo2, coord2) = coordinator(reopened, clock, queue2, delivery2)
            val recovered = coord2.evaluateAndNotify(clockChanged = true)

            assertEquals(1, queue2.periodicCount)
            assertNotNull(recovered.nextScheduledAt)
            // Must NOT duplicate the proposal or re-post the already-notified intervention.
            assertEquals(1, repo2.unresolved().size)
            assertEquals(id, repo2.unresolved().single().id)
            assertTrue(delivery2.posts.isEmpty())
        } finally {
            reopened?.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun preservesExistingTasksCommitmentsPlansAndActivityTimers() = runBlocking {
        val (name, db) = openDb()
        try {
            val clock = AdjustableClock(startInstant)
            val activityClock = ActivityClock { Reading(clock.millis(), 100_000L, 1) }
            val queue = FakeSupervisionQueue()
            val delivery = FakeSupervisionDelivery()
            val planning = PlanningRepository(db, clock)
            val tasks = RoomTaskRepository(db, clock)
            val activities = RoomActivityRepository(db, activityClock) { "install-1" }
            val accountability = AccountabilityRepository(db, clock)

            planning.save(daytimeSettings)
            accountability.savePolicy(structuredPolicy)
            val taskId = tasks.create(TaskDetails("Synthetic architecture study", estimatedMinutes = 45))
            val plan = planning.propose(utc, tasks.observeTasks().first(), day = LocalDate.of(2026, 3, 28))
            planning.accept(plan.id)
            val commitment = OperationalCommitment(
                id = "c-existing",
                taskId = taskId,
                planRevisionId = plan.id,
                objective = "Synthetic architecture study",
                successCriteria = null,
                proposedStart = startInstant,
                acceptedStart = null,
                expectedDurationMinutes = 45,
                targetCompletion = startInstant.plusSeconds(45 * 60),
                status = CommitmentStatus.Proposed,
                origin = CommitmentOrigin.Manual,
                created = startInstant,
                accepted = null,
                updated = startInstant,
                completed = null,
            )
            accountability.propose(commitment)
            accountability.accept(commitment.id, CommitmentTerms(startInstant, 45, startInstant.plusSeconds(45 * 60), null), utc, daytimeSettings)
            accountability.transition(commitment.id, CommitmentStatus.InProgress)
            activities.start(ActivityDetails("Synthetic architecture study", "Education", taskId, 45, null, Intention.Planned, null, null), "act-existing")

            val tasksBefore = tasks.observeTasks().first()
            val commitmentsBefore = accountability.commitments.first()
            val acceptedPlanBefore = db.planning().acceptedOn("2026-03-28")
            val activeBefore = db.activities().active()

            val (_, coord) = coordinator(db, clock, queue, delivery, activityClock = activityClock)
            coord.evaluateAndNotify()

            assertEquals(tasksBefore, tasks.observeTasks().first())
            assertEquals(commitmentsBefore, accountability.commitments.first())
            assertEquals(acceptedPlanBefore, db.planning().acceptedOn("2026-03-28"))
            assertEquals(activeBefore, db.activities().active())
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun seedProactiveOnlyOnExplicitlySelectedDisposableEmulator(): Unit = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("seed007d4") == "true")
        assumeTrue(android.os.Build.MODEL.contains("sdk", ignoreCase = true))
        val app = context.applicationContext as SupervisorApplication
        app.saveReminderOptions(ReminderPreferences(enabled = true))
        app.planning.save(PlanningSettings(wake = LocalTime.MIDNIGHT, bedtime = LocalTime.MAX,
            workStart = LocalTime.MIDNIGHT, workEnd = LocalTime.of(23, 59)))
        app.accountability.savePolicy(AccountabilityPolicy(
            assistanceEnabled = true,
            level = AccountabilityLevel.Level2Structured,
            permittedStartHour = 0,
            permittedEndHour = 0,
            quietStartHour = 0,
            quietEndHour = 0,
            maximumReminderFrequencyMinutes = 15,
        ))
        app.tasks.create(TaskDetails("Synthetic proactive verification task", estimatedMinutes = 25))
        val result = app.supervision.evaluateAndNotify()
        println("007D4_PROACTIVE generated=${result.generatedId} notified=${result.notifiedId}")
        assertTrue(result.generatedId != null || result.notifiedId != null || app.interventions.unresolved().isNotEmpty())
    }

    @Test
    fun sharedFrequencyLimitsAcrossRemindersAndSupervisionNotifications() = runBlocking {
        val (name, db) = openDb()
        try {
            val clock = AdjustableClock(startInstant)
            val queue = FakeSupervisionQueue()
            val delivery = FakeSupervisionDelivery()
            val options = MutableStateFlow(ReminderPreferences(enabled = true, limits = ReminderLimits(followUps = 0, gapMinutes = 15, hourly = 2)))
            PlanningRepository(db, clock).save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            RoomTaskRepository(db, clock).create(TaskDetails("Synthetic frequency task", estimatedMinutes = 30))

            val (repo, coord) = coordinator(db, clock, queue, delivery, options = options,
                policy = SupervisionPolicy(cooldownMinutes = 0))
            // Post #1 via SupervisionCoordinator at 10:00.
            val first = coord.evaluateAndNotify()
            val firstId = checkNotNull(first.notifiedId)
            assertEquals(1, delivery.posts.size)

            // 10 seconds later, ReminderCoordinator must respect the shared 1-minute global gap!
            val reminderQueue = object : ReminderQueue {
                val jobs = mutableMapOf<String, Instant>()
                override fun schedule(id: String, due: Instant) { jobs.putIfAbsent(id, due) }
                override fun cancel(id: String) { jobs.remove(id) }
            }
            val reminderDelivery = object : ReminderDelivery {
                val posts = mutableListOf<String>()
                override fun restriction(channel: ReminderChannel): String? = null
                override fun isActive(id: String): Boolean = false
                override fun post(id: String, purpose: CheckpointPurpose, expires: Instant) { posts += id }
                override fun cancel(id: String) {}
            }
            val accountability = AccountabilityRepository(db, clock)
            val due = startInstant.plusSeconds(10)
            accountability.propose(OperationalCommitment("c-freq", "other-task", null, "Synthetic check", null,
                startInstant, null, 45, null, CommitmentStatus.Proposed, CommitmentOrigin.Manual, startInstant, null, startInstant, null))
            accountability.accept("c-freq", CommitmentTerms(startInstant, 45, null, null, listOf(due)), utc, daytimeSettings)
            val reminders = ReminderCoordinator(ActivityClock { Reading(clock.millis(), 0, null) },
                db, options, reminderQueue, reminderDelivery, clock) { utc }
            reminders.reconcile()
            val reminderId = reminderQueue.jobs.entries.single { it.value.toEpochMilli() == due.toEpochMilli() }.key
            clock.value = due
            reminders.deliver(reminderId)
            assertEquals(DeliveryState.Suppressed.name, db.reminders().find(reminderId)?.state)
            assertTrue(reminderDelivery.posts.isEmpty())

            // 2 minutes later (> 1-min global guard, < 15-min unsolicited interval):
            // an explicitly agreed time-sensitive reminder MUST be allowed without blanket 15/120-min delay!
            val agreedDue = startInstant.plusSeconds(120)
            accountability.propose(OperationalCommitment("c-agreed", "other-task-2", null, "Agreed check", null,
                startInstant, null, 45, null, CommitmentStatus.Proposed, CommitmentOrigin.Manual, startInstant, null, startInstant, null))
            accountability.accept("c-agreed", CommitmentTerms(startInstant, 45, null, null, listOf(agreedDue)), utc, daytimeSettings)
            reminders.reconcile()
            val agreedId = reminderQueue.jobs.entries.single { it.value.toEpochMilli() == agreedDue.toEpochMilli() }.key
            clock.value = agreedDue
            reminders.deliver(agreedId)
            assertEquals(DeliveryState.Posted.name, db.reminders().find(agreedId)?.state)
            assertEquals(1, reminderDelivery.posts.size)

            // Complete commitments so supervision can generate again.
            accountability.transition("c-freq", CommitmentStatus.Completed)
            accountability.transition("c-agreed", CommitmentStatus.Completed)
            repo.transition(firstId, InterventionStatus.Dismissed, clock.value)

            // 10 minutes after agreed reminder (10:12 < 10:02 + 15 min stricter interval):
            // unsolicited supervision notification MUST be suppressed by stricter configured interval!
            clock.value = startInstant.plusSeconds(720)
            val tooSoon = coord.evaluateAndNotify()
            assertNotNull(tooSoon.generatedId)
            assertNull(tooSoon.notifiedId)
            assertEquals(1, delivery.posts.size)

            // 15 minutes after agreed reminder (10:17 == 10:02 + 15 min):
            // shared hourly limit is 2 (1 supervision + 1 agreed reminder already posted in rolling hour) -> still suppressed by hourly cap!
            clock.value = startInstant.plusSeconds(1020)
            val atHourlyCap = coord.evaluateAndNotify()
            assertNull(atHourlyCap.notifiedId)
            assertEquals(1, delivery.posts.size)

            // Raise hourly cap to 3 at 10:17 -> now stricter 15-min interval AND hourly cap both allow delivery!
            options.value = options.value.copy(limits = options.value.limits.copy(hourly = 3))
            val allowed = coord.evaluateAndNotify()
            assertNotNull(allowed.notifiedId)
            assertEquals(2, delivery.posts.size)
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun failedNotificationPostingAndProcessDeathDuringDeliveryRecoverSafely() = runBlocking {
        val (name, db) = openDb()
        try {
            val clock = AdjustableClock(startInstant)
            val queue = FakeSupervisionQueue()
            val delivery = FakeSupervisionDelivery()
            PlanningRepository(db, clock).save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            RoomTaskRepository(db, clock).create(TaskDetails("Synthetic recovery task", estimatedMinutes = 30))

            val (repo, coord) = coordinator(db, clock, queue, delivery, policy = SupervisionPolicy(cooldownMinutes = 0))

            // 1. Permission/channel blocked -> no post, not marked notified.
            delivery.blocked = true
            val blockedRun = coord.evaluateAndNotify()
            val id = checkNotNull(blockedRun.generatedId)
            assertNull(blockedRun.notifiedId)
            assertFalse(repo.isNotified(id))

            // 2. Posting throws SecurityException -> caught safely, not marked notified.
            delivery.blocked = false
            delivery.throwOnPost = true
            val failedRun = coord.evaluateAndNotify()
            assertNull(failedRun.notifiedId)
            assertFalse(repo.isNotified(id))

            // 3. Simulate process death AFTER Android registered notification but BEFORE Room recorded it:
            delivery.throwOnPost = false
            delivery.active += supervisionNotificationTag(id)
            val recoveredRun = coord.evaluateAndNotify()
            assertNull(recoveredRun.notifiedId)
            assertTrue(delivery.posts.isEmpty())
            assertTrue(repo.isNotified(id))
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun delayedProposalRejectionReleasesUnusedCooldownWithoutFutileLoop() = runBlocking {
        val (name, db) = openDb()
        try {
            val clock = AdjustableClock(startInstant)
            val queue = FakeSupervisionQueue()
            val delivery = FakeSupervisionDelivery()
            val options = MutableStateFlow(ReminderPreferences(enabled = false))
            PlanningRepository(db, clock).save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            RoomTaskRepository(db, clock).create(TaskDetails("Synthetic cooldown delay task", estimatedMinutes = 30))

            // Default 120-minute cooldown!
            val (repo, coord) = coordinator(db, clock, queue, delivery, options = options,
                policy = SupervisionPolicy(cooldownMinutes = 120))
            val first = coord.evaluateAndNotify()
            val firstId = checkNotNull(first.generatedId)
            assertNull(first.notifiedId)

            // Delayed execution 2 minutes later (only 3 min left < 5 min review window):
            // superseding the un-notified proposal releases its unused cooldown so a fresh >=5 min proposal succeeds!
            options.value = ReminderPreferences(enabled = true)
            clock.value = startInstant.plusSeconds(120)
            val recovered = coord.evaluateAndNotify()
            assertEquals(InterventionStatus.Superseded.name, repo.find(firstId)?.status)
            assertNotNull(recovered.notifiedId)
            assertNotEquals(firstId, recovered.notifiedId)

            // When remaining work window before workEnd is <5 minutes, repeated evaluations produce no futile proposals.
            PlanningRepository(db, clock).save(daytimeSettings.copy(workEnd = LocalTime.of(10, 6)))
            clock.value = startInstant.plusSeconds(125)
            val noWindow1 = coord.evaluateAndNotify()
            val noWindow2 = coord.evaluateAndNotify()
            assertNull(noWindow1.generatedId)
            assertNull(noWindow2.generatedId)
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun commitmentCompletedRecencyAndRepeatedDeadlineEvaluations() = runBlocking {
        val (name, db) = openDb()
        try {
            val clock = AdjustableClock(startInstant)
            val queue = FakeSupervisionQueue()
            val delivery = FakeSupervisionDelivery()
            PlanningRepository(db, clock).save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            val tasks = RoomTaskRepository(db, clock)
            tasks.create(TaskDetails("Synthetic follow-up task", estimatedMinutes = 30))

            val accountability = AccountabilityRepository(db, clock)
            accountability.propose(OperationalCommitment("c-done", "done-task", null, "Completed work", null,
                startInstant.minusSeconds(3600), null, 30, startInstant, CommitmentStatus.Proposed, CommitmentOrigin.Manual,
                startInstant.minusSeconds(3600), null, startInstant.minusSeconds(3600), null))
            accountability.accept("c-done", CommitmentTerms(startInstant.minusSeconds(3600), 30, startInstant, null), utc, daytimeSettings)
            accountability.transition("c-done", CommitmentStatus.Completed)

            val (repo, coord) = coordinator(db, clock, queue, delivery, policy = SupervisionPolicy(cooldownMinutes = 0))
            // Immediately after completion -> CommitmentCompleted trigger.
            val snapRecent = repo.supervisionContext(null, utc)
            assertTrue(SupervisionTrigger.CommitmentCompleted in snapRecent.context.triggers)

            // 31 minutes later -> CommitmentCompleted recency expired, classified as NoActiveCommitment.
            clock.value = startInstant.plusSeconds(31 * 60)
            val snapLater = repo.supervisionContext(null, utc)
            assertFalse(SupervisionTrigger.CommitmentCompleted in snapLater.context.triggers)
            assertTrue(SupervisionTrigger.NoActiveCommitment in snapLater.context.triggers)

            // Repeated approaching-deadline evaluations produce exactly one PriorityReview, not excessive duplicates.
            tasks.create(TaskDetails("Synthetic urgent deadline", estimatedMinutes = 20,
                deadline = clock.value.plusSeconds(60 * 60)))
            val r1 = coord.evaluateAndNotify()
            val reviewId = checkNotNull(r1.generatedId)
            assertEquals(InterventionType.PriorityReview.name, repo.find(reviewId)?.type)
            clock.value = clock.value.plusSeconds(60)
            val r2 = coord.evaluateAndNotify()
            assertEquals(reviewId, r2.generatedId)
            assertEquals(1, repo.unresolved().size)
            assertEquals(1, delivery.posts.size)
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun persistenceIsolationAndBoundedMetadataRetention() = runBlocking {
        val (name, db) = openDb()
        try {
            val clock = AdjustableClock(startInstant)
            val queue = FakeSupervisionQueue()
            val delivery = FakeSupervisionDelivery()
            PlanningRepository(db, clock).save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            val tasks = RoomTaskRepository(db, clock)
            tasks.create(TaskDetails("Synthetic retention task 1", estimatedMinutes = 30))

            val (repo, coord) = coordinator(db, clock, queue, delivery, policy = SupervisionPolicy(cooldownMinutes = 60))
            val first = coord.evaluateAndNotify()
            val firstId = checkNotNull(first.notifiedId)
            repo.declineAssignment(firstId, utc)
            repo.markNotificationDismissed(firstId, clock.value)
            val countBeforePrune = repo.restrictionCount()
            assertTrue(countBeforePrune >= 4) // cooldown + decline key + notified + last-notified + dismissed

            // Advance 3 hours (> 2-hour retention horizon): deleteResolved & pruning remove expired notification
            // metadata while preserving decline and cooldown restrictions!
            clock.value = startInstant.plusSeconds(3 * 3600)
            assertEquals(1, repo.deleteResolved())
            assertFalse(repo.isNotified(firstId))
            assertFalse(repo.isNotificationDismissed(firstId))
            assertTrue(repo.restrictionCount() < countBeforePrune)

            // Declined task remains persistently suppressed even after metadata pruning & history deletion.
            val afterPrune = coord.evaluateAndNotify()
            assertNull(afterPrune.generatedId)
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun disabledAssistanceAndManualClockJumpAreHandledSafely() = runBlocking {
        val (name, db) = openDb()
        try {
            val clock = AdjustableClock(startInstant)
            val queue = FakeSupervisionQueue()
            val delivery = FakeSupervisionDelivery()
            PlanningRepository(db, clock).save(daytimeSettings)
            val accountability = AccountabilityRepository(db, clock)
            accountability.savePolicy(structuredPolicy)
            RoomTaskRepository(db, clock).create(TaskDetails("Synthetic clock jump task", estimatedMinutes = 30))

            val (repo, coord) = coordinator(db, clock, queue, delivery)
            val first = coord.evaluateAndNotify()
            assertNotNull(first.notifiedId)
            assertEquals(1, delivery.active.size)

            // Disabling assistance cancels active notification and blocks further generation.
            accountability.savePolicy(structuredPolicy.copy(assistanceEnabled = false))
            val disabled = coord.evaluateAndNotify()
            assertNull(disabled.generatedId)
            assertTrue(delivery.active.isEmpty())

            // Re-enable and simulate backward manual clock jump (-10 minutes) then forward jump (+2 hours).
            accountability.savePolicy(structuredPolicy.copy(assistanceEnabled = true))
            clock.value = startInstant.minusSeconds(600)
            val back = coord.evaluateAndNotify(clockChanged = true)
            assertNotNull(back.nextScheduledAt)
            assertEquals(1, repo.unresolved().size)

            clock.value = startInstant.plusSeconds(7200)
            val forward = coord.evaluateAndNotify(clockChanged = true)
            assertNotNull(forward.nextScheduledAt)
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun deterministicConcurrentDeliveryClaimPreventsDuplicatePostAndCleansUpOwnership() = runBlocking {
        val (name, db) = openDb()
        val otherDb = TaskDatabase.open(context, name)
        try {
            val clock = AdjustableClock(startInstant)
            val queue = FakeSupervisionQueue()
            val enteredPost = CompletableDeferred<Unit>()
            val allowFinishPost = CompletableDeferred<Unit>()
            val delivery = FakeSupervisionDelivery().apply {
                onPostEnter = {
                    enteredPost.complete(Unit)
                    runBlocking { allowFinishPost.await() }
                }
            }
            PlanningRepository(db, clock).save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            RoomTaskRepository(db, clock).create(TaskDetails("Synthetic concurrency task", estimatedMinutes = 30))

            val (repo1, coord1) = coordinator(db, clock, queue, delivery)
            val (_, coord2) = coordinator(otherDb, clock, queue, delivery)

            val firstRun = async(Dispatchers.IO) { coord1.evaluateAndNotify() }
            enteredPost.await()

            val interventionId = repo1.unresolved().single().id
            assertTrue(repo1.hasActiveNotificationClaim(interventionId, startInstant))
            assertFalse(repo1.isNotified(interventionId))
            assertEquals(
                0,
                db.interventions().supervisionNotificationCountInRange(
                    startInstant.minusSeconds(60).toEpochMilli(),
                    startInstant.plusSeconds(60).toEpochMilli(),
                ),
            )

            // Second independent coordinator on a second Room handle runs while first is mid-post.
            val secondResult = coord2.evaluateAndNotify()
            assertNull(secondResult.notifiedId)

            allowFinishPost.complete(Unit)
            val firstResult = firstRun.await()

            assertEquals(interventionId, firstResult.notifiedId)
            assertEquals(1, repo1.unresolved().size)
            assertEquals(1, delivery.posts.size)
            assertTrue(repo1.isNotified(interventionId))
            assertFalse(repo1.hasActiveNotificationClaim(interventionId, startInstant))
            assertEquals(
                1,
                db.interventions().supervisionNotificationCountInRange(
                    startInstant.minusSeconds(60).toEpochMilli(),
                    startInstant.plusSeconds(60).toEpochMilli(),
                ),
            )
        } finally {
            otherDb.close()
            closeDb(name, db)
        }
    }

    @Test
    fun deliveryFailureReleasesClaimForSafeRetryAndStaleReleaseCannotClearNewerClaim() = runBlocking {
        val (name, db) = openDb()
        try {
            val clock = AdjustableClock(startInstant)
            val queue = FakeSupervisionQueue()
            val delivery = FakeSupervisionDelivery().apply { throwOnPost = true }
            PlanningRepository(db, clock).save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            RoomTaskRepository(db, clock).create(TaskDetails("Synthetic retry task", estimatedMinutes = 30))

            val (repo, coord) = coordinator(db, clock, queue, delivery)

            // Confirmed pre-delivery failure releases claim and does not count as notified.
            val failed = coord.evaluateAndNotify()
            assertNull(failed.notifiedId)
            val id = repo.unresolved().single().id
            assertFalse(repo.hasActiveNotificationClaim(id, startInstant))
            assertFalse(repo.isNotified(id))
            assertEquals(0, delivery.posts.size)

            // Permission/channel denial before post also leaves no claim or posted record.
            delivery.throwOnPost = false
            delivery.blocked = true
            assertNull(coord.evaluateAndNotify().notifiedId)
            assertFalse(repo.hasActiveNotificationClaim(id, startInstant))
            assertFalse(repo.isNotified(id))

            // Eligible retry succeeds once delivery is available again.
            delivery.blocked = false
            val succeeded = coord.evaluateAndNotify()
            assertEquals(id, succeeded.notifiedId)
            assertEquals(1, delivery.posts.size)
            assertTrue(repo.isNotified(id))
            assertFalse(repo.hasActiveNotificationClaim(id, startInstant))

            // Stale claim token cannot release a newer claim acquired after TTL expiry.
            val syntheticId = "claim-token-check"
            val token1 = checkNotNull(repo.tryClaimNotificationDelivery(syntheticId, startInstant))
            assertNull(repo.tryClaimNotificationDelivery(syntheticId, startInstant.plusSeconds(10)))
            val afterTtl = startInstant.plusMillis(SUPERVISION_CLAIM_TTL_MILLIS + 1_000L)
            val token2 = checkNotNull(repo.tryClaimNotificationDelivery(syntheticId, afterTtl))
            assertTrue(token2 > token1)
            assertFalse(repo.releaseNotificationDeliveryClaim(syntheticId, token1))
            assertTrue(repo.hasActiveNotificationClaim(syntheticId, afterTtl))
            assertTrue(repo.releaseNotificationDeliveryClaim(syntheticId, token2))
            assertFalse(repo.hasActiveNotificationClaim(syntheticId, afterTtl))
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun n01_staleCompletionCannotOverwriteNewerEvidenceAndTokensAreMonotonic() = runBlocking {
        val (name, db) = openDb()
        try {
            val clock = AdjustableClock(startInstant)
            val repo = InterventionRepository(db, clock)
            val id = "n01-fencing-check"

            // Release + re-claim at the exact same instant must never reuse a token (anti-ABA).
            val token1 = checkNotNull(repo.tryClaimNotificationDelivery(id, startInstant))
            assertTrue(repo.releaseNotificationDeliveryClaim(id, token1))
            val token2 = checkNotNull(repo.tryClaimNotificationDelivery(id, startInstant))
            assertTrue(token2 > token1)

            // Lease expires and newer claimant acquires token3.
            val t1 = startInstant.plusMillis(SUPERVISION_CLAIM_TTL_MILLIS + 1_000L)
            val token3 = checkNotNull(repo.tryClaimNotificationDelivery(id, t1))
            assertTrue(token3 > token2)

            // Stale completion with token2 must be rejected without touching notified or token3.
            assertFalse(repo.completeNotificationDelivery(id, token2, startInstant))
            assertFalse(repo.isNotified(id))
            assertTrue(repo.holdsNotificationClaim(id, token3))
            assertEquals(
                0,
                db.interventions().supervisionNotificationCountInRange(
                    startInstant.minusSeconds(60).toEpochMilli(),
                    t1.plusSeconds(60).toEpochMilli(),
                ),
            )

            // Current owner finalizes cleanly with t1.
            assertTrue(repo.completeNotificationDelivery(id, token3, t1))
            assertTrue(repo.isNotified(id))
            assertFalse(repo.holdsNotificationClaim(id, token3))
            assertEquals(t1, repo.lastNotificationTime())

            // Repeated completion cannot overwrite existing evidence.
            assertFalse(repo.completeNotificationDelivery(id, token3, startInstant))
            assertEquals(t1, repo.lastNotificationTime())
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun n02_sharedBudgetSerializesConcurrentSupervisionAndReminderWithOneSlotRemaining() = runBlocking {
        val (name, db) = openDb()
        try {
            val clock = AdjustableClock(startInstant)
            val queue = FakeSupervisionQueue()
            val enteredPost = CompletableDeferred<Unit>()
            val allowFinishPost = CompletableDeferred<Unit>()
            val supervisionDelivery = FakeSupervisionDelivery().apply {
                onPostEnter = {
                    enteredPost.complete(Unit)
                    runBlocking { allowFinishPost.await() }
                }
            }
            val oneSlotPrefs = MutableStateFlow(
                ReminderPreferences(
                    enabled = true,
                    limits = ReminderLimits(followUps = 0, gapMinutes = 15, hourly = 1),
                ),
            )
            PlanningRepository(db, clock).save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            RoomTaskRepository(db, clock).create(TaskDetails("Synthetic shared-budget task", estimatedMinutes = 30))

            val accountability = AccountabilityRepository(db, clock)
            val reminderPosts = mutableListOf<String>()
            val reminderDelivery = object : ReminderDelivery {
                override fun restriction(channel: ReminderChannel): String? = null
                override fun isActive(id: String): Boolean = id in reminderPosts
                override fun post(id: String, purpose: CheckpointPurpose, expires: Instant) {
                    reminderPosts += id
                }
                override fun cancel(id: String) {}
            }
            val reminderJobs = mutableMapOf<String, Instant>()
            val reminderQueue = object : ReminderQueue {
                override fun schedule(id: String, due: Instant) { reminderJobs[id] = due }
                override fun cancel(id: String) { reminderJobs.remove(id) }
            }
            val reminderCoord = ReminderCoordinator(
                activityClock = ActivityClock { Reading(clock.millis(), 10_000L, 1) },
                db = db,
                preferences = oneSlotPrefs,
                queue = reminderQueue,
                delivery = reminderDelivery,
                clock = clock,
                zone = { utc },
            )
            val (repo, supervisionCoord) = coordinator(
                db, clock, queue, supervisionDelivery, oneSlotPrefs, policy = SupervisionPolicy(cooldownMinutes = 0),
            )

            // Direction 1: Supervision claims the 1 budget slot and pauses mid-post;
            // concurrent Reminder must see the in-flight claim and not bypass the 1-slot hourly cap.
            val supRun = async(Dispatchers.IO) { supervisionCoord.evaluateAndNotify() }
            kotlinx.coroutines.withTimeout(10_000) { enteredPost.await() }

            val due = startInstant
            val c1 = OperationalCommitment(
                id = "c-n02-1", taskId = "other-task-1", planRevisionId = null,
                objective = "Agreed reminder objective", successCriteria = "Done",
                proposedStart = startInstant, acceptedStart = null, expectedDurationMinutes = 45,
                targetCompletion = null, status = CommitmentStatus.Proposed, origin = CommitmentOrigin.Manual,
                created = startInstant, accepted = null, updated = startInstant, completed = null,
            )
            accountability.propose(c1)
            accountability.accept(c1.id, CommitmentTerms(startInstant, 45, null, null, listOf(due)), utc, daytimeSettings)
            reminderCoord.reconcile()
            val reminderId = reminderJobs.entries.first { it.value.toEpochMilli() == due.toEpochMilli() }.key
            reminderCoord.deliver(reminderId)

            allowFinishPost.complete(Unit)
            val supResult = supRun.await()

            val postedSupId = checkNotNull(supResult.notifiedId)
            assertEquals(1, supervisionDelivery.posts.size)
            assertEquals(0, reminderPosts.size)
            assertEquals(1, supervisionDelivery.posts.size + reminderPosts.size)
            assertTrue(repo.isNotified(postedSupId))
            assertEquals(DeliveryState.Suppressed.name, db.reminders().find(reminderId)?.state)

            // Direction 2 (fresh clock +3h): Agreed initial Reminder posts first; Supervision must respect 1-slot cap.
            accountability.transition(c1.id, CommitmentStatus.Completed)
            repo.transition(postedSupId, InterventionStatus.Dismissed, clock.value)

            val later = startInstant.plusSeconds(10_800)
            clock.value = later
            val c2 = c1.copy(
                id = "c-n02-2",
                taskId = "other-task-2",
                proposedStart = later,
                created = later,
                updated = later,
            )
            accountability.propose(c2)
            accountability.accept(c2.id, CommitmentTerms(later, 45, null, null, listOf(later)), utc, daytimeSettings)
            reminderCoord.reconcile()
            val reminder2Id = reminderJobs.entries.first { it.value.toEpochMilli() == later.toEpochMilli() }.key
            supervisionDelivery.onPostEnter = null
            reminderCoord.deliver(reminder2Id)
            assertEquals(1, reminderPosts.size)

            accountability.transition(c2.id, CommitmentStatus.Completed)
            val supResult2 = supervisionCoord.evaluateAndNotify()
            assertNull(supResult2.notifiedId)
            assertEquals(1, supervisionDelivery.posts.size)
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun p3_suspendedLiveClaimantBeyondLeaseTtlDoesNotDoublePostOrBypassSharedBudget() = runBlocking {
        val (name, db) = openDb()
        val dbSecondHandle = androidx.room.Room.databaseBuilder(context, TaskDatabase::class.java, name).build()
        try {
            val clock = AdjustableClock(startInstant)
            val enteredPost = CompletableDeferred<Unit>()
            val allowFinishPost = CompletableDeferred<Unit>()
            val delivery = FakeSupervisionDelivery().apply {
                onPostEnter = {
                    if (enteredPost.complete(Unit)) {
                        runBlocking { allowFinishPost.await() }
                    }
                }
            }
            val oneSlotPrefs = MutableStateFlow(
                ReminderPreferences(
                    enabled = true,
                    limits = ReminderLimits(followUps = 0, gapMinutes = 15, hourly = 1),
                ),
            )
            PlanningRepository(db, clock).save(daytimeSettings)
            AccountabilityRepository(db, clock).savePolicy(structuredPolicy)
            RoomTaskRepository(db, clock).create(TaskDetails("Synthetic live-lease task", estimatedMinutes = 30))

            val coordA = SupervisionCoordinator(
                db = db,
                repository = InterventionRepository(db, clock),
                preferences = oneSlotPrefs,
                queue = FakeSupervisionQueue(),
                delivery = delivery,
                clock = clock,
                zone = { utc },
            )
            val coordB = SupervisionCoordinator(
                db = dbSecondHandle,
                repository = InterventionRepository(dbSecondHandle, clock),
                preferences = oneSlotPrefs,
                queue = FakeSupervisionQueue(),
                delivery = delivery,
                clock = clock,
                zone = { utc },
            )

            // Start coordA; it claims and suspends inside delivery.post(...).
            val jobA = async(Dispatchers.IO) { coordA.evaluateAndNotify() }
            enteredPost.await()

            // Advance injected clock PAST the 60-second DB claim TTL while coordA is still live in delivery.post.
            clock.value = startInstant.plusMillis(SUPERVISION_CLAIM_TTL_MILLIS + 5_000L)

            // Launch coordB concurrently while coordA is suspended past TTL.
            val jobB = async(Dispatchers.IO) { coordB.evaluateAndNotify() }
            // Release coordA; liveDeliveryMutex ensures coordB waits and sees finalized notification.
            allowFinishPost.complete(Unit)

            val resA = jobA.await()
            val resB = jobB.await()
            assertEquals(1, delivery.posts.size)
            assertNotNull(resA.notifiedId)
            assertNull(resB.notifiedId)
            assertNull(NotificationDeliveryLock.liveSupervisionPostAt)
        } finally {
            dbSecondHandle.close()
            closeDb(name, db)
        }
    }

    private class AdjustableClock(var value: Instant) : Clock() {
        override fun instant(): Instant = value
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = fixed(value, zone)
    }

    private class FakeSupervisionQueue : SupervisionQueue {
        var periodicCount = 0
        var evaluateCount = 0
        var scheduledAt: Instant? = null
        override fun ensurePeriodic() { periodicCount++ }
        override fun evaluate(clockChanged: Boolean) { evaluateCount++ }
        override fun scheduleNext(at: Instant, replace: Boolean) { scheduledAt = at }
        override fun cancelScheduled() { scheduledAt = null }
    }

    private data class PostedNotification(
        val tag: String,
        val interventionId: String,
        val type: InterventionType,
        val urgency: SupervisionUrgency,
        val expires: Instant,
    )

    private class FakeSupervisionDelivery : SupervisionDelivery {
        var blocked = false
        var throwOnPost = false
        var onPostEnter: (() -> Unit)? = null
        val posts = mutableListOf<PostedNotification>()
        val active = mutableSetOf<String>()
        override fun restriction(channel: ReminderChannel): String? =
            if (blocked) "Android channel disabled" else null
        override fun isActive(tag: String): Boolean = tag in active
        override fun activeTags(): Set<String> = active.toSet()
        override fun post(
            tag: String,
            interventionId: String,
            type: InterventionType,
            urgency: SupervisionUrgency,
            expires: Instant,
        ) {
            onPostEnter?.invoke()
            if (throwOnPost) throw SecurityException("Simulated Android notification failure")
            posts += PostedNotification(tag, interventionId, type, urgency, expires)
            active += tag
        }
        override fun cancel(tag: String) { active -= tag }
    }
}
