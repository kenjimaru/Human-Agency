package app.personalsupervisor.domain

import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class AccountabilityInteractionDomainTest {
    private val now = Instant.parse("2026-03-28T10:00:00Z")
    private val commitment = OperationalCommitment("id", "task", null, "Synthetic work", null,
        now, now, 45, null, CommitmentStatus.InProgress, CommitmentOrigin.Manual, now, now, now, null)

    @Test
    fun remainingDurationValidationPreservesUnknown() {
        val report = report(ProgressExecutionStatus.Progressing)
        assertNull(report.progressPercent)
        assertNull(report.remainingMinutes)
        assertThrows(IllegalArgumentException::class.java) { report.copy(remainingMinutes = -1) }
        assertThrows(IllegalArgumentException::class.java) { report.copy(progressPercent = 101) }
    }

    @Test
    fun reportsDriveFollowUpAndDoNotOverrideProtectionOrPause() {
        assertEquals(AccountabilityResponse.ContinueCurrentObjective, evaluate(report(ProgressExecutionStatus.Progressing)).response)
        assertEquals(AccountabilityResponse.RequestUpdatedEstimate,
            evaluate(report(ProgressExecutionStatus.Progressing, ObstacleClassification.UnderestimatedWorkload)).response)
        assertEquals(AccountabilityResponse.SuggestRescheduling, evaluate(report(ProgressExecutionStatus.Interrupted)).response)
        assertEquals(AccountabilityResponse.SuggestShortActivation, evaluate(report(ProgressExecutionStatus.NotStarted)).response)
        assertEquals(AccountabilityResponse.SuggestLegitimateRecovery,
            evaluate(report(ProgressExecutionStatus.Blocked, ObstacleClassification.ReducedCapacity)).response)
        assertEquals(AccountabilityResponse.SuggestLegitimateRecovery,
            evaluate(report(ProgressExecutionStatus.Progressing), protected = true).response)
        assertEquals(AccountabilityResponse.NoInterventionRequired,
            evaluate(report(ProgressExecutionStatus.Blocked), paused = true).response)
    }

    @Test
    fun permittedHoursRespectOvernightQuietPeriodAndSuspension() {
        val policy = AccountabilityPolicy()
        assertTrue(policy.permits(now, ZoneOffset.UTC))
        assertFalse(policy.permits(Instant.parse("2026-03-28T23:00:00Z"), ZoneOffset.UTC))
        assertFalse(policy.copy(temporarySuspensionUntil = now.plusSeconds(60)).permits(now, ZoneOffset.UTC))
    }

    private fun report(status: ProgressExecutionStatus, obstacle: ObstacleClassification? = null) =
        ProgressReport("report", commitment.id, null, now, status, null, null, obstacle, null, null)

    private fun evaluate(report: ProgressReport, protected: Boolean = false, paused: Boolean = false) =
        AccountabilityEvaluator.evaluate(AccountabilityEvaluationContext(commitment, now, emptyList(), listOf(report),
            null, AccountabilityPolicy(assistanceEnabled = !paused), emptyList(), 60, protected, false))
}
