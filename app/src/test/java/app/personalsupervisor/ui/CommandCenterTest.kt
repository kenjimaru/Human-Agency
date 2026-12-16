package app.personalsupervisor.ui

import app.personalsupervisor.data.PlanRevision
import app.personalsupervisor.domain.ActivityDetails
import app.personalsupervisor.domain.ActivityRecord
import app.personalsupervisor.domain.Confidence
import app.personalsupervisor.domain.DailyMission
import app.personalsupervisor.domain.DailyMissionStatus
import app.personalsupervisor.domain.Intention
import app.personalsupervisor.domain.Recording
import app.personalsupervisor.domain.Task
import app.personalsupervisor.domain.TaskDetails
import app.personalsupervisor.domain.TaskStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandCenterTest {
    private val zone = ZoneOffset.UTC
    private val now = Instant.parse("2026-12-13T10:00:00Z")

    @Test
    fun emptyDashboardHasNoActiveObjectiveOrRevision() {
        val state = deriveCommandCenterState(
            emptyList(), emptyList(), emptyList(), false, 45, now, zone,
        )

        assertNull(state.active)
        assertNull(state.revision)
        assertEquals(0, state.remainingObjectives)
        assertEquals(0L, state.recordedMs)
    }

    @Test
    fun activeRecordIsCarriedIntoCommandCenterState() {
        val active = ActivityRecord(
            id = "active",
            details = ActivityDetails("Focused work", "Education", "task-1", 30, null,
                Intention.Planned, null, null),
            start = now.minusSeconds(900).toEpochMilli(),
            end = null,
            actual = null,
            method = Recording.Timer,
            confidence = Confidence.Measured,
            active = true,
            deviceId = "test",
            created = now.minusSeconds(900).toEpochMilli(),
            updated = now.toEpochMilli(),
        )

        val state = deriveCommandCenterState(
            listOf(task("task-1", TaskStatus.InProgress)),
            listOf(active),
            emptyList(),
            false,
            45,
            now,
            zone,
        )

        assertEquals(active, state.active)
        assertEquals(1, state.remainingObjectives)
    }

    @Test
    fun acceptedPlanFromAnotherDateIsStale() {
        val revision = PlanRevision(
            id = "old",
            date = "2026-12-12",
            evaluated = Instant.parse("2026-12-12T09:00:00Z").toEpochMilli(),
            version = 2,
            state = "Accepted",
            payload = "{}",
        )
        val stale = isStaleAcceptedPlan(
            revision,
            LocalDate.parse("2026-12-13"),
            Instant.parse("2026-12-13T00:00:00Z"),
        )

        assertTrue(stale)
    }

    @Test
    fun acceptedPlanFromCurrentDayIsNotStale() {
        val revision = PlanRevision(
            id = "today",
            date = "2026-12-13",
            evaluated = now.toEpochMilli(),
            version = 2,
            state = "Accepted",
            payload = "{}",
        )
        val stale = isStaleAcceptedPlan(
            revision,
            LocalDate.parse("2026-12-13"),
            Instant.parse("2026-12-13T00:00:00Z"),
        )

        assertFalse(stale)
    }

    @Test
    fun dailyProgressUsesOverlapFreeRecordedAccounting() {
        val start = Instant.parse("2026-12-13T09:00:00Z").toEpochMilli()
        val record = ActivityRecord(
            id = "record",
            details = ActivityDetails("Household", "Household responsibilities", null, 30, null,
                Intention.Unspecified, null, null),
            start = start,
            end = Instant.parse("2026-12-13T09:30:00Z").toEpochMilli(),
            actual = 30 * 60_000L,
            method = Recording.Manual,
            confidence = Confidence.Measured,
            active = false,
            deviceId = "test",
            created = start,
            updated = start,
        )

        val state = deriveCommandCenterState(
            listOf(task("task-1", TaskStatus.Completed)),
            listOf(record),
            emptyList(),
            false,
            45,
            now,
            zone,
        )

        assertEquals(30 * 60_000L, state.recordedMs)
        assertEquals(30 * 60_000L, state.categoryMs["Household responsibilities"])
    }

    @Test
    fun newerProposalDoesNotReplaceAcceptedPlanAndFuturePlanIsNotTodayIntent() {
        val today = now.atZone(zone).toLocalDate()
        val accepted = PlanRevision("accepted", today.toString(), now.toEpochMilli(), 2, "Accepted", "{}")
        val laterProposal = accepted.copy(id = "proposal", evaluated = accepted.evaluated + 1, state = "Proposed")
        val future = accepted.copy(id = "future", date = today.plusDays(2).toString())
        val revisions = listOf(future, laterProposal, accepted)

        assertEquals(accepted, acceptedPlanForHome(revisions, today))
        assertEquals(laterProposal, currentPlanRevision(revisions, today, "Proposed"))
        assertNull(acceptedPlanForHome(listOf(future, laterProposal), today))
        assertEquals(accepted, acceptedPlanForHome(revisions, today.plusDays(1)))
        assertTrue(isStaleAcceptedPlan(accepted, today.plusDays(1), today.plusDays(1).atStartOfDay(zone).toInstant()))
    }

    @Test
    fun missionDraftPrefillsExistingMissionWhenPrivacyOffAndNotDirty() {
        val mission = DailyMission(
            id = "m1",
            localDate = LocalDate.parse("2026-12-16"),
            zoneId = "UTC",
            intention = "Finish qualification",
            completionCriterion = "All tests green",
            objectiveId = "obj-1",
            taskId = "task-1",
            status = DailyMissionStatus.Selected,
            revision = 2,
            createdAt = now,
            updatedAt = now,
        )
        val loaded = syncMissionDraft(MissionDraftState(), mission, simplifyPrivacy = false)
        assertEquals("Finish qualification", loaded.intention)
        assertEquals("All tests green", loaded.criterion)
        assertEquals("obj-1", loaded.objectiveId)
        assertEquals("task-1", loaded.taskId)
        assertFalse(loaded.dirty)
        assertEquals("m1:2", loaded.prefilledKey)
    }

    @Test
    fun missionDraftDoesNotPrefillOrExposeTextWhenPrivacyOn() {
        val mission = DailyMission(
            id = "m1",
            localDate = LocalDate.parse("2026-12-16"),
            zoneId = "UTC",
            intention = "Private mission",
            completionCriterion = "Private criterion",
            objectiveId = null,
            taskId = null,
            status = DailyMissionStatus.Selected,
            revision = 1,
            createdAt = now,
            updatedAt = now,
        )
        val loaded = syncMissionDraft(MissionDraftState(), mission, simplifyPrivacy = true)
        assertEquals("", loaded.intention)
        assertEquals("", loaded.criterion)
        assertNull(loaded.prefilledKey)

        val clearedOnToggle = syncMissionDraft(
            MissionDraftState(intention = "Private mission", prefilledKey = "m1:1", dirty = false),
            mission,
            simplifyPrivacy = true,
        )
        assertEquals("", clearedOnToggle.intention)
    }

    @Test
    fun missionDraftIsRetainedWhenDirtyDuringConcurrentRevisionChange() {
        val updatedMission = DailyMission(
            id = "m1",
            localDate = LocalDate.parse("2026-12-16"),
            zoneId = "UTC",
            intention = "Concurrent saved mission",
            completionCriterion = null,
            objectiveId = null,
            taskId = null,
            status = DailyMissionStatus.Selected,
            revision = 3,
            createdAt = now,
            updatedAt = now,
        )
        val dirtyDraft = MissionDraftState(
            intention = "Owner unsaved draft",
            criterion = "Owner criterion",
            dirty = true,
            prefilledKey = "m1:2",
        )
        val retained = syncMissionDraft(dirtyDraft, updatedMission, simplifyPrivacy = false)
        assertEquals("Owner unsaved draft", retained.intention)
        assertEquals("Owner criterion", retained.criterion)
        assertTrue(retained.dirty)
    }

    @Test
    fun missionDraftDoesNotClearReviewSelectedTaskOnPrivacyToggle() {
        val mission = DailyMission(
            id = "m1",
            localDate = LocalDate.parse("2026-12-16"),
            zoneId = "UTC",
            intention = "Focus mission",
            completionCriterion = null,
            objectiveId = null,
            taskId = null,
            status = DailyMissionStatus.Selected,
            revision = 1,
            createdAt = now,
            updatedAt = now,
        )
        val withReviewTask = MissionDraftState(
            intention = "Focus mission",
            taskId = "review-task-1",
            dirty = false,
            prefilledKey = "m1:1",
        )
        val underPrivacy = syncMissionDraft(withReviewTask, mission, simplifyPrivacy = true)
        assertEquals("", underPrivacy.intention)
        assertEquals("review-task-1", underPrivacy.taskId)

        val restored = syncMissionDraft(underPrivacy, mission, simplifyPrivacy = false)
        assertEquals("Focus mission", restored.intention)
        assertEquals("review-task-1", restored.taskId)
    }

    private fun task(id: String, status: TaskStatus): Task = Task(
        id,
        TaskDetails("Synthetic objective", importance = 5),
        status,
        Instant.parse("2026-12-12T12:00:00Z"),
        Instant.parse("2026-12-12T12:00:00Z"),
        null,
    )
}
