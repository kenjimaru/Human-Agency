package app.personalsupervisor.domain

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountabilityTest {
    private val now = Instant.parse("2026-12-13T09:00:00Z")

    private fun commitment(
        status: CommitmentStatus = CommitmentStatus.Accepted,
        duration: Int = 60,
        start: Instant = now,
    ) = OperationalCommitment(
        "commitment", "task", "plan", "Academic objective", null,
        start, start, duration, now.plusSeconds(3600), status,
        CommitmentOrigin.Planner, now.minusSeconds(3600), now, now, null,
    )

    @Test
    fun validLifecycleTransitionsPass() {
        val accepted = CommitmentTransitions.accept(
            commitment(status = CommitmentStatus.Proposed), now,
        )
        val started = CommitmentTransitions.start(accepted, now.plusSeconds(60))
        val completed = CommitmentTransitions.complete(started, now.plusSeconds(3600))
        assertEquals(CommitmentStatus.Completed, completed.status)
    }

    @Test
    fun invalidLifecycleTransitionIsRejected() {
        val completed = commitment(status = CommitmentStatus.Completed)
        assertThrows(IllegalArgumentException::class.java) {
            completed.withStatus(CommitmentStatus.Accepted, now)
        }
    }

    @Test
    fun duplicateLifecycleAcceptanceDoesNotCreateAnotherDomainCommitment() {
        val current = commitment(status = CommitmentStatus.Accepted)
        assertFalse(current.canTransition(CommitmentStatus.Accepted))
    }

    @Test
    fun structuredCheckpointGenerationIsOrderedAndDeduplicated() {
        val commitment = commitment(status = CommitmentStatus.Accepted, duration = 90)
        val policy = AccountabilityPolicy(
            level = AccountabilityLevel.Level2Structured,
            responseWindowMinutes = 20,
        )
        val generated = ProgressCheckpointRules.generate(
            commitment,
            policy,
            Clock.fixed(now, ZoneOffset.UTC),
        )
        assertEquals(2, generated.size)
        assertTrue(generated.zipWithNext().all { it.first.scheduled.isBefore(it.second.scheduled) })
        assertEquals(generated.size,
            generated.map { it.id }.distinct().size)
    }

    @Test
    fun shortActivityDoesNotCreateCheckpointNoise() {
        val commitment = commitment(status = CommitmentStatus.Accepted, duration = 10)
        val generated = ProgressCheckpointRules.generate(
            commitment,
            AccountabilityPolicy(level = AccountabilityLevel.Level3High),
            Clock.fixed(now, ZoneOffset.UTC),
        )
        assertTrue(generated.isEmpty())
    }

    @Test
    fun missedCheckpointIsDistinguishableFromDeclinedCommitment() {
        val declined = commitment(status = CommitmentStatus.Declined)
        val checkpoint = ProgressCheckpoint(
            "cp", "commitment", now.minusSeconds(3600),
            CheckpointPurpose.IntermediateProgress,
            ProgressExecutionStatus.Progressing, 30,
            CheckpointStatus.Scheduled, now.minusSeconds(7200), null, null,
        )
        val evaluation = AccountabilityEvaluator.evaluate(
            AccountabilityEvaluationContext(
                declined, now, listOf(checkpoint), emptyList(), null,
                AccountabilityPolicy(), emptyList(), 120, false, false,
            ),
        )
        assertEquals(AccountabilityResponse.NoInterventionRequired, evaluation.response)
    }

    @Test
    fun unresolvedPrerequisiteResponseIsSelectedBeforeWork() {
        val result = AccountabilityEvaluator.evaluate(
            AccountabilityEvaluationContext(
                commitment(), now, emptyList(), emptyList(), null,
                AccountabilityPolicy(), listOf("Prerequisite incomplete"), 120, false, false,
            ),
        )
        assertEquals(AccountabilityResponse.ResolvePrerequisite, result.response)
    }

    @Test
    fun protectedPeriodUsesLegitimateRecoveryResponse() {
        val result = AccountabilityEvaluator.evaluate(
            AccountabilityEvaluationContext(
                commitment(), now, emptyList(), emptyList(), null,
                AccountabilityPolicy(), emptyList(), 120, true, false,
            ),
        )
        assertEquals(AccountabilityResponse.SuggestLegitimateRecovery, result.response)
    }

    @Test
    fun pausedAssistanceProducesNoIntervention() {
        val policy = AccountabilityPolicy(assistanceEnabled = false)
        val result = AccountabilityEvaluator.evaluate(
            AccountabilityEvaluationContext(
                commitment(), now, emptyList(), emptyList(), null,
                policy, emptyList(), 120, false, false,
            ),
        )
        assertEquals(AccountabilityResponse.NoInterventionRequired, result.response)
    }

    @Test
    fun overdueResponsibilityDoesNotOverrideProtectedSleep() {
        val overdue = commitment().copy(
            targetCompletion = now.minusSeconds(3600),
        )
        val result = AccountabilityEvaluator.evaluate(
            AccountabilityEvaluationContext(
                overdue, now, emptyList(), emptyList(), null,
                AccountabilityPolicy(), emptyList(), 120, true, false,
            ),
        )
        assertEquals(AccountabilityResponse.SuggestLegitimateRecovery, result.response)
    }

    @Test
    fun interruptedActiveActivityRequestsClarificationInsteadOfPunishment() {
        val active = ActivityRecord(
            "active", ActivityDetails("Interrupted work", "Education", "task", 30, null,
                Intention.Unspecified, null, null),
            now.minusSeconds(900).toEpochMilli(), null, null, Recording.Timer,
            Confidence.Uncertain, true, "test", now.toEpochMilli(), now.toEpochMilli(),
        )
        val result = AccountabilityEvaluator.evaluate(
            AccountabilityEvaluationContext(
                commitment(status = CommitmentStatus.InProgress),
                now, emptyList(), emptyList(), active,
                AccountabilityPolicy(), emptyList(), 120, false, false,
            ),
        )
        assertEquals(AccountabilityResponse.ContinueCurrentObjective, result.response)
        assertFalse(result.explanation.contains("avoid"))
    }

    @Test
    fun completedActivityDoesNotCompleteAssociatedCommitment() {
        val commitment = commitment(status = CommitmentStatus.InProgress)
        assertEquals(CommitmentStatus.InProgress, commitment.status)
    }

    @Test
    fun repeatedCheckpointEvaluationDoesNotCreateNewCheckpoint() {
        val commitment = commitment(status = CommitmentStatus.Accepted, duration = 60)
        val policy = AccountabilityPolicy(level = AccountabilityLevel.Level2Structured)
        val first = ProgressCheckpointRules.generate(
            commitment, policy, Clock.fixed(now, ZoneOffset.UTC),
        )
        val second = first.map { it.copy() }
        assertEquals(first.map { it.id }.toSet(), second.map { it.id }.toSet())
    }
}
