package app.personalsupervisor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

private val lightColors = lightColorScheme(primary = Color(0xFF176352))
private val darkColors = darkColorScheme(primary = Color(0xFFA0D7BF))

@Composable
internal fun SupervisorApp(viewModel: DashboardViewModel, activity: ActivityViewModel, planning: PlanningViewModel) {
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

    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColors else lightColors) {
        Scaffold { insets ->
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
                val content = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp)
                val loaded = tasks
                val editing = editor
                when {
                    activityEditor != null -> ActivityForm(content, activity, checkNotNull(activityEditor),
                        loaded.orEmpty(), categories, zone)
                    activityHistory -> ActivityHistory(content, activity, records, loaded.orEmpty(), categories, zone)
                    planningRoute != null -> PlanningContent(content, planning, activity, loaded.orEmpty(),
                        zone, checkNotNull(planningRoute), categories)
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
                    else -> Dashboard(content, loaded, now, zone, busy, viewModel, activity, records, planning)
                }
            }
        }
        ActivityMessages(activity)
        PlanningError(planning)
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
private fun Summary(summary: TaskSummary, zone: ZoneId) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Pending tasks: ${summary.pendingCount}")
            Text("Completed today: ${summary.completedToday}")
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
            if (task.isOverdue(now)) Text("Overdue", color = MaterialTheme.colorScheme.error)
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
