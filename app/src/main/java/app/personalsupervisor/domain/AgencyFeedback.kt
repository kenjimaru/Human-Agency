package app.personalsupervisor.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal const val AGENCY_FEEDBACK_VERSION = 1

enum class FeedbackPeriodKind(val label: String) {
    Daily("Daily review"),
    Weekly("Weekly review"),
}

internal data class FeedbackRange(
    val kind: FeedbackPeriodKind,
    val startDate: LocalDate,
    val endDateInclusive: LocalDate,
    val zoneId: ZoneId,
    val startInstant: Instant,
    val endInstantExclusive: Instant,
    val asOfInstant: Instant,
    val dayCount: Int,
    val isPartialPeriod: Boolean,
    val containsFutureDates: Boolean,
    val isComparableToFullPeriod: Boolean,
)

internal fun buildFeedbackRange(
    kind: FeedbackPeriodKind,
    anchorDate: LocalDate,
    now: Instant,
    zone: ZoneId,
): FeedbackRange {
    val startDate = when (kind) {
        FeedbackPeriodKind.Daily -> anchorDate
        FeedbackPeriodKind.Weekly -> anchorDate.minusDays(6)
    }
    val endDate = anchorDate
    val startInstant = startDate.atStartOfDay(zone).toInstant()
    val endInstant = endDate.plusDays(1).atStartOfDay(zone).toInstant()
    val today = now.atZone(zone).toLocalDate()
    val containsFuture = endDate.isAfter(today)
    val asOf = if (now.isBefore(endInstant)) now else endInstant
    val isPartial = now.isBefore(endInstant)
    val dayCount = (ChronoUnit.DAYS.between(startDate, endDate) + 1L).toInt()
    return FeedbackRange(
        kind = kind,
        startDate = startDate,
        endDateInclusive = endDate,
        zoneId = zone,
        startInstant = startInstant,
        endInstantExclusive = endInstant,
        asOfInstant = asOf,
        dayCount = dayCount,
        isPartialPeriod = isPartial,
        containsFutureDates = containsFuture,
        isComparableToFullPeriod = !isPartial && !containsFuture,
    )
}

internal data class InitiationSummary(
    val eligibleCommitmentCount: Int,
    val linkedPairCount: Int,
    val ambiguousCount: Int,
    val unlinkedCount: Int,
    val earlyStartCount: Int,
    val onTimeOrLateStartCount: Int,
    /** Signed median (actualStart - intendedStart) in minutes; null when linkedPairCount == 0 (never 0%). */
    val medianDifferenceMinutes: Long?,
    val measuredCount: Int,
    val estimatedCount: Int,
    val uncertainCount: Int,
)

internal data class MissionFulfillmentSummary(
    val selectedCount: Int,
    val deferredCount: Int,
    val clearedCount: Int,
    val missionsInRange: List<DailyMission>,
)

internal data class CommitmentDomainSummary(
    val completedCount: Int,
    val openCount: Int,
    val deferredCount: Int,
    val cancelledCount: Int,
    val supersededCount: Int,
    /** Completed / finalized (completed + deferred + cancelled + superseded); null when denominator == 0. */
    val legacyFinalizedDenominator: Int,
    val legacyCompletionRate: Double?,
)

internal data class MaintenanceDomainSummary(
    val uniqueOccurrenceCount: Int,
    val completedCount: Int,
    val completedOnOrBeforeScheduledDateCount: Int,
    val skippedCount: Int,
    val deferredCount: Int,
    val openCount: Int,
    val unknownCount: Int,
)

internal data class OutcomeEvidenceSummary(
    /** Unique occurrences with OccurrenceStatus.Completed and non-blank owner outcomeNote. */
    val affirmativeOccurrenceOutcomeIds: Set<String>,
    /** Unique commitments with CommitmentStatus.Completed, non-blank successCriteria, and an explicit ProgressReport. */
    val affirmativeCommitmentOutcomeIds: Set<String>,
    /** Completed tasks in range that have no linked affirmative criterion/outcome record. */
    val recordedTaskCompletionsWithoutVerifiedCriterion: Int,
    /** Tasks with recorded activity duration in range but no explicit completion or outcome evidence. */
    val durationOnlyTaskCount: Int,
    /** Always false in v1: separate domain counts only, never summed across linked entities. */
    val crossDomainMilestoneTotalAvailable: Boolean = false,
)

internal data class CueProvenanceSummary(
    val measurableInSchema10: Boolean = false,
    val totalInitiationsObserved: Int,
    val unknownCueCount: Int,
    val notice: String = "Cue origin is not measurable in schema 10; absence of notification is Unknown, not self-initiation.",
)

internal data class FunctionalContextSummary(
    val categoryMinutes: Map<FunctionalCategory, Long>,
    val intentMinutes: Map<FunctionalIntent, Long>,
    val classifiedActivityCount: Int,
    val unknownActivityCount: Int,
    val protectedRecoveryBlockCount: Int,
    val recreationBudgetMinutesPerDay: Int,
    val recordedMinutesTotal: Long,
)

internal data class FeedbackCoverage(
    val feedbackVersion: Int = AGENCY_FEEDBACK_VERSION,
    val supervisionHistoryDeletedAt: Instant?,
    val accountabilityHistoryDeletedAt: Instant?,
    val hasDeletedHistory: Boolean,
    val isPartialPeriod: Boolean,
    val containsFutureDates: Boolean,
    val warnings: List<String>,
)

internal data class AgencyFeedbackSnapshot(
    val range: FeedbackRange,
    val initiation: InitiationSummary,
    val missions: MissionFulfillmentSummary,
    val commitments: CommitmentDomainSummary,
    val maintenance: MaintenanceDomainSummary,
    val outcomes: OutcomeEvidenceSummary,
    val cueProvenance: CueProvenanceSummary,
    val functionalContext: FunctionalContextSummary,
    val coverage: FeedbackCoverage,
)

internal fun deriveAgencyFeedback(
    range: FeedbackRange,
    tasks: List<Task>,
    missions: List<DailyMission>,
    commitments: List<OperationalCommitment>,
    reports: List<ProgressReport>,
    occurrences: List<RecurrenceOccurrence>,
    activities: List<ActivityRecord>,
    activityContexts: List<ActivityFunctionalContext>,
    settings: PlanningSettings,
    supervisionHistoryDeletedAt: Instant? = null,
    accountabilityHistoryDeletedAt: Instant? = null,
): AgencyFeedbackSnapshot {
    val startMs = range.startInstant.toEpochMilli()
    val asOfMs = range.asOfInstant.toEpochMilli()
    val effectiveEndMs = maxOf(startMs, asOfMs)

    // 1. Initiation timing (reuse strict taskId-only BehavioralObservation across each local day in range)
    val allEntries = mutableListOf<BehavioralObservationItem>()
    val activitiesBeforeAsOf = activities.filter { it.start < effectiveEndMs }
    var dayCursor = range.startDate
    while (!dayCursor.isAfter(range.endDateInclusive)) {
        val dayStart = dayCursor.atStartOfDay(range.zoneId).toInstant()
        if (!dayStart.isAfter(range.asOfInstant)) {
            val daySummary = deriveDailyBehavioralObservations(
                date = dayCursor,
                zone = range.zoneId,
                commitments = commitments,
                records = activitiesBeforeAsOf,
                tasks = tasks,
            )
            allEntries += daySummary.items
        }
        dayCursor = dayCursor.plusDays(1)
    }
    val uniqueCommitmentEntries = allEntries
        .filter { it.linkState != ObservationLinkState.ActivityWithoutCommitment }
        .distinctBy { it.id }
    val linked = uniqueCommitmentEntries.filter {
        it.linkState == ObservationLinkState.LinkedByTaskId && it.initiationDifferenceMinutes != null
    }
    val diffsMinutes = linked.mapNotNull { it.initiationDifferenceMinutes }.sorted()
    val medianDiff = if (diffsMinutes.isEmpty()) {
        null
    } else {
        val mid = diffsMinutes.size / 2
        if (diffsMinutes.size % 2 == 1) diffsMinutes[mid] else (diffsMinutes[mid - 1] + diffsMinutes[mid]) / 2L
    }
    val initiation = InitiationSummary(
        eligibleCommitmentCount = uniqueCommitmentEntries.size,
        linkedPairCount = linked.size,
        ambiguousCount = uniqueCommitmentEntries.count { it.linkState == ObservationLinkState.AmbiguousMultipleCommitments },
        unlinkedCount = uniqueCommitmentEntries.count {
            it.linkState == ObservationLinkState.CommitmentWithoutRecordedStart ||
                it.linkState == ObservationLinkState.NoTaskLink
        },
        earlyStartCount = linked.count { (it.initiationDifferenceMinutes ?: 0L) < 0L },
        onTimeOrLateStartCount = linked.count { (it.initiationDifferenceMinutes ?: 0L) >= 0L },
        medianDifferenceMinutes = medianDiff,
        measuredCount = linked.count { it.timingConfidence == Confidence.Measured },
        estimatedCount = linked.count { it.timingConfidence == Confidence.Estimated },
        uncertainCount = linked.count { it.timingConfidence == Confidence.Uncertain },
    )

    // 2. Daily missions attributed by localDate inside [startDate, endDateInclusive] and not in the future
    val todayInZone = range.asOfInstant.atZone(range.zoneId).toLocalDate()
    val missionsInRange = missions.filter { m ->
        !m.localDate.isBefore(range.startDate) &&
            !m.localDate.isAfter(range.endDateInclusive) &&
            !m.localDate.isAfter(todayInZone)
    }.sortedByDescending { it.localDate }
    val missionSummary = MissionFulfillmentSummary(
        selectedCount = missionsInRange.count { it.status == DailyMissionStatus.Selected },
        deferredCount = missionsInRange.count { it.status == DailyMissionStatus.Deferred },
        clearedCount = missionsInRange.count { it.status == DailyMissionStatus.Cleared },
        missionsInRange = missionsInRange,
    )

    // 3. Commitments in range (preserving legacy denominator semantics: finalized only, open excluded)
    val commitmentsInRange = commitments.filter { c ->
        val anchor = c.accepted ?: c.created
        !anchor.isBefore(range.startInstant) && anchor.isBefore(range.asOfInstant)
    }
    val completedCommitments = commitmentsInRange.filter { it.status == CommitmentStatus.Completed }
    val openCommitments = commitmentsInRange.count {
        it.status == CommitmentStatus.Accepted || it.status == CommitmentStatus.InProgress || it.status == CommitmentStatus.Proposed
    }
    val deferredCommitments = commitmentsInRange.count { it.status == CommitmentStatus.Deferred }
    val cancelledCommitments = commitmentsInRange.count { it.status == CommitmentStatus.Cancelled }
    val supersededCommitments = commitmentsInRange.count { it.status == CommitmentStatus.Superseded }
    val finalizedDenom = completedCommitments.size + deferredCommitments + cancelledCommitments + supersededCommitments
    val commitmentSummary = CommitmentDomainSummary(
        completedCount = completedCommitments.size,
        openCount = openCommitments,
        deferredCount = deferredCommitments,
        cancelledCount = cancelledCommitments,
        supersededCount = supersededCommitments,
        legacyFinalizedDenominator = finalizedDenom,
        legacyCompletionRate = if (finalizedDenom > 0) completedCommitments.size.toDouble() / finalizedDenom else null,
    )

    // 4. Recurrence occurrences deduplicated by stable canonical (ruleId, scheduledLocalDate)
    val occInRange = occurrences
        .filter { o ->
            !o.scheduledLocalDate.isBefore(range.startDate) &&
                !o.scheduledLocalDate.isAfter(range.endDateInclusive) &&
                !o.scheduledLocalDate.isAfter(todayInZone)
        }
        .distinctBy { "${it.ruleId}|${it.scheduledLocalDate}" }
    val completedOccs = occInRange.filter { it.status == OccurrenceStatus.Completed }
    val completedOnTimeOccs = completedOccs.count { o ->
        val resolvedAt = o.resolvedAt ?: return@count false
        val occZone = runCatching { ZoneId.of(o.zoneId) }.getOrElse { range.zoneId }
        !resolvedAt.atZone(occZone).toLocalDate().isAfter(o.scheduledLocalDate)
    }
    val maintenanceSummary = MaintenanceDomainSummary(
        uniqueOccurrenceCount = occInRange.size,
        completedCount = completedOccs.size,
        completedOnOrBeforeScheduledDateCount = completedOnTimeOccs,
        skippedCount = occInRange.count { it.status == OccurrenceStatus.Skipped },
        deferredCount = occInRange.count { it.status == OccurrenceStatus.Deferred },
        openCount = occInRange.count { it.status == OccurrenceStatus.Open },
        unknownCount = occInRange.count { it.status == OccurrenceStatus.Unknown },
    )

    // 5. Meaningful outcome evidence (strictly separated per domain, zero cross-domain summing)
    val affirmativeOccIds = completedOccs
        .filter { !it.outcomeNote.isNullOrBlank() }
        .map { it.id }
        .toSet()
    val reportedCommitmentIds = reports
        .filter { !it.timestamp.isAfter(range.asOfInstant) }
        .map { it.commitmentId }
        .toSet()
    val affirmativeCommitIds = completedCommitments
        .filter { !it.successCriteria.isNullOrBlank() && it.id in reportedCommitmentIds }
        .map { it.id }
        .toSet()
    val tasksCompletedInRange = tasks.filter { t ->
        t.status == TaskStatus.Completed &&
            t.completedAt != null &&
            !t.completedAt.isBefore(range.startInstant) &&
            t.completedAt.isBefore(range.asOfInstant)
    }
    val taskIdsWithAffirmativeCommitment = completedCommitments
        .filter { it.id in affirmativeCommitIds }
        .mapNotNull { it.taskId }
        .toSet()
    val taskCompletionsWithoutCriterion = tasksCompletedInRange.count { it.id !in taskIdsWithAffirmativeCommitment }

    val activitiesInRange = activities.filter { a ->
        !a.active && a.accountedEnd() != null && a.start < effectiveEndMs && a.accountedEnd()!! > startMs
    }
    val completedTaskIds = tasks.filter { it.status == TaskStatus.Completed }.map { it.id }.toSet()
    val durationOnlyTasks = activitiesInRange
        .mapNotNull { it.details.taskId }
        .distinct()
        .count { tid -> tid !in completedTaskIds && tid !in taskIdsWithAffirmativeCommitment }

    val outcomes = OutcomeEvidenceSummary(
        affirmativeOccurrenceOutcomeIds = affirmativeOccIds,
        affirmativeCommitmentOutcomeIds = affirmativeCommitIds,
        recordedTaskCompletionsWithoutVerifiedCriterion = taskCompletionsWithoutCriterion,
        durationOnlyTaskCount = durationOnlyTasks,
    )

    // 6. Cue provenance (honest schema-10 limitation)
    val cueProvenance = CueProvenanceSummary(
        measurableInSchema10 = false,
        totalInitiationsObserved = linked.size,
        unknownCueCount = linked.size,
    )

    // 7. Recovery, recreation & functional context (overlap-free, legacy -> Unknown)
    val contextByActivity = activityContexts.associateBy { it.activityId }
    val categoryMillis = linkedMapOf<FunctionalCategory, Long>()
    val intentMillis = linkedMapOf<FunctionalIntent, Long>()
    var usedUntil = startMs
    var totalMillis = 0L
    for (record in activitiesInRange.sortedWith(compareBy<ActivityRecord> { it.start }.thenBy { it.id })) {
        val from = maxOf(record.start, usedUntil)
        val to = minOf(record.accountedEnd() ?: continue, effectiveEndMs)
        if (to > from) {
            val dur = to - from
            val ctx = contextByActivity[record.id]
            val cat = ctx?.functionalCategory ?: FunctionalCategory.Unknown
            val intent = ctx?.functionalIntent ?: FunctionalIntent.Unknown
            categoryMillis[cat] = categoryMillis.getOrDefault(cat, 0L) + dur
            intentMillis[intent] = intentMillis.getOrDefault(intent, 0L) + dur
            totalMillis += dur
            usedUntil = to
        }
    }
    var recoveryBlockCount = 0
    var rDay = range.startDate
    while (!rDay.isAfter(range.endDateInclusive)) {
        recoveryBlockCount += settings.commitments.count {
            it.kind == BlockKind.Recovery && (it.date == null || it.date == rDay)
        }
        rDay = rDay.plusDays(1)
    }
    val functionalContext = FunctionalContextSummary(
        categoryMinutes = categoryMillis.mapValues { Duration.ofMillis(it.value).toMinutes() },
        intentMinutes = intentMillis.mapValues { Duration.ofMillis(it.value).toMinutes() },
        classifiedActivityCount = activitiesInRange.count { it.id in contextByActivity },
        unknownActivityCount = activitiesInRange.count { it.id !in contextByActivity },
        protectedRecoveryBlockCount = recoveryBlockCount,
        recreationBudgetMinutesPerDay = settings.recreationMinutes,
        recordedMinutesTotal = Duration.ofMillis(totalMillis).toMinutes(),
    )

    // 8. Coverage warnings
    val warnings = buildList {
        if (range.isPartialPeriod) {
            add("Partial period: evaluated as of ${range.asOfInstant}; not directly comparable to a completed period.")
        }
        if (range.containsFutureDates) {
            add("Selected range includes future dates; future evidence is excluded.")
        }
        if (supervisionHistoryDeletedAt != null || accountabilityHistoryDeletedAt != null) {
            add("Historical deletion recorded; coverage is incomplete and deleted records are not reconstructed.")
        }
        if (initiation.linkedPairCount == 0) {
            add("Initiation timing: insufficient evidence (0 linked commitment-activity pairs).")
        }
        if (finalizedDenom == 0) {
            add("Commitment completion rate: insufficient evidence (0 finalized commitments).")
        }
    }

    return AgencyFeedbackSnapshot(
        range = range,
        initiation = initiation,
        missions = missionSummary,
        commitments = commitmentSummary,
        maintenance = maintenanceSummary,
        outcomes = outcomes,
        cueProvenance = cueProvenance,
        functionalContext = functionalContext,
        coverage = FeedbackCoverage(
            supervisionHistoryDeletedAt = supervisionHistoryDeletedAt,
            accountabilityHistoryDeletedAt = accountabilityHistoryDeletedAt,
            hasDeletedHistory = supervisionHistoryDeletedAt != null || accountabilityHistoryDeletedAt != null,
            isPartialPeriod = range.isPartialPeriod,
            containsFutureDates = range.containsFutureDates,
            warnings = warnings,
        ),
    )
}
