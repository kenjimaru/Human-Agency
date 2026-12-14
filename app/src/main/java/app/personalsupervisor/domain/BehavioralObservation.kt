package app.personalsupervisor.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

enum class ObservationEvidenceSource(val label: String) {
    ExplicitOwnerReport("Explicit owner report"),
    ObservedAppEvent("Observed app event"),
    DerivedEvidence("Derived evidence"),
    Unknown("Unknown"),
}

enum class ObservationLinkState(val label: String) {
    LinkedByTaskId("Linked by task ID"),
    AmbiguousMultipleCommitments("Ambiguous link (multiple commitments share this task)"),
    CommitmentWithoutRecordedStart("Commitment without recorded start"),
    ActivityWithoutCommitment("Activity without linked commitment"),
    NoTaskLink("Commitment without task link"),
}

internal data class BehavioralObservationItem(
    val id: String,
    val linkState: ObservationLinkState,
    val intendedActionTitle: String?,
    val intendedActionSource: ObservationEvidenceSource,
    val intendedStart: Instant?,
    val actualActivityTitle: String?,
    val actualStart: Instant?,
    val actualStartSource: ObservationEvidenceSource,
    val timingConfidence: Confidence?,
    val initiationDifferenceMinutes: Long?,
    val initiationDifferenceLabel: String,
    val cueSource: ObservationEvidenceSource,
    val cueLabel: String,
    val outcomeLabel: String,
    val isActiveTimer: Boolean,
)

internal data class DailyObservationSummary(
    val date: LocalDate,
    val zone: ZoneId,
    val items: List<BehavioralObservationItem>,
) {
    val hasAnyObservation: Boolean get() = items.isNotEmpty()
}

internal fun formatInitiationDifference(
    diffMinutes: Long?,
    confidence: Confidence?,
    linkState: ObservationLinkState,
): String {
    if (linkState == ObservationLinkState.AmbiguousMultipleCommitments) {
        return "Ambiguous (multiple commitments share task; not inferred)"
    }
    if (diffMinutes == null) return "Unknown (missing linked intended or actual start)"
    val signed = when {
        diffMinutes < 0L -> "Early by ${abs(diffMinutes)} min"
        diffMinutes == 0L -> "0 min (at intended start)"
        else -> "+$diffMinutes min after intended start"
    }
    val qualifier = when (confidence) {
        Confidence.Measured -> "Derived · Measured"
        Confidence.Estimated -> "Derived · Estimated"
        Confidence.Uncertain -> "Derived · Uncertain"
        null -> "Derived · Unknown confidence"
    }
    return "$signed ($qualifier)"
}

private fun commitmentOutcomeLabel(status: CommitmentStatus): String = when (status) {
    CommitmentStatus.Completed -> "Completed (explicit owner status)"
    CommitmentStatus.Deferred -> "Deferred (not a failure)"
    CommitmentStatus.Cancelled -> "Cancelled (not a failure)"
    CommitmentStatus.Superseded -> "Superseded by revision"
    CommitmentStatus.Accepted, CommitmentStatus.InProgress -> "Open (no final outcome yet)"
    CommitmentStatus.Proposed -> "Suggestion (not accepted)"
    CommitmentStatus.Declined -> "Declined proposal"
}

internal fun deriveDailyBehavioralObservations(
    date: LocalDate,
    zone: ZoneId,
    commitments: List<OperationalCommitment>,
    records: List<ActivityRecord>,
    tasks: List<Task> = emptyList(),
): DailyObservationSummary {
    val dayStart = date.atStartOfDay(zone).toInstant()
    val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant()
    val dayStartMs = dayStart.toEpochMilli()
    val dayEndMs = dayEnd.toEpochMilli()

    val endorsedCommitments = commitments.filter { c ->
        c.status != CommitmentStatus.Proposed && c.status != CommitmentStatus.Declined
    }.filter { c ->
        val anchor = c.acceptedStart ?: c.accepted ?: c.proposedStart ?: c.created
        !anchor.isBefore(dayStart) && anchor.isBefore(dayEnd)
    }.sortedWith(compareBy<OperationalCommitment>({ it.acceptedStart ?: it.created }, { it.id }))

    val dayActivities = records.filter { r ->
        r.start < dayEndMs && ((r.end ?: Long.MAX_VALUE) > dayStartMs || r.start >= dayStartMs)
    }.sortedWith(compareBy<ActivityRecord>({ it.start }, { it.id }))

    val commitmentsByTask = endorsedCommitments
        .filter { it.taskId != null }
        .groupBy { it.taskId!! }

    val linkedActivityIds = mutableSetOf<String>()
    val items = mutableListOf<BehavioralObservationItem>()
    val defaultCueLabel = "Unknown (not stored in app; optional in private manual note)"

    for (commitment in endorsedCommitments) {
        val taskId = commitment.taskId
        val sharedTaskCount = if (taskId != null) commitmentsByTask[taskId]?.size ?: 0 else 0
        when {
            taskId == null -> {
                items += BehavioralObservationItem(
                    id = "commitment:${commitment.id}",
                    linkState = ObservationLinkState.NoTaskLink,
                    intendedActionTitle = commitment.objective,
                    intendedActionSource = ObservationEvidenceSource.ExplicitOwnerReport,
                    intendedStart = commitment.acceptedStart,
                    actualActivityTitle = null,
                    actualStart = null,
                    actualStartSource = ObservationEvidenceSource.Unknown,
                    timingConfidence = null,
                    initiationDifferenceMinutes = null,
                    initiationDifferenceLabel = formatInitiationDifference(null, null, ObservationLinkState.NoTaskLink),
                    cueSource = ObservationEvidenceSource.Unknown,
                    cueLabel = defaultCueLabel,
                    outcomeLabel = commitmentOutcomeLabel(commitment.status),
                    isActiveTimer = false,
                )
            }
            sharedTaskCount > 1 -> {
                items += BehavioralObservationItem(
                    id = "commitment:${commitment.id}",
                    linkState = ObservationLinkState.AmbiguousMultipleCommitments,
                    intendedActionTitle = commitment.objective,
                    intendedActionSource = ObservationEvidenceSource.ExplicitOwnerReport,
                    intendedStart = commitment.acceptedStart,
                    actualActivityTitle = null,
                    actualStart = null,
                    actualStartSource = ObservationEvidenceSource.Unknown,
                    timingConfidence = null,
                    initiationDifferenceMinutes = null,
                    initiationDifferenceLabel = formatInitiationDifference(
                        null,
                        null,
                        ObservationLinkState.AmbiguousMultipleCommitments,
                    ),
                    cueSource = ObservationEvidenceSource.Unknown,
                    cueLabel = defaultCueLabel,
                    outcomeLabel = commitmentOutcomeLabel(commitment.status),
                    isActiveTimer = false,
                )
            }
            else -> {
                val matched = dayActivities.firstOrNull { it.details.taskId == taskId }
                if (matched != null) {
                    linkedActivityIds += matched.id
                    val actualStart = Instant.ofEpochMilli(matched.start)
                    val actualSource = if (matched.method == Recording.Timer) {
                        ObservationEvidenceSource.ObservedAppEvent
                    } else {
                        ObservationEvidenceSource.ExplicitOwnerReport
                    }
                    val diff = commitment.acceptedStart?.let { intended ->
                        Duration.between(intended, actualStart).toMinutes()
                    }
                    items += BehavioralObservationItem(
                        id = "pair:${commitment.id}:${matched.id}",
                        linkState = ObservationLinkState.LinkedByTaskId,
                        intendedActionTitle = commitment.objective,
                        intendedActionSource = ObservationEvidenceSource.ExplicitOwnerReport,
                        intendedStart = commitment.acceptedStart,
                        actualActivityTitle = matched.details.title,
                        actualStart = actualStart,
                        actualStartSource = actualSource,
                        timingConfidence = matched.confidence,
                        initiationDifferenceMinutes = diff,
                        initiationDifferenceLabel = formatInitiationDifference(
                            diff,
                            matched.confidence,
                            ObservationLinkState.LinkedByTaskId,
                        ),
                        cueSource = ObservationEvidenceSource.Unknown,
                        cueLabel = defaultCueLabel,
                        outcomeLabel = commitmentOutcomeLabel(commitment.status),
                        isActiveTimer = matched.active,
                    )
                } else {
                    items += BehavioralObservationItem(
                        id = "commitment:${commitment.id}",
                        linkState = ObservationLinkState.CommitmentWithoutRecordedStart,
                        intendedActionTitle = commitment.objective,
                        intendedActionSource = ObservationEvidenceSource.ExplicitOwnerReport,
                        intendedStart = commitment.acceptedStart,
                        actualActivityTitle = null,
                        actualStart = null,
                        actualStartSource = ObservationEvidenceSource.Unknown,
                        timingConfidence = null,
                        initiationDifferenceMinutes = null,
                        initiationDifferenceLabel = formatInitiationDifference(
                            null,
                            null,
                            ObservationLinkState.CommitmentWithoutRecordedStart,
                        ),
                        cueSource = ObservationEvidenceSource.Unknown,
                        cueLabel = defaultCueLabel,
                        outcomeLabel = commitmentOutcomeLabel(commitment.status),
                        isActiveTimer = false,
                    )
                }
            }
        }
    }

    for (activity in dayActivities) {
        if (activity.id in linkedActivityIds) continue
        val taskId = activity.details.taskId
        val linkState = if (taskId != null && (commitmentsByTask[taskId]?.size ?: 0) > 1) {
            ObservationLinkState.AmbiguousMultipleCommitments
        } else {
            ObservationLinkState.ActivityWithoutCommitment
        }
        val actualSource = if (activity.method == Recording.Timer) {
            ObservationEvidenceSource.ObservedAppEvent
        } else {
            ObservationEvidenceSource.ExplicitOwnerReport
        }
        val linkedTaskTitle = taskId?.let { id -> tasks.firstOrNull { it.id == id }?.details?.title }
        items += BehavioralObservationItem(
            id = "activity:${activity.id}",
            linkState = linkState,
            intendedActionTitle = linkedTaskTitle,
            intendedActionSource = ObservationEvidenceSource.Unknown,
            intendedStart = null,
            actualActivityTitle = activity.details.title,
            actualStart = Instant.ofEpochMilli(activity.start),
            actualStartSource = actualSource,
            timingConfidence = activity.confidence,
            initiationDifferenceMinutes = null,
            initiationDifferenceLabel = formatInitiationDifference(null, activity.confidence, linkState),
            cueSource = ObservationEvidenceSource.Unknown,
            cueLabel = defaultCueLabel,
            outcomeLabel = if (activity.active) {
                "Active timer (app-recorded session only; not completion evidence)"
            } else {
                "Recorded activity only (elapsed time is not completion evidence)"
            },
            isActiveTimer = activity.active,
        )
    }

    return DailyObservationSummary(date = date, zone = zone, items = items)
}
