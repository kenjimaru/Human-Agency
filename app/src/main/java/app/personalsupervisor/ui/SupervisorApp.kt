package app.personalsupervisor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.personalsupervisor.data.DataExportResult
import app.personalsupervisor.data.SyncExportResult
import app.personalsupervisor.data.SyncImportResult
import app.personalsupervisor.data.SyncSnapshotValidationResult
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalsupervisor.domain.Task
import app.personalsupervisor.domain.ActivityRecord
import app.personalsupervisor.domain.allocationBetween
import app.personalsupervisor.domain.defaultCategories
import app.personalsupervisor.domain.TaskSort
import app.personalsupervisor.domain.TaskStatus
import app.personalsupervisor.domain.forDisplay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private data class RouteTransitionKey(
    val activityEditorRequestId: String?,
    val activityHistory: Boolean,
    val planningRoute: String?,
    val editing: String?,
    val destination: AppDestination,
    val dedicatedMode: Boolean,
)

private enum class AppDestination(val label: String) {
    CommandCenter("Command Center"),
    DailyPlan("Daily Plan"),
    Tasks("Tasks"),
    Habits("Habits"),
    Maintenance("Maintenance"),
    Settings("Settings"),
}

@Composable
internal fun SupervisorApp(viewModel: DashboardViewModel, activity: ActivityViewModel,
    planning: PlanningViewModel, accountability: AccountabilityViewModel, supervision: SupervisionViewModel,
    analytics: AnalyticsViewModel, strategic: StrategicMissionViewModel? = null,
    operational: OperationalViewModel? = null) {
    val planningRoute by planning.route.collectAsStateWithLifecycle()
    val records by activity.records.collectAsStateWithLifecycle()
    val activityReady by activity.recordsReady.collectAsStateWithLifecycle()
    val aliases by activity.aliases.collectAsStateWithLifecycle()
    val activityEditor by activity.editor.collectAsStateWithLifecycle()
    val activityHistory by activity.history.collectAsStateWithLifecycle()
    val categories = (defaultCategories.map { name -> aliases.firstOrNull { it.original == name }?.label ?: name } +
        records.map { it.details.category } + aliases.map { it.label }).distinct()
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val editor by viewModel.editor.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val taskReadError by viewModel.taskReadError.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val zone = ZoneId.systemDefault()
    val revisionsForStale by planning.revisions.collectAsStateWithLifecycle()
    val planningSettings by planning.settings.collectAsStateWithLifecycle()
    val decisionMetadata by planning.decisionMetadata.collectAsStateWithLifecycle()
    val today = now.atZone(zone).toLocalDate()
    androidx.compose.runtime.LaunchedEffect(tasks, revisionsForStale, planningSettings, decisionMetadata, records, today, zone) {
        planning.qualifyStale(tasks, zone)
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    val sleepViewModel = androidx.compose.runtime.remember(context) {
        SleepViewModel((context.applicationContext as app.personalsupervisor.platform.SupervisorApplication).sleep)
    }
    val habitsViewModel = androidx.compose.runtime.remember(context) {
        HabitsViewModel((context.applicationContext as app.personalsupervisor.platform.SupervisorApplication).habits)
    }
    val aiViewModel = androidx.compose.runtime.remember(context) {
        val supApp = context.applicationContext as app.personalsupervisor.platform.SupervisorApplication
        AiHomeViewModel(
            supApp.aiAssistant,
            supApp.supabaseSync,
            app.personalsupervisor.ai.SharedPrefsAiChatStore(supApp),
        )
    }
    var privateMode by rememberSaveable { mutableStateOf(readDashboardPreferences(context).simplifyPrivacy) }
    val themeMode = rememberThemeMode()
    val themePack = rememberThemePack()
    var dedicatedMode by rememberSaveable { mutableStateOf(false) }
    var destination by rememberSaveable { mutableStateOf(AppDestination.CommandCenter) }
    var reviewOrigin by rememberSaveable { mutableStateOf<String?>(null) }
    var reviewFromDedicated by rememberSaveable { mutableStateOf(false) }
    fun openReview(origin: String?) {
        reviewOrigin = origin
        reviewFromDedicated = dedicatedMode
        dedicatedMode = false
        planning.route.value = "after-action-review"
    }

    fun navigate(next: AppDestination) {
        accountability.closeDialog()
        destination = next
        activity.history.value = false
        activity.editor.value = null
        planning.route.value = null
        viewModel.closeEditor()
    }

    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as
        app.personalsupervisor.platform.SupervisorApplication
    val notificationTarget by app.notificationTarget.collectAsStateWithLifecycle()
    val supervisionTarget by app.supervisionTarget.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(notificationTarget) {
        notificationTarget?.let { target ->
            dedicatedMode = false
            navigate(AppDestination.CommandCenter)
            planning.route.value = "accountability"
            accountability.selection.value = target.commitment
            accountability.selectedCheckpoint.value = target.checkpoint
            accountability.dialog.value = when {
                target.report -> "report"
                target.checkpoint != null -> "checkpoint"
                else -> null
            }
            app.notificationTarget.value = null
        }
    }
    androidx.compose.runtime.LaunchedEffect(supervisionTarget) {
        supervisionTarget?.let { id ->
            dedicatedMode = false
            navigate(AppDestination.CommandCenter)
            supervision.select(zone, id)
            app.supervisionTarget.value = null
        }
    }
    val presentationState = rememberSaveableStateHolder()
    SupervisorTheme(themeMode.value, themePack.value) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val layout = adaptiveLayout(maxWidth.value)
            val content = Modifier.widthIn(max = if (layout == AdaptiveLayout.Expanded) 1120.dp else 720.dp)
                .fillMaxWidth().padding(horizontal = 16.dp)
            val singleColumnContent = Modifier.readingWidth().padding(horizontal = 16.dp)
            val contentHost: @Composable (Modifier) -> Unit = { hostModifier ->
                presentationState.SaveableStateProvider("presentation") {
                Box(hostModifier, contentAlignment = Alignment.TopCenter) {
                    val loaded = tasks
                    val editing = editor
                    val preferences = readDashboardPreferences(context).copy(simplifyPrivacy = privateMode)
                    val home: @Composable (Boolean) -> Unit = { dedicated ->
                        AdaptiveCommandCenter(content, layout, loaded.orEmpty(), records, now, zone, busy,
                            viewModel, activity, planning, accountability, supervision,
                            strategic = strategic, operational = operational,
                            onDedicatedChange = { dedicatedMode = it }, preferences = preferences,
                            tasksLoading = loaded == null && taskReadError == null,
                            tasksError = taskReadError,
                            activityReady = activityReady, onAfterActionReview = { openReview(null) },
                            onMaintenance = { planning.route.value = "maintenance" },
                            habitsVm = habitsViewModel,
                            onHabits = { navigate(AppDestination.Habits) },
                            dedicated = dedicated)
                    }
                    val currentActivityEditor = activityEditor
                    val routeKey = RouteTransitionKey(
                        activityEditorRequestId = currentActivityEditor?.requestId,
                        activityHistory = activityHistory,
                        planningRoute = planningRoute,
                        editing = editing?.takeIf { loaded != null },
                        destination = destination,
                        dedicatedMode = dedicatedMode,
                    )
                    AnimatedContent(
                        targetState = routeKey,
                        transitionSpec = {
                            fadeIn(tween(220, easing = FastOutSlowInEasing)) togetherWith
                                fadeOut(tween(220, easing = FastOutSlowInEasing))
                        },
                        label = "route_transition",
                    ) { key ->
                        when {
                            key.activityEditorRequestId != null && currentActivityEditor != null -> {
                                if (privateMode && (currentActivityEditor.record != null || currentActivityEditor.task != null)) {
                                    PrivateEditorRoute(singleColumnContent) { activity.editor.value = null }
                                } else {
                                    ActivityForm(singleColumnContent, activity, currentActivityEditor,
                                        if (privateMode) emptyList() else loaded.orEmpty(),
                                        if (privateMode) defaultCategories else categories, zone,
                                        simplifyPrivacy = privateMode)
                                }
                            }
                            key.activityHistory -> {
                                val commitments by accountability.commitments.collectAsStateWithLifecycle()
                                ActivityHistory(
                                    singleColumnContent,
                                    activity,
                                    records,
                                    loaded.orEmpty(),
                                    categories,
                                    zone,
                                    commitments = commitments,
                                    simplifyPrivacy = privateMode,
                                    layout = layout,
                                )
                            }
                            key.planningRoute == "notification-settings" -> ReminderSettings(singleColumnContent,
                                close = { planning.route.value = null },
                                editPolicy = { planning.route.value = "accountability-policy" })
                            key.planningRoute == "analytics" -> AnalyticsScreen(singleColumnContent, analytics, layout, zone,
                                privateMode,
                                onAfterActionReview = { openReview("analytics") },
                                close = { planning.route.value = null })
                            key.planningRoute == "sleep" -> SleepScreen(
                                modifier = singleColumnContent,
                                vm = sleepViewModel,
                                now = now,
                                zone = zone,
                                clock = preferences.clock,
                                simplifyPrivacy = privateMode,
                                close = { planning.route.value = null },
                            )
                            key.planningRoute == "after-action-review" -> AfterActionReviewScreen(
                                modifier = singleColumnContent,
                                tasks = loaded.orEmpty(),
                                records = records,
                                planning = planning,
                                accountability = accountability,
                                strategic = strategic,
                                operational = operational,
                                now = now,
                                zone = zone,
                                simplifyPrivacy = privateMode,
                                onOpenPlan = {
                                    planning.route.value = null
                                    navigate(AppDestination.DailyPlan)
                                },
                                onOpenDecisionOptions = { planning.route.value = "decision-support" },
                                onOpenPolicy = { planning.route.value = "accountability-policy" },
                                close = {
                                    planning.route.value = reviewOrigin
                                    dedicatedMode = reviewFromDedicated
                                },
                            )
                            key.planningRoute == "maintenance" -> Column(singleColumnContent) {
                                ScreenTopBar(onBack = { planning.route.value = null })
                                MaintenanceScreen(Modifier.fillMaxWidth(), operational, now, zone, privateMode)
                            }
                            key.planningRoute in setOf("decision-support") -> DecisionSupportScreen(
                                modifier = singleColumnContent,
                                tasks = loaded.orEmpty(),
                                records = records,
                                planning = planning,
                                accountability = accountability,
                                activity = activity,
                                strategic = strategic,
                                operational = operational,
                                now = now,
                                zone = zone,
                                layout = layout,
                                simplifyPrivacy = privateMode,
                                close = { planning.route.value = null },
                                decisionInputsReady = loaded != null && taskReadError == null && activityReady,
                                openMaintenance = key.planningRoute == "maintenance",
                            )
                            key.planningRoute != null -> PlanningContent(singleColumnContent, planning, activity, loaded.orEmpty(),
                                zone, checkNotNull(key.planningRoute), categories, accountability, privateMode,
                                tasksAvailable = loaded != null && taskReadError == null)
                            key.editing != null && loaded != null -> {
                                BackHandler { if (!busy) viewModel.closeEditor() }
                                val task = loaded.firstOrNull { it.id == key.editing }
                                if (privateMode && task != null) {
                                    PrivateEditorRoute(singleColumnContent, viewModel::closeEditor)
                                } else if (key.editing.isEmpty() || task != null) {
                                    TaskEditor(singleColumnContent, task, zone, busy, viewModel::closeEditor, viewModel::save)
                                } else {
                                    TextButton(onClick = viewModel::closeEditor) { Text("Task unavailable. Return to dashboard") }
                                }
                            }
                            key.destination == AppDestination.DailyPlan -> TodayTimelineScreen(
                                modifier = singleColumnContent,
                                records = records,
                                tasks = loaded.orEmpty(),
                                habitsVm = habitsViewModel,
                                sleepVm = sleepViewModel,
                                operationalVm = operational,
                                today = today,
                                zone = zone,
                                simplifyPrivacy = privateMode,
                                onOpenHistory = { activity.history.value = true },
                                onOpenSleep = { planning.route.value = "sleep" },
                                onOpenMaintenance = { navigate(AppDestination.Maintenance) },
                            )
                            key.destination == AppDestination.Tasks -> if (loaded == null) {
                                Text(if (error == null) "Loading tasks…" else "Tasks unavailable")
                            } else {
                                TaskListContent(singleColumnContent, loaded, now, zone, busy, viewModel, activity, records, planning, privateMode)
                            }
                            key.destination == AppDestination.Habits ->
                                HabitsScreen(singleColumnContent, habitsViewModel, today, privateMode)
                            key.destination == AppDestination.Maintenance ->
                                MaintenanceScreen(singleColumnContent, operational, now, zone, privateMode)
                            key.destination == AppDestination.Settings ->
                                V2SettingsScreen(
                                    modifier = singleColumnContent,
                                    aiVm = aiViewModel,
                                    themeMode = themeMode,
                                    themePack = themePack,
                                    onPrivacyChange = { privateMode = it },
                                    close = { navigate(AppDestination.CommandCenter) },
                                )
                            else -> AiHomeScreen(
                                modifier = singleColumnContent,
                                aiVm = aiViewModel,
                                habitsVm = habitsViewModel,
                                sleepVm = sleepViewModel,
                                activityVm = activity,
                                strategicVm = strategic,
                                records = records,
                                today = today,
                                zone = zone,
                                simplifyPrivacy = privateMode,
                                onOpenHabits = { navigate(AppDestination.Habits) },
                                onOpenMaintenance = { navigate(AppDestination.Maintenance) },
                                onOpenSleep = { planning.route.value = "sleep" },
                                onOpenTasks = { navigate(AppDestination.Tasks) },
                                onOpenHistory = { activity.history.value = true },
                                onOpenToday = { navigate(AppDestination.DailyPlan) },
                                onOpenSettings = { navigate(AppDestination.Settings) },
                            )
                        }
                    }
                }
            }

            }

            BackHandler(
                enabled = activityEditor != null ||
                    activityHistory ||
                    planningRoute != null ||
                    editor != null ||
                    destination != AppDestination.CommandCenter ||
                    dedicatedMode,
            ) {
                when {
                    activityEditor != null -> activity.editor.value = null
                    activityHistory -> activity.history.value = false
                    planningRoute == "after-action-review" -> {
                        planning.route.value = reviewOrigin
                        dedicatedMode = reviewFromDedicated
                    }
                    planningRoute != null -> planning.route.value = null
                    editor != null -> if (!busy) viewModel.closeEditor()
                    destination != AppDestination.CommandCenter -> navigate(AppDestination.CommandCenter)
                    dedicatedMode -> dedicatedMode = false
                }
            }

            val showTopLevelNav = activityEditor == null &&
                !activityHistory &&
                planningRoute == null &&
                editor == null &&
                !dedicatedMode

            Scaffold(
                bottomBar = {
                    if (showTopLevelNav && layout == AdaptiveLayout.Compact) {
                        V2BottomNavigationBar(destination, ::navigate)
                    }
                },
            ) { insets ->
                if (showTopLevelNav && layout != AdaptiveLayout.Compact) {
                    Row(Modifier.fillMaxSize().padding(insets)) {
                        V2NavigationRail(destination, ::navigate)
                        contentHost(Modifier.weight(1f).fillMaxSize())
                    }
                } else {
                    contentHost(Modifier.fillMaxSize().padding(insets))
                }
            }
        }
        ActivityMessages(activity, privateMode)
        PlanningError(planning, privateMode)
        if (!dedicatedMode) AccountabilityError(accountability, privateMode)
        error?.let { message ->
            AlertDialog(
                onDismissRequest = viewModel::dismissError,
                title = { Text("Task storage") },
                text = { Text(privateLabel(privateMode, message, "Task operation unavailable.")) },
                confirmButton = { TextButton(onClick = viewModel::dismissError) { Text("OK") } },
            )
        }
    }
}

@Composable
private fun PrivateEditorRoute(modifier: Modifier, close: () -> Unit) {
    BackHandler(onBack = close)
    Column(modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PrivateEditorNotice()
        TextButton(onClick = close) { Text("Back") }
    }
}

@Composable
private fun TaskListContent(
    modifier: Modifier,
    tasks: List<Task>,
    now: Instant,
    zone: ZoneId,
    busy: Boolean,
    viewModel: DashboardViewModel,
    activity: ActivityViewModel,
    records: List<ActivityRecord>,
    planning: PlanningViewModel,
    simplifyPrivacy: Boolean,
) {
    var filter by rememberSaveable { mutableStateOf<TaskStatus?>(null) }
    var sort by rememberSaveable { mutableStateOf(TaskSort.Deadline) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val visible = tasks.forDisplay(filter, sort)
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Heading("Tasks")
                Button(onClick = { viewModel.openEditor() }, enabled = !busy) { Text("New task") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Options(filter?.label ?: "All statuses", listOf(null) + TaskStatus.entries,
                        { it?.label ?: "All statuses" }, { filter = it }, Modifier.weight(1f))
                    Options("Sort by ${sort.label}", TaskSort.entries, { it.label },
                        { sort = it }, Modifier.weight(1f))
                }
            }
        }
        if (visible.isEmpty()) {
            item {
                EmptyState(
                    "No matching tasks",
                    if (tasks.isEmpty()) "Create a task to begin." else "Try another status filter.",
                )
            }
        }
        items(visible, key = { it.id }) { task ->
            val worked = records.filter { it.details.taskId == task.id }
                .allocationBetween(Long.MIN_VALUE, Long.MAX_VALUE).values.sum()
            TaskCard(task, now, zone, busy, viewModel, { deleteId = task.id },
                { activity.start(task) }, worked, { planning.openTask(task) }, simplifyPrivacy)
        }
        item { Box(Modifier.padding(bottom = 16.dp)) }
    }
    tasks.firstOrNull { it.id == deleteId }?.let { task ->
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text("Delete task?") },
            text = { Text("“${privateLabel(simplifyPrivacy, task.details.title, "Private task")}” and its history will be permanently deleted.") },
            dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Keep task") } },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    viewModel.delete(task.id)
                    deleteId = null
                }) { Text("Delete task") }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsContent(
    modifier: Modifier,
    themeMode: androidx.compose.runtime.MutableState<ThemeMode>,
    onAccountability: () -> Unit,
    onNotifications: () -> Unit,
    onAnalytics: () -> Unit,
    onPrivacyChange: (Boolean) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val preferences = readDashboardPreferences(context)
    var dedicated by rememberSaveable { mutableStateOf(preferences.dedicatedEnabled) }
    var keepAwake by rememberSaveable { mutableStateOf(preferences.keepAwake) }
    var privacy by rememberSaveable { mutableStateOf(preferences.simplifyPrivacy) }
    var metrics by rememberSaveable { mutableStateOf(preferences.showMetrics) }
    var density by rememberSaveable { mutableStateOf(preferences.density) }
    var clock by rememberSaveable { mutableStateOf(preferences.clock) }
    val supervisorApp = context.applicationContext as app.personalsupervisor.platform.SupervisorApplication
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var showExportConfirm by rememberSaveable { mutableStateOf(false) }
    var exportStatus by rememberSaveable { mutableStateOf<String?>(null) }
    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) {
            exportStatus = "Export cancelled. No file was written."
        } else {
            exportStatus = "Exporting snapshot…"
            scope.launch {
                when (val result = supervisorApp.dataExport.exportToUri(uri, ZoneId.systemDefault())) {
                    is DataExportResult.Success ->
                        exportStatus = "Exported ${result.bytesWritten} bytes (UTF-8 JSON, schema 12)."
                    DataExportResult.Cancelled ->
                        exportStatus = "Export cancelled."
                    is DataExportResult.Failed ->
                        exportStatus = "Export failed: ${result.reason}"
                }
            }
        }
    }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Heading("Settings")

        SettingsGroupCard("Privacy & Display") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Switch(
                    checked = privacy,
                    onCheckedChange = {
                        privacy = it
                        onPrivacyChange(it)
                        saveDashboardPreference(context, "dashboard_privacy", it)
                    },
                    modifier = Modifier.semantics {
                        contentDescription = "Simplify task titles and sensitive details"
                    },
                )
                Text("Simplify task titles and sensitive details")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Switch(checked = metrics, onCheckedChange = {
                    metrics = it
                    saveDashboardPreference(context, "dashboard_metrics", it)
                })
                Text("Show daily metrics")
            }
            Text("Density: ${density.label}", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DashboardDensity.entries.forEach { option ->
                    FilterChip(
                        selected = density == option,
                        onClick = {
                            density = option
                            saveDashboardPreference(context, "dashboard_density", option.name)
                        },
                        label = { Text(option.label) },
                    )
                }
            }
            Text("Clock: ${clock.label}", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ClockPresentation.entries.forEach { option ->
                    FilterChip(
                        selected = clock == option,
                        onClick = {
                            clock = option
                            saveDashboardPreference(context, "dashboard_clock", option.name)
                        },
                        label = { Text(option.label) },
                    )
                }
            }
            Text("Appearance", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = themeMode.value == mode,
                        onClick = { themeMode.value = mode },
                        label = { Text(mode.label) },
                    )
                }
            }
            Text(
                "Theme preference is stored on this device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsGroupCard("Assistance & Notifications") {
            SettingsActionRow("Accountability policy", onClick = onAccountability)
            SettingsActionRow("Accountability notifications", onClick = onNotifications)
            SettingsActionRow("Accountability analytics", onClick = onAnalytics, showDivider = false)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Switch(checked = dedicated, onCheckedChange = {
                    dedicated = it
                    saveDashboardPreference(context, "dashboard_enabled", it)
                })
                Text("Enable dedicated dashboard mode")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Switch(checked = keepAwake, onCheckedChange = {
                    keepAwake = it
                    saveDashboardPreference(context, "dashboard_keep_awake", it)
                })
                Text("Keep screen awake while dashboard is visible")
            }
            Text(
                "Disabled by default. Uses only the active window and is released on exit.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsGroupCard("Data & Local Export") {
            Text("Local data export (FR-10)", style = MaterialTheme.typography.titleMedium)
            androidx.compose.material3.OutlinedButton(onClick = { showExportConfirm = true }) {
                Text("Export local data (JSON)")
            }
            exportStatus?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            var syncStatus by rememberSaveable { mutableStateOf<String?>(null) }
            var pendingSyncImport by androidx.compose.runtime.remember {
                mutableStateOf<SyncSnapshotValidationResult.Valid?>(null)
            }
            val syncExportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
            ) { uri ->
                if (uri == null) {
                    syncStatus = "Sync export cancelled. No file was written."
                } else {
                    syncStatus = "Exporting sync snapshot…"
                    scope.launch {
                        syncStatus = when (val result = supervisorApp.syncSnapshot.exportToUri(context, uri)) {
                            is SyncExportResult.Success ->
                                "Exported sync snapshot: ${result.summary.totalRecords} records (${result.bytesWritten} bytes)."
                            SyncExportResult.Cancelled ->
                                "Sync export cancelled."
                            is SyncExportResult.Failed ->
                                "Sync export failed: ${result.reason}"
                        }
                    }
                }
            }
            val syncImportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri == null) {
                    syncStatus = "Sync import cancelled. Local data unchanged."
                } else {
                    syncStatus = "Validating sync snapshot…"
                    scope.launch {
                        when (val result = supervisorApp.syncSnapshot.readAndValidateUri(context, uri)) {
                            is SyncSnapshotValidationResult.Valid -> {
                                pendingSyncImport = result
                                syncStatus = null
                            }
                            is SyncSnapshotValidationResult.Invalid -> {
                                syncStatus = "Sync snapshot rejected: ${result.reason}"
                            }
                        }
                    }
                }
            }
            SettingsActionRow(
                "Export sync snapshot",
                onClick = { syncExportLauncher.launch("human-agency-sync-${java.time.LocalDate.now()}.json") },
            )
            SettingsActionRow(
                "Import sync snapshot (overwrite)",
                onClick = { syncImportLauncher.launch(arrayOf("application/json", "*/*")) },
                showDivider = false,
            )
            syncStatus?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            pendingSyncImport?.let { valid ->
                val s = valid.summary
                val tasksCount = s.tableCounts["tasks"] ?: 0
                val plansCount = s.tableCounts["plan_revisions"] ?: 0
                val commitmentsCount = s.tableCounts["commitments"] ?: 0
                val activitiesCount = s.tableCounts["activities"] ?: 0
                val missionsCount = s.tableCounts["daily_missions"] ?: 0
                val rulesCount = s.tableCounts["recurrence_rules"] ?: 0
                AlertDialog(
                    onDismissRequest = { pendingSyncImport = null },
                    title = { Text("Replace local data with sync snapshot?") },
                    text = {
                        Text(
                            "Source device: ${s.sourceDevice}\n" +
                                "Exported (UTC): ${s.exportedAtUtc}\n" +
                                "Total records: ${s.totalRecords} " +
                                "(tasks: $tasksCount, plans: $plansCount, commitments: $commitmentsCount, " +
                                "activities: $activitiesCount, missions: $missionsCount, rules: $rulesCount).\n\n" +
                                "Warning: All existing local records on this device will be replaced atomically. " +
                                "This action cannot be undone.",
                        )
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            pendingSyncImport = null
                            syncStatus = "Sync import cancelled. Local data unchanged."
                        }) { Text("Cancel") }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            val chosen = valid.snapshot
                            pendingSyncImport = null
                            syncStatus = "Importing sync snapshot…"
                            scope.launch {
                                syncStatus = when (val res = supervisorApp.syncSnapshot.importSnapshotOverwrite(chosen)) {
                                    is SyncImportResult.Success ->
                                        "Imported ${res.summary.totalRecords} records from ${res.summary.sourceDevice}."
                                    is SyncImportResult.Failed ->
                                        "Sync import failed: ${res.reason}"
                                }
                            }
                        }) { Text("Replace local data") }
                    },
                )
            }
        }

        SettingsGroupCard("App & Build Info") {
            val pkgInfo = androidx.compose.runtime.remember(context) {
                runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
            }
            Text(
                "${androidx.compose.ui.res.stringResource(app.personalsupervisor.R.string.app_name)} · " +
                    context.packageName,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Version ${pkgInfo?.versionName ?: "0.5.0"} (${pkgInfo?.longVersionCode ?: 5L}) · " +
                    "Room schema 12 · Offline-first local records",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (showExportConfirm) {
            AlertDialog(
                onDismissRequest = { showExportConfirm = false },
                title = { Text("Export unredacted local data?") },
                text = {
                    Text(
                        "Exports a human-readable UTF-8 JSON snapshot (schema 10) of your local tasks, plans, " +
                            "commitments, activities, missions, recurrence rules, and preferences. " +
                            "The file may contain private text even if Privacy Mode is enabled, and the chosen " +
                            "storage provider controls external copies. Device IDs and transient notification tokens are excluded.",
                    )
                },
                dismissButton = {
                    TextButton(onClick = { showExportConfirm = false }) { Text("Cancel") }
                },
                confirmButton = {
                    TextButton(onClick = {
                        showExportConfirm = false
                        exportLauncher.launch("supervisor-export-${java.time.LocalDate.now()}.json")
                    }) { Text("Choose file") }
                },
            )
        }
    }
}

private fun AppDestination.icon() = when (this) {
    AppDestination.CommandCenter -> AppIcons.CommandCenter
    AppDestination.DailyPlan -> AppIcons.DailyPlan
    AppDestination.Tasks -> AppIcons.Tasks
    AppDestination.Habits -> AppIcons.Habits
    AppDestination.Maintenance -> AppIcons.Maintenance
    AppDestination.Settings -> AppIcons.Settings
}

@Composable
private fun PrimaryNavigation(
    destination: AppDestination,
    layout: AdaptiveLayout,
    onNavigate: (AppDestination) -> Unit,
) {
    val items = AppDestination.entries
    val labels = items.associateWith { it.label }
    val navBarColors = NavigationBarItemDefaults.colors(
        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
        selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.onSurface,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val navRailColors = NavigationRailItemDefaults.colors(
        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
        selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.onSurface,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (layout == AdaptiveLayout.Compact) {
        NavigationBar {
            items.forEach { item ->
                NavigationBarItem(
                    selected = destination == item,
                    onClick = { onNavigate(item) },
                    icon = { Icon(item.icon(), contentDescription = item.label) },
                    label = { Text(labels.getValue(item), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    colors = navBarColors,
                )
            }
        }
    } else {
        NavigationRail {
            items.forEach { item ->
                NavigationRailItem(
                    selected = destination == item,
                    onClick = { onNavigate(item) },
                    icon = { Icon(item.icon(), contentDescription = item.label) },
                    label = {
                        Text(
                            item.label,
                            maxLines = 2,
                            softWrap = true,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    },
                    colors = navRailColors,
                )
            }
        }
    }
}

@Composable
private fun V2BottomNavigationBar(
    destination: AppDestination,
    onNavigate: (AppDestination) -> Unit,
) {
    val tabs = listOf(
        Triple(AppDestination.CommandCenter, "Home", AppIcons.CommandCenter),
        Triple(AppDestination.Tasks, "Tasks", AppIcons.Tasks),
        Triple(AppDestination.Habits, "Habits", AppIcons.Habits),
        Triple(AppDestination.Maintenance, "Chores", AppIcons.Maintenance),
        Triple(AppDestination.DailyPlan, "Today", AppIcons.Timeline),
    )
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
    ) {
        tabs.forEach { (dest, label, icon) ->
            NavigationBarItem(
                selected = destination == dest,
                onClick = { onNavigate(dest) },
                icon = { Icon(icon, contentDescription = label) },
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}

@Composable
private fun V2NavigationRail(
    destination: AppDestination,
    onNavigate: (AppDestination) -> Unit,
) {
    val tabs = listOf(
        Triple(AppDestination.CommandCenter, "Home", AppIcons.CommandCenter),
        Triple(AppDestination.Tasks, "Tasks", AppIcons.Tasks),
        Triple(AppDestination.Habits, "Habits", AppIcons.Habits),
        Triple(AppDestination.Maintenance, "Chores", AppIcons.Maintenance),
        Triple(AppDestination.DailyPlan, "Today", AppIcons.Timeline),
        Triple(AppDestination.Settings, "Settings", AppIcons.Settings),
    )
    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        tabs.forEach { (dest, label, icon) ->
            NavigationRailItem(
                selected = destination == dest,
                onClick = { onNavigate(dest) },
                icon = { Icon(icon, contentDescription = label) },
                label = {
                    Text(
                        label,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}

@Composable
private fun TaskCard(
    task: Task,
    now: Instant,
    zone: ZoneId,
    busy: Boolean,
    viewModel: DashboardViewModel,
    onDelete: () -> Unit,
    onStart: () -> Unit,
    worked: Long,
    onPlan: () -> Unit,
    simplifyPrivacy: Boolean,
) {
    val details = task.details
    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                privateLabel(simplifyPrivacy, details.title, "Private task"),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Options(
                task.status.label,
                TaskStatus.entries,
                { it.label },
                { viewModel.setStatus(task.id, it) },
                enabled = !busy,
            )
        }
        if (!simplifyPrivacy) {
            details.description?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val metaParts = buildList {
            if (!simplifyPrivacy) details.category?.let { add(it) }
            add("Importance ${details.importance}/10")
            details.estimatedMinutes?.let { add("${it}m est") }
            if (worked > 0) add("Tracked ${durationText(worked)}")
        }
        Text(
            metaParts.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        details.deadline?.let {
            Text(
                "Deadline: ${it.localText(zone)}",
                style = MaterialTheme.typography.bodySmall,
                color = if (task.isOverdue(now)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (task.status == TaskStatus.Completed) {
            task.completedAt?.let { finished ->
                Text(
                    "Finished: ${finished.localText(zone)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onStart) { Text("Start timer") }
            TextButton(onClick = onPlan) { Text("Plan") }
            TextButton(enabled = !busy, onClick = { viewModel.openEditor(task.id) }) { Text("Edit") }
            TextButton(enabled = !busy, onClick = onDelete) { Text("Delete") }
        }
    }
}

@Composable
internal fun Heading(text: String) {
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
}

@Composable
internal fun <T> Options(
    current: String,
    choices: List<T>,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled) { Text(current) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { option ->
                DropdownMenuItem(text = { Text(label(option)) }, onClick = {
                    expanded = false
                    onSelect(option)
                })
            }
        }
    }
}

internal fun Instant.localText(zone: ZoneId): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .format(atZone(zone))

private val TaskStatus.label: String
    get() = if (this == TaskStatus.InProgress) "In progress" else name

private val TaskSort.label: String
    get() = name.lowercase()
