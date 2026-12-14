package app.personalsupervisor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalsupervisor.data.plan
import app.personalsupervisor.domain.*
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DecisionSupportScreen(
    modifier: Modifier,
    tasks: List<Task>,
    records: List<ActivityRecord>,
    planning: PlanningViewModel,
    accountability: AccountabilityViewModel,
    activity: ActivityViewModel,
    now: Instant,
    zone: ZoneId,
    layout: AdaptiveLayout,
    simplifyPrivacy: Boolean,
    close: () -> Unit,
) {
    val settings by planning.settings.collectAsStateWithLifecycle()
    val revisions by planning.revisions.collectAsStateWithLifecycle()
    val staleIds by planning.staleIds.collectAsStateWithLifecycle()
    val commitments by accountability.commitments.collectAsStateWithLifecycle()
    val busy by accountability.busy.collectAsStateWithLifecycle()
    val activityBusy by activity.busy.collectAsStateWithLifecycle()

    var metadata by remember { mutableStateOf<Map<String, TaskPlanning>>(emptyMap()) }
    LaunchedEffect(tasks) {
        val loaded = mutableMapOf<String, TaskPlanning>()
        for (task in tasks) {
            if (task.isActive) {
                planning.readTaskPlanning(task.id)?.let { loaded[task.id] = it }
            }
        }
        metadata = loaded
    }

    val today = now.atZone(zone).toLocalDate()
    val acceptedRev = revisions.firstOrNull { it.date == today.toString() && it.state == "Accepted" }
    val proposedRev = revisions.firstOrNull { it.date == today.toString() && it.state == "Proposed" }
    val acceptedPlan = remember(acceptedRev) { acceptedRev?.plan() }
    val proposedPlan = remember(proposedRev) { proposedRev?.plan() }
    val active = records.firstOrNull { it.active }
    val endorsedCommitment = commitments.firstOrNull { it.status.executing() }
    val proposedCommitment = commitments.firstOrNull { it.status == CommitmentStatus.Proposed }

    val snapshot = remember(
        now, zone, tasks, metadata, settings, records, active,
        acceptedPlan, acceptedRev, staleIds, proposedPlan, endorsedCommitment, proposedCommitment,
    ) {
        deriveStrategicDecisionSupport(
            now = now,
            zone = zone,
            tasks = tasks,
            metadata = metadata,
            settings = settings ?: PlanningSettings(),
            recentActivities = records.filter { !it.active }.takeLast(10),
            active = active,
            acceptedPlanTitle = acceptedPlan?.next?.title,
            acceptedPlanTaskId = acceptedPlan?.next?.taskId,
            acceptedPlanStale = acceptedRev?.id in staleIds,
            proposedPlanTitle = proposedPlan?.next?.title,
            endorsedCommitment = endorsedCommitment,
            proposedCommitment = proposedCommitment,
        )
    }

    var selectedTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var sessionMissionDraft by rememberSaveable { mutableStateOf("") }
    var showExcluded by rememberSaveable { mutableStateOf(false) }

    BackHandler(onBack = close)

    Column(
        modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = close) { Text("Back") }
            TextButton(onClick = { planning.route.value = "plan" }) { Text("Daily plan") }
            TextButton(onClick = { planning.route.value = "recovery" }) { Text("I'm losing direction") }
        }
        Heading("Decision options")
        Text(
            "Owner-invoked decision support (v${snapshot.version}). Viewing or selecting options here never creates commitments, changes plans, or stops active timers.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (simplifyPrivacy) {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    "Privacy mode active: task titles, reasons, and objective labels are redacted.",
                    Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        // Situational awareness & authority card
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeading("Current situation")
                Text("Available working time: ${snapshot.availableMinutes} min")
                Text(
                    "Reported capacity: " + (snapshot.knownCapacity?.let { "$it/10" } ?: "Unknown (not reported)"),
                )
                if (snapshot.insideProtectedPeriod) {
                    Text("Protected recovery or fixed commitment window is active.")
                }
                if (snapshot.paused) {
                    Text("Unsolicited planning assistance is paused; manual owner-invoked review remains available.")
                }
                snapshot.authority.currentAction?.let { act ->
                    val label = if (simplifyPrivacy) "Private active timer" else act.title
                    Text("${DecisionRole.CurrentAction.label}: $label")
                    if (act.relationship != ActionRelationship.None) {
                        Text(act.relationship.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                snapshot.authority.endorsedDecision?.let { endorsed ->
                    val label = if (simplifyPrivacy) "Private owner-endorsed objective" else endorsed.title
                    Text(
                        "${endorsed.source}: $label" + if (endorsed.stale) " (stale)" else "",
                    )
                } ?: Text("No owner-endorsed daily commitment or accepted plan is active.")
            }
        }

        // Honest session-only mission draft (when independent mission persistence is not in schema 8)
        if (!simplifyPrivacy) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionHeading("Daily mission draft (session only)")
                    Text(
                        "Optional scratchpad for today's focus. This draft is kept in memory for this session only and is not saved to Room; use Propose commitment below to persist an owner-endorsed decision.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = sessionMissionDraft,
                        onValueChange = { sessionMissionDraft = it },
                        label = { Text("What matters most today? (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        // Competing deadlines / greedy counterexample honesty
        snapshot.competingDeadlineWarning?.let { warning ->
            Card(Modifier.fillMaxWidth()) {
                Text(
                    if (simplifyPrivacy) {
                        "Competing deadlines detected among feasible tasks; heuristic ordering is not globally optimal."
                    } else {
                        warning
                    },
                    Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        // Neutral empty / protected guidance
        snapshot.neutralGuidance?.let { guidance ->
            EmptyState("No guaranteed feasible option right now", guidance)
        }

        // 0 to 3 feasible alternatives
        if (snapshot.options.isNotEmpty()) {
            SectionHeading("Feasible options (${snapshot.options.size} of up to 3) · ${DecisionRole.Suggestion.label}")
            val renderCard: @Composable (DecisionCandidate) -> Unit = { option ->
                val isSelected = selectedTaskId == option.taskId
                val task = tasks.firstOrNull { it.id == option.taskId && it.isActive }
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            if (simplifyPrivacy) "Private feasible option" else option.title,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            if (simplifyPrivacy) "Duration estimate: ${option.estimatedMinutes} min"
                            else option.estimateUncertainty,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        option.deadline?.let { Text("Deadline: ${it.localText(zone)}") }
                        if (!simplifyPrivacy) {
                            Text(option.reason, style = MaterialTheme.typography.bodyMedium)
                            option.smallestStep?.let { Text("Next step: $it", style = MaterialTheme.typography.bodySmall) }
                            option.goalId?.let { Text("Linked objective: $it", style = MaterialTheme.typography.bodySmall) }
                            option.constraints.forEach { WarningNotice(it) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!isSelected) {
                                OutlinedButton(onClick = { selectedTaskId = option.taskId }) {
                                    Text("Choose for review")
                                }
                            } else {
                                TextButton(onClick = { selectedTaskId = null }) { Text("Clear choice") }
                                if (task != null) {
                                    Button(
                                        enabled = !busy,
                                        onClick = {
                                            val block = acceptedRev?.blockFor(task.id)
                                            accountability.propose(task, acceptedRev?.takeIf { block != null }, block)
                                            planning.route.value = "accountability"
                                        },
                                    ) { Text("Propose commitment") }
                                    if (active == null) {
                                        OutlinedButton(
                                            enabled = !activityBusy,
                                            onClick = {
                                                activity.start(task, option.estimatedMinutes)
                                                close()
                                            },
                                        ) { Text("Start activity") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (layout == AdaptiveLayout.Expanded && snapshot.options.size > 1) {
                snapshot.options.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        pair.forEach { option -> Box(Modifier.weight(1f)) { renderCard(option) } }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                snapshot.options.forEach { renderCard(it) }
            }
        }

        // Conditional clarification options (unknown duration / fit)
        if (snapshot.conditionalOptions.isNotEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionHeading("Needs clarification (not guaranteed feasible)")
                    snapshot.conditionalOptions.take(5).forEach { item ->
                        Text(
                            (if (simplifyPrivacy) "Private task" else item.title) + " · " + item.missingInfoReason,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        // Excluded / blocked task explanations
        if (snapshot.excludedTasks.isNotEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { showExcluded = !showExcluded }) {
                        Text(
                            if (showExcluded) "Hide excluded tasks (${snapshot.excludedTasks.size})"
                            else "Show excluded tasks (${snapshot.excludedTasks.size})",
                        )
                    }
                    if (showExcluded) {
                        snapshot.excludedTasks.forEach { item ->
                            Text(
                                (if (simplifyPrivacy) "Private excluded task" else item.title) +
                                    if (simplifyPrivacy) " · Excluded by current constraints" else " · ${item.reason}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}
