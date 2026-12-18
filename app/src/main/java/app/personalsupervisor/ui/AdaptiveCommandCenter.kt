package app.personalsupervisor.ui

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalsupervisor.data.StoredPlan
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

@Composable
internal fun HomeIntent(
    snapshot: IntegratedCommandCenterSnapshot,
    simplifyPrivacy: Boolean,
    missionKnown: Boolean,
    acceptedPlan: StoredPlan?,
    planFinding: String?,
) {
    val intent = snapshot.whatMatters
    intent.todayMission?.let {
        Text("Mission: ${privateLabel(simplifyPrivacy, it.intention, "Private daily mission")} (${it.status.name})")
        if (!simplifyPrivacy) it.completionCriterion?.let { criterion -> Text("Criterion: $criterion") }
    } ?: Text(if (missionKnown) "No daily mission selected" else "Mission status unavailable")
    if (intent.missionLinkWarning) Text("Mission links need review.")
    if (intent.endorsedDecisionSource == "Owner-endorsed commitment") {
        intent.endorsedDecisionTitle?.let { Text("Owner-endorsed commitment: ${privateLabel(simplifyPrivacy, it, "Private commitment")}") }
    }
    acceptedPlan?.let {
        Text("Owner-endorsed plan: ${privateLabel(simplifyPrivacy, it.next.title, "Private decision")}")
        planFinding?.let { finding -> Text(finding, style = MaterialTheme.typography.bodyMedium) }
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
    preferences: DashboardPreferences = readDashboardPreferences(LocalContext.current),
    tasksLoading: Boolean = false,
    tasksError: String? = null,
    activityReady: Boolean = true,
    onAfterActionReview: () -> Unit = { planning.route.value = "after-action-review" },
    onMaintenance: () -> Unit = { planning.route.value = "maintenance" },
    habitsVm: HabitsViewModel? = null,
    onHabits: () -> Unit = {},
    dedicated: Boolean = false,
) {
    val settings by planning.settings.collectAsStateWithLifecycle()
    val revisions by planning.revisions.collectAsStateWithLifecycle()
    val metadata by planning.decisionMetadata.collectAsStateWithLifecycle()
    val commitments by accountability.commitments.collectAsStateWithLifecycle()
    val objectives = strategic?.objectives?.collectAsStateWithLifecycle()?.value.orEmpty()
    val missions = strategic?.missions?.collectAsStateWithLifecycle()?.value
    val occurrences = operational?.occurrences?.collectAsStateWithLifecycle()?.value
    val contexts = operational?.activityContexts?.collectAsStateWithLifecycle()?.value.orEmpty()
    val active = records.firstOrNull { it.active }
    val today = now.atZone(zone).toLocalDate()
    val accepted = acceptedPlanForHome(revisions, today)
    val proposed = currentPlanRevision(revisions, today, "Proposed")
    val windowState = remember(tasks, records, revisions, settings, now, zone) {
        deriveCommandCenterState(tasks, records, revisions, settings?.paused == true,
            settings?.recreationMinutes ?: 0, now, zone)
    }
    val acceptedPlan = windowState.plan.takeIf { windowState.revision == accepted }
    val proposedPlan = remember(proposed) { proposed?.plan() }
    val staleIds by planning.staleIds.collectAsStateWithLifecycle()
    val stale = isStaleAcceptedPlan(accepted, today, today.atStartOfDay(zone).toInstant()) ||
        staleIds?.contains(accepted?.id) == true
    val privateMode = preferences.simplifyPrivacy
    val snapshot = remember(now, zone, tasks, tasksLoading, tasksError, metadata, settings, records, accepted,
        acceptedPlan, proposedPlan, stale, commitments, objectives, missions, occurrences, contexts) {
        deriveIntegratedCommandCenterSnapshot(
            now = now, zone = zone, tasksLoading = tasksLoading, tasksError = tasksError,
            tasks = tasks, metadata = metadata.orEmpty(), settings = settings ?: PlanningSettings(),
            records = records, active = active, acceptedPlanTitle = acceptedPlan?.next?.title,
            acceptedPlanTaskId = acceptedPlan?.next?.taskId, acceptedPlanStale = stale,
            proposedPlanTitle = proposedPlan?.next?.title, commitments = commitments, objectives = objectives,
            missions = missions.orEmpty(), occurrences = occurrences.orEmpty(), activityContexts = contexts,
        )
    }

    val execution: @Composable () -> Unit = {
        SectionHeading(if (dedicated) "Dedicated dashboard" else "Command Center", today.toString())
        val planFinding = when {
            stale -> "Accepted plan is stale · review before relying on it"
            staleIds == null -> "Accepted plan freshness unknown"
            acceptedPlan?.next?.window?.end?.isAfter(now) == false -> "Accepted plan window ended"
            else -> null
        }
        SurfaceCard {
            HomeIntent(snapshot, privateMode, missions != null, acceptedPlan, planFinding)
            snapshot.whereAmI.actionRelationship.takeIf { active != null && it != ActionRelationship.None }?.let {
                Text(it.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        HomeTimer(active, activityReady, activity, privateMode, dedicated, zone, preferences.clock)
        if (!dedicated && habitsVm != null) {
            TodayHabitsCard(
                vm = habitsVm,
                today = today,
                simplifyPrivacy = privateMode,
                onOpenHabits = onHabits,
            )
        }
    }
    val choices: @Composable () -> Unit = {
        SurfaceCard {
            SectionHeading("Next decision")
            when {
                snapshot.dataState is CommandCenterDataState.Error -> Text("Tasks unavailable")
                snapshot.dataState is CommandCenterDataState.Loading -> Text("Loading tasks…")
                settings == null || metadata == null || !activityReady -> Text("Planning inputs unavailable or still loading")
                !snapshot.whereAmI.assistancePaused && !snapshot.whereAmI.insideProtectedPeriod &&
                    snapshot.whatNext.competingDeadlineWarning != null -> Text("Competing deadlines need review")
                !snapshot.whereAmI.assistancePaused && !snapshot.whereAmI.insideProtectedPeriod &&
                    snapshot.whatNext.feasibleOptions.isEmpty() ->
                    Text(snapshot.whatNext.neutralGuidance ?: "No feasible option right now")
            }
            if (settings != null && snapshot.whereAmI.insideProtectedPeriod) {
                Text("Protected rest or commitment is active", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (settings != null && snapshot.whereAmI.assistancePaused) {
                Text("Planning assistance is paused", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HomeLinks(
                onDecision = { planning.route.value = "decision-support" },
                onReview = onAfterActionReview,
                onRecovery = { planning.route.value = "recovery" },
                onPlan = { planning.route.value = "plan" },
                onTask = { viewModel.openEditor() },
                onSleep = { planning.route.value = "sleep" },
                onMaintenance = onMaintenance,
                onActivityHistory = { activity.history.value = true },
                onDedicated = if (preferences.dedicatedEnabled && !dedicated) ({ onDedicatedChange(true) }) else null,
                busy = busy,
            )
        }
    }
    var moreToolsExpanded by rememberSaveable(layout) { mutableStateOf(layout != AdaptiveLayout.Compact) }
    val contextPanel: @Composable () -> Unit = {
        Column(
            Modifier.animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextButton(
                onClick = { moreToolsExpanded = !moreToolsExpanded },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp, vertical = 4.dp),
            ) {
                Text(if (moreToolsExpanded) "Hide more tools & supervision" else "More tools & supervision")
            }
            if (moreToolsExpanded) {
            if (settings != null && metadata != null && activityReady && snapshot.dataState == CommandCenterDataState.Ready &&
                !snapshot.whereAmI.assistancePaused) {
                SurfaceCard {
                    SectionHeading("Resources")
                    Text("${snapshot.resources.availableMinutes} min available · Capacity: " +
                        (snapshot.resources.knownCapacity?.let { "$it/10" } ?: "Unknown"))
                    Text(
                        "Recreation: ${snapshot.resources.recreationRecordedMinutes} / ${snapshot.resources.recreationBudgetMinutes} min recorded",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            SurfaceCard {
                SectionHeading("What changed")
                if (activityReady) Text("Recorded today: ${durationText(windowState.recordedMs)}", style = MaterialTheme.typography.bodyLarge.tabular())
                if (activityReady && snapshot.dataState == CommandCenterDataState.Ready && occurrences != null) {
                    Text(
                        "Recorded outcomes today: ${snapshot.whatChanged.affirmativeOccurrenceOutcomes} maintenance · " +
                            "${snapshot.whatChanged.affirmativeCommitmentOutcomes} commitment",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text("Today's outcome evidence is unavailable or still loading.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (snapshot.whatChanged.hasDeletedHistory) Text("Historical deletion recorded; coverage is partial.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FlushActionLink("Accountability analytics", onClick = { planning.route.value = "analytics" })
                    FlushActionLink("Sleep logs", onClick = { planning.route.value = "sleep" })
                }
            }
            SurfaceCard {
                SectionHeading("Protect and maintain")
                Text(
                    if (occurrences == null) "Maintenance information unavailable or still loading" else
                        "${snapshot.protectAndMaintain.openDueOccurrenceCount} open recurring responsibilities",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlushActionLink("Review maintenance", onClick = onMaintenance)
            }
            AccountabilitySummary(accountability, zone, now, privateMode, dedicated = dedicated, records = records,
                showAuthority = false) { planning.route.value = "accountability" }
            SupervisionPanel(supervision, zone, privateMode, dedicated = dedicated) { id ->
                accountability.selection.value = id
                planning.route.value = "accountability"
            }
            }
        }
    }
    val schedule: @Composable () -> Unit = {
        SurfaceCard {
            HomeSchedule(acceptedPlan ?: proposedPlan, acceptedPlan != null, zone, privateMode)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FlushActionLink("Open timeline", onClick = {
                    planning.selection.value = (accepted ?: proposed)?.id
                    planning.route.value = "plan"
                })
                if (acceptedPlan != null && proposedPlan != null) {
                    FlushActionLink("Review newer proposal", onClick = {
                        planning.selection.value = proposed?.id
                        planning.route.value = "plan"
                    })
                }
            }
        }
    }
    if (layout == AdaptiveLayout.Compact || dedicated) {
        LazyColumn(modifier.testTag("command-center"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { execution() } }
            item { choices() }
            item { schedule() }
            item { contextPanel() }
        }
    } else {
        Row(modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LazyColumn(Modifier.weight(1.15f).fillMaxHeight().testTag("command-center"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { execution() } }
                item { choices() }
            }
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { schedule() }
                if (layout == AdaptiveLayout.Medium) item { contextPanel() }
            }
            if (layout == AdaptiveLayout.Expanded) {
                LazyColumn(Modifier.weight(0.9f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item { contextPanel() }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeLinks(
    onDecision: () -> Unit, onReview: () -> Unit, onRecovery: () -> Unit, onPlan: () -> Unit,
    onTask: () -> Unit, onSleep: () -> Unit, onMaintenance: () -> Unit, onActivityHistory: () -> Unit,
    onDedicated: (() -> Unit)?, busy: Boolean,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onDecision) { Text("Mission & options") }
        TextButton(onClick = onSleep) { Text("Sleep logs") }
        TextButton(onClick = onMaintenance) { Text("Maintenance") }
        TextButton(onClick = onActivityHistory) { Text("Activity history") }
        TextButton(onClick = onRecovery) { Text("I'm losing direction") }
        TextButton(onClick = onPlan) { Text("Daily plan") }
        TextButton(enabled = !busy, onClick = onTask) { Text("Create task") }
        TextButton(onClick = onReview) { Text("After-action review") }
        onDedicated?.let { TextButton(onClick = it) { Text("Enter dedicated dashboard") } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeTimer(
    active: ActivityRecord?, activityReady: Boolean, activity: ActivityViewModel,
    privateMode: Boolean, dedicated: Boolean, zone: ZoneId, clock: ClockPresentation,
) {
    val busy by activity.busy.collectAsStateWithLifecycle()
    HeroCard(modifier = Modifier.animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))) {
        AnimatedContent(
            targetState = active?.id,
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
            label = "HomeTimerState",
        ) { activeId ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (activeId == null || active == null) {
                    Text(if (activityReady) "No active timer" else "Timer status unavailable", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = activityReady && !busy, onClick = { activity.start() }) {
                            Icon(AppIcons.Play, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Start an activity")
                        }
                        TextButton(enabled = !busy, onClick = { activity.manual() }) { Text("Log activity") }
                    }
                } else {
                    val reading by activity.reading.collectAsStateWithLifecycle()
                    val (elapsed, confidence) = active.timing(reading)
                    val pulse = rememberInfiniteTransition(label = "TimerPulse")
                    val dotAlpha by pulse.animateFloat(
                        initialValue = 0.45f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                        label = "TimerDotAlpha",
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier.size(8.dp).alpha(dotAlpha).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                        SectionHeading(DecisionRole.CurrentAction.label)
                    }
                    Text(privateLabel(privateMode, active.details.title, "Private activity"),
                        style = if (dedicated) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleLarge)
                    Text("Category: ${privateLabel(privateMode, active.details.category, "Private category")}",
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f))
                    val elapsedStyle = (if (dedicated) MaterialTheme.typography.displayLarge else MaterialTheme.typography.displayMedium).tabular()
                    Text(
                        buildAnnotatedString {
                            withStyle(
                                MaterialTheme.typography.labelMedium.copy(
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                                ).toSpanStyle(),
                            ) {
                                append("Elapsed\n")
                            }
                            withStyle(elapsedStyle.toSpanStyle()) {
                                append(durationText(elapsed))
                            }
                        },
                        lineHeight = elapsedStyle.lineHeight,
                    )
                    active.details.plannedMinutes?.let {
                        val remaining = it * 60_000L - elapsed
                        Text(
                            if (remaining >= 0) "Remaining ${durationText(remaining)}" else "Overtime ${durationText(-remaining)}",
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                        )
                    }
                    Text(
                        confidence.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !busy, onClick = { activity.stop(active) }) {
                            Icon(AppIcons.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Stop and save")
                        }
                        TimerDiscardAction(activity, active, busy)
                        TextButton(enabled = !busy, onClick = { activity.manual(active) }) { Text("Edit/correct") }
                        TextButton(enabled = !busy, onClick = { activity.manual() }) { Text("Log activity") }
                    }
                }
                if (dedicated) {
                    val reading by activity.reading.collectAsStateWithLifecycle()
                    val pattern = if (clock == ClockPresentation.TwelveHour) "h:mm a" else "HH:mm"
                    Text(
                        "Local time: " + java.time.format.DateTimeFormatter.ofPattern(pattern)
                            .format(Instant.ofEpochMilli(reading.wall).atZone(zone)),
                        style = MaterialTheme.typography.bodyMedium.tabular(),
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeSchedule(plan: StoredPlan?, accepted: Boolean, zone: ZoneId, privateMode: Boolean) {
    SectionHeading("Schedule")
    if (plan == null) {
        Text("No saved schedule available")
        return
    }
    if (!accepted) Text("Suggested schedule")
    if (plan.issues.isNotEmpty()) Text("Schedule conflicts need review")
    plan.blocks.take(8).forEach { block ->
        val label = privateLabel(privateMode, block.title, block.kind.name)
        Text("${block.window.start.localText(zone)} · $label")
    }
}

@Composable
internal fun DedicatedDashboard(preferences: DashboardPreferences, onExit: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    BackHandler(onBack = onExit)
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


    Column(Modifier.fillMaxSize()) {
        OutlinedButton(onClick = onExit, modifier = Modifier.padding(horizontal = 16.dp)) { Text("Exit dashboard") }
        Box(Modifier.weight(1f)) { content() }
    }
}
