package app.personalsupervisor.domain

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecisionAuthorityTest {
    private val now = Instant.parse("2026-12-14T10:00:00Z")

    private fun commitment(
        id: String = "c1",
        taskId: String? = "t1",
        objective: String = "Draft quarterly summary",
        status: CommitmentStatus = CommitmentStatus.Accepted,
        origin: CommitmentOrigin = CommitmentOrigin.Planner,
    ) = OperationalCommitment(
        id = id,
        taskId = taskId,
        planRevisionId = "rev-1",
        objective = objective,
        successCriteria = "Summary saved",
        proposedStart = now,
        acceptedStart = now.takeIf { status == CommitmentStatus.Accepted || status == CommitmentStatus.InProgress },
        expectedDurationMinutes = 30,
        targetCompletion = now.plusSeconds(1800),
        status = status,
        origin = origin,
        created = now,
        accepted = now.takeIf { status == CommitmentStatus.Accepted || status == CommitmentStatus.InProgress },
        updated = now,
        completed = now.takeIf { status == CommitmentStatus.Completed },
    )

    private fun activeTimer(
        title: String = "Fix kitchen hinge",
        taskId: String? = "t-other",
    ) = ActivityRecord(
        id = "a1",
        details = ActivityDetails(
            title = title,
            category = "Maintenance",
            taskId = taskId,
            plannedMinutes = 30,
            description = null,
            intention = Intention.Planned,
            evaluation = null,
            notes = null,
        ),
        start = now.toEpochMilli(),
        end = null,
        actual = null,
        method = Recording.Timer,
        confidence = Confidence.Measured,
        active = true,
        deviceId = "dev-1",
        created = now.toEpochMilli(),
        updated = now.toEpochMilli(),
        elapsedAtStart = 1000L,
        boot = 1,
    )

    @Test
    fun a01_systemGeneratedProposalIsSuggestionNotEndorsed() {
        val snapshot = deriveDecisionAuthority(
            active = null,
            pendingInterventionTrigger = SupervisionTrigger.WorkingDayBegins.name,
            pendingInterventionObjective = "Review project backlog",
            pendingInterventionActionable = true,
        )
        assertNull(snapshot.endorsedDecision)
        assertNull(snapshot.currentAction)
        assertNotNull(snapshot.suggestion)
        assertEquals(DecisionProvenance.SystemSuggestion, snapshot.suggestion!!.provenance)
        assertEquals("Review project backlog", snapshot.suggestion!!.title)
    }

    @Test
    fun a02_ownerRequestedProposalDistinguishedFromAcceptanceAndUnknownProvenance() {
        val requested = deriveDecisionAuthority(
            active = null,
            pendingInterventionTrigger = SupervisionTrigger.ExplicitRequest.name,
            pendingInterventionObjective = "Prepare notes",
            pendingInterventionActionable = true,
        )
        assertNull(requested.endorsedDecision)
        assertEquals(DecisionProvenance.OwnerRequested, requested.suggestion?.provenance)

        assertEquals(DecisionProvenance.Unknown, resolveInterventionProvenance(null))
        assertEquals(DecisionProvenance.Unknown, resolveInterventionProvenance(""))
        assertEquals(DecisionProvenance.Unknown, resolveInterventionProvenance("LegacyUnknownTrigger"))
    }

    @Test
    fun a03_acceptedCommitmentAndPlanSurfaceAsOwnerEndorsed() {
        val accepted = commitment(status = CommitmentStatus.Accepted, origin = CommitmentOrigin.Manual)
        val snapshot = deriveDecisionAuthority(active = null, endorsedCommitment = accepted)
        assertNotNull(snapshot.endorsedDecision)
        assertEquals("Owner-endorsed commitment", snapshot.endorsedDecision!!.source)
        assertEquals(DecisionRole.OwnerEndorsed, resolveCommitmentRole(CommitmentStatus.Accepted))
        assertEquals(DecisionRole.OwnerEndorsed, resolveCommitmentRole(CommitmentStatus.InProgress))
        assertEquals(DecisionProvenance.OwnerCreated, resolveCommitmentProvenance(CommitmentOrigin.Manual))
    }

    @Test
    fun a04_declinedDeferredCancelledSupersededAreNotEndorsedObligations() {
        for (status in listOf(
            CommitmentStatus.Declined,
            CommitmentStatus.Deferred,
            CommitmentStatus.Cancelled,
            CommitmentStatus.Superseded,
        )) {
            assertEquals(DecisionRole.Unknown, resolveCommitmentRole(status))
            val snapshot = deriveDecisionAuthority(active = null, endorsedCommitment = commitment(status = status))
            assertNull(snapshot.endorsedDecision)
        }
        assertEquals(DecisionRole.Suggestion, resolveCommitmentRole(CommitmentStatus.Proposed))
    }

    @Test
    fun a05_activeTimerDoesNotHideEndorsedObjectiveAndSurfacesRelationship() {
        val endorsed = commitment(taskId = "t1", objective = "Draft quarterly summary")

        val unrelated = deriveDecisionAuthority(
            active = activeTimer(title = "Fix kitchen hinge", taskId = "t2"),
            endorsedCommitment = endorsed,
        )
        assertNotNull(unrelated.currentAction)
        assertNotNull(unrelated.endorsedDecision)
        assertEquals(ActionRelationship.UnrelatedToEndorsed, unrelated.currentAction!!.relationship)

        val linked = deriveDecisionAuthority(
            active = activeTimer(title = "Drafting", taskId = "t1"),
            endorsedCommitment = endorsed,
        )
        assertEquals(ActionRelationship.LinkedToEndorsed, linked.currentAction!!.relationship)

        val unknownRel = deriveDecisionAuthority(
            active = activeTimer(title = "Ad-hoc errand", taskId = null),
            endorsedCommitment = endorsed,
        )
        assertEquals(ActionRelationship.UnknownRelationship, unknownRel.currentAction!!.relationship)
    }

    @Test
    fun a06_emptyAndStalePlanStatesRemainNeutralAndExplicit() {
        val empty = deriveDecisionAuthority(active = null)
        assertFalse(empty.hasAnyKnownState)
        assertNull(empty.currentAction)
        assertNull(empty.endorsedDecision)
        assertNull(empty.suggestion)

        val stale = deriveDecisionAuthority(
            active = null,
            acceptedPlanTitle = "Yesterday plan",
            acceptedPlanTaskId = "t1",
            acceptedPlanStale = true,
        )
        assertTrue(stale.hasAnyKnownState)
        assertTrue(stale.endorsedDecision!!.stale)
        assertEquals("Owner-endorsed plan", stale.endorsedDecision!!.source)
    }
}
