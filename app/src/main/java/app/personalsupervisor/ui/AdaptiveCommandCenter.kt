package app.personalsupervisor.ui

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalsupervisor.data.plan
import app.personalsupervisor.domain.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal fun dedicatedObjectiveTitle(
    simplifyPrivacy: Boolean,
    activeTitle: String?,
    plannedTitle: String?,
): String = when {
    simplifyPrivacy -> "Private objective"
    activeTitle != null -> activeTitle
    plannedTitle != null -> plannedTitle
    else -> "No objective is active"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun IntegratedAgencyOverviewCard(
    snapshot: IntegratedCommandCenterSnapshot,
    simplifyPrivacy: Boolean,
    onDecisionOptions: () -> Unit,
    onAfterActionReview: () -> Unit,
    onRecovery: () -> Unit,
) {
    val missionLabel = snapshot.whatMatters.todayMission?.let { m ->
        if (simplifyPrivacy) "Private daily mission (${m.status.name})"
        else "${m.intention} (${m.status.name})"
    } ?: "No daily mission selected"
    val nextLabel = snapshot.whatNext.feasibleOptions.firstOrNull()?.let { opt ->
        if (simplifyPrivacy) "Private feasible option (${opt.estimatedMinutes} min)"
        else "${opt.title} (${opt.estimatedMinutes} min)"
    } ?: (snapshot.whatNext.neutralGuidance ?: "No guaranteed feasible option right now")

    Card(
        Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = if (simplifyPrivacy) {
                    "Command Center agency overview, privacy mode active"
                } else {
                    "Command Center agency overview"
                }
            },
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeading("Agency overview · ${snapshot.whereAmI.localDate}")
            when (val ds = snapshot.dataState) {
                CommandCenterDataState.Loading ->
                    Text("Loading authoritative state…", style = MaterialTheme.typography.bodySmall)
                is CommandCenterDataState.Error ->
                    Text("State unavailable: ${ds.message}", style = MaterialTheme.typography.bodySmall)
                CommandCenterDataState.Ready -> {
                    Text("Mission: $missionLabel", style = MaterialTheme.typography.bodyMedium)
                    snapshot.whatMatters.endorsedDecisionTitle?.let { title ->
                        val endorsedText = if (simplifyPrivacy) "Private owner-endorsed plan" else title
                        Text(
                            "${snapshot.whatMatters.endorsedDecisionSource ?: DecisionRole.OwnerEndorsed.label}: $endorsedText" +
                                if (snapshot.whatMatters.endorsedDecisionStale) " (stale)" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Text(
                        "${DecisionRole.Suggestion.label}: $nextLabel" +
                            if (snapshot.whatNext.feasibleOptions.size > 1) " (+${snapshot.whatNext.feasibleOptions.size - 1} more)" else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "Resources: ${snapshot.resources.availableMinutes} min available · Capacity: " +
                            (snapshot.resources.knownCapacity?.let { "$it/10" } ?: "Unknown") +
                            " · Recreation: ${snapshot.resources.recreationRecordedMinutes}/${snapshot.resources.recreationBudgetMinutes} min",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "Today's outcomes (separate domains): ${snapshot.whatChanged.affirmativeOccurrenceOutcomes} maintenance, " +
                            "${snapshot.whatChanged.affirmativeCommitmentOutcomes} commitment · " +
                            "Due maintenance: ${snapshot.protectAndMaintain.openDueOccurrenceCount} · " +
                            "Protected recovery: ${snapshot.protectAndMaintain.protectedRecoveryCount}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (snapshot.whereAmI.insideProtectedPeriod) {
                        Text("Protected recovery or fixed commitment active.", style = MaterialTheme.typography.bodySmall)
                    }
                    if (snapshot.whatChanged.hasDeletedHistory) {
                        Text("Historical deletion recorded; coverage is partial.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDecisionOptions) { Text("Mission & options") }
                OutlinedButton(onClick = onAfterActionReview) { Text("After-action review") }
                TextButton(onClick = onRecovery) { Text("Recovery") }
            }
        }
    }
}

@Composable
internal fun AdaptiveCommandCenter(
    modifier: Modifier,
    layout: AdaptiveLayout,
    tasks: List<Task>,
    records: List<ActivityRecord>,
    now: Instant,
    zone: ZoneId,
    busy: Boolean,
    viewModel: DashboardViewModel,
    activity: ActivityViewModel,
    planning: PlanningViewModel,
    accountability: AccountabilityViewModel,
    supervision: SupervisionViewModel,
    strategic: StrategicMissionViewModel? = null,
    operational: OperationalViewModel? = null,
    onDedicatedChange: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val dashboardPreferences = readDashboardPreferences(context)
    val settings by planning.settings.collectAsStateWithLifecycle()
    val revisions by planning.revisions.collectAsStateWithLifecycle()
    val staleIds by planning.staleIds.collectAsStateWithLifecycle()
    val commitments by accountability.commitments.collectAsStateWithLifecycle()
    val objectives = strategic?.objectives?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val missions = strategic?.missions?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val occurrences = operational?.occurrences?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val activityContexts = operational?.activityContexts?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val active = records.firstOrNull { it.active }
    val today = now.atZone(zone).toLocalDate()
    val acceptedRev = revisions.firstOrNull { it.date == today.toString() && it.state == "Accepted" }
    val proposedRev = revisions.firstOrNull { it.date == today.toString() && it.state == "Proposed" }
    val acceptedPlan = remember(acceptedRev) { acceptedRev?.plan() }
    val proposedPlan = remember(proposedRev) { proposedRev?.plan() }

    val integratedSnapshot = remember(
        now, zone, tasks, settings, records, active, acceptedPlan, acceptedRev, staleIds,
        proposedPlan, commitments, objectives, missions, occurrences, activityContexts,
    ) {
        deriveIntegratedCommandCenterSnapshot(
            now = now,
            zone = zone,
            tasks = tasks,
            metadata = emptyMap(),
            settings = settings ?: PlanningSettings(),
            records = records,
            active = active,
            acceptedPlanTitle = acceptedPlan?.next?.title,
            acceptedPlanTaskId = acceptedPlan?.next?.taskId,
            acceptedPlanStale = acceptedRev?.id in staleIds,
            proposedPlanTitle = proposedPlan?.next?.title,
            commitments = commitments,
            objectives = objectives,
            missions = missions,
            occurrences = occurrences,
            activityContexts = activityContexts,
        )
    }

    val accountabilityPanel: @Composable () -> Unit = {
        IntegratedAgencyOverviewCard(
            snapshot = integratedSnapshot,
            simplifyPrivacy = dashboardPreferences.simplifyPrivacy,
            onDecisionOptions = { planning.route.value = "decision-support" },
            onAfterActionReview = { planning.route.value = "after-action-review" },
            onRecovery = { planning.route.value = "recovery" },
        )
        SupervisionPanel(supervision, zone, dashboardPreferences.simplifyPrivacy) { id ->
            accountability.selection.value = id
            planning.route.value = "accountability"
        }
        AccountabilitySummary(accountability, zone, now, dashboardPreferences.simplifyPrivacy, records = records,
            openAnalytics = { planning.route.value = "analytics" }) {
            planning.route.value = "accountability"
        }
    }
    if (layout == AdaptiveLayout.Expanded) {
        ExpandedCommandCenter(modifier, tasks, records, now, zone, busy, viewModel, activity, planning, accountabilityPanel,
            enabled = dashboardPreferences.dedicatedEnabled, onEnter = { onDedicatedChange(true) })
    } else if (layout == AdaptiveLayout.Medium) {
        MediumCommandCenter(modifier, tasks, records, now, zone, busy, viewModel, activity, planning, accountabilityPanel,
            enabled = dashboardPreferences.dedicatedEnabled, onEnter = { onDedicatedChange(true) })
    } else {
        if (dashboardPreferences.dedicatedEnabled) {
            OutlinedButton(onClick = { onDedicatedChange(true) }) { Text("Enter dedicated dashboard") }
        }
        CommandCenter(modifier, tasks, records, now, zone, busy, viewModel, activity, planning, accountabilityPanel)
    }
}

@Composable
private fun ExpandedCommandCenter(
    modifier: Modifier,
    tasks: List<Task>,
    records: List<ActivityRecord>,
    now: Instant,
    zone: ZoneId,
    busy: Boolean,
    viewModel: DashboardViewModel,
    activity: ActivityViewModel,
    planning: PlanningViewModel,
    accountabilityPanel: @Composable () -> Unit,
    enabled: Boolean,
    onEnter: () -> Unit,
) {
    val reading by activity.reading.collectAsStateWithLifecycle()
    val settings by planning.settings.collectAsStateWithLifecycle()
    val revisions by planning.revisions.collectAsStateWithLifecycle()
    val state = deriveCommandCenterState(tasks, records, revisions, settings?.paused == true,
        settings?.recreationMinutes ?: 45, now, zone)
    Row(modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyColumn(Modifier.weight(1.05f).fillMaxHeight()) {
            item { TabletExecutionPanel(state, tasks, reading, zone, busy, activity, planning,
                enabled, onEnter) }
        }
        LazyColumn(Modifier.weight(1f).fillMaxHeight()) {
            item { TabletSchedulePanel(planning, state, zone) }
        }
        LazyColumn(Modifier.weight(0.95f).fillMaxHeight()) {
            item { accountabilityPanel() }
            item { TabletIntelligencePanel(state, zone, planning) }
        }
    }
}

@Composable
private fun MediumCommandCenter(
    modifier: Modifier,
    tasks: List<Task>,
    records: List<ActivityRecord>,
    now: Instant,
    zone: ZoneId,
    busy: Boolean,
    viewModel: DashboardViewModel,
    activity: ActivityViewModel,
    planning: PlanningViewModel,
    accountabilityPanel: @Composable () -> Unit,
    enabled: Boolean,
    onEnter: () -> Unit,
) {
    val reading by activity.reading.collectAsStateWithLifecycle()
    val settings by planning.settings.collectAsStateWithLifecycle()
    val revisions by planning.revisions.collectAsStateWithLifecycle()
    val state = deriveCommandCenterState(tasks, records, revisions, settings?.paused == true,
        settings?.recreationMinutes ?: 45, now, zone)
    Row(modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyColumn(Modifier.weight(1f).fillMaxHeight()) {
            item { TabletExecutionPanel(state, tasks, reading, zone, busy, activity, planning,
                enabled, onEnter) }
        }
        LazyColumn(Modifier.weight(1f).fillMaxHeight()) {
            item { TabletSchedulePanel(planning, state, zone) }
            item { accountabilityPanel() }
            item { TabletIntelligencePanel(state, zone, planning) }
        }
    }
}

@Composable
private fun TabletExecutionPanel(
    state: CommandCenterState,
    tasks: List<Task>,
    reading: Reading,
    zone: ZoneId,
    busy: Boolean,
    activity: ActivityViewModel,
    planning: PlanningViewModel,
    dedicatedEnabled: Boolean,
    onEnterDedicated: () -> Unit,
) {
    val active = state.active
    val accepted = state.revision?.takeIf { it.state == "Accepted" }?.let { state.plan }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Execution", style = MaterialTheme.typography.titleLarge)
            if (dedicatedEnabled) {
                OutlinedButton(onClick = onEnterDedicated) { Text("Enter dedicated dashboard") }
            }
            if (active == null) {
                if (accepted != null && !state.stale) {
                    Text(DecisionRole.OwnerEndorsed.label, style = MaterialTheme.typography.labelLarge)
                    Text(accepted.next.title, style = MaterialTheme.typography.headlineSmall)
                } else {
                    Text("No objective is active", style = MaterialTheme.typography.headlineSmall)
                }
                OutlinedButton(onClick = { activity.start() }) { Text("Start an activity") }
            } else {
                Text(DecisionRole.CurrentAction.label, style = MaterialTheme.typography.labelLarge)
                val (elapsed, confidence) = active.timing(reading)
                val taskTitle = active.details.taskId?.let { id ->
                    tasks.firstOrNull { it.id == id }?.details?.title
                }
                Text(active.details.title, style = MaterialTheme.typography.headlineSmall)
                taskTitle?.let { Text("Task: $it") }
                Text("Category: ${active.details.category}")
                Text("Elapsed ${durationText(elapsed)}")
                active.details.plannedMinutes?.let { planned ->
                    val difference = planned * 60_000L - elapsed
                    Text(if (difference >= 0) "Remaining ${durationText(difference)}"
                        else "Overtime ${durationText(-difference)}")
                }
                Text("Timing confidence: ${confidence.name}")
                if (accepted != null) {
                    val relation = resolveActionRelationship(active.details.taskId, accepted.next.taskId, true)
                    Text("Owner-endorsed plan: ${accepted.next.title}" + if (state.stale) " (stale)" else "")
                    if (relation != ActionRelationship.None) Text(relation.label, style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy, onClick = { activity.stop(active) }) { Text("Stop and save") }
                    OutlinedButton(enabled = !busy, onClick = { activity.manual(active) }) { Text("Edit/correct") }
                }
            }
            TextButton(onClick = { planning.route.value = "recovery" }) { Text("I'm losing direction") }
        }
    }
}

@Composable
private fun TabletSchedulePanel(
    planning: PlanningViewModel,
    state: CommandCenterState,
    zone: ZoneId,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Schedule", style = MaterialTheme.typography.titleLarge)
            val revision = state.revision
            val plan = state.plan
            if (revision != null && plan != null) {
                StatusIndicator(if (revision.state == "Accepted") StatusKind.Accepted else StatusKind.Proposed)
                Text(
                    if (revision.state == "Accepted") DecisionRole.OwnerEndorsed.label
                    else DecisionRole.Suggestion.label,
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(plan.next.title, style = MaterialTheme.typography.titleMedium)
                Text("${plan.next.window.start.localText(zone)} – ${plan.next.window.end.localText(zone)}")
                plan.deadline?.let { Text("Deadline: ${it.localText(zone)}") }
                plan.blocks.take(8).forEach { block ->
                    Text("${block.window.start.localText(zone)} · ${block.title}")
                }
            } else {
                EmptyState("No saved plan", "Recalculate in Daily Plan.")
            }
            TextButton(onClick = { planning.route.value = "plan" }) { Text("Open timeline") }
        }
    }
}

@Composable
private fun TabletIntelligencePanel(
    state: CommandCenterState,
    zone: ZoneId,
    planning: PlanningViewModel,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Operational intelligence", style = MaterialTheme.typography.titleLarge)
            val plan = state.plan
            if (plan != null) {
                Text(plan.next.title, style = MaterialTheme.typography.titleMedium)
                Text(plan.next.reason)
                plan.deadline?.let { Text("Deadline: ${it.localText(zone)}") }
                Text("Available: ${plan.available} minutes")
                plan.issues.take(3).forEach { WarningNotice("${it.task}: ${it.reason}") }
            }
            if (state.summary.overdue.isNotEmpty()) {
                StatusIndicator(StatusKind.Overdue)
                state.summary.overdue.take(3).forEach { Text(it.details.title) }
            }
            MetricDisplay("Recorded today", durationText(state.recordedMs), Modifier.fillMaxWidth())
            MetricDisplay("Recreation", "${durationText(state.recreationUsedMs)} used",
                Modifier.fillMaxWidth())
            TextButton(onClick = { planning.route.value = "plan" }) { Text("View recommendation") }
        }
    }
}

@Composable
internal fun DedicatedDashboard(
    tasks: List<Task>,
    records: List<ActivityRecord>,
    activity: ActivityViewModel,
    planning: PlanningViewModel,
    accountability: AccountabilityViewModel,
    supervision: SupervisionViewModel,
    zone: ZoneId,
    preferences: DashboardPreferences,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    BackHandler(onBack = onExit)
    val reading by activity.reading.collectAsStateWithLifecycle()
    val revisions by planning.revisions.collectAsStateWithLifecycle()
    val settings by planning.settings.collectAsStateWithLifecycle()
    val active = records.firstOrNull { it.active }
    val state = deriveCommandCenterState(tasks, records, revisions, settings?.paused == true,
        settings?.recreationMinutes ?: 45, Instant.ofEpochMilli(reading.wall), zone)

    DisposableEffect(preferences.keepAwake) {
        val window = (context as? Activity)?.window
        val observer = LifecycleEventObserver { _, event ->
            if (preferences.keepAwake) {
                if (event == Lifecycle.Event.ON_RESUME) {
                    window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else if (event == Lifecycle.Event.ON_PAUSE) {
                    window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (preferences.keepAwake && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        LazyColumn(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Text("Dedicated dashboard", style = MaterialTheme.typography.titleLarge)
            }
            item {
                AccountabilitySummary(accountability, zone, Instant.ofEpochMilli(reading.wall),
                    preferences.simplifyPrivacy, dedicated = true)
            }
            item {
                SupervisionPanel(supervision, zone, preferences.simplifyPrivacy, dedicated = true)
            }
            item {
                val roleLabel = when {
                    active != null -> DecisionRole.CurrentAction.label
                    state.revision?.state == "Accepted" -> DecisionRole.OwnerEndorsed.label
                    state.revision?.state == "Proposed" -> DecisionRole.Suggestion.label
                    else -> DecisionRole.Unknown.label
                }
                Text(roleLabel, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                val title = dedicatedObjectiveTitle(
                    preferences.simplifyPrivacy,
                    active?.details?.title,
                    state.plan?.next?.title,
                )
                Text(title, style = MaterialTheme.typography.displaySmall,
                    textAlign = TextAlign.Center)
            }
            item {
                if (active != null) {
                    val (elapsed, confidence) = active.timing(reading)
                    val remaining = active.details.plannedMinutes?.let {
                        it * 60_000L - elapsed
                    }
                    Text(durationText(elapsed), style = MaterialTheme.typography.displayLarge,
                        textAlign = TextAlign.Center)
                    remaining?.let {
                        Text(if (it >= 0) "${durationText(it)} remaining"
                            else "${durationText(-it)} overtime",
                            style = MaterialTheme.typography.headlineMedium)
                    }
                    Text("Timing: ${confidence.name}")
                } else {
                    Text("No live timer", style = MaterialTheme.typography.displaySmall)
                }
            }
            item {
                val plan = state.plan
                if (plan != null) {
                    val nextTitle = if (preferences.simplifyPrivacy) "Recommended objective" else plan.next.title
                    Text("Next: $nextTitle",
                        style = MaterialTheme.typography.headlineSmall)
                    if (!preferences.simplifyPrivacy) {
                        plan.deadline?.let { Text("Deadline: ${it.localText(zone)}") }
                        plan.issues.take(2).forEach { Text("${it.task}: ${it.reason}") }
                    }
                }
                Text("Planning assistance: ${if (state.paused) "Paused" else "Available"}")
                Text("Local time: ${java.time.format.DateTimeFormatter.ofPattern(
                    if (preferences.clock == ClockPresentation.TwelveHour) "h:mm a" else "HH:mm"
                ).format(Instant.ofEpochMilli(reading.wall).atZone(zone))}")
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (active != null) {
                        Button(onClick = { activity.stop(active) }) { Text("Stop and save") }
                    } else {
                        OutlinedButton(onClick = { activity.start() }) { Text("Start activity") }
                    }
                    OutlinedButton(onClick = onExit) { Text("Exit dashboard") }
                }
            }
        }
    }
}
