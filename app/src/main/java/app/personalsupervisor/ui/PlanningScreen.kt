package app.personalsupervisor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.personalsupervisor.data.PlanRevision
import app.personalsupervisor.data.PlanningRepository
import app.personalsupervisor.data.RecoveryHistoryRepository
import app.personalsupervisor.data.plan
import app.personalsupervisor.domain.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import android.content.Context

@Composable
private fun TimelineSection(
    modifier: Modifier,
    vm: PlanningViewModel,
    activity: ActivityViewModel,
    tasks: List<Task>,
    zone: ZoneId,
) {
    var dateText by rememberSaveable { mutableStateOf(LocalDate.now(zone).toString()) }
    val date = remember(dateText) {
        runCatching { LocalDate.parse(dateText) }.getOrElse { LocalDate.now(zone) }
    }
    val today = LocalDate.now(zone)
    val revisions by vm.revisions.collectAsStateWithLifecycle()
    val reading by activity.reading.collectAsStateWithLifecycle()
    val rangeRecords by activity.timelineRecords.collectAsStateWithLifecycle()
    val selectedId by vm.selection.collectAsStateWithLifecycle()
    val staleIds by vm.staleIds.collectAsStateWithLifecycle()

    LaunchedEffect(date) { activity.selectTimelineDate(date, zone) }
    val dayRevisions = revisions.filter { it.date == date.toString() }
    val revision = revisions.firstOrNull { it.id == selectedId && it.date == date.toString() }
        ?: dayRevisions.firstOrNull { it.state == "Accepted" }
        ?: dayRevisions.firstOrNull { it.state == "Proposed" }
        ?: dayRevisions.firstOrNull()
    val timeline = remember(date, revision, rangeRecords, tasks) {
        buildDailyTimeline(date, zone, revision, rangeRecords, tasks, reading)
    }
    val qualifiedTimeline = timeline.copy(
        stale = timeline.stale || revision?.id?.let(staleIds::contains) == true,
    )

    Heading("Integrated daily timeline")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { dateText = date.minusDays(1).toString() }) { Text("Previous") }
        OutlinedButton(onClick = { dateText = today.toString() }) { Text("Today") }
        OutlinedButton(onClick = { dateText = date.plusDays(1).toString() }) { Text("Next") }
    }
    var dateError by rememberSaveable { mutableStateOf<String?>(null) }
    PlanField(dateText, {
        dateText = it
        dateError = runCatching { LocalDate.parse(it) }.exceptionOrNull()?.message
    }, "Date · YYYY-MM-DD")
    dateError?.let { Text(it, color = MaterialTheme.colorScheme.error) }

    if (dayRevisions.isNotEmpty()) {
        Options(
            revision?.let { "${it.state} · planner v${it.version}" } ?: "Historical revision",
            dayRevisions,
            { "${it.state} · planner v${it.version} · ${Instant.ofEpochMilli(it.evaluated).localText(zone)}" },
            { vm.selection.value = it.id },
        )
    } else {
        Text("No planning revisions are saved for this date.")
    }
    if (revision != null) {
        StatusIndicator(
            when (revision.state) {
                "Accepted" -> if (qualifiedTimeline.stale) StatusKind.Stale else StatusKind.Accepted
                "Completed" -> StatusKind.Completed
                "Proposed" -> StatusKind.Proposed
                "Superseded" -> StatusKind.Stale
                else -> StatusKind.Pending
            }
        )
        if (qualifiedTimeline.stale) Text("Accepted plan is stale for this date.")
    }

    if (date == today) {
        val active = rangeRecords.firstOrNull { it.active }
        if (active != null) {
            val (elapsed, confidence) = active.timing(reading)
            val remaining = active.details.plannedMinutes?.let { it * 60_000L - elapsed }
            WarningNotice(
                "Current time ${Instant.ofEpochMilli(reading.wall).localText(zone)} · " +
                    "${active.details.title} · elapsed ${durationText(elapsed)} · " +
                    (remaining?.let {
                        if (it >= 0) "${durationText(it)} remaining"
                        else "${durationText(-it)} overtime"
                    } ?: "No planned duration") +
                    " · ${confidence.name}",
            )
        } else {
            Text("Current time ${Instant.ofEpochMilli(reading.wall).localText(zone)}")
        }
    }

    TimelineSummaryCard(qualifiedTimeline.summary)

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val expanded = adaptiveLayout(maxWidth.value) == AdaptiveLayout.Expanded
        if (expanded) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TimelineTrack("Planned track", qualifiedTimeline.planned, zone, Modifier.weight(1f))
                TimelineTrack("Actual track", qualifiedTimeline.actual, zone, Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TimelineTrack("Planned track", qualifiedTimeline.planned, zone)
                TimelineTrack("Actual track", qualifiedTimeline.actual, zone)
            }
        }
    }
}

@Composable
private fun TimelineSummaryCard(summary: TimelineSummary) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Daily comparison", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricDisplay("Planned work", durationText(summary.plannedWorkingMs), Modifier.weight(1f))
                MetricDisplay("Recorded work", durationText(summary.actualWorkingMs), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricDisplay("Planned recreation", durationText(summary.plannedRecreationMs), Modifier.weight(1f))
                MetricDisplay("Actual recreation", durationText(summary.actualRecreationMs), Modifier.weight(1f))
            }
            Text("Completed planned objectives: ${summary.completedPlanned}")
            Text("Uncompleted planned objectives: ${summary.uncompletedPlanned}")
            Text("Total recorded: ${durationText(summary.recordedMs)}")
            Text("Unrecorded elapsed: ${durationText(summary.unrecordedMs)}")
            Text("Unrecorded time is missing from this view, not classified as wasted time.")
            Text("Measured: ${durationText(summary.measuredMs)} · " +
                "Estimated: ${durationText(summary.estimatedMs)} · " +
                "Uncertain: ${durationText(summary.uncertainMs)}")
        }
    }
}

@Composable
private fun TimelineTrack(
    title: String,
    events: List<TimelineEvent>,
    zone: ZoneId,
    modifier: Modifier = Modifier,
) {
    Card(modifier) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (events.isEmpty()) {
                EmptyState(
                    "No $title items",
                    if (title.startsWith("Actual")) "No records intersect this local day."
                    else "No planned blocks are available for this date.",
                )
            } else {
                events.forEach { event ->
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(event.start.localText(zone), style = MaterialTheme.typography.labelLarge)
                        Text(event.title, style = MaterialTheme.typography.titleSmall)
                        Text("${event.category ?: "Unclassified"} · ${event.status}")
                        Text(
                            "${durationText(event.end.toEpochMilli() - event.start.toEpochMilli())}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        event.taskTitle?.let { Text("Task: $it") }
                        event.method?.let { Text("Recording: $it") }
                        event.confidence?.let { Text("Confidence: ${it.name}") }
                        event.evaluation?.let { Text("Evaluation: $it") }
                        event.detail?.let { Text(it) }
                    }
                }
            }
        }
    }
}

internal class PlanningViewModel(
    private val repository: PlanningRepository,
    private val historyRepository: RecoveryHistoryRepository,
) : ViewModel() {
    val error = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)
    val settings = repository.settings.catch { error.value = "Could not load planning settings." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val revisions = repository.revisions.catch { error.value = "Could not load saved plans." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val route = MutableStateFlow<String?>(null)
    val taskForm = MutableStateFlow<Pair<Task, TaskPlanning>?>(null)
    val selection = MutableStateFlow<String?>(null)
    val staleIds = MutableStateFlow<Set<String>>(emptySet())
    fun qualifyStale(tasks: List<Task>, zone: ZoneId) = action {
        staleIds.value = repository.staleIds(zone, tasks)
    }
    val recoveryHistory = historyRepository.observe.catch { error.value = "Could not load recovery history." }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), emptyList())

    fun recordRecovery(
        id: String,
        reason: RecoveryReason,
        intervention: RecoveryIntervention,
        status: String,
    ) {
        viewModelScope.launch {
            historyRepository.record(
                id,
                System.currentTimeMillis(),
                reason.name,
                intervention.title,
                intervention.durationMinutes,
                intervention.strategy.name,
                status,
                intervention.taskId,
                intervention.activityId,
            )
        }
    }
    fun updateRecovery(id: String, status: String) = viewModelScope.launch {
        historyRepository.update(id, status)
    }
    fun markRecoveryStarted(id: String, delayMs: Long?) = viewModelScope.launch {
        historyRepository.markStarted(id, delayMs)
    }
    fun deleteRecoveryHistory() = viewModelScope.launch { historyRepository.deleteAll() }

    fun generate(tasks: List<Task>, zone: ZoneId, task: String? = null,
        earliest: Instant? = null, day: LocalDate? = null) = action {
        selection.value = repository.propose(zone, tasks, task, earliest, day).id
    }
    fun settings(value: PlanningSettings) = action { repository.save(value); route.value = "plan" }
    fun openTask(task: Task) = action {
        taskForm.value = task to (repository.metadata()[task.id] ?: TaskPlanning())
        route.value = "task"
    }
    fun metadata(task: Task, value: TaskPlanning) = action {
        repository.save(task.id, value)
        route.value = null
    }
    fun start(tasks: List<Task>, zone: ZoneId, task: Task, window: Window,
        openTimer: (Int) -> Unit) = action {
        openTimer(repository.validateStart(zone, tasks, task.id, window))
    }
    fun accept(id: String) = action { repository.accept(id) }
    fun complete(id: String) = action { repository.complete(id) }

    private fun action(block: suspend () -> Unit) {
        if (!busy.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (problem: IllegalArgumentException) {
                error.value = problem.message ?: "Check the planning inputs."
            } catch (problem: IllegalStateException) {
                error.value = problem.message ?: "Planning changes could not be saved."
            } catch (_: Exception) {
                error.value = "Planning changes could not be saved."
            } finally {
                busy.value = false
            }
        }
    }
}

@Composable
internal fun PlanDashboard(vm: PlanningViewModel, date: LocalDate) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val revisions by vm.revisions.collectAsStateWithLifecycle()
    val revision = revisions.firstOrNull { it.date == date.toString() && it.state == "Accepted" }
        ?: revisions.firstOrNull { it.date == date.toString() && it.state == "Proposed" }
    val plan = remember(revision) { revision?.plan() }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Next action", style = MaterialTheme.typography.titleLarge)
            when {
                settings?.paused == true -> Text("Planning assistance paused")
                revision != null && plan != null -> {
                    Text(plan.next.title)
                    Text(plan.next.reason, style = MaterialTheme.typography.bodyMedium)
                    Text("Saved ${revision.state.lowercase()} plan", style = MaterialTheme.typography.labelMedium)
                }
                else -> Text("Generate a proposal using your tasks and available time.")
            }
            TextButton(onClick = { vm.selection.value = revision?.id; vm.route.value = "plan" }) {
                Text("Daily planning")
            }
        }
    }
}

@Composable
internal fun PlanningContent(modifier: Modifier, vm: PlanningViewModel, activity: ActivityViewModel,
    tasks: List<Task>, zone: ZoneId, route: String, categories: List<String>,
    accountability: AccountabilityViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val revisions by vm.revisions.collectAsStateWithLifecycle()
    val selected by vm.selection.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val form by vm.taskForm.collectAsStateWithLifecycle()
    var requestedDay by rememberSaveable { mutableStateOf("") }
    var requestedStart by rememberSaveable { mutableStateOf("") }
    var localError by rememberSaveable { mutableStateOf<String?>(null) }
    val today = LocalDate.now(zone)
    val current = revisions.firstOrNull { it.id == selected }
        ?: revisions.firstOrNull { it.date == today.toString() && it.state in listOf("Accepted", "Proposed") }
    val plan = remember(current) { current?.plan() }
    BackHandler { if (!busy) vm.route.value = if (route == "settings") "plan" else null }
    Column(modifier.imePadding().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { vm.route.value = if (route == "settings") "plan" else null }) { Text("Back") }
        when (route) {
            "settings" -> settings?.let { PlanningPreferencesForm(it, busy, categories, vm::settings) }
            "recovery" -> RecoveryWorkflow(modifier, vm, activity, tasks, zone)
            "accountability" -> AccountabilityContent(modifier, accountability, tasks)
            "task" -> form?.let { (task, metadata) ->
                TaskPlanningForm(task, metadata, tasks, settings?.domains.orEmpty(), busy) {
                    vm.metadata(task, it)
                }
            }
            else -> {
                Heading("Daily plan")
                TextButton(onClick = { vm.route.value = "settings" }) { Text("Planning preferences") }
                TextButton(onClick = { vm.route.value = "accountability" }) { Text("Accountability commitments") }
                TimelineSection(modifier = Modifier, vm = vm, activity = activity, tasks = tasks, zone = zone)
                PlanField(requestedDay, { requestedDay = it }, "Plan date · YYYY-MM-DD (blank for today)")
                PlanField(requestedStart, { requestedStart = it }, "Start work after · HH:MM (optional)")
                fun recalculate(task: String? = null) {
                    try {
                        val day = requestedDay.trim().takeIf(String::isNotEmpty)?.let(LocalDate::parse) ?: today
                        require(day >= today) { "Choose today or a future date." }
                        val start = requestedStart.trim().takeIf(String::isNotEmpty)?.let(LocalTime::parse)
                            ?.let { day.atTime(it).atZone(zone).toInstant() }
                        vm.generate(tasks, zone, task, start, day)
                        localError = null
                    } catch (failure: Exception) {
                        localError = failure.message
                    }
                }
                Button(enabled = !busy && settings != null && settings?.paused == false,
                    onClick = { recalculate() }) { Text("Recalculate plan") }
                if (settings?.paused == true) Text("Planning is paused. Resume it in preferences.")
                localError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (revisions.isNotEmpty()) Options("Plan revisions", revisions,
                    { "${it.date} · ${it.state} · ${Instant.ofEpochMilli(it.evaluated).localText(zone)}" },
                    { vm.selection.value = it.id })
                if (current != null && plan != null) {
                    Text("${current.date} · ${current.state} · planner v${current.version}",
                        style = MaterialTheme.typography.titleMedium)
                    StatusIndicator(
                        when (current.state) {
                            "Accepted" -> StatusKind.Accepted
                            "Completed" -> StatusKind.Completed
                            "Stale" -> StatusKind.Stale
                            else -> StatusKind.Proposed
                        }
                    )
                    Text("${plan.available} min available · ${plan.recorded} min recorded · " +
                        "${plan.unrecorded} min unrecorded · ${plan.recreation} min recreation recorded")
                    plan.categoryMinutes.forEach { (category, minutes) -> Text("$category · $minutes min recorded") }
                    Heading(plan.next.title)
                    Text(plan.next.reason)
                    if (plan.next.window.minutes > 0) Text(
                        "${plan.next.window.start.localText(plan.zone)} → ${plan.next.window.end.localText(plan.zone)} " +
                            "· ${plan.next.window.minutes} min")
                    plan.checkpoint?.let { Text("Suggested progress check ${it.localText(plan.zone)}") }
                    plan.deadline?.let { Text("Deadline ${it.localText(plan.zone)}") }
                    val recommended = tasks.find { it.id == plan.next.taskId && it.isActive &&
                        it.status != TaskStatus.Deferred }
                    if (settings?.paused == false && current.state in listOf("Proposed", "Accepted")) {
                        if (current.state == "Proposed") {
                            Button(enabled = !busy, onClick = { vm.accept(current.id) }) {
                                Text("Accept recommendation and plan")
                            }
                        } else {
                            TextButton(enabled = !busy, onClick = { vm.complete(current.id) }) { Text("Mark plan completed") }
                        }
                        if (recommended != null && plan.next.kind == BlockKind.Work) {
                            TextButton(enabled = !busy, onClick = {
                                vm.start(tasks, zone, recommended, plan.next.window) { minutes ->
                                    activity.start(recommended, minutes)
                                    vm.route.value = null
                                }
                            }) { Text("Start recommended activity") }
                        }
                        val alternatives = plan.alternatives.filter { it.first != plan.next.taskId }
                            .filter { choice -> tasks.any { it.id == choice.first && it.isActive } }
                        if (alternatives.isNotEmpty()) Options("Choose an alternative", alternatives, { it.second },
                            { recalculate(it.first) }, enabled = !busy)
                    }
                    if (plan.uncertainty.isNotEmpty()) {
                        Text("Uncertainty", style = MaterialTheme.typography.titleMedium)
                        StatusIndicator(StatusKind.Uncertain)
                        plan.uncertainty.forEach { WarningNotice(it) }
                    }
                    if (plan.issues.isNotEmpty()) {
                        Text("Conflicts and unscheduled work", style = MaterialTheme.typography.titleMedium)
                        StatusIndicator(StatusKind.Conflict)
                        plan.issues.forEach { WarningNotice("${it.task} · ${it.reason}") }
                    }
                    Text("Schedule", style = MaterialTheme.typography.titleMedium)
                    plan.blocks.forEach { block ->
                        if (block.kind in listOf(BlockKind.Sleep, BlockKind.Commitment, BlockKind.Recovery)) {
                            StatusIndicator(StatusKind.Protected)
                        }
                        Text("${block.window.start.localText(plan.zone)} · ${block.title} · ${block.window.minutes} min")
                    }
                    if (plan.observedActivities.isNotEmpty()) {
                        Text("Recent plan versus recorded activity", style = MaterialTheme.typography.titleMedium)
                        plan.observedActivities.forEach { Text(it) }
                    }
                    Text("Recorded totals reflect the time this revision was generated. See Activity history for current records.")
                }
            }
        }
    }
}

@Composable
private fun AccountabilityContent(
    modifier: Modifier,
    vm: AccountabilityViewModel,
    tasks: List<Task>,
) {
    val commitments by vm.commitments.collectAsStateWithLifecycle()
    val policy by vm.policy.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var reportStatus by rememberSaveable { mutableStateOf(ProgressExecutionStatus.Progressing) }
    var remaining by rememberSaveable { mutableStateOf("") }
    var obstacle by rememberSaveable { mutableStateOf<ObstacleClassification?>(null) }
    var note by rememberSaveable { mutableStateOf("") }

    Column(modifier.padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Heading("Accountability commitments")
        Text("Assistance level: ${policy.level.name}")
        if (!policy.assistanceEnabled) StatusIndicator(StatusKind.Pending)

        Heading("Tasks")
        if (tasks.isEmpty()) Text("No tasks are available for a commitment.")
        tasks.filter { it.isActive }.take(10).forEach { task ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(task.details.title, style = MaterialTheme.typography.titleMedium)
                    task.details.deadline?.let { Text("Deadline: ${it.localText(ZoneId.systemDefault())}") }
                    OutlinedButton(enabled = !busy, onClick = { vm.propose(task) }) {
                        Text("Propose commitment")
                    }
                }
            }
        }

        Heading("Commitments")
        if (commitments.isEmpty()) Text("No commitments have been created.")
        commitments.forEach { commitment ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(commitment.objective, style = MaterialTheme.typography.titleMedium)
                    Text("Status: ${commitment.status.name}")
                    commitment.targetCompletion?.let {
                        Text("Target: ${it.localText(ZoneId.systemDefault())}")
                    }
                    if (commitment.status == CommitmentStatus.Proposed) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy, onClick = { vm.accept(commitment.id) }) { Text("Accept") }
                            TextButton(enabled = !busy, onClick = { vm.decline(commitment.id) }) { Text("Decline") }
                        }
                    }
                    if (commitment.status == CommitmentStatus.Accepted) {
                        Button(enabled = !busy, onClick = { vm.start(commitment.id) }) { Text("Start commitment") }
                    }
                    if (commitment.status == CommitmentStatus.InProgress) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy, onClick = { vm.complete(commitment.id) }) { Text("Complete") }
                            TextButton(enabled = !busy, onClick = { vm.defer(commitment.id) }) { Text("Defer") }
                        }
                    }
                    Options("Report status", ProgressExecutionStatus.entries, { it.name }, { reportStatus = it })
                    OutlinedTextField(remaining, { remaining = it },
                        label = { Text("Remaining minutes") }, modifier = Modifier.fillMaxWidth())
                    Options(obstacle?.name ?: "Obstacle: unspecified", listOf(null) + ObstacleClassification.entries,
                        { it?.name ?: "Obstacle: unspecified" }, { obstacle = it })
                    OutlinedTextField(note, { note = it },
                        label = { Text("Optional progress note") }, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(enabled = !busy, onClick = {
                        vm.report(commitment.id, reportStatus,
                            remaining.trim().toIntOrNull(), obstacle, note)
                        remaining = ""
                        note = ""
                    }) { Text("Submit progress report") }
                }
            }
        }
        TextButton(onClick = vm::deleteHistory) { Text("Delete accountability history") }
    }
}

@Composable
private fun RecoveryWorkflow(
    modifier: Modifier,
    vm: PlanningViewModel,
    activity: ActivityViewModel,
    tasks: List<Task>,
    zone: ZoneId,
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("personal_command_center", Context.MODE_PRIVATE)
    }
    var consent by rememberSaveable {
        mutableStateOf(prefs.getBoolean("recovery_history_consent", false))
    }
    var reason by rememberSaveable { mutableStateOf<RecoveryReason?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    var durationOverride by rememberSaveable { mutableStateOf<Int?>(null) }
    var currentInterventionId by rememberSaveable { mutableStateOf<String?>(null) }
    val revisions by vm.revisions.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val records by activity.records.collectAsStateWithLifecycle()
    val reading by activity.reading.collectAsStateWithLifecycle()
    val history by vm.recoveryHistory.collectAsStateWithLifecycle()
    val today = LocalDate.now(zone)
    val active = records.firstOrNull { it.active }
    val revision = revisions.firstOrNull { it.date == today.toString() && it.state == "Accepted" }
        ?: revisions.firstOrNull { it.date == today.toString() && it.state == "Proposed" }
    val plan = remember(revision) { runCatching { revision?.plan() }.getOrNull() }
    val stale = revision?.state == "Accepted" &&
        (revision.date != today.toString() || revision.evaluated < today.atStartOfDay(zone).toInstant().toEpochMilli())
    val candidates = tasks.filter { it.isActive }.map { task ->
        val deadline = task.details.deadline
        RecoveryCandidate(task, deadline, task.details.estimatedMinutes)
    }
    val acceptedTaskId = plan?.next?.taskId
    val protectedMinutes = plan?.blocks.orEmpty()
        .filter { it.kind in listOf(BlockKind.Sleep, BlockKind.Commitment, BlockKind.Recovery) }
        .sumOf { it.window.minutes }.coerceIn(0, 360).toInt()
    val conflicts = plan?.issues.orEmpty().map { "${it.task}: ${it.reason}" }
    val unresolved = plan?.issues.orEmpty()
        .filter { it.reason.contains("prerequisite", ignoreCase = true) }
        .map { "${it.task}: ${it.reason}" }
    val recommended = candidates.firstOrNull { plan?.next?.taskId == it.task.id }
        ?: candidates.sortedByDescending { it.task.details.importance }.firstOrNull()

    Column(modifier.padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Heading("Immediate recovery")
        TextButton(onClick = { vm.route.value = null }) { Text("Close recovery") }
        if (reason == null) {
            Text("Choose what is making direction difficult.")
            RecoveryReason.entries.forEach { option ->
                OutlinedButton(onClick = { reason = option }, Modifier.fillMaxWidth()) {
                    Text(option.label)
                }
            }
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Optional note") },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            val recoveryContext = RecoveryContext(
                reason = reason!!,
                now = Instant.ofEpochMilli(reading.wall),
                active = active,
                acceptedTaskId = acceptedTaskId,
                acceptedTitle = plan?.next?.title,
                recommended = recommended,
                candidates = candidates,
                availableMinutes = plan?.available?.toInt() ?: candidates.sumOf {
                    it.remainingMinutes ?: 0
                }.coerceAtLeast(0),
                protectedMinutes = protectedMinutes,
                recreationUsedMinutes = plan?.recreation?.toInt() ?: 0,
                recreationBudgetMinutes = settings?.recreationMinutes ?: 45,
                conflicts = conflicts,
                unresolvedDependencies = unresolved,
                planningPaused = settings?.paused == true,
                stalePlan = stale,
                reportedCapacity = settings?.energy,
            )
            val intervention = RecoveryEngine.recommend(recoveryContext)
            val duration = durationOverride ?: intervention.durationMinutes

            StatusIndicator(
                when (intervention.strategy) {
                    RecoveryStrategy.Stop -> StatusKind.Overdue
                    RecoveryStrategy.Recover -> StatusKind.Protected
                    RecoveryStrategy.Replan -> StatusKind.Proposed
                    RecoveryStrategy.Resume -> StatusKind.Accepted
                    else -> StatusKind.Pending
                }
            )
            Text("Recommended next action", style = MaterialTheme.typography.titleMedium)
            Text(intervention.title, style = MaterialTheme.typography.headlineSmall)
            Text(intervention.reason)
            duration?.let { Text("Duration: $it minutes") }
            Text("Starting instruction: ${intervention.startingInstruction}")
            intervention.deadline?.let { Text("Relevant deadline: ${it.localText(zone)}") }
            intervention.stoppingPoint?.let { Text("Stopping point: $it") }
            intervention.alternative?.let { Text("Alternative: $it") }

            if (active != null) {
                WarningNotice("A timer is already running. Stop or save it before starting another.")
            }
            if (duration != null) {
                val choices = listOf(5, 10, 15, 25).distinct()
                Options("Adjust duration", choices, { "$it minutes" }, { durationOverride = it })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val task = intervention.taskId?.let { id -> tasks.firstOrNull { it.id == id } }
                Button(onClick = {
                    val id = UUID.randomUUID().toString()
                    currentInterventionId = id
                    if (consent) vm.recordRecovery(id, reason!!, intervention, "Accepted")
                }) { Text("Accept") }
                if (task != null && active == null) {
                    OutlinedButton(onClick = {
                        activity.start(task, duration)
                        currentInterventionId?.let { vm.markRecoveryStarted(it, 0L) }
                    }) { Text("Start activity") }
                }
                TextButton(onClick = {
                    val id = UUID.randomUUID().toString()
                    if (consent) vm.recordRecovery(id, reason!!, intervention, "Dismissed")
                    vm.route.value = null
                }) { Text("Dismiss") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { vm.generate(tasks, zone, intervention.taskId, day = today) }) {
                    Text("Recalculate")
                }
                TextButton(onClick = { vm.route.value = "plan" }) { Text("Open daily plan") }
                TextButton(onClick = { reason = null; durationOverride = null }) { Text("Choose another reason") }
            }
        }

        Text("Local recovery history", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(consent, {
                consent = it
                prefs.edit().putBoolean("recovery_history_consent", it).apply()
            })
            Text("Record interventions on this device")
        }
        if (consent) {
            if (history.isEmpty()) Text("No recorded interventions.")
            history.take(10).forEach { item ->
                Text("${item.reason} · ${item.title} · ${item.status}")
            }
            TextButton(onClick = vm::deleteRecoveryHistory) { Text("Delete intervention history") }
        } else {
            Text("History is off. Notes are not stored.")
        }
    }
}

@Composable
internal fun PlanningError(vm: PlanningViewModel) {
    val error by vm.error.collectAsStateWithLifecycle()
    error?.let { message ->
        AlertDialog(onDismissRequest = { vm.error.value = null }, title = { Text("Daily planning") },
            text = { Text(message) }, confirmButton = {
                TextButton(onClick = { vm.error.value = null }) { Text("OK") }
            })
    }
}

@Composable
private fun PlanningPreferencesForm(value: PlanningSettings, busy: Boolean, categories: List<String>, save: (PlanningSettings) -> Unit) {
    var workStart by rememberSaveable { mutableStateOf(value.workStart.toString()) }
    var workEnd by rememberSaveable { mutableStateOf(value.workEnd.toString()) }
    var wake by rememberSaveable { mutableStateOf(value.wake.toString()) }
    var bed by rememberSaveable { mutableStateOf(value.bedtime.toString()) }
    var recreation by rememberSaveable { mutableStateOf(value.recreationMinutes.toString()) }
    var session by rememberSaveable { mutableStateOf(value.maxSession.toString()) }
    var breaks by rememberSaveable { mutableStateOf(value.breakMinutes.toString()) }
    var buffer by rememberSaveable { mutableStateOf(value.buffer.toString()) }
    var energy by rememberSaveable { mutableStateOf(value.energy?.toString().orEmpty()) }
    var weights by rememberSaveable { mutableStateOf(value.weights.values().joinToString(", ")) }
    var paused by rememberSaveable { mutableStateOf(value.paused) }
    var domains by remember { mutableStateOf(value.domains) }
    var mappings by remember { mutableStateOf(value.categoryDomains) }
    var commitments by remember { mutableStateOf(value.commitments) }
    var domainEdit by remember { mutableStateOf<PriorityDomain?>(null) }
    var commitmentEdit by remember { mutableStateOf<Commitment?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    Heading("Planning preferences")
    Row { Checkbox(paused, { paused = it }); Text("Pause planning assistance", Modifier.padding(top = 12.dp)) }
    Text("Daily windows · local time")
    PlanField(workStart, { workStart = it }, "Work starts · HH:MM")
    PlanField(workEnd, { workEnd = it }, "Work ends · HH:MM")
    PlanField(wake, { wake = it }, "Wake time · HH:MM")
    PlanField(bed, { bed = it }, "Bedtime · HH:MM")
    PlanField(recreation, { recreation = it }, "Recreation budget minutes")
    PlanField(session, { session = it }, "Maximum work session minutes")
    PlanField(breaks, { breaks = it }, "Preferred break minutes")
    PlanField(buffer, { buffer = it }, "Scheduling buffer minutes")
    PlanField(energy, { energy = it }, "Reported energy 0–10 (optional)")
    PlanField(weights, { weights = it }, "Ranking weights", multiline = true)
    Text("Importance, deadline, consequence, neglect, progress, capacity, dependency")
    Heading("Priority domains")
    domains.forEach { domain ->
        TextButton(onClick = { domainEdit = domain }) {
            Text("${domain.name} · ${domain.importance}${if (domain.enabled) "" else " · Disabled"}")
        }
    }
    TextButton(onClick = { domainEdit = PriorityDomain(UUID.randomUUID().toString(), "New domain", 5) }) {
        Text("Add priority domain")
    }
    Heading("Category mappings")
    (categories + mappings.keys).distinct().forEach { category ->
        val domain = domains.firstOrNull { it.id == mappings[category] }
        Options("$category · ${domain?.name ?: "Unmapped"}", listOf(null) + domains,
            { it?.name ?: "Unmapped" }, { choice ->
                mappings = mappings + (category to (choice?.id ?: ""))
            })
    }
    Heading("Protected commitments")
    Text("Leave the date blank for daily repetition. Time ranges can cross midnight.")
    commitments.forEach { item ->
        Row {
            TextButton(onClick = { commitmentEdit = item }) { Text("${item.title} · ${item.date ?: "Daily"} · ${item.start}–${item.end}") }
            TextButton(onClick = { commitments = commitments.filterNot { it.id == item.id } }) { Text("Remove") }
        }
    }
    TextButton(onClick = { commitmentEdit = Commitment(UUID.randomUUID().toString(), "New commitment",
        LocalTime.NOON, LocalTime.of(13, 0), BlockKind.Commitment) }) { Text("Add protected period") }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(enabled = !busy, onClick = {
        try {
            val w = weights.split(',').map { it.trim().toInt() }
            require(w.size == 7) { "Enter seven comma-separated weights." }
            save(PlanningSettings(domains, mappings, LocalTime.parse(workStart.trim()), LocalTime.parse(workEnd.trim()),
                LocalTime.parse(wake.trim()), LocalTime.parse(bed.trim()), commitments, recreation.trim().toInt(),
                session.trim().toInt(), breaks.trim().toInt(), buffer.trim().toInt(), optionalInt(energy), paused,
                Weights(w[0], w[1], w[2], w[3], w[4], w[5], w[6])))
        } catch (_: Exception) {
            error = "Check valid HH:MM windows, nonnegative minutes, energy 0–10, and seven valid weights."
        }
    }) { Text("Save preferences") }
    domainEdit?.let { item ->
        DomainDialog(item, { domainEdit = null }) { edited ->
            domains = domains.filterNot { it.id == edited.id } + edited
            domainEdit = null
        }
    }
    commitmentEdit?.let { item ->
        CommitmentDialog(item, { commitmentEdit = null }) { edited ->
            commitments = commitments.filterNot { it.id == edited.id } + edited
            commitmentEdit = null
        }
    }
}

@Composable
private fun DomainDialog(domain: PriorityDomain, dismiss: () -> Unit, save: (PriorityDomain) -> Unit) {
    var name by remember { mutableStateOf(domain.name) }
    var importance by remember { mutableStateOf(domain.importance.toString()) }
    var enabled by remember { mutableStateOf(domain.enabled) }
    val valid = importance.toIntOrNull()?.takeIf { it in 0..10 }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Priority domain") }, text = {
        Column {
            PlanField(name, { name = it }, "Name")
            PlanField(importance, { importance = it }, "Importance 0–10")
            Row { Checkbox(enabled, { enabled = it }); Text("Enabled", Modifier.padding(top = 12.dp)) }
        }
    }, confirmButton = {
        TextButton(enabled = name.isNotBlank() && valid != null,
            onClick = { save(domain.copy(name = name.trim(), importance = checkNotNull(valid), enabled = enabled)) }) {
            Text("Apply")
        }
    }, dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } })
}

@Composable
private fun CommitmentDialog(item: Commitment, dismiss: () -> Unit, save: (Commitment) -> Unit) {
    var title by remember { mutableStateOf(item.title) }
    var start by remember { mutableStateOf(item.start.toString()) }
    var end by remember { mutableStateOf(item.end.toString()) }
    var kind by remember { mutableStateOf(item.kind) }
    var date by remember { mutableStateOf(item.date?.toString().orEmpty()) }
    val parsedDate = runCatching { date.trim().takeIf(String::isNotEmpty)?.let(LocalDate::parse) }
    val from = runCatching { LocalTime.parse(start.trim()) }.getOrNull()
    val to = runCatching { LocalTime.parse(end.trim()) }.getOrNull()
    AlertDialog(onDismissRequest = dismiss, title = { Text("Protected period") }, text = {
        Column {
            PlanField(title, { title = it }, "Name")
            PlanField(date, { date = it }, "Date · YYYY-MM-DD (optional)")
            PlanField(start, { start = it }, "Start · HH:MM")
            PlanField(end, { end = it }, "End · HH:MM")
            Options(kind.name, listOf(BlockKind.Commitment, BlockKind.Meal, BlockKind.Recovery),
                { it.name }, { kind = it })
        }
    }, confirmButton = {
        TextButton(enabled = title.isNotBlank() && from != null && to != null && from != to && parsedDate.isSuccess,
            onClick = { save(item.copy(title = title.trim(), start = checkNotNull(from), end = checkNotNull(to),
                kind = kind, date = parsedDate.getOrNull())) }) {
            Text("Apply")
        }
    }, dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } })
}

@Composable
private fun TaskPlanningForm(task: Task, initial: TaskPlanning, tasks: List<Task>, domains: List<PriorityDomain>,
    busy: Boolean, save: (TaskPlanning) -> Unit) {
    var remaining by rememberSaveable(task.id) { mutableStateOf(initial.remaining?.toString().orEmpty()) }
    var consequence by rememberSaveable(task.id) { mutableStateOf(initial.consequence?.toString().orEmpty()) }
    var progress by rememberSaveable(task.id) { mutableStateOf(initial.progress?.toString().orEmpty()) }
    var effort by rememberSaveable(task.id) { mutableStateOf(initial.effort?.toString().orEmpty()) }
    var recurrence by rememberSaveable(task.id) { mutableStateOf(initial.recurrenceDays?.toString().orEmpty()) }
    var postponements by rememberSaveable(task.id) { mutableStateOf(initial.postponements.toString()) }
    var domain by rememberSaveable(task.id) { mutableStateOf(initial.domain) }
    var prerequisites by remember(task.id) { mutableStateOf(initial.prerequisites) }
    var recordProgress by rememberSaveable(task.id) { mutableStateOf(false) }
    var error by rememberSaveable(task.id) { mutableStateOf<String?>(null) }
    Heading(task.details.title)
    Text("Task planning details")
    PlanField(remaining, { remaining = it }, "Remaining minutes (blank uses task estimate)")
    PlanField(consequence, { consequence = it }, "Consequence of delay 0–10")
    PlanField(progress, { progress = it }, "Reported progress 0–100%")
    Row { Checkbox(recordProgress, { recordProgress = it }); Text("Record meaningful progress today", Modifier.padding(top = 12.dp)) }
    PlanField(effort, { effort = it }, "Effort 0–10")
    PlanField(recurrence, { recurrence = it }, "Responsibility interval in days (optional)")
    PlanField(postponements, { postponements = it }, "Reported postponements")
    Options(domains.find { it.id == domain }?.name ?: "Use category mapping", listOf(null) + domains,
        { it?.name ?: "Use category mapping" }, { domain = it?.id })
    Text("Prerequisites")
    tasks.filter { it.id != task.id }.forEach { related ->
        Row {
            Checkbox(related.id in prerequisites, { selected ->
                prerequisites = if (selected) prerequisites + related.id else prerequisites - related.id
            })
            Text(related.details.title, Modifier.padding(top = 12.dp))
        }
    }
    if (prerequisites.any { prior -> tasks.none { it.id == prior } }) {
        TextButton(onClick = { prerequisites = prerequisites.intersect(tasks.map { it.id }.toSet()) }) {
            Text("Remove deleted prerequisites")
        }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(enabled = !busy, onClick = {
        try {
            save(TaskPlanning(optionalInt(remaining), optionalInt(consequence), optionalInt(progress),
                if (recordProgress) Instant.now() else initial.lastProgress, postponements.trim().toInt(),
                optionalInt(recurrence), optionalInt(effort), domain, prerequisites))
        } catch (_: Exception) { error = "Check the planning values and their allowed ranges." }
    }) { Text("Save task planning") }
}

private fun optionalInt(value: String) = value.trim().takeIf(String::isNotEmpty)?.toInt()

@Composable
private fun PlanField(value: String, onChange: (String) -> Unit, label: String, multiline: Boolean = false) {
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = !multiline)
}
