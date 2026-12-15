package app.personalsupervisor.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal const val INTEGRATED_COMMAND_CENTER_VERSION = 1

internal sealed interface CommandCenterDataState {
    data object Loading : CommandCenterDataState
    data class Error(val message: String) : CommandCenterDataState
    data object Ready : CommandCenterDataState
}

internal data class WhereAmISummary(
    val localDate: LocalDate,
    val zoneId: ZoneId,
    val activeTimerTitle: String?,
    val activeTimerTaskId: String?,
    val actionRelationship: ActionRelationship,
    val insideProtectedPeriod: Boolean,
    val assistancePaused: Boolean,
)

internal data class WhatMattersSummary(
    val todayMission: DailyMission?,
    val linkedObjectiveLabel: String?,
    val missionLinkWarning: Boolean,
    val endorsedDecisionTitle: String?,
    val endorsedDecisionSource: String?,
    val endorsedDecisionStale: Boolean,
)

internal data class WhatNextSummary(
    val feasibleOptions: List<DecisionCandidate>,
    val conditionalOptionCount: Int,
    val neutralGuidance: String?,
    val competingDeadlineWarning: String?,
)

internal data class ResourcesSummary(
    val availableMinutes: Long,
    val knownCapacity: Int?,
    val protectedRecoveryCount: Int,
    val recreationRecordedMinutes: Long,
    val recreationBudgetMinutes: Int,
)

internal data class WhatChangedSummary(
    val affirmativeOccurrenceOutcomes: Int,
    val affirmativeCommitmentOutcomes: Int,
    val completedTasksWithoutCriterion: Int,
    val durationOnlyTaskCount: Int,
    val hasDeletedHistory: Boolean,
    val isPartialDay: Boolean,
)

internal data class ProtectAndMaintainSummary(
    val openDueOccurrenceCount: Int,
    val legacyCadenceReviewCount: Int,
    val protectedRecoveryCount: Int,
    val recreationBudgetMinutes: Int,
    val upcomingDeadlineCount: Int,
)

internal data class IntegratedCommandCenterSnapshot(
    val contractVersion: Int = INTEGRATED_COMMAND_CENTER_VERSION,
    val dataState: CommandCenterDataState,
    val whereAmI: WhereAmISummary,
    val whatMatters: WhatMattersSummary,
    val whatNext: WhatNextSummary,
    val resources: ResourcesSummary,
    val whatChanged: WhatChangedSummary,
    val protectAndMaintain: ProtectAndMaintainSummary,
)

/**
 * Derives one immutable, deterministic six-question snapshot from authoritative repository state.
 * Performs zero database writes and keeps stable evidence decoupled from 1-second timer ticks.
 */
internal fun deriveIntegratedCommandCenterSnapshot(
    now: Instant,
    zone: ZoneId,
    tasksLoading: Boolean = false,
    tasksError: String? = null,
    tasks: List<Task>,
    metadata: Map<String, TaskPlanning>,
    settings: PlanningSettings,
    records: List<ActivityRecord>,
    active: ActivityRecord?,
    acceptedPlanTitle: String?,
    acceptedPlanTaskId: String?,
    acceptedPlanStale: Boolean,
    proposedPlanTitle: String?,
    commitments: List<OperationalCommitment>,
    reports: List<ProgressReport> = emptyList(),
    objectives: List<StrategicObjective> = emptyList(),
    missions: List<DailyMission> = emptyList(),
    occurrences: List<RecurrenceOccurrence> = emptyList(),
    activityContexts: List<ActivityFunctionalContext> = emptyList(),
    supervisionHistoryDeletedAt: Instant? = null,
    accountabilityHistoryDeletedAt: Instant? = null,
): IntegratedCommandCenterSnapshot {
    val dataState = when {
        tasksError != null -> CommandCenterDataState.Error(tasksError)
        tasksLoading -> CommandCenterDataState.Loading
        else -> CommandCenterDataState.Ready
    }
    val today = now.atZone(zone).toLocalDate()
    val endorsedCommitment = commitments.firstOrNull {
        it.status == CommitmentStatus.Accepted || it.status == CommitmentStatus.InProgress
    }
    val proposedCommitment = commitments.firstOrNull { it.status == CommitmentStatus.Proposed }

    val decision = deriveStrategicDecisionSupport(
        now = now,
        zone = zone,
        tasks = tasks,
        metadata = metadata,
        settings = settings,
        recentActivities = records.filter { !it.active }.takeLast(10),
        active = active,
        acceptedPlanTitle = acceptedPlanTitle,
        acceptedPlanTaskId = acceptedPlanTaskId,
        acceptedPlanStale = acceptedPlanStale,
        proposedPlanTitle = proposedPlanTitle,
        endorsedCommitment = endorsedCommitment,
        proposedCommitment = proposedCommitment,
    )

    val todayMission = missions.firstOrNull { it.localDate == today }
    val linkHealth = todayMission?.let { resolveMissionLinks(it, objectives, tasks) }
    val maintenance = deriveMaintenanceOverview(tasks, metadata, now, zone)
    val dailyRange = buildFeedbackRange(FeedbackPeriodKind.Daily, today, now, zone)
    val feedback = deriveAgencyFeedback(
        range = dailyRange,
        tasks = tasks,
        missions = missions,
        commitments = commitments,
        reports = reports,
        occurrences = occurrences,
        activities = records,
        activityContexts = activityContexts,
        settings = settings,
        supervisionHistoryDeletedAt = supervisionHistoryDeletedAt,
        accountabilityHistoryDeletedAt = accountabilityHistoryDeletedAt,
    )
    val allocatedToday = records.filter { !it.active }.allocation(today, zone, until = now.toEpochMilli())
    val recreationRecorded = (allocatedToday["Entertainment and recreation"] ?: 0L) / 60_000L
    val protectedRecovery = settings.commitments.count {
        it.kind == BlockKind.Recovery && (it.date == null || it.date == today)
    }
    val openDueOccurrences = occurrences
        .filter { !it.scheduledLocalDate.isAfter(today) && it.status == OccurrenceStatus.Open }
        .distinctBy { "${it.ruleId}|${it.scheduledLocalDate}" }
        .size
    val taskSummary = tasks.summarize(now, zone)

    return IntegratedCommandCenterSnapshot(
        dataState = dataState,
        whereAmI = WhereAmISummary(
            localDate = today,
            zoneId = zone,
            activeTimerTitle = active?.details?.title,
            activeTimerTaskId = active?.details?.taskId,
            actionRelationship = decision.authority.currentAction?.relationship ?: ActionRelationship.None,
            insideProtectedPeriod = decision.insideProtectedPeriod,
            assistancePaused = decision.paused,
        ),
        whatMatters = WhatMattersSummary(
            todayMission = todayMission,
            linkedObjectiveLabel = linkHealth?.objective?.label,
            missionLinkWarning = linkHealth?.hasWarning == true,
            endorsedDecisionTitle = decision.authority.endorsedDecision?.title,
            endorsedDecisionSource = decision.authority.endorsedDecision?.source,
            endorsedDecisionStale = decision.authority.endorsedDecision?.stale == true,
        ),
        whatNext = WhatNextSummary(
            feasibleOptions = decision.options,
            conditionalOptionCount = decision.conditionalOptions.size,
            neutralGuidance = decision.neutralGuidance,
            competingDeadlineWarning = decision.competingDeadlineWarning,
        ),
        resources = ResourcesSummary(
            availableMinutes = decision.availableMinutes,
            knownCapacity = decision.knownCapacity,
            protectedRecoveryCount = protectedRecovery,
            recreationRecordedMinutes = recreationRecorded,
            recreationBudgetMinutes = settings.recreationMinutes,
        ),
        whatChanged = WhatChangedSummary(
            affirmativeOccurrenceOutcomes = feedback.outcomes.affirmativeOccurrenceOutcomeIds.size,
            affirmativeCommitmentOutcomes = feedback.outcomes.affirmativeCommitmentOutcomeIds.size,
            completedTasksWithoutCriterion = feedback.outcomes.recordedTaskCompletionsWithoutVerifiedCriterion,
            durationOnlyTaskCount = feedback.outcomes.durationOnlyTaskCount,
            hasDeletedHistory = feedback.coverage.hasDeletedHistory,
            isPartialDay = feedback.range.isPartialPeriod,
        ),
        protectAndMaintain = ProtectAndMaintainSummary(
            openDueOccurrenceCount = openDueOccurrences,
            legacyCadenceReviewCount = maintenance.items.count { it.state == MaintenanceState.ReviewDue },
            protectedRecoveryCount = protectedRecovery,
            recreationBudgetMinutes = settings.recreationMinutes,
            upcomingDeadlineCount = taskSummary.upcoming.size,
        ),
    )
}
