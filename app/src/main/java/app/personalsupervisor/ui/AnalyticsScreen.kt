package app.personalsupervisor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.personalsupervisor.data.AnalyticsRepository
import app.personalsupervisor.domain.*
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

internal data class AnalyticsUiState(
    val loading: Boolean = false,
    val comparison: AnalyticsComparison? = null,
    val error: String? = null,
)

internal class AnalyticsViewModel(
    private val repository: AnalyticsRepository,
) : ViewModel() {
    val state = MutableStateFlow(AnalyticsUiState())

    fun load(
        kind: AnalyticsPeriodKind,
        zone: ZoneId,
        customStart: LocalDate? = null,
        customEnd: LocalDate? = null,
    ) {
        state.value = state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            try {
                val result = repository.comparison(kind, zone, customStart, customEnd)
                state.value = AnalyticsUiState(loading = false, comparison = result, error = null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state.value = state.value.copy(loading = false, error = "Analytics could not be loaded.")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AnalyticsScreen(
    modifier: Modifier,
    vm: AnalyticsViewModel,
    layout: AdaptiveLayout,
    zone: ZoneId,
    simplifyPrivacy: Boolean,
    onAfterActionReview: (() -> Unit)? = null,
    close: () -> Unit,
) {
    val ui by vm.state.collectAsStateWithLifecycle()
    var periodName by rememberSaveable { mutableStateOf(AnalyticsPeriodKind.Last7Days.name) }
    val period = AnalyticsPeriodKind.entries.firstOrNull { it.name == periodName } ?: AnalyticsPeriodKind.Last7Days
    var customStartText by rememberSaveable { mutableStateOf(LocalDate.now(zone).minusDays(6).toString()) }
    var customEndText by rememberSaveable { mutableStateOf(LocalDate.now(zone).toString()) }
    var customError by rememberSaveable { mutableStateOf<String?>(null) }
    var showDefinitions by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(period, zone) {
        if (period != AnalyticsPeriodKind.Custom) {
            customError = null
            vm.load(period, zone)
        } else {
            val s = runCatching { LocalDate.parse(customStartText.trim()) }.getOrNull()
            val e = runCatching { LocalDate.parse(customEndText.trim()) }.getOrNull()
            if (s != null && e != null) vm.load(period, zone, s, e)
        }
    }

    BackHandler(onBack = close)

    Column(
        modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = close) { Text("Back") }
            if (onAfterActionReview != null) {
                OutlinedButton(onClick = onAfterActionReview) { Text("After-action review") }
            }
        }
        Heading("Accountability analytics")
        Text(
            "Offline deterministic summaries grounded strictly in recorded local data. Analytics never modify policies or schedules.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (simplifyPrivacy) {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    "Privacy mode active: sensitive obstacle classifications and detail labels are hidden.",
                    Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        // Period selector
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeading("Period")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnalyticsPeriodKind.entries.forEach { option ->
                        FilterChip(
                            selected = period == option,
                            onClick = { periodName = option.name },
                            label = { Text(option.label) },
                        )
                    }
                }
                if (period == AnalyticsPeriodKind.Custom) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customStartText,
                            onValueChange = { customStartText = it },
                            label = { Text("Start (YYYY-MM-DD)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = customEndText,
                            onValueChange = { customEndText = it },
                            label = { Text("End (YYYY-MM-DD)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    customError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    OutlinedButton(onClick = {
                        val s = runCatching { LocalDate.parse(customStartText.trim()) }.getOrNull()
                        val e = runCatching { LocalDate.parse(customEndText.trim()) }.getOrNull()
                        if (s == null || e == null) {
                            customError = "Enter valid ISO dates (YYYY-MM-DD)."
                        } else if (e.isBefore(s)) {
                            customError = "End date must not precede start date."
                        } else {
                            customError = null
                            vm.load(AnalyticsPeriodKind.Custom, zone, s, e)
                        }
                    }) { Text("Apply custom range") }
                }
                ui.comparison?.let { comp ->
                    val r = comp.current.range
                    val periodLabel = when {
                        r.isFuture -> " · Future period (no elapsed time yet)"
                        r.isIncomplete -> " · In-progress period"
                        else -> " · Complete period"
                    }
                    Text(
                        "${r.startDate} to ${r.endDate} (${r.dayCount} day${if (r.dayCount == 1L) "" else "s"}, ${r.zone.id})$periodLabel",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "Outcomes reflect current recorded status for items attributed to this period, not reconstructed historical state.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (ui.loading && ui.comparison == null) {
            Text("Calculating analytics…")
        }

        val comparison = ui.comparison
        if (comparison != null) {
            val report = comparison.current
            if (!report.hasAnyObservation) {
                EmptyState(
                    "No recorded observations in this period",
                    "Zero observations were found for commitments, checkpoints, supervision interventions, plans or activities in ${report.range.startDate} to ${report.range.endDate}.",
                )
            }

            if (layout == AdaptiveLayout.Compact) {
                CommitmentAnalyticsCard(report.commitments)
                ReportingAnalyticsCard(report.reporting, simplifyPrivacy)
                SupervisionAnalyticsCard(report.supervision)
                PlanningAnalyticsCard(report.planning)
                ComparisonCard(comparison)
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CommitmentAnalyticsCard(report.commitments)
                        SupervisionAnalyticsCard(report.supervision)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ReportingAnalyticsCard(report.reporting, simplifyPrivacy)
                        PlanningAnalyticsCard(report.planning)
                    }
                }
                ComparisonCard(comparison)
            }
        }

        // Metric definitions toggle
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { showDefinitions = !showDefinitions }) {
                    Text(if (showDefinitions) "Hide metric definitions" else "Metric definitions and caveats")
                }
                if (showDefinitions) {
                    Text("• Commitment completion rate: completed / finalized accepted commitments (completed + cancelled + superseded + deferred). Open commitments are never counted as failed.")
                    Text("• On-time completion rate: completed at or before target / completed commitments with a target.")
                    Text("• Checkpoint response rate: responded / (responded + missed). Cancelled and not-yet-due checkpoints are excluded. Missing reports are unknown evidence, not avoidance or noncompliance.")
                    Text("• Proposal acceptance rate: accepted assignments / finalized assignment proposals (open proposals excluded). Acceptance measures explicit agreement, not achievement. Owner-requested and unsolicited interventions are shown separately.")
                    Text("• Retained notification counts reflect rolling records (supervision markers are pruned 2 hours after resolution) and are not a complete historical delivery log.")
                    Text("• Recorded working time uses overlap-free allocation and preserves Measured, Estimated and Uncertain confidence. Unrecorded elapsed time is neutral and never labeled as inactivity.")
                }
            }
        }
    }
}

@Composable
private fun RateVisualRow(label: String, metric: RateMetric) {
    val pct = metric.percentage
    val summary = if (pct == null) {
        "Insufficient evidence (0 finalized)"
    } else {
        "${pct.roundToInt()}% (${metric.numerator}/${metric.denominator})"
    }
    Column(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = "$label: $summary"
            },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(summary, style = MaterialTheme.typography.labelLarge)
        }
        if (pct != null) {
            LinearProgressIndicator(
                progress = { (pct / 100.0).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun CommitmentAnalyticsCard(c: CommitmentAnalytics) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeading("Commitments")
            if (c.historyMayBeIncomplete) {
                Text(
                    "Coverage warning: prior accountability history deletion indicates this period's commitment records may be incomplete.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text("Accepted: ${c.acceptedCount} · Completed: ${c.completedCount} · Open: ${c.outstandingCount} (Overdue: ${c.overdueCount})")
            Text("Cancelled: ${c.cancelledCount} · Superseded: ${c.supersededCount} · Deferred: ${c.deferredCount}")
            Text(
                "Non-completed outcomes (cancelled, deferred, superseded) are not necessarily failures; open commitments are excluded from completion rate.",
                style = MaterialTheme.typography.bodySmall,
            )
            RateVisualRow("Completion rate", c.completionRate)
            RateVisualRow("On-time completion", c.onTimeCompletionRate)
            Text(
                if (c.startDelay.sampleCount == 0) "Starting delay: no comparable activity start records"
                else String.format(
                    Locale.US,
                    "Starting delay: avg %.1f min, max %d min (%d comparable)",
                    c.startDelay.averageMinutes ?: 0.0,
                    c.startDelay.maxMinutes ?: 0L,
                    c.startDelay.sampleCount,
                ),
            )
            Text(
                if (c.plannedVsActual.comparableCount == 0) "Planned vs actual duration (inferred from matching task activities): no comparable completed commitments"
                else String.format(
                    Locale.US,
                    "Planned %d min vs inferred actual %d min (avg delta %+.1f min across %d; %d uncertain)",
                    c.plannedVsActual.totalPlannedMinutes,
                    c.plannedVsActual.totalActualMinutes,
                    c.plannedVsActual.averageDeltaMinutes ?: 0.0,
                    c.plannedVsActual.comparableCount,
                    c.plannedVsActual.uncertainSampleCount,
                ),
            )
        }
    }
}

@Composable
private fun ReportingAnalyticsCard(r: ProgressReportingAnalytics, simplifyPrivacy: Boolean) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeading("Progress reporting")
            if (r.historyMayBeIncomplete) {
                Text(
                    "Coverage warning: prior accountability history deletion indicates this period's checkpoint and report records may be incomplete.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text("Scheduled checkpoints: ${r.scheduledCheckpointsCount} · Submitted reports: ${r.submittedReportsCount}")
            Text("Responded: ${r.respondedCount} (On-time: ${r.onTimeResponsesCount}, Late: ${r.lateResponsesCount}) · Missed: ${r.missedCount}")
            Text("Cancelled: ${r.cancelledCount} · Open or not yet due: ${r.openOrNotYetDueCount}")
            RateVisualRow("Checkpoint response rate", r.complianceRate)
            Text(
                if (r.responseDelay.sampleCount == 0) "Response delay: no recorded checkpoint responses"
                else String.format(
                    Locale.US,
                    "Response delay: avg %.1f min, max %d min (%d responses)",
                    r.responseDelay.averageMinutes ?: 0.0,
                    r.responseDelay.maxMinutes ?: 0L,
                    r.responseDelay.sampleCount,
                ),
            )
            if (simplifyPrivacy) {
                Text("Reported obstacles: ${r.obstacles.values.sum()} recorded (details hidden in privacy mode)")
            } else if (r.obstacles.isEmpty()) {
                Text("Reported obstacles: none recorded")
            } else {
                Text("Explicitly reported obstacles:")
                r.obstacles.entries.sortedByDescending { it.value }.forEach { (obstacle, count) ->
                    Text("• ${obstacle.name.replace(Regex("(?<=[a-z])(?=[A-Z])"), " ")}: $count")
                }
            }
        }
    }
}

@Composable
private fun SupervisionAnalyticsCard(s: SupervisionAnalytics) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeading("Supervision outcomes")
            if (s.historyMayBeIncomplete) {
                Text(
                    "Coverage warning: prior intervention history deletion or retained decline restrictions indicate this period's history may be incomplete.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text("Generated: ${s.all.generatedCount} (Unsolicited: ${s.unsolicited.generatedCount}, Owner-requested: ${s.ownerRequested.generatedCount})")
            Text("Accepted: ${s.all.acceptedAssignmentsCount} · Declined: ${s.all.declinedCount} · Dismissed: ${s.all.dismissedCount}")
            Text("Snoozed (recorded): ${s.all.snoozedCount} · Expired: ${s.all.expiredCount} · Superseded: ${s.all.supersededCount} · Open: ${s.all.openCount}")
            Text(
                "Acceptance reflects explicit owner agreement with proposals, not achievement or personal worth.",
                style = MaterialTheme.typography.bodySmall,
            )
            RateVisualRow("Unsolicited acceptance", s.unsolicited.acceptanceRate)
            RateVisualRow("Owner-requested acceptance", s.ownerRequested.acceptanceRate)
            Text(
                "Retained notifications in range: ${s.retainedSupervisionNotificationCount} supervision (rolling, pruned after 2h), ${s.retainedReminderPostedCount} reminders.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun PlanningAnalyticsCard(p: PlanningExecutionAnalytics) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeading("Planning and execution")
            Text("Days with accepted plan: ${p.daysWithAcceptedPlan} · Total revisions: ${p.totalPlanRevisions} (Days revised: ${p.daysWithMultipleRevisions})")
            Text("Original planned work: ${p.originalPlannedMinutes} min · Latest accepted: ${p.latestAcceptedPlannedMinutes} min")
            Text("Recorded working time (overlap-free): ${p.recordedTotalMinutes} min")
            Text("Confidence · Measured: ${p.recordedMeasuredMinutes} min · Estimated: ${p.recordedEstimatedMinutes} min · Uncertain: ${p.recordedUncertainMinutes} min")
            Text("Unrecorded elapsed time: ${p.unrecordedElapsedMinutes} min (neutral; not classified as inactivity)")
            p.planVsRecordedDeltaMinutes?.let { delta ->
                Text(String.format(Locale.US, "Recorded vs latest accepted plan: %+d min", delta))
            }
            Text(
                if (p.activityDeviations.comparableCount == 0) "Activity duration deviations: no comparable planned activities"
                else String.format(
                    Locale.US,
                    "Activity deviations: avg %+.1f min (%d over, %d under, %d exact; %d uncertain)",
                    p.activityDeviations.averageDeviationMinutes ?: 0.0,
                    p.activityDeviations.overPlannedCount,
                    p.activityDeviations.underPlannedCount,
                    p.activityDeviations.exactCount,
                    p.activityDeviations.uncertainCount,
                ),
            )
            Text("Tasks completed: ${p.taskCompletions.completedCount} (On-time: ${p.taskCompletions.onTimeCount}, Late: ${p.taskCompletions.lateCount}, No deadline: ${p.taskCompletions.noDeadlineCount})")
        }
    }
}

@Composable
private fun ComparisonCard(comparison: AnalyticsComparison) {
    val prev = comparison.previous
    val cur = comparison.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeading("Period comparison")
            Text(
                "Compared against ${prev.range.startDate} to ${prev.range.endDate}" +
                    when {
                        cur.range.isFuture -> " (current range is in the future)"
                        cur.range.isIncomplete -> " (partial period: current period has less elapsed time than the full prior period)"
                        else -> ""
                    },
                style = MaterialTheme.typography.bodySmall,
            )
            if (!prev.hasAnyObservation) {
                Text("Prior equivalent period has zero recorded observations.")
            } else {
                Text(String.format(Locale.US, "Completed commitments: %d vs %d (%+d)", cur.commitments.completedCount, prev.commitments.completedCount, comparison.completedCommitmentsDelta))
                Text(
                    comparison.commitmentCompletionRateDelta?.let {
                        String.format(Locale.US, "Completion rate change: %+.1f percentage points", it)
                    } ?: "Completion rate change: insufficient evidence in one or both periods",
                )
                Text(
                    comparison.reportingComplianceDelta?.let {
                        String.format(Locale.US, "Checkpoint response rate change: %+.1f percentage points", it)
                    } ?: "Checkpoint response rate change: insufficient evidence in one or both periods",
                )
                Text(String.format(Locale.US, "Recorded time: %d min vs %d min (%+d min)", cur.planning.recordedTotalMinutes, prev.planning.recordedTotalMinutes, comparison.recordedMinutesDelta))
            }
        }
    }
}
