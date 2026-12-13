package app.personalsupervisor.domain

import java.time.Instant

internal data class AcceptInterventionAssignment(val interventionId: String)

internal enum class InterventionStatus {
    Proposed, Presented, Accepted, Modified, Declined, Dismissed, Snoozed, Expired, Superseded, Resolved,
}

internal data class InterventionLifecycle(
    val status: InterventionStatus,
    val expires: Instant,
    val resolved: Instant? = null,
    val snoozedUntil: Instant? = null,
) {
    fun transition(next: InterventionStatus, now: Instant, snoozeUntil: Instant? = null): InterventionLifecycle {
        if (next == status) {
            require(next != InterventionStatus.Snoozed || snoozeUntil == snoozedUntil) {
                "A repeated snooze must retain its original time."
            }
            return this
        }
        val allowed = when (status) {
            InterventionStatus.Proposed, InterventionStatus.Presented, InterventionStatus.Snoozed ->
                setOf(InterventionStatus.Presented, InterventionStatus.Accepted, InterventionStatus.Modified,
                    InterventionStatus.Declined, InterventionStatus.Dismissed, InterventionStatus.Snoozed,
                    InterventionStatus.Expired, InterventionStatus.Superseded)
            InterventionStatus.Accepted, InterventionStatus.Modified -> setOf(InterventionStatus.Resolved)
            else -> emptySet()
        }
        require(next in allowed && (next != InterventionStatus.Presented || status != InterventionStatus.Presented)) {
            "Invalid intervention transition."
        }
        if (next !in setOf(InterventionStatus.Expired, InterventionStatus.Superseded, InterventionStatus.Resolved)) {
            require(now < expires) { "The proposal has expired." }
        }
        if (next == InterventionStatus.Snoozed) {
            require(snoozeUntil != null && snoozeUntil > now && snoozeUntil < expires) {
                "Snooze must end before expiration."
            }
        } else {
            require(snoozeUntil == null)
        }
        val terminal = next in setOf(InterventionStatus.Declined, InterventionStatus.Dismissed,
            InterventionStatus.Expired, InterventionStatus.Superseded, InterventionStatus.Resolved)
        return copy(status = next, resolved = if (terminal) now else null,
            snoozedUntil = if (next == InterventionStatus.Snoozed) snoozeUntil else null)
    }

    fun eligible(now: Instant) = now < expires && status in setOf(
        InterventionStatus.Proposed, InterventionStatus.Presented, InterventionStatus.Snoozed,
    ) && (status != InterventionStatus.Snoozed || snoozedUntil?.let { now >= it } == true)
}
