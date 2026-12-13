package app.personalsupervisor.domain

import app.personalsupervisor.platform.reminderActionAllowed
import app.personalsupervisor.platform.reminderText
import org.junit.Assert.*
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

class RemindersTest {
    private val now = Instant.parse("2026-03-29T10:00:00Z")
    private val utc = ZoneOffset.UTC
    private val base = OperationalCommitment("commitment", "task", null, "Synthetic secret title",
        "Synthetic secret criteria", now, now, 45, now.plusSeconds(2700), CommitmentStatus.Accepted,
        CommitmentOrigin.Manual, now, now, now, null)
    private val point = ProgressCheckpoint("checkpoint", base.id, now, CheckpointPurpose.PlannedStoppingPoint,
        ProgressExecutionStatus.Progressing, 60, CheckpointStatus.Scheduled, now, null, null)
    private val slot = ReminderSlot(base.id, point.id, point.purpose, now, now.plusSeconds(3600))
    private val policy = AccountabilityPolicy(maximumReminderFrequencyMinutes = 30)
    private val limits = ReminderLimits()

    @Test
    fun slotsTrackCheckpointAndLifecycleWithoutMakingNewCommitments() {
        fun slots(commitment: OperationalCommitment, checkpoint: ProgressCheckpoint) =
            AccountabilityEvaluator.reminderSlots(listOf(commitment), listOf(checkpoint),
                { now.plusSeconds(2400) }, 30)
        assertEquals(setOf(CheckpointPurpose.StartConfirmation, CheckpointPurpose.PlannedStoppingPoint,
            CheckpointPurpose.ExpectedCompletionReview), slots(base, point).map { it.purpose }.toSet())
        val snoozed = point.copy(scheduled = now.plusSeconds(900), status = CheckpointStatus.Snoozed)
        val active = slots(base.copy(status = CommitmentStatus.InProgress), snoozed)
        assertEquals(snoozed.scheduled, active.single { it.checkpointId == point.id }.due)
        assertTrue(active.any { it.purpose == CheckpointPurpose.OverrunReview })
        assertTrue(slots(base, point.copy(status = CheckpointStatus.Responded)).none { it.checkpointId != null })
        listOf(CommitmentStatus.Completed, CommitmentStatus.Cancelled, CommitmentStatus.Superseded,
            CommitmentStatus.Declined, CommitmentStatus.Proposed).forEach {
            assertTrue(slots(base.copy(status = it), point).isEmpty())
        }
    }

    @Test
    fun guardsUseBothScheduledAndActualTimesAcrossMidnightAndZoneChanges() {
        val march = Instant.parse("2026-03-29T00:30:00Z")
        val later = Instant.parse("2026-03-29T10:30:00Z")
        assertNotNull(restrict(slot.copy(due = march), later))
        assertNotNull(restrict(slot, march))
        val evening = Instant.parse("2026-03-29T20:30:00Z")
        assertNull(restrict(slot.copy(due = evening), evening))
        assertNotNull(restrict(slot.copy(due = evening), evening, zone = ZoneId.of("Europe/Prague")))
        val recovery = Commitment("recovery", "Protected recovery", LocalTime.of(10, 0), LocalTime.of(11, 0),
            BlockKind.Recovery)
        assertNotNull(restrict(slot, now, settings = PlanningSettings(commitments = listOf(recovery))))
    }

    @Test
    fun suspensionCapabilityAndFrequencySuppressBeforePosting() {
        assertNull(restrict(slot, now))
        assertNotNull(restrict(slot, now, settings = PlanningSettings(paused = true)))
        assertNotNull(restrict(slot, now, policy = policy.copy(assistanceEnabled = false)))
        assertNotNull(restrict(slot, now, policy = policy.copy(temporarySuspensionUntil = now.plusSeconds(60))))
        assertNotNull(restrict(slot, now, capable = false))
        assertNotNull(restrict(slot, now, posts = listOf("subject" to now.minusSeconds(1799))))
        assertNull(restrict(slot, now, posts = listOf("subject" to now.minusSeconds(1800))))
        assertNotNull(restrict(slot, now, posts = (1..3).map { "$it" to now.minusSeconds(it.toLong()) }))
        assertNull(restrict(slot, now, posts = (1..3).map { "$it" to now.minusSeconds(3600) }))
        assertTrue(runCatching { ReminderLimits(2, 15, 3) }.isFailure)
        assertTrue(runCatching { ReminderLimits(1, 14, 3) }.isFailure)
    }

    @Test
    fun onlyCurrentUnexpiredPostedActionsAreAcceptedAndTextIsGeneric() {
        assertTrue(reminderActionAllowed(DeliveryState.Posted, 101, 100, true))
        assertFalse(reminderActionAllowed(DeliveryState.Posted, 100, 100, true))
        assertFalse(reminderActionAllowed(DeliveryState.Posted, 101, 100, false))
        assertFalse(reminderActionAllowed(DeliveryState.Opened, 101, 100, true))
        CheckpointPurpose.entries.forEach {
            val text = reminderText(it)
            assertFalse(text.contains(base.objective) || text.contains(checkNotNull(base.successCriteria)))
        }
    }

    private fun restrict(slot: ReminderSlot, time: Instant, zone: ZoneId = utc,
        settings: PlanningSettings = PlanningSettings(), policy: AccountabilityPolicy = this.policy,
        capable: Boolean = true, posts: List<Pair<String, Instant>> = emptyList()) =
        reminderRestriction(slot, time, Clock.fixed(time, utc), zone, settings, policy, capable, limits,
            posts, "subject")
}
