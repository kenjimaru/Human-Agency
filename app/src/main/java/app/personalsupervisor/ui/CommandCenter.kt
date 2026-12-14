package app.personalsupervisor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalsupervisor.data.PlanRevision
import app.personalsupervisor.data.StoredPlan
import app.personalsupervisor.data.plan
import app.personalsupervisor.domain.ActionRelationship
import app.personalsupervisor.domain.ActivityRecord
import app.personalsupervisor.domain.BlockKind
import app.personalsupervisor.domain.Confidence
import app.personalsupervisor.domain.DecisionRole
import app.personalsupervisor.domain.Task
import app.personalsupervisor.domain.TaskSummary
import app.personalsupervisor.domain.allocation
import app.personalsupervisor.domain.resolveActionRelationship
import app.personalsupervisor.domain.summarize
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal data class CommandCenterState(
    val active: ActivityRecord?,
    val revision: PlanRevision?,
    val plan: StoredPlan?,
    val stale: Boolean,
    val paused: Boolean,
    val summary: TaskSummary,
    val remainingObjectives: Int,
    val recordedMs: Long,
    val unrecordedMs: Long,
    val categoryMs: Map<String, Long>,
    val recreationUsedMs: Long,
    val recreationBudgetMs: Int,
)

internal fun deriveCommandCenterState(
    tasks: List<Task>,
    records: List<ActivityRecord>,
    revisions: List<PlanRevision>,
    settingsPaused: Boolean,
    recreationBudget: Int,
    now: Instant,
    zone: ZoneId,
): CommandCenterState {
    val today = now.atZone(zone).toLocalDate()
    val revision = revisions.firstOrNull { it.date == today.toString() && it.state in
        listOf("Accepted", "Proposed") }
        ?: revisions.firstOrNull { it.state == "Accepted" }
    val plan = rememberStoredPlan(revision)
    val active = records.firstOrNull { it.active }
    val summary = tasks.summarize(now, zone)
    val categoryMs = records.allocation(today, zone, now.toEpochMilli())
    val recordedMs = categoryMs.values.sum()
    val elapsedToday = (now.toEpochMilli() - today.atStartOfDay(zone).toInstant().toEpochMilli()).coerceAtLeast(0)
    val unrecordedMs = (elapsedToday - recordedMs).coerceAtLeast(0)
    val recreationUsedMs = categoryMs
        .filterKeys { it.contains("recreation", ignoreCase = true) }
        .values.sum()
    val dayStart = today.atStartOfDay(zone).toInstant()
    val stale = isStaleAcceptedPlan(revision, today, dayStart)
    return CommandCenterState(
        active,
        revision,
        plan,
        stale,
        settingsPaused,
        summary,
        tasks.count { it.isActive },
        recordedMs,
        unrecordedMs,
        categoryMs,
        recreationUsedMs,
        recreationBudget,
    )
}

internal fun isStaleAcceptedPlan(
    revision: PlanRevision?,
    today: LocalDate,
    dayStart: Instant,
): Boolean = revision?.state == "Accepted" &&
    (revision.date != today.toString() || revision.evaluated < dayStart.toEpochMilli())

private fun rememberStoredPlan(revision: PlanRevision?): StoredPlan? =
    revision?.plan()

@Composable
internal fun CommandCenter(
    modifier: Modifier,
    tasks: List<Task>,
    records: List<ActivityRecord>,
    now: Instant,
    zone: ZoneId,
    busy: Boolean,
    viewModel: DashboardViewModel,
    activity: ActivityViewModel,
    planning: PlanningViewModel,
    accountabilityPanel: @Composable () -> Unit = {},
) {
    val reading by activity.reading.collectAsStateWithLifecycle()
    val revisions by planning.revisions.collectAsStateWithLifecycle()
    val settings by planning.settings.collectAsStateWithLifecycle()
    val planningBusy by planning.busy.collectAsStateWithLifecycle()
    val staleIds by planning.staleIds.collectAsStateWithLifecycle()
    val derivedState = remember(tasks, records, revisions, settings, now, zone) {
        deriveCommandCenterState(
            tasks,
            records,
            revisions,
            settings?.paused == true,
            settings?.recreationMinutes ?: 45,
            now,
            zone,
        )
    }
    val today = now.atZone(zone).toLocalDate()
    val state = derivedState.copy(
        stale = derivedState.stale ||
            derivedState.revision?.id?.let(staleIds::contains) == true,
    )

    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Personal Command Center", style = MaterialTheme.typography.labelLarge)
                Text("Command Center", style = MaterialTheme.typography.headlineMedium)
                Button(onClick = { planning.route.value = "recovery" }) {
                    Text("I'm losing direction")
                }
            }
        }
        item {
            CurrentObjectiveCard(state, reading.wall, reading.elapsed, reading.boot,
                zone, busy, activity, tasks, planningBusy)
        }
        item {
            NextRecommendationCard(state, tasks, zone, planningBusy, planning, activity)
        }
        item { accountabilityPanel() }
        item { OperationalPrioritiesCard(state, zone, today, planning) }
        item { DailyProgressCard(state) }
        item {
            QuickActionsCard(viewModel, activity, planning, tasks, zone, today)
        }
        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 4.dp)) }
    }
}

@Composable
private fun CurrentObjectiveCard(
    state: CommandCenterState,
    wall: Long,
    elapsedRealtime: Long,
    boot: Int?,
    zone: ZoneId,
    busy: Boolean,
    activity: ActivityViewModel,
    tasks: List<Task>,
    planningBusy: Boolean,
) {
    val active = state.active
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Current objective", style = MaterialTheme.typography.titleLarge)
            val accepted = state.revision?.takeIf { it.state == "Accepted" }?.let { it.plan() }
            if (active != null) {
                Text(DecisionRole.CurrentAction.label, style = MaterialTheme.typography.labelLarge)
                val (elapsed, confidence) = active.timing(
                    app.personalsupervisor.domain.Reading(wall, elapsedRealtime, boot)
                )
                Text(active.details.title, style = MaterialTheme.typography.headlineSmall)
                active.details.taskId?.let { id ->
                    val task = tasks.firstOrNull { it.id == id }
                    Text(
                        "Associated task: ${task?.details?.title ?: "Deleted task"}",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                Text("Category: ${active.details.category}")
                Text("Elapsed ${durationText(elapsed)}")
                val plannedMs = (active.details.plannedMinutes ?: 0) * 60_000L
                if (active.details.plannedMinutes != null) {
                    val remaining = plannedMs - elapsed
                    Text(
                        if (remaining >= 0) "Remaining ${durationText(remaining)}"
                        else "Overtime ${durationText(-remaining)}",
                    )
                } else {
                    Text("No planned duration")
                }
                Text("Timing confidence: ${confidence.name}")
                active.details.taskId?.let { id ->
                    tasks.firstOrNull { it.id == id }?.details?.deadline?.let {
                        Text("Relevant deadline: ${it.localText(zone)}")
                    }
                }
                if (accepted != null) {
                    val relation = resolveActionRelationship(active.details.taskId, accepted.next.taskId, true)
                    Text(
                        "Owner-endorsed plan: ${accepted.next.title}" +
                            if (state.stale) " (stale)" else "",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (relation != ActionRelationship.None) {
                        Text(relation.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy, onClick = { activity.stop(active) }) { Text("Stop and save") }
                    OutlinedButton(enabled = !busy, onClick = { activity.manual(active) }) { Text("Edit/correct") }
                }
            } else {
                val stale = state.stale
                if (accepted != null && !stale) {
                    Text(DecisionRole.OwnerEndorsed.label, style = MaterialTheme.typography.labelLarge)
                    Text(accepted.next.title, style = MaterialTheme.typography.headlineSmall)
                    Text("Owner-endorsed plan")
                    accepted.next.reason.let { Text(it) }
                    if (accepted.deadline != null) Text("Deadline: ${accepted.deadline.localText(zone)}")
                } else if (stale) {
                    StatusIndicator(StatusKind.Stale)
                    Text("Owner-endorsed plan is stale. Recalculate before relying on it.")
                } else {
                    Text("No objective is active", style = MaterialTheme.typography.headlineSmall)
                    Text("Start an activity only when you choose to begin.")
                    TextButton(enabled = !planningBusy, onClick = {
                        activity.start()
                    }) { Text("Start an activity") }
                }
            }
        }
    }
}

@Composable
private fun NextRecommendationCard(
    state: CommandCenterState,
    tasks: List<Task>,
    zone: ZoneId,
    busy: Boolean,
    planning: PlanningViewModel,
    activity: ActivityViewModel,
) {
    val revision = state.revision
    val plan = state.plan
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Next recommended action", style = MaterialTheme.typography.titleLarge)
            if (state.paused) {
                StatusIndicator(StatusKind.Pending)
                Text("Planning assistance is paused.")
                Text("Existing plans remain available. Resume planning in preferences when you choose.")
            } else if (revision != null && plan != null) {
                StatusIndicator(if (revision.state == "Accepted") StatusKind.Accepted else StatusKind.Proposed)
                Text(
                    if (revision.state == "Accepted") DecisionRole.OwnerEndorsed.label
                    else DecisionRole.Suggestion.label,
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(plan.next.title, style = MaterialTheme.typography.headlineSmall)
                Text("${plan.next.window.minutes} minutes proposed")
                Text("${plan.next.window.start.localText(zone)} – ${plan.next.window.end.localText(zone)}")
                plan.deadline?.let { Text("Deadline: ${it.localText(zone)}") }
                plan.checkpoint?.let { Text("Suggested stopping point: ${it.localText(zone)}") }
                Text(plan.next.reason)
                if (plan.uncertainty.isNotEmpty()) {
                    plan.uncertainty.take(2).forEach { WarningNotice(it) }
                }
                if (plan.issues.isNotEmpty()) {
                    plan.issues.take(2).forEach {
                        StatusIndicator(StatusKind.Conflict)
                        Text("${it.task}: ${it.reason}")
                    }
                }
                val recommended = tasks.firstOrNull {
                    it.id == plan.next.taskId && it.isActive
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (revision.state == "Proposed") {
                        Button(enabled = !busy, onClick = { planning.accept(revision.id) }) {
                            Text("Accept")
                        }
                    }
                    if (recommended != null && plan.next.kind == BlockKind.Work) {
                        OutlinedButton(enabled = !busy, onClick = {
                            planning.start(tasks, zone, recommended, plan.next.window) { minutes ->
                                activity.start(recommended, minutes)
                            }
                        }) { Text("Start") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        planning.selection.value = revision.id
                        planning.route.value = "plan"
                    }) { Text("Inspect reasoning") }
                    TextButton(onClick = {
                        planning.selection.value = revision.id
                        planning.route.value = "plan"
                    }) { Text("Alternatives") }
                    TextButton(enabled = !busy, onClick = {
                        planning.generate(tasks, zone, day = zone.let { java.time.LocalDate.now(it) })
                    }) { Text("Recalculate") }
                }
                TextButton(onClick = { planning.route.value = "plan" }) { Text("Open daily plan") }
            } else {
                EmptyState(
                    "No plan is saved for today",
                    "Create a proposal from your tasks and available time.",
                )
                Button(enabled = !busy, onClick = {
                    planning.generate(tasks, zone, day = java.time.LocalDate.now(zone))
                }) { Text("Generate recommendation") }
            }
        }
    }
}

@Composable
private fun OperationalPrioritiesCard(
    state: CommandCenterState,
    zone: ZoneId,
    today: LocalDate,
    planning: PlanningViewModel,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Operational priorities", style = MaterialTheme.typography.titleLarge)
            val items = mutableListOf<PriorityItem>()
            state.summary.overdue.take(2).forEach {
                items += PriorityItem(StatusKind.Overdue, "${it.details.title}", "Overdue")
            }
            state.summary.upcoming.take(2).forEach {
                items += PriorityItem(
                    StatusKind.Pending,
                    it.details.title,
                    it.details.deadline?.localText(zone) ?: "Upcoming",
                )
            }
            state.plan?.issues?.take(2)?.forEach {
                items += PriorityItem(StatusKind.Conflict, it.task, it.reason)
            }
            state.plan?.blocks?.filter { it.kind in
                listOf(BlockKind.Commitment, BlockKind.Recovery, BlockKind.Sleep)
            }?.take(2)?.forEach {
                items += PriorityItem(StatusKind.Protected, it.title,
                    "${it.window.start.localText(zone)} – ${it.window.end.localText(zone)}")
            }
            if (items.isEmpty()) {
                Text("No urgent deadlines or scheduling conflicts are identified.")
            } else {
                items.take(5).forEach { item ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        StatusIndicator(item.kind)
                        Text(item.title, style = MaterialTheme.typography.titleSmall)
                        Text(item.detail, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            state.plan?.let { Text("Available working time: ${it.available} minutes") }
            TextButton(onClick = { planning.route.value = "plan" }) { Text("View full plan and priorities") }
        }
    }
}

private data class PriorityItem(val kind: StatusKind, val title: String, val detail: String)

@Composable
private fun DailyProgressCard(state: CommandCenterState) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Daily progress", style = MaterialTheme.typography.titleLarge)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricDisplay("Completed today", state.summary.completedToday.toString(), Modifier.weight(1f))
                MetricDisplay("Remaining objectives", state.remainingObjectives.toString(), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricDisplay("Recorded", durationText(state.recordedMs), Modifier.weight(1f))
                MetricDisplay("Unrecorded", durationText(state.unrecordedMs), Modifier.weight(1f))
            }
            Text("Recreation budget: ${durationText(state.recreationUsedMs)} used of " +
                "${durationText(state.recreationBudgetMs * 60_000L)}")
            state.categoryMs.forEach { (category, milliseconds) ->
                Text("$category · ${durationText(milliseconds)}")
            }
            Text("Unrecorded time is available time, not a judgment of wasted time.")
        }
    }
}

@Composable
private fun QuickActionsCard(
    viewModel: DashboardViewModel,
    activity: ActivityViewModel,
    planning: PlanningViewModel,
    tasks: List<Task>,
    zone: ZoneId,
    today: LocalDate,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Quick actions", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { viewModel.openEditor() }) { Text("Create task") }
                OutlinedButton(onClick = { activity.start() }) { Text("Start activity") }
            }
            Button(onClick = { planning.route.value = "recovery" }) { Text("I'm losing direction") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { activity.manual() }) { Text("Log activity") }
                TextButton(onClick = { planning.route.value = "plan" }) { Text("Daily plan") }
                TextButton(onClick = { planning.route.value = "decision-support" }) { Text("Decision options") }
            }
            TextButton(onClick = { planning.generate(tasks, zone, day = today) }) {
                Text("Recalculate recommendations")
            }
        }
    }
}
