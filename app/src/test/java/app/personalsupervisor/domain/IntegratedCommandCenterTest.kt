package app.personalsupervisor.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class IntegratedCommandCenterTest {
    private val utc = ZoneId.of("UTC")
    private val now = Instant.parse("2026-12-15T10:00:00Z")
    private val today = LocalDate.of(2026, 12, 15)

    private fun task(id: String, title: String, minutes: Int? = 25) = Task(
        id = id,
        details = TaskDetails(title = title, estimatedMinutes = minutes),
        status = TaskStatus.Pending,
        createdAt = now.minusSeconds(3600),
        updatedAt = now,
        completedAt = null,
    )

    @Test
    fun f01_f04_loadingAndErrorStatesAreDistinctFromEmptyDay() {
        val loading = deriveIntegratedCommandCenterSnapshot(
            now = now,
            zone = utc,
            tasksLoading = true,
            tasks = emptyList(),
            metadata = emptyMap(),
            settings = PlanningSettings(),
            records = emptyList(),
            active = null,
            acceptedPlanTitle = null,
            acceptedPlanTaskId = null,
            acceptedPlanStale = false,
            proposedPlanTitle = null,
            commitments = emptyList(),
        )
        assertEquals(CommandCenterDataState.Loading, loading.dataState)

        val errored = deriveIntegratedCommandCenterSnapshot(
            now = now,
            zone = utc,
            tasksError = "Database read error",
            tasks = emptyList(),
            metadata = emptyMap(),
            settings = PlanningSettings(),
            records = emptyList(),
            active = null,
            acceptedPlanTitle = null,
            acceptedPlanTaskId = null,
            acceptedPlanStale = false,
            proposedPlanTitle = null,
            commitments = emptyList(),
        )
        assertTrue(errored.dataState is CommandCenterDataState.Error)
        assertNull(errored.whatMatters.todayMission)
        assertNull(errored.resources.knownCapacity)
    }

    @Test
    fun f01_f02_answersAllSixQuestionsWithUnrelatedActiveTimerMissionAndDueMaintenance() {
        val t1 = task("t1", "Finish chapter", 30)
        val t2 = task("t2", "Review notes", 20)
        val activeTimer = ActivityRecord(
            id = "act-live",
            details = ActivityDetails("Unrelated call", "Social activities", "other-task", 15, null, Intention.Unplanned, null, null),
            start = now.minusSeconds(300).toEpochMilli(),
            end = null,
            actual = null,
            method = Recording.Timer,
            confidence = Confidence.Measured,
            active = true,
            deviceId = "dev",
            created = now.minusSeconds(300).toEpochMilli(),
            updated = now.minusSeconds(300).toEpochMilli(),
            elapsedAtStart = 10_000L,
            boot = 1,
        )
        val objective = StrategicObjective(
            id = "obj-1",
            label = "Publish monograph",
            status = ObjectiveStatus.Active,
            createdAt = now.minusSeconds(86400),
            updatedAt = now.minusSeconds(86400),
        )
        val mission = DailyMission(
            id = "mis-1",
            localDate = today,
            zoneId = "UTC",
            intention = "Complete section 2",
            completionCriterion = "Proofread",
            objectiveId = "obj-1",
            taskId = "t1",
            createdAt = now.minusSeconds(3600),
            updatedAt = now.minusSeconds(3600),
        )
        val openOcc = RecurrenceOccurrence(
            id = "occ-1",
            ruleId = "rule-1",
            scheduledLocalDate = today,
            zoneId = "UTC",
            status = OccurrenceStatus.Open,
            createdAt = now.minusSeconds(3600),
            updatedAt = now.minusSeconds(3600),
        )
        val doneOcc = RecurrenceOccurrence(
            id = "occ-2",
            ruleId = "rule-2",
            scheduledLocalDate = today,
            zoneId = "UTC",
            status = OccurrenceStatus.Completed,
            outcomeNote = "Watered plants",
            resolvedAt = now.minusSeconds(1800),
            createdAt = now.minusSeconds(3600),
            updatedAt = now.minusSeconds(1800),
        )
        val settings = PlanningSettings(
            commitments = listOf(
                Commitment("c-rec", "Rest", LocalTime.of(13, 0), LocalTime.of(13, 30), BlockKind.Recovery),
            ),
            recreationMinutes = 45,
            energy = 7,
        )

        val snap = deriveIntegratedCommandCenterSnapshot(
            now = now,
            zone = utc,
            tasks = listOf(t1, t2),
            metadata = emptyMap(),
            settings = settings,
            records = listOf(activeTimer),
            active = activeTimer,
            acceptedPlanTitle = "Finish chapter",
            acceptedPlanTaskId = "t1",
            acceptedPlanStale = false,
            proposedPlanTitle = null,
            commitments = emptyList(),
            objectives = listOf(objective),
            missions = listOf(mission),
            occurrences = listOf(openOcc, doneOcc),
            supervisionHistoryDeletedAt = now.minusSeconds(7200),
        )

        assertEquals(CommandCenterDataState.Ready, snap.dataState)
        assertEquals(today, snap.whereAmI.localDate)
        assertEquals("Unrelated call", snap.whereAmI.activeTimerTitle)
        assertEquals(ActionRelationship.UnrelatedToEndorsed, snap.whereAmI.actionRelationship)
        assertEquals("Complete section 2", snap.whatMatters.todayMission?.intention)
        assertEquals("Publish monograph", snap.whatMatters.linkedObjectiveLabel)
        assertEquals("Finish chapter", snap.whatMatters.endorsedDecisionTitle)
        assertTrue(snap.whatNext.feasibleOptions.isNotEmpty())
        assertTrue(snap.resources.availableMinutes > 0L)
        assertEquals(7, snap.resources.knownCapacity)
        assertEquals(1, snap.whatChanged.affirmativeOccurrenceOutcomes)
        assertTrue(snap.whatChanged.hasDeletedHistory)
        assertEquals(1, snap.protectAndMaintain.openDueOccurrenceCount)
        assertEquals(1, snap.protectAndMaintain.protectedRecoveryCount)
    }

    @Test
    fun f04_protectedPeriodAndPausedAssistanceRemainExplicitWithoutFabricatingOptions() {
        val protectedNow = Instant.parse("2026-12-15T13:15:00Z")
        val settings = PlanningSettings(
            commitments = listOf(
                Commitment("c-rec", "Protected rest", LocalTime.of(13, 0), LocalTime.of(14, 0), BlockKind.Recovery),
            ),
            paused = true,
        )
        val snap = deriveIntegratedCommandCenterSnapshot(
            now = protectedNow,
            zone = utc,
            tasks = listOf(task("t1", "Blocked during rest", 30)),
            metadata = emptyMap(),
            settings = settings,
            records = emptyList(),
            active = null,
            acceptedPlanTitle = null,
            acceptedPlanTaskId = null,
            acceptedPlanStale = false,
            proposedPlanTitle = null,
            commitments = emptyList(),
        )
        assertTrue(snap.whereAmI.insideProtectedPeriod)
        assertTrue(snap.whereAmI.assistancePaused)
        assertNull(snap.whatMatters.todayMission)
    }
}
