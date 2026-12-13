package app.personalsupervisor.domain

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class SupervisionTest {
    private val now = Instant.parse("2026-03-28T10:00:00Z")
    private val engine = SupervisionEngine(Clock.fixed(now, ZoneOffset.UTC))
    private val task = Task("a", TaskDetails("Synthetic exercise", estimatedMinutes = 25,
        deadline = now.plusSeconds(3600)), TaskStatus.Pending, now, now, null)
    private val block = PlanBlock("Synthetic exercise", Window(now, now.plusSeconds(1500)),
        BlockKind.Work, task.id, "Planner priority")
    private val base = SupervisionContext(setOf(SupervisionTrigger.WorkingDayBegins), ZoneOffset.UTC,
        PlanningSettings(), SupervisionPolicy(accountability = AccountabilityPolicy(level = AccountabilityLevel.Level2Structured)), 60, listOf(block), listOf(task))

    @Test fun assignmentsAreFeasibleAndRequireExplicitAcceptance() {
        val result = engine.evaluate(base)
        assertEquals(InterventionType.InitialAssignment, result.type)
        assertEquals(25, result.assignment?.durationMinutes)
        assertEquals(now.plusSeconds(1500), result.assignment?.stoppingPoint)
        assertEquals(TaskStatus.Pending, task.status)
        assertEquals(InterventionType.NextAssignment, engine.evaluate(base.copy(
            triggers = setOf(SupervisionTrigger.CommitmentCompleted))).type)
        assertEquals(InterventionType.NoIntervention, engine.evaluate(base.copy(availableMinutes = 10)).type)
        assertEquals(InterventionType.NoIntervention, engine.evaluate(base.copy(blockedTaskIds = setOf(task.id))).type)
        assertEquals(InterventionType.NoIntervention, engine.evaluate(base.copy(declinedTaskIds = setOf(task.id))).type)
    }

    @Test fun neutralDecisionsAndPriorityAreDeterministic() {
        val triggers = setOf(SupervisionTrigger.MissedCheckpoint, SupervisionTrigger.ApproachingDeadline,
            SupervisionTrigger.ReportedObstacle)
        val decision = engine.evaluate(base.copy(triggers = triggers))
        assertEquals(InterventionType.ClarificationRequest, decision.type)
        assertTrue(decision.explanation.contains("unknown"))
        assertEquals(decision, engine.evaluate(base.copy(triggers = triggers.reversed().toSet())))
        assertEquals(InterventionType.ReplanningProposal, engine.evaluate(base.copy(immediateConflict = true)).type)
        assertEquals(InterventionType.ActivationSession, engine.evaluate(base.copy(
            triggers = setOf(SupervisionTrigger.ReportedObstacle),
            reportedObstacle = ObstacleClassification.DifficultyInitiating)).type)
        assertEquals(InterventionType.ReplanningProposal, engine.evaluate(base.copy(
            triggers = setOf(SupervisionTrigger.StaleOrInfeasiblePlan))).type)
    }

    @Test fun activeSessionAndUncertainOverrunAreHandled() {
        val details = ActivityDetails("Synthetic session", "Education", task.id, 25, null,
            Intention.Planned, null, null)
        val activity = ActivityRecord("activity", details, now.toEpochMilli(), null, null,
            Recording.Timer, Confidence.Measured, true, "fixture", now.toEpochMilli(), now.toEpochMilli())
        assertEquals(InterventionType.NoIntervention, engine.evaluate(base.copy(activeActivity = activity)).type)
        val overrun = base.copy(activeActivity = activity, triggers = setOf(SupervisionTrigger.ActivityOverrun))
        assertEquals(InterventionType.DurationReview, engine.evaluate(overrun).type)
        assertEquals(InterventionType.ClarificationRequest, engine.evaluate(overrun.copy(timingCertain = false)).type)
    }

    @Test fun boundariesCooldownAndUncertaintyAreRespected() {
        assertEquals(InterventionType.NoIntervention, engine.evaluate(base.copy(
            settings = PlanningSettings(paused = true))).type)
        assertEquals(InterventionType.NoIntervention, engine.evaluate(base.copy(
            settings = PlanningSettings(wake = java.time.LocalTime.of(11, 0)))).type)
        assertEquals(InterventionType.NoIntervention, engine.evaluate(base.copy(
            policy = SupervisionPolicy(accountability = AccountabilityPolicy(assistanceEnabled = false)))).type)
        assertEquals(InterventionType.NoIntervention, engine.evaluate(base.copy(lastIntervention = now)).type)
        val unknown = listOf("Duration is estimated")
        assertEquals(unknown, engine.evaluate(base.copy(uncertainty = unknown)).assignment?.uncertainty)
        assertEquals(InterventionType.NoIntervention, engine.evaluate(base.copy(tasks = emptyList())).type)
        assertEquals(InterventionType.NoIntervention, engine.evaluate(base.copy(tasks = listOf(
            task.copy(status = TaskStatus.Completed)))).type)
    }

    @Test fun authorityLevelsAndExplicitRequest() {
        val levels = AccountabilityLevel.entries
        val expected = listOf(InterventionType.NoIntervention, InterventionType.InitialAssignment,
            InterventionType.ProgressInquiry, InterventionType.ProgressInquiry)
        levels.forEachIndexed { index, level ->
            val options = base.policy.copy(accountability = base.policy.accountability.copy(level = level))
            assertEquals(expected[index], engine.evaluate(base.copy(policy = options, checkpointDue = true)).type)
        }
        val disabled = base.policy.copy(accountability = base.policy.accountability.copy(
            level = AccountabilityLevel.Level0Disabled, assistanceEnabled = false))
        assertEquals(InterventionType.NextAssignment, engine.evaluate(base.copy(policy = disabled,
            triggers = setOf(SupervisionTrigger.ExplicitRequest))).type)
    }

    @Test fun interventionPathsAndTriggers() {
        val high = base.policy.copy(accountability = base.policy.accountability.copy(level = AccountabilityLevel.Level3High))
        val active = OperationalCommitment("commit", task.id, null, "Synthetic", null, now, now, 25,
            now.plusSeconds(1500), CommitmentStatus.Accepted, CommitmentOrigin.Manual, now, now, now, null)
        assertEquals(InterventionType.StartConfirmation, engine.evaluate(base.copy(policy = high,
            currentCommitment = active)).type)
        assertEquals(InterventionType.CompletionConfirmation, engine.evaluate(base.copy(policy = high,
            currentCommitment = active, completionDue = true)).type)
        val activity = ActivityRecord("activity", ActivityDetails("Fixture", "Recreation", null, 25,
            null, Intention.Planned, null, null), now.toEpochMilli(), null, null, Recording.Timer,
            Confidence.Measured, true, "fixture", now.toEpochMilli(), now.toEpochMilli())
        assertEquals(InterventionType.TransitionRecommendation, engine.evaluate(base.copy(policy = high,
            activeActivity = activity, conflictingAcceptedObjective = true,
            triggers = setOf(SupervisionTrigger.ActivityOverrun))).type)
        assertEquals(InterventionType.RecoveryRecommendation, engine.evaluate(base.copy(
            triggers = setOf(SupervisionTrigger.ReportedObstacle),
            reportedObstacle = ObstacleClassification.ReducedCapacity)).type)
        assertEquals(InterventionType.ObstacleResolution, engine.evaluate(base.copy(
            triggers = setOf(SupervisionTrigger.ReportedObstacle),
            reportedObstacle = ObstacleClassification.UnresolvedPrerequisite)).type)
        assertEquals(InterventionType.PriorityReview, engine.evaluate(base.copy(
            triggers = setOf(SupervisionTrigger.ApproachingDeadline))).type)
        assertEquals(InterventionType.ReplanningProposal, engine.evaluate(base.copy(
            triggers = setOf(SupervisionTrigger.ChangedAvailability))).type)
        assertEquals(InterventionType.NextAssignment, engine.evaluate(base.copy(
            triggers = setOf(SupervisionTrigger.NoActiveCommitment))).type)
    }

    @Test fun deterministicTieBreakAndExistingCommitment() {
        val other = task.copy(id = "b", details = task.details.copy(title = "Other"))
        val otherBlock = block.copy(taskId = "b")
        assertEquals("a", engine.evaluate(base.copy(tasks = listOf(other, task),
            plannerBlocks = listOf(otherBlock, block))).assignment?.taskId)
        val accepted = OperationalCommitment("commit", task.id, null, "Synthetic", null, now, now,
            25, now.plusSeconds(1500), CommitmentStatus.InProgress, CommitmentOrigin.Manual, now, now, now, null)
        assertEquals(InterventionType.NoIntervention, engine.evaluate(base.copy(currentCommitment = accepted)).type)
        val missing = task.copy(details = task.details.copy(estimatedMinutes = null))
        assertTrue(engine.evaluate(base.copy(tasks = listOf(missing))).assignment!!.uncertainty.isNotEmpty())
    }
}
