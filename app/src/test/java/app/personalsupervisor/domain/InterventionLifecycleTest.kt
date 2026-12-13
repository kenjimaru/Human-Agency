package app.personalsupervisor.domain

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class InterventionLifecycleTest {
    private val now = Instant.parse("2026-03-28T10:00:00Z")
    private val proposal = InterventionLifecycle(InterventionStatus.Proposed, now.plusSeconds(600))

    @Test fun acceptanceAndResolutionAreIdempotentAndTerminal() {
        val accepted = proposal.transition(InterventionStatus.Accepted, now)
        assertEquals(accepted, accepted.transition(InterventionStatus.Accepted, now.plusSeconds(1)))
        val resolved = accepted.transition(InterventionStatus.Resolved, now.plusSeconds(2))
        assertEquals(resolved, resolved.transition(InterventionStatus.Resolved, now.plusSeconds(3)))
        assertTrue(runCatching { resolved.transition(InterventionStatus.Declined, now) }.isFailure)
    }

    @Test fun snoozeAndExpirationAreBounded() {
        val target = now.plusSeconds(60)
        val snoozed = proposal.transition(InterventionStatus.Snoozed, now, target)
        assertFalse(snoozed.eligible(now))
        assertTrue(snoozed.eligible(target))
        assertFalse(snoozed.eligible(proposal.expires))
        assertTrue(runCatching { snoozed.transition(InterventionStatus.Accepted, proposal.expires) }.isFailure)
        assertTrue(runCatching { proposal.transition(InterventionStatus.Snoozed, now, proposal.expires) }.isFailure)
    }

    @Test fun declineAndDismissalAreDistinct() {
        val decline = proposal.transition(InterventionStatus.Declined, now)
        val dismiss = proposal.transition(InterventionStatus.Dismissed, now)
        assertNotEquals(decline.status, dismiss.status)
        assertTrue(runCatching { decline.transition(InterventionStatus.Accepted, now) }.isFailure)
    }
}
