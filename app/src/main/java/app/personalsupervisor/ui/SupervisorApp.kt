package app.personalsupervisor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.graphics.Color
import app.personalsupervisor.data.DataExportResult
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalsupervisor.R
import app.personalsupervisor.domain.Task
import app.personalsupervisor.domain.ActivityRecord
import app.personalsupervisor.domain.allocationBetween
import app.personalsupervisor.domain.defaultCategories
import app.personalsupervisor.domain.TaskSort
import app.personalsupervisor.domain.TaskStatus
import app.personalsupervisor.domain.TaskSummary
import app.personalsupervisor.domain.forDisplay
import app.personalsupervisor.domain.summarize
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private enum class AppDestination(val label: String) {
    CommandCenter("Command Center"),
    DailyPlan("Daily Plan"),
    Tasks("Tasks"),
    ActivityHistory("Activity History"),
    Settings("Settings"),
}

@Composable
internal fun SupervisorApp(viewModel: DashboardViewModel, activity: ActivityViewModel,
    planning: PlanningViewModel, accountability: AccountabilityViewModel, supervision: SupervisionViewModel,
    analytics: AnalyticsViewModel, strategic: StrategicMissionViewModel? = null,
    operational: OperationalViewModel? = null) {
    val planningRoute by planning.route.collectAsStateWithLifecycle()
    val records by activity.records.collectAsStateWithLifecycle()
    val aliases by activity.aliases.collectAsStateWithLifecycle()
    val activityEditor by activity.editor.collectAsStateWithLifecycle()
    val activityHistory by activity.history.collectAsStateWithLifecycle()
    val categories = (defaultCategories.map { name -> aliases.firstOrNull { it.original == name }?.label ?: name } +
        records.map { it.details.category } + aliases.map { it.label }).distinct()
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val editor by viewModel.editor.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val zone = ZoneId.systemDefault()
    val revisionsForStale by planning.revisions.collectAsStateWithLifecycle()
    val staleTasks = tasks
    androidx.compose.runtime.LaunchedEffect(staleTasks, revisionsForStale) {
        if (staleTasks != null) planning.qualifyStale(staleTasks, zone)
    }

    val themeMode = rememberThemeMode()
    var dedicatedMode by rememberSaveable { mutableStateOf(false) }
    var destination by rememberSaveable { mutableStateOf(AppDestination.CommandCenter) }
    fun navigate(next: AppDestination) {
        accountability.closeDialog()
        destination = next
        activity.history.value = next == AppDestination.ActivityHistory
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
    SupervisorTheme(themeMode.value) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val layout = adaptiveLayout(maxWidth.value)
            val content = Modifier.widthIn(max = if (layout == AdaptiveLayout.Expanded) 1120.dp else 720.dp)
                .fillMaxWidth().padding(horizontal = 16.dp)
            val contentHost: @Composable (Modifier) -> Unit = { hostModifier ->
                presentationState.SaveableStateProvider("presentation") {
                Box(hostModifier, contentAlignment = Alignment.TopCenter) {
                    val loaded = tasks
                    val editing = editor
                    when {
                        dedicatedMode -> DedicatedDashboard(
                            loaded.orEmpty(), records, activity, planning, accountability, supervision, zone,
                            readDashboardPreferences(androidx.compose.ui.platform.LocalContext.current),
                            onExit = { dedicatedMode = false },
                        )
                        activityEditor != null -> ActivityForm(content, activity, checkNotNull(activityEditor),
                            loaded.orEmpty(), categories, zone)
                        activityHistory -> {
                            val commitments by accountability.commitments.collectAsStateWithLifecycle()
                            ActivityHistory(
                                content,
                                activity,
                                records,
                                loaded.orEmpty(),
                                categories,
                                zone,
                                commitments = commitments,
                                simplifyPrivacy = readDashboardPreferences(
                                    androidx.compose.ui.platform.LocalContext.current,
                                ).simplifyPrivacy,
                                layout = layout,
                            )
                        }
                        planningRoute == "notification-settings" -> ReminderSettings(content,
                            close = { planning.route.value = null },
                            editPolicy = { planning.route.value = "accountability-policy" })
                        planningRoute == "analytics" -> AnalyticsScreen(content, analytics, layout, zone,
                            readDashboardPreferences(androidx.compose.ui.platform.LocalContext.current).simplifyPrivacy,
                            onAfterActionReview = { planning.route.value = "after-action-review" },
                            close = { planning.route.value = null })
                        planningRoute == "after-action-review" -> AfterActionReviewScreen(
                            modifier = content,
                            tasks = loaded.orEmpty(),
                            records = records,
                            planning = planning,
                            accountability = accountability,
                            strategic = strategic,
                            operational = operational,
                            now = now,
                            zone = zone,
                            simplifyPrivacy = readDashboardPreferences(
                                androidx.compose.ui.platform.LocalContext.current,
                            ).simplifyPrivacy,
                            onOpenPlan = {
                                planning.route.value = null
                                navigate(AppDestination.DailyPlan)
                            },
                            onOpenDecisionOptions = { planning.route.value = "decision-support" },
                            onOpenPolicy = { planning.route.value = "accountability-policy" },
                            close = { planning.route.value = "analytics" },
                        )
                        planningRoute == "decision-support" -> DecisionSupportScreen(
                            modifier = content,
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
                            simplifyPrivacy = readDashboardPreferences(
                                androidx.compose.ui.platform.LocalContext.current,
                            ).simplifyPrivacy,
                            close = { planning.route.value = null },
                        )
                        planningRoute != null -> PlanningContent(content, planning, activity, loaded.orEmpty(),
                            zone, checkNotNull(planningRoute), categories, accountability)
                        editing != null && loaded != null -> {
                            BackHandler { if (!busy) viewModel.closeEditor() }
                            val task = loaded.firstOrNull { it.id == editing }
                            if (editing.isEmpty() || task != null) {
                                TaskEditor(content, task, zone, busy, viewModel::closeEditor, viewModel::save)
                            } else {
                                TextButton(onClick = viewModel::closeEditor) { Text("Task unavailable. Return to dashboard") }
                            }
                        }
                        loaded == null -> Text(
                            if (error == null) "Loading tasks…" else "Tasks unavailable",
                            modifier = Modifier.padding(24.dp),
                        )
                        destination == AppDestination.DailyPlan ->
                            PlanningContent(content, planning, activity, loaded.orEmpty(), zone, "plan", categories,
                                accountability)
                        destination == AppDestination.Tasks ->
                            TaskListContent(content, loaded, now, zone, busy, viewModel, activity, records, planning)
                        destination == AppDestination.Settings ->
                            SettingsContent(content, themeMode,
                                onAccountability = { planning.route.value = "accountability-policy" },
                                onNotifications = { planning.route.value = "notification-settings" },
                                onAnalytics = { planning.route.value = "analytics" })
                        else -> AdaptiveCommandCenter(content, layout, loaded, records, now, zone, busy,
                            viewModel, activity, planning, accountability, supervision,
                            strategic = strategic, operational = operational,
                            onDedicatedChange = { dedicatedMode = it })
                    }
                }
            }

            }

            BackHandler(enabled = destination != AppDestination.CommandCenter && activityEditor == null &&
                editor == null && planningRoute == null) {
                navigate(AppDestination.CommandCenter)
            }

            if (dedicatedMode) {
                Scaffold { insets -> contentHost(Modifier.fillMaxSize().padding(insets)) }
            } else if (layout == AdaptiveLayout.Compact) {
                Scaffold(bottomBar = { PrimaryNavigation(destination, layout, ::navigate) }) { insets ->
                    contentHost(Modifier.fillMaxSize().padding(insets))
                }
            } else {
                Row(Modifier.fillMaxSize()) {
                    PrimaryNavigation(destination, layout, ::navigate)
                    Scaffold { insets -> contentHost(Modifier.weight(1f).fillMaxSize().padding(insets)) }
                }
            }
        }
        ActivityMessages(activity)
        PlanningError(planning)
        if (!dedicatedMode) AccountabilityError(accountability)
        error?.let { message ->
            AlertDialog(
                onDismissRequest = viewModel::dismissError,
                title = { Text("Task storage") },
                text = { Text(message) },
                confirmButton = { TextButton(onClick = viewModel::dismissError) { Text("OK") } },
            )
        }
    }
}

@Composable
private fun Dashboard(
    modifier: Modifier,
    tasks: List<Task>,
    now: Instant,
    zone: ZoneId,
    busy: Boolean,
    viewModel: DashboardViewModel,
    activity: ActivityViewModel,
    records: List<ActivityRecord>,
    planning: PlanningViewModel,
) {
    var filter by rememberSaveable { mutableStateOf<TaskStatus?>(null) }
    var sort by rememberSaveable { mutableStateOf(TaskSort.Deadline) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val visible = tasks.forDisplay(filter, sort)
    val summary = tasks.summarize(now, zone)
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.labelLarge)
                Heading("Dashboard")
                Button(onClick = { viewModel.openEditor() }, enabled = !busy) { Text("New task") }
            }
        }
        item { PlanDashboard(planning, now.atZone(zone).toLocalDate()) }
        item { ActivityDashboard(activity, records, zone) }
        item { Summary(summary, zone) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Heading("Tasks")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Options(filter?.label ?: "All statuses", listOf(null) + TaskStatus.entries,
                        { it?.label ?: "All statuses" }, { filter = it }, Modifier.weight(1f))
                    Options("Sort by ${sort.label}", TaskSort.entries, { it.label },
                        { sort = it }, Modifier.weight(1f))
                }
            }
        }
        if (visible.isEmpty()) {
            item { Text(if (tasks.isEmpty()) "No tasks yet. Create a task to get started."
                else "No tasks match this status.") }
        }
        items(visible, key = { it.id }) { task ->
            val worked = records.filter { it.details.taskId == task.id }
                .allocationBetween(Long.MIN_VALUE, Long.MAX_VALUE).values.sum()
            TaskCard(task, now, zone, busy, viewModel, { deleteId = task.id },
                { activity.start(task) }, worked, { planning.openTask(task) })
        }
        item { Box(Modifier.padding(bottom = 16.dp)) }
    }
    tasks.firstOrNull { it.id == deleteId }?.let { task ->
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text("Delete task?") },
            text = { Text("“${task.details.title}” and its history will be permanently deleted.") },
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
                { activity.start(task) }, worked, { planning.openTask(task) })
        }
        item { Box(Modifier.padding(bottom = 16.dp)) }
    }
    tasks.firstOrNull { it.id == deleteId }?.let { task ->
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text("Delete task?") },
            text = { Text("“${task.details.title}” and its history will be permanently deleted.") },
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

@Composable
private fun SettingsContent(
    modifier: Modifier,
    themeMode: androidx.compose.runtime.MutableState<ThemeMode>,
    onAccountability: () -> Unit,
    onNotifications: () -> Unit,
    onAnalytics: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val preferences = readDashboardPreferences(context)
    var dedicated by rememberSaveable { mutableStateOf(preferences.dedicatedEnabled) }
    var keepAwake by rememberSaveable { mutableStateOf(preferences.keepAwake) }
    var privacy by rememberSaveable { mutableStateOf(preferences.simplifyPrivacy) }
    var metrics by rememberSaveable { mutableStateOf(preferences.showMetrics) }
    var density by rememberSaveable { mutableStateOf(preferences.density) }
    var clock by rememberSaveable { mutableStateOf(preferences.clock) }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Heading("Settings")
        TextButton(onClick = onAccountability) { Text("Accountability policy") }
        TextButton(onClick = onNotifications) { Text("Accountability notifications") }
        TextButton(onClick = onAnalytics) { Text("Accountability analytics") }
        Text("Appearance", style = MaterialTheme.typography.titleMedium)
        ThemeMode.entries.forEach { mode ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.RadioButton(
                    selected = themeMode.value == mode,
                    onClick = { themeMode.value = mode },
                )
                Text(mode.label)
            }
        }
        Text("Theme preference is stored on this device.")
        SectionHeading("Dedicated dashboard")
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
        Text("Disabled by default. Uses only the active window and is released on exit.")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Switch(
                checked = privacy,
                onCheckedChange = {
                    privacy = it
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
        Options("Density: ${density.label}", DashboardDensity.entries, { it.label }, {
            density = it
            saveDashboardPreference(context, "dashboard_density", it.name)
        })
        Options("Clock: ${clock.label}", ClockPresentation.entries, { it.label }, {
            clock = it
            saveDashboardPreference(context, "dashboard_clock", it.name)
        })
        Text("Local data export (FR-10)", style = MaterialTheme.typography.titleMedium)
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
                            exportStatus = "Exported ${result.bytesWritten} bytes (UTF-8 JSON, schema 10)."
                        DataExportResult.Cancelled ->
                            exportStatus = "Export cancelled."
                        is DataExportResult.Failed ->
                            exportStatus = "Export failed: ${result.reason}"
                    }
                }
            }
        }
        androidx.compose.material3.OutlinedButton(onClick = { showExportConfirm = true }) {
            Text("Export local data (JSON)")
        }
        exportStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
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

@Composable
private fun PrimaryNavigation(
    destination: AppDestination,
    layout: AdaptiveLayout,
    onNavigate: (AppDestination) -> Unit,
) {
    val items = AppDestination.entries
    val labels = items.associateWith { it.label }
    if (layout == AdaptiveLayout.Compact) {
        NavigationBar {
            items.forEach { item ->
                NavigationBarItem(
                    selected = destination == item,
                    onClick = { onNavigate(item) },
                    icon = { Text(item.label.take(1), style = MaterialTheme.typography.labelLarge) },
                    label = { Text(labels.getValue(item), maxLines = 1) },
                )
            }
        }
    } else {
        NavigationRail {
            items.forEach { item ->
                NavigationRailItem(
                    selected = destination == item,
                    onClick = { onNavigate(item) },
                    icon = { Text(item.label.take(1), style = MaterialTheme.typography.titleMedium) },
                    label = { Text(item.label) },
                )
            }
        }
    }
}

@Composable
private fun Summary(summary: TaskSummary, zone: ZoneId) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeading("Task summary")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricDisplay("Pending", summary.pendingCount.toString(), Modifier.weight(1f))
                MetricDisplay("Completed today", summary.completedToday.toString(), Modifier.weight(1f))
            }
            DeadlinePreview("Overdue tasks", summary.overdue, zone)
            DeadlinePreview("Upcoming deadlines", summary.upcoming, zone)
        }
    }
}

@Composable
private fun DeadlinePreview(title: String, tasks: List<Task>, zone: ZoneId) {
    Text("$title (${tasks.size})", style = MaterialTheme.typography.titleSmall)
    tasks.take(3).forEach { task ->
        Text("${task.details.title} · ${task.details.deadline?.localText(zone)}",
            style = MaterialTheme.typography.bodyMedium)
    }
    if (tasks.size > 3) Text("+${tasks.size - 3} more in the task list")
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
) {
    val details = task.details
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(details.title, style = MaterialTheme.typography.titleMedium)
            details.description?.let { Text(it) }
            details.category?.let { Text("Category: $it") }
            Text("Importance: ${details.importance}/10")
            details.estimatedMinutes?.let { Text("Estimate: $it min") }
            details.deadline?.let {
                Text("Deadline: ${it.localText(zone)}")
            }
            if (worked > 0) Text("Recorded time ${durationText(worked)}")
            TextButton(onClick = onPlan) { Text("Task planning") }
            TextButton(onClick = onStart) { Text("Start activity for task") }
            val status = when {
                task.isOverdue(now) -> StatusKind.Overdue
                task.status == TaskStatus.Completed -> StatusKind.Completed
                task.status == TaskStatus.InProgress -> StatusKind.Active
                task.status == TaskStatus.Deferred -> StatusKind.Pending
                else -> StatusKind.Pending
            }
            StatusIndicator(status)
            Options(task.status.label, TaskStatus.entries, { it.label },
                { viewModel.setStatus(task.id, it) }, enabled = !busy)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !busy, onClick = { viewModel.openEditor(task.id) }) { Text("Edit") }
                TextButton(enabled = !busy, onClick = onDelete) { Text("Delete") }
            }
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
