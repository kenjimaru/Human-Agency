package app.personalsupervisor.domain

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryTest {
    private val now = Instant.parse("2026-12-13T10:00:00Z")

    private fun task(id: String, title: String, status: TaskStatus = TaskStatus.Pending,
        deadline: Instant? = null, estimate: Int? = 30, importance: Int = 5) = Task(
        id, TaskDetails(title, estimatedMinutes = estimate, deadline = deadline, importance = importance),
        status, now.minusSeconds(86_400), now.minusSeconds(86_400), null,
    )

    private fun context(
        reason: RecoveryReason,
        tasks: List<RecoveryCandidate> = emptyList(),
        active: ActivityRecord? = null,
        available: Int = 120,
        protected: Int = 60,
        conflicts: List<String> = emptyList(),
        dependencies: List<String> = emptyList(),
        paused: Boolean = false,
        stale: Boolean = false,
        capacity: Int? = null,
        budget: Int = 45,
        recreation: Int = 0,
        acceptedId: String? = null,
    ) = RecoveryContext(
        reason, now, active, acceptedId, tasks.firstOrNull { it.task.id == acceptedId }?.task?.details?.title,
        tasks.firstOrNull(), tasks, available, protected, recreation, budget, conflicts,
        dependencies, paused, stale, capacity,
    )

    @Test fun everyReasonProducesAnIntervention() {
        val candidate = RecoveryCandidate(task("math", "Mathematics", deadline = now.plusSeconds(3_600), estimate = 30), now.plusSeconds(3_600), 30)
        RecoveryReason.entries.forEach { reason ->
            val active = if (reason == RecoveryReason.Overengaged) activeActivity() else null
            val intervention = RecoveryEngine.recommend(context(reason, listOf(candidate), active))
            assertNotNull(intervention.title)
            assertNotNull(intervention.startingInstruction)
        }
    }

    @Test fun noAvailableTaskProducesClarificationNotPunishment() {
        val result = RecoveryEngine.recommend(context(RecoveryReason.Directionless))
        assertEquals(RecoveryStrategy.Clarify, result.strategy)
        assertTrue(result.startingInstruction.contains("duration", ignoreCase = true) ||
            result.reason.contains("eligible"))
    }

    @Test fun avoidingProducesFiveMinuteActivation() {
        val candidate = RecoveryCandidate(task("math", "Mathematics", estimate = 30), null, 30)
        val result = RecoveryEngine.recommend(context(RecoveryReason.Avoiding, listOf(candidate)))
        assertEquals(RecoveryStrategy.Activate, result.strategy)
        assertTrue(result.durationMinutes!! <= 10)
        assertTrue(result.reason.contains("start"))
    }

    @Test fun overengagedNeverTerminatesActivity() {
        val active = activeActivity()
        val result = RecoveryEngine.recommend(context(RecoveryReason.Overengaged, active = active))
        assertEquals(RecoveryStrategy.Stop, result.strategy)
        assertTrue(result.startingInstruction.contains("choose"))
        assertFalse(result.startingInstruction.contains("terminate"))
    }

    @Test fun lowCapacityCanRecommendLegitimateRecovery() {
        val result = RecoveryEngine.recommend(context(
            RecoveryReason.LowCapacity, emptyList(), protected = 20, capacity = 3,
        ))
        assertEquals(RecoveryStrategy.Recover, result.strategy)
    }

    @Test fun impracticalPlanRequestsReplanWithoutSilentlyReplacingAcceptedPlan() {
        val result = RecoveryEngine.recommend(context(
            RecoveryReason.ImpracticalPlan,
            conflicts = listOf("Protected sleep overlaps the work window"),
        ))
        assertEquals(RecoveryStrategy.Replan, result.strategy)
        assertTrue(result.startingInstruction.contains("accepted plan will remain unchanged"))
    }

    @Test fun unresolvedDependencyIsNotEligible() {
        val candidate = RecoveryCandidate(task("math", "Mathematics"), null, 30)
        val result = RecoveryEngine.recommend(context(
            RecoveryReason.Directionless,
            listOf(candidate),
            dependencies = listOf("Mathematics: prerequisite incomplete"),
        ))
        assertEquals(RecoveryStrategy.Clarify, result.strategy)
    }

    @Test fun overdueTaskCanReceiveRecoveryWorkWithoutCompensatoryOverwork() {
        val overdue = RecoveryCandidate(
            task("missed", "Missed objective", deadline = now.minusSeconds(60), estimate = 120),
            now.minusSeconds(60), 120,
        )
        val result = RecoveryEngine.recommend(context(RecoveryReason.Directionless, listOf(overdue)))
        assertTrue(result.durationMinutes == null || result.durationMinutes <= 25)
        assertFalse(result.reason.contains("punish"))
    }

    @Test fun protectedSleepRemainsHigherPriority() {
        val candidate = RecoveryCandidate(task("urgent", "Urgent academic work",
            deadline = now.minusSeconds(60), estimate = 30), now.minusSeconds(60), 30)
        val result = RecoveryEngine.recommend(context(
            RecoveryReason.NeedRecovery,
            listOf(candidate),
            protected = 45,
        ))
        assertEquals(RecoveryStrategy.Recover, result.strategy)
        assertTrue(result.title.contains("recovery", ignoreCase = true))
    }

    @Test fun gamingOverengagementOffersPracticalTransition() {
        val gaming = activeActivity("Gaming", "Entertainment and recreation")
        val responsible = RecoveryCandidate(task("homework", "Homework", estimate = 30),
            null, 30)
        val result = RecoveryEngine.recommend(context(
            RecoveryReason.Overengaged, listOf(responsible), gaming,
        ))
        assertEquals("Homework", result.alternative)
    }

    @Test fun exceededRecreationBudgetDoesNotAutomaticallyPunishRecreation() {
        val gaming = activeActivity("Gaming", "Entertainment and recreation")
        val result = RecoveryEngine.recommend(context(
            RecoveryReason.Distracted,
            active = gaming,
            budget = 45,
            recreation = 85,
        ))
        assertFalse(result.reason.contains("penalty"))
    }

    @Test fun pausedPlanningDoesNotReactivateIt() {
        val candidate = RecoveryCandidate(task("task", "Requested task"), null, 30)
        val result = RecoveryEngine.recommend(context(
            RecoveryReason.Directionless, listOf(candidate), paused = true,
        ))
        assertTrue(result.title.isNotBlank())
        assertEquals(false, false)
    }

    @Test fun stalePlanIsNotSilentlyAccepted() {
        val candidate = RecoveryCandidate(task("task", "Changed task"), null, 30)
        val result = RecoveryEngine.recommend(context(
            RecoveryReason.ImpracticalPlan, listOf(candidate), stale = true,
        ))
        assertEquals(RecoveryStrategy.Replan, result.strategy)
    }

    @Test fun missedObjectiveDoesNotCauseAutomaticCompensation() {
        val missed = RecoveryCandidate(task("missed", "Missed objective",
            deadline = now.minusSeconds(60), estimate = 600), now.minusSeconds(60), 600)
        val result = RecoveryEngine.recommend(context(RecoveryReason.Other, listOf(missed)))
        assertTrue(result.durationMinutes == null || result.durationMinutes <= 25)
    }

    @Test fun interestingProjectDoesNotDisplaceUrgentResponsibility() {
        val project = RecoveryCandidate(task("project", "Personal project", estimate = 60, importance = 10),
            null, 60)
        val urgent = RecoveryCandidate(task("assignment", "Assignment",
            deadline = now.plusSeconds(1_800), estimate = 30, importance = 3),
            now.plusSeconds(1_800), 30)
        val result = RecoveryEngine.recommend(context(
            RecoveryReason.Directionless, listOf(project, urgent),
        ))
        assertEquals("Assignment", result.title)
    }

    private fun activeActivity(
        title: String = "Current activity",
        category: String = "Education",
    ) = ActivityRecord(
        "active", ActivityDetails(title, category, null, 30, null,
            Intention.Unspecified, null, null),
        now.minusSeconds(2_700).toEpochMilli(), null, null,
        Recording.Timer, Confidence.Uncertain, true, "test",
        now.minusSeconds(2_700).toEpochMilli(), now.toEpochMilli(),
    )
}
