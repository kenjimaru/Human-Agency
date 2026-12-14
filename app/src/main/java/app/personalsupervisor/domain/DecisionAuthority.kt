package app.personalsupervisor.domain

enum class DecisionRole(val label: String) {
    Suggestion("Suggestion (not an accepted obligation)"),
    OwnerEndorsed("Owner-endorsed decision"),
    CurrentAction("Current recorded action"),
    Unknown("Unknown / no evidence"),
}

enum class DecisionProvenance(val label: String) {
    OwnerRequested("Owner-requested (not yet accepted)"),
    SystemSuggestion("System suggestion"),
    OwnerCreated("Owner-created"),
    Unknown("Unknown provenance"),
}

enum class ActionRelationship(val label: String) {
    LinkedToEndorsed("Linked to owner-endorsed objective"),
    UnrelatedToEndorsed("Separate from owner-endorsed objective"),
    UnknownRelationship("Relationship to owner-endorsed objective unknown"),
    None(""),
}

data class ActiveActionAuthority(
    val title: String,
    val taskId: String?,
    val relationship: ActionRelationship,
)

data class EndorsedDecisionAuthority(
    val title: String,
    val taskId: String?,
    val source: String,
    val stale: Boolean,
)

data class SuggestionAuthority(
    val title: String,
    val provenance: DecisionProvenance,
)

data class DecisionAuthoritySnapshot(
    val currentAction: ActiveActionAuthority?,
    val endorsedDecision: EndorsedDecisionAuthority?,
    val suggestion: SuggestionAuthority?,
) {
    val hasAnyKnownState: Boolean
        get() = currentAction != null || endorsedDecision != null || suggestion != null
}

fun resolveInterventionProvenance(triggerName: String?): DecisionProvenance {
    if (triggerName.isNullOrBlank()) return DecisionProvenance.Unknown
    val parsed = runCatching { SupervisionTrigger.valueOf(triggerName) }.getOrNull()
        ?: return DecisionProvenance.Unknown
    return if (parsed == SupervisionTrigger.ExplicitRequest) {
        DecisionProvenance.OwnerRequested
    } else {
        DecisionProvenance.SystemSuggestion
    }
}

fun resolveCommitmentProvenance(origin: CommitmentOrigin?): DecisionProvenance = when (origin) {
    CommitmentOrigin.Manual -> DecisionProvenance.OwnerCreated
    CommitmentOrigin.Planner, CommitmentOrigin.Recovery -> DecisionProvenance.SystemSuggestion
    null -> DecisionProvenance.Unknown
}

fun resolveCommitmentRole(status: CommitmentStatus): DecisionRole = when (status) {
    CommitmentStatus.Proposed -> DecisionRole.Suggestion
    CommitmentStatus.Accepted, CommitmentStatus.InProgress, CommitmentStatus.Completed -> DecisionRole.OwnerEndorsed
    CommitmentStatus.Declined, CommitmentStatus.Deferred, CommitmentStatus.Cancelled, CommitmentStatus.Superseded ->
        DecisionRole.Unknown
}

fun resolveActionRelationship(activeTaskId: String?, endorsedTaskId: String?, hasEndorsed: Boolean): ActionRelationship {
    if (!hasEndorsed) return ActionRelationship.None
    if (activeTaskId == null || endorsedTaskId == null) return ActionRelationship.UnknownRelationship
    return if (activeTaskId == endorsedTaskId) {
        ActionRelationship.LinkedToEndorsed
    } else {
        ActionRelationship.UnrelatedToEndorsed
    }
}

internal fun deriveDecisionAuthority(
    active: ActivityRecord?,
    acceptedPlanTitle: String? = null,
    acceptedPlanTaskId: String? = null,
    acceptedPlanStale: Boolean = false,
    proposedPlanTitle: String? = null,
    endorsedCommitment: OperationalCommitment? = null,
    proposedCommitment: OperationalCommitment? = null,
    pendingInterventionTrigger: String? = null,
    pendingInterventionObjective: String? = null,
    pendingInterventionActionable: Boolean = false,
): DecisionAuthoritySnapshot {
    val activeCommitment = endorsedCommitment?.takeIf {
        it.status == CommitmentStatus.Accepted || it.status == CommitmentStatus.InProgress
    }
    val endorsed = when {
        activeCommitment != null -> EndorsedDecisionAuthority(
            title = activeCommitment.objective,
            taskId = activeCommitment.taskId,
            source = "Owner-endorsed commitment",
            stale = false,
        )
        acceptedPlanTitle != null -> EndorsedDecisionAuthority(
            title = acceptedPlanTitle,
            taskId = acceptedPlanTaskId,
            source = "Owner-endorsed plan",
            stale = acceptedPlanStale,
        )
        else -> null
    }
    val currentAction = active?.takeIf { it.active }?.let { live ->
        ActiveActionAuthority(
            title = live.details.title,
            taskId = live.details.taskId,
            relationship = resolveActionRelationship(
                activeTaskId = live.details.taskId,
                endorsedTaskId = endorsed?.taskId,
                hasEndorsed = endorsed != null,
            ),
        )
    }
    val pendingProposedCommitment = proposedCommitment?.takeIf { it.status == CommitmentStatus.Proposed }
    val suggestion = when {
        pendingInterventionActionable && !pendingInterventionObjective.isNullOrBlank() -> SuggestionAuthority(
            title = pendingInterventionObjective,
            provenance = resolveInterventionProvenance(pendingInterventionTrigger),
        )
        pendingProposedCommitment != null -> SuggestionAuthority(
            title = pendingProposedCommitment.objective,
            provenance = resolveCommitmentProvenance(pendingProposedCommitment.origin),
        )
        !proposedPlanTitle.isNullOrBlank() -> SuggestionAuthority(
            title = proposedPlanTitle,
            provenance = DecisionProvenance.SystemSuggestion,
        )
        else -> null
    }
    return DecisionAuthoritySnapshot(
        currentAction = currentAction,
        endorsedDecision = endorsed,
        suggestion = suggestion,
    )
}
