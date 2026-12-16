package app.personalsupervisor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalsupervisor.domain.*
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AfterActionReviewScreen(
    modifier: Modifier,
    tasks: List<Task>,
    records: List<ActivityRecord>,
    planning: PlanningViewModel,
    accountability: AccountabilityViewModel,
    strategic: StrategicMissionViewModel?,
    operational: OperationalViewModel?,
    now: Instant,
    zone: ZoneId,
    simplifyPrivacy: Boolean,
    onOpenPlan: () -> Unit,
    onOpenDecisionOptions: () -> Unit,
    onOpenPolicy: () -> Unit,
    close: () -> Unit,
) {
    BackHandler(onBack = close)

    val settings by planning.settings.collectAsStateWithLifecycle()
    val commitments by accountability.commitments.collectAsStateWithLifecycle()
    val missions = strategic?.missions?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val occurrences = operational?.occurrences?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val activityContexts = operational?.activityContexts?.collectAsStateWithLifecycle()?.value ?: emptyList()

    var kindName by rememberSaveable { mutableStateOf(FeedbackPeriodKind.Daily.name) }
    var useYesterday by rememberSaveable { mutableStateOf(false) }
    var showReflection by rememberSaveable { mutableStateOf(false) }
    var qChanged by rememberSaveable { mutableStateOf("") }
    var qInitiation by rememberSaveable { mutableStateOf("") }
    var qImportant by rememberSaveable { mutableStateOf("") }
    var qDifferent by rememberSaveable { mutableStateOf("") }

    val kind = FeedbackPeriodKind.entries.firstOrNull { it.name == kindName } ?: FeedbackPeriodKind.Daily
    val today = now.atZone(zone).toLocalDate()
    val anchorDate = if (kind == FeedbackPeriodKind.Daily && useYesterday) today.minusDays(1) else today

    val range = remember(kind, anchorDate, now, zone) {
        buildFeedbackRange(kind, anchorDate, now, zone)
    }
    val snapshot = remember(
        range, tasks, missions, commitments, occurrences, records, activityContexts, settings,
    ) {
        deriveAgencyFeedback(
            range = range,
            tasks = tasks,
            missions = missions,
            commitments = commitments,
            reports = emptyList(),
            occurrences = occurrences,
            activities = records,
            activityContexts = activityContexts,
            settings = settings ?: PlanningSettings(),
        )
    }

    Column(
        modifier.imePadding().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = close) { Text("Back") }
            TextButton(onClick = close) { Text("Skip review") }
        }
        Heading("After-action review")
        Text(
            "Agency Feedback v${snapshot.coverage.feedbackVersion} · Read-only reflection over recorded local evidence. " +
                "Viewing, skipping, or closing never changes tasks, plans, commitments, timers, or policies.",
            style = MaterialTheme.typography.bodySmall,
        )

        if (simplifyPrivacy) {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    "Privacy mode active: personal mission text, titles, and reflection inputs are hidden.",
                    Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        // Period selector
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeading("Review window")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FeedbackPeriodKind.entries.forEach { option ->
                        FilterChip(
                            selected = kind == option,
                            onClick = { kindName = option.name },
                            label = { Text(option.label) },
                        )
                    }
                    if (kind == FeedbackPeriodKind.Daily) {
                        FilterChip(
                            selected = !useYesterday,
                            onClick = { useYesterday = false },
                            label = { Text("Today") },
                        )
                        FilterChip(
                            selected = useYesterday,
                            onClick = { useYesterday = true },
                            label = { Text("Yesterday") },
                        )
                    }
                }
                Text(
                    "Range: ${range.startDate} to ${range.endDateInclusive} (${range.dayCount} local day(s), ${range.zoneId.id})" +
                        if (range.isPartialPeriod) " · Partial period (in progress)" else " · Completed period",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        // Coverage & uncertainty notices
        if (snapshot.coverage.warnings.isNotEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionHeading("Coverage & interpretation")
                    snapshot.coverage.warnings.forEach { warning ->
                        Text("• $warning", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        // Mission & outcome evidence
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeading("Mission & recorded outcomes")
                Text(
                    "Missions in range: ${snapshot.missions.selectedCount} selected, " +
                        "${snapshot.missions.deferredCount} deferred, ${snapshot.missions.clearedCount} cleared.",
                    style = MaterialTheme.typography.bodySmall,
                )
                snapshot.missions.missionsInRange.take(3).forEach { m ->
                    val label = if (simplifyPrivacy) "Private daily mission" else m.intention
                    Text(
                        "${m.localDate} (${m.zoneId}): $label · ${m.status.name}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(
                    "Affirmative occurrence outcomes (with note): ${snapshot.outcomes.affirmativeOccurrenceOutcomeIds.size} · " +
                        "Completed tasks without verified criterion: ${snapshot.outcomes.recordedTaskCompletionsWithoutVerifiedCriterion} · " +
                        "Duration-only tasks (no outcome recorded): ${snapshot.outcomes.durationOnlyTaskCount}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "Separate domain counts only — no cross-domain milestone total or productivity score.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        // Initiation timing & cue provenance
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeading("Initiation timing & cue provenance")
                val init = snapshot.initiation
                Text(
                    "Linked commitment-activity pairs: ${init.linkedPairCount} of ${init.eligibleCommitmentCount} " +
                        "(ambiguous: ${init.ambiguousCount}, unlinked: ${init.unlinkedCount}).",
                    style = MaterialTheme.typography.bodySmall,
                )
                val medianText = init.medianDifferenceMinutes?.let { diff ->
                    when {
                        diff < 0 -> "${-diff} min early (median)"
                        diff > 0 -> "+$diff min after intended start (median)"
                        else -> "0 min (on intended start)"
                    }
                } ?: "Insufficient evidence (0 linked pairs)"
                Text("Signed start difference: $medianText", style = MaterialTheme.typography.bodySmall)
                Text(
                    "Timing confidence: ${init.measuredCount} measured, ${init.estimatedCount} estimated, ${init.uncertainCount} uncertain.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(snapshot.cueProvenance.notice, style = MaterialTheme.typography.bodySmall)
            }
        }

        // Commitments & maintenance
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeading("Commitments & recurring responsibilities")
                val c = snapshot.commitments
                val rateLabel = c.legacyCompletionRate?.let { "${(it * 100.0).roundToInt()}% (${c.completedCount}/${c.legacyFinalizedDenominator} finalized)" }
                    ?: "Insufficient evidence (0 finalized)"
                Text(
                    "Commitments: $rateLabel · Open: ${c.openCount}, Deferred: ${c.deferredCount}, Cancelled: ${c.cancelledCount}, Superseded: ${c.supersededCount}.",
                    style = MaterialTheme.typography.bodySmall,
                )
                val m = snapshot.maintenance
                Text(
                    "Unique maintenance occurrences: ${m.uniqueOccurrenceCount} " +
                        "(Completed: ${m.completedCount}, On/before scheduled date: ${m.completedOnOrBeforeScheduledDateCount}, " +
                        "Skipped: ${m.skippedCount}, Deferred: ${m.deferredCount}, Open: ${m.openCount}).",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        // Recovery, recreation & functional context
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeading("Recovery, recreation & functional context")
                val fc = snapshot.functionalContext
                Text(
                    "Protected recovery blocks: ${fc.protectedRecoveryBlockCount} · " +
                        "Recreation budget: ${fc.recreationBudgetMinutesPerDay} min/day · " +
                        "Overlap-free recorded time: ${fc.recordedMinutesTotal} min " +
                        "(${fc.classifiedActivityCount} classified, ${fc.unknownActivityCount} unknown).",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (fc.categoryMinutes.isNotEmpty()) {
                    fc.categoryMinutes.forEach { (cat, mins) ->
                        Text("• ${cat.label}: $mins min", style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    Text("No recorded activities in this window.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // Optional session-only reflection questions
        if (!simplifyPrivacy) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { showReflection = !showReflection }) {
                        Text(
                            if (showReflection) "Hide optional reflection (session-only draft)"
                            else "Optional reflection questions (session-only draft)",
                        )
                    }
                    if (showReflection) {
                        Text(
                            "Draft answers stay in this session only and are never saved to the database.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        OutlinedTextField(
                            value = qChanged,
                            onValueChange = { qChanged = it },
                            label = { Text("What changed?") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = qInitiation,
                            onValueChange = { qInitiation = it },
                            label = { Text("What helped or hindered initiation (if known)?") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = qImportant,
                            onValueChange = { qImportant = it },
                            label = { Text("What remains important?") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = qDifferent,
                            onValueChange = { qDifferent = it },
                            label = { Text("What will I choose differently?") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        // Explicit owner-directed adjustment links (never automatic)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeading("Optional owner-directed adjustment")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenDecisionOptions) { Text("Review decision options") }
                    OutlinedButton(onClick = onOpenPlan) { Text("Adjust daily plan") }
                    OutlinedButton(onClick = onOpenPolicy) { Text("Adjust policy") }
                    TextButton(onClick = close) { Text("No change needed") }
                }
            }
        }
    }
}
