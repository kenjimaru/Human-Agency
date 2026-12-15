package app.personalsupervisor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalsupervisor.data.plan
import app.personalsupervisor.domain.*
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.flowOf

internal fun CommitmentStatus.executing() = this == CommitmentStatus.Accepted || this == CommitmentStatus.InProgress
private fun CheckpointStatus.open() = this !in setOf(CheckpointStatus.Responded, CheckpointStatus.Cancelled)
private fun Enum<*>.words() = name.replace(Regex("(?<=[a-z])(?=[A-Z])"), " ")

@Composable
internal fun AccountabilitySummary(vm: AccountabilityViewModel, zone: ZoneId, now: Instant,
    simplified: Boolean, dedicated: Boolean = false,
    records: List<ActivityRecord> = emptyList(), openAnalytics: (() -> Unit)? = null, showAuthority: Boolean = true, open: (() -> Unit)? = null) {
    val commitments by vm.commitments.collectAsStateWithLifecycle()
    val checkpoints by vm.checkpoints.collectAsStateWithLifecycle()
    val policy by vm.policy.collectAsStateWithLifecycle()
    val current = commitments.firstOrNull { it.status.executing() }
        ?: commitments.firstOrNull { it.status == CommitmentStatus.Proposed }
    val reportsFlow = remember(current?.id, dedicated) {
        current?.takeUnless { dedicated }?.let { vm.reports(it.id) } ?: flowOf(emptyList())
    }
    val reports by reportsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val pending = checkpoints.filter { it.commitmentId == current?.id && it.derivedStatus(now).open() }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Accountability", style = MaterialTheme.typography.titleMedium)
            if (showAuthority) {
                Text(current?.let { privateLabel(simplified, it.objective, "Private commitment") } ?: "No current commitment")
                current?.let { Text("${resolveCommitmentRole(it.status).label} · ${it.status.words()}") }
            }
            if (!dedicated && showAuthority && !simplified) {
                current?.successCriteria?.let { Text(it) }
                val live = records.firstOrNull { it.active }
                if (live != null && current != null) {
                    when (resolveActionRelationship(live.details.taskId, current.taskId, true)) {
                        ActionRelationship.LinkedToEndorsed -> Text("Associated timer is running")
                        ActionRelationship.UnrelatedToEndorsed -> Text("A separate activity timer is running")
                        ActionRelationship.UnknownRelationship -> Text("An activity timer is running (relationship unknown)")
                        ActionRelationship.None -> Unit
                    }
                }
                reports.firstOrNull { it.commitmentId == current?.id }?.obstacle?.let {
                    Text("Reported obstacle · ${it.words()}")
                }
            }
            current?.targetCompletion?.let { Text("Target ${it.localText(zone)}") }
            pending.firstOrNull()?.let { Text("Checkpoint ${it.derivedStatus(now).words()} · ${it.scheduled.localText(zone)}") }
            if (!dedicated && current != null) {
                val due = pending.count { it.derivedStatus(now) in setOf(CheckpointStatus.AwaitingResponse, CheckpointStatus.Missed) }
                if (due > 0) Text("$due checkpoint${if (due == 1) "" else "s"} awaiting a report or past the response window")
                Text(when {
                    policy.isSuspended(now) || policy.level == AccountabilityLevel.Level0Disabled -> "Assistance paused"
                    due > 0 -> "Review the open checkpoint"
                    current.status == CommitmentStatus.Proposed -> "Review the proposal"
                    else -> "Review the commitment or report progress"
                })
            }
            if (open != null || openAnalytics != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (open != null) TextButton(onClick = {
                        vm.selection.value = current?.id
                        open()
                    }) { Text("Open accountability") }
                    if (openAnalytics != null && !dedicated) TextButton(onClick = openAnalytics) {
                        Text("Accountability analytics")
                    }
                }
            }
        }
    }
}

@Composable
internal fun AccountabilityContent(vm: AccountabilityViewModel, tasks: List<Task>, activity: ActivityViewModel,
    planning: PlanningViewModel, zone: ZoneId, policyOnly: Boolean = false, simplifyPrivacy: Boolean = false) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val commitments by vm.commitments.collectAsStateWithLifecycle()
    val checkpoints by vm.checkpoints.collectAsStateWithLifecycle()
    val selected by vm.selection.collectAsStateWithLifecycle()
    val policy by vm.policy.collectAsStateWithLifecycle()
    val plannerSettings by planning.settings.collectAsStateWithLifecycle()
    val settings = plannerSettings ?: PlanningSettings()
    val revisions by planning.revisions.collectAsStateWithLifecycle()
    val stale by planning.staleIds.collectAsStateWithLifecycle()
    val records by activity.records.collectAsStateWithLifecycle()
    val reading by activity.reading.collectAsStateWithLifecycle()
    val now = Instant.ofEpochMilli(reading.wall)
    val dialog by vm.dialog.collectAsStateWithLifecycle()
    val checkpointId by vm.selectedCheckpoint.collectAsStateWithLifecycle()
    val selectedCommitment = commitments.find { it.id == selected }
    val current = selectedCommitment ?: commitments.firstOrNull { it.status.executing() }
        ?: commitments.firstOrNull { it.status == CommitmentStatus.Proposed }
    val reportsFlow = remember(current?.id) { current?.let { vm.reports(it.id) } ?: flowOf(emptyList()) }
    val reports by reportsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val checks = checkpoints.filter { it.commitmentId == current?.id }
    val checkpoint = checks.find { it.id == checkpointId }
    val revision = revisions.firstOrNull { it.id == current?.planRevisionId }
    val acceptedPlan = revisions.firstOrNull { it.state == "Accepted" && it.date == now.atZone(zone).toLocalDate().toString() }
    val plan = remember(acceptedPlan) { acceptedPlan?.plan() }
    val protected = remember(settings, zone, now.atZone(zone).toLocalDate()) {
        DailyPlanner(Clock.fixed(now, zone)).protected(now.atZone(zone).toLocalDate(), zone, settings)
    }
    val insideProtected = protected.any { now >= it.window.start && now < it.window.end }
    val task = tasks.find { it.id == current?.taskId }
    var taskPlanning by remember(current?.taskId) { mutableStateOf<TaskPlanning?>(null) }
    LaunchedEffect(current?.taskId) { taskPlanning = current?.taskId?.let { planning.readTaskPlanning(it) } }
    val prerequisites = taskPlanning?.prerequisites.orEmpty().filter { id ->
        tasks.none { it.id == id && it.status == TaskStatus.Completed }
    }
    val work = Window(now, now.atZone(zone).toLocalDate().atTime(settings.workEnd).atZone(zone).toInstant())
    val available = (plan?.blocks?.filter { it.kind == BlockKind.Work }
        ?.sumOf { it.window.intersect(work)?.minutes ?: 0 } ?: work.minutes).toInt()
    val related = remember(records, current?.taskId) {
        val id = current?.taskId
        records.filter { id != null && it.details.taskId == id }
    }
    val active = related.firstOrNull { it.active }
    val recorded = remember(related) { related.allocationBetween(Long.MIN_VALUE, Long.MAX_VALUE).values.sum() }
    val recommendation = AccountabilityEvaluator.evaluate(AccountabilityEvaluationContext(current, now,
        checks, reports, active, policy, prerequisites, available, insideProtected, revision?.id in stale.orEmpty(), reading))
    fun send(command: AccountabilityCommand, success: () -> Unit = {}) =
        vm.execute(command, zone, settings, next = {
            planning.route.value = "plan"
            planning.generate(tasks.filterNot { it.id == current?.taskId }, zone)
        }, onSuccess = success)

    Heading(if (policyOnly) "Accountability policy" else "Accountability commitments")
    if (policyOnly) {
        PolicyForm(policy, busy) { send(AccountabilityCommand.UpdatePolicy(it)) }
        return
    }
    TextButton(onClick = { planning.route.value = "accountability-policy" }) { Text("Accountability policy") }
    val activeTasks = tasks.filter { it.isActive && it.status != TaskStatus.Deferred }
    if (activeTasks.isNotEmpty()) Options("Propose commitment", activeTasks, { privateLabel(simplifyPrivacy, it.details.title, "Private task") }, { chosen ->
        val block = acceptedPlan?.blockFor(chosen.id)
        vm.propose(chosen, acceptedPlan?.takeIf { block != null }, block)
    }, enabled = !busy)
    SectionHeading("Commitments")
    if (commitments.isNotEmpty()) Options("Inspect commitments", commitments,
        { "${privateLabel(simplifyPrivacy, it.objective, "Private commitment")} · ${it.status.words()}" }, { vm.selection.value = it.id })
    if (current == null) Text("No commitments yet.")
    if (current != null) {
        Text(privateLabel(simplifyPrivacy, current.objective, "Private commitment"), style = MaterialTheme.typography.titleLarge)
        Text("${resolveCommitmentRole(current.status).label} · ${current.status.words()}")
        Text("Assignment source · ${current.origin.words()} (${resolveCommitmentProvenance(current.origin).label})")
        if (!simplifyPrivacy) current.successCriteria?.let { Text("Success criteria · $it") }
        task?.let { Text("Task · ${privateLabel(simplifyPrivacy, it.details.title, "Private task")}") }
        val start = current.acceptedStart ?: current.proposedStart
        Text("Start · " + (start?.localText(zone) ?: "When ready after acceptance"))
        current.expectedDurationMinutes?.let { Text("Expected duration · $it min") }
        current.targetCompletion?.let { Text("Target · ${it.localText(zone)}") }
        task?.details?.deadline?.let { Text("Task deadline · ${it.localText(zone)}") }
        revision?.blockFor(current.taskId.orEmpty())?.let { block ->
            var reasoning by rememberSaveable(current.id) { mutableStateOf(false) }
            TextButton(onClick = { reasoning = !reasoning }) { Text("Planner reasoning") }
            if (reasoning) Text(privateLabel(simplifyPrivacy, block.reason, "Private planner reasoning"))
            val chosenStart = current.acceptedStart ?: current.proposedStart
            if (current.status.executing() && (chosenStart != block.window.start ||
                current.targetCompletion != block.window.end ||
                current.expectedDurationMinutes?.toLong() != block.window.minutes)) {
                Text("The commitment timing differs from its daily plan block.")
                TextButton(onClick = {
                    planning.selection.value = revision.id
                    planning.route.value = "plan"
                }) { Text("Review daily plan and replan") }
            }
        }
        Text("Checkpoint times respect quiet hours, permitted hours, and protected periods.")
        active?.let { Text("Associated timer · ${durationText(it.timing(reading).first)}") }
        if (recorded > 0) Text("Recorded task activity · ${durationText(recorded)}")
        if (current.status == CommitmentStatus.Proposed) {
            val preview = ProgressCheckpointRules.generate(current.copy(status = CommitmentStatus.Accepted),
                policy, Clock.fixed(now, zone)).filter { candidate ->
                policy.permits(candidate.scheduled, zone) &&
                    (current.targetCompletion == null || candidate.scheduled <= current.targetCompletion) &&
                    DailyPlanner(Clock.fixed(now, zone)).protected(
                        candidate.scheduled.atZone(zone).toLocalDate(), zone, settings,
                    ).none { candidate.scheduled >= it.window.start && candidate.scheduled < it.window.end }
            }
            if (preview.isEmpty()) Text("No checkpoints fit the current policy and assignment.")
            preview.forEach { Text("Proposed checkpoint · ${it.scheduled.localText(zone)}") }
            Button(enabled = !busy, onClick = { send(AccountabilityCommand.Accept(current.id)) }) { Text("Accept") }
            TextButton(enabled = !busy, onClick = { vm.dialog.value = "terms" }) { Text("Accept with modifications") }
            TextButton(enabled = !busy, onClick = {
                send(AccountabilityCommand.ChangeStatus(current.id, CommitmentStatus.Declined))
            }) { Text("Decline") }
            TextButton(enabled = !busy, onClick = { send(AccountabilityCommand.RequestNextObjective) }) {
                Text("Request an alternative")
            }
        }
        if (current.status == CommitmentStatus.Proposed || current.status.executing()) {
            TextButton(enabled = !busy, onClick = { send(AccountabilityCommand.ChangeStatus(current.id, CommitmentStatus.Deferred)) }) {
                Text("Defer")
            }
        }
        if (current.status.executing()) {
            Text(when (policy.preferredDirectness) {
                1 -> "When ready, review this suggestion. ${recommendation.explanation}"
                3 -> "Recommended action · ${recommendation.explanation}"
                else -> recommendation.explanation
            })
            if (current.status == CommitmentStatus.Accepted) {
                Button(enabled = !busy, onClick = {
                    send(AccountabilityCommand.ChangeStatus(current.id, CommitmentStatus.InProgress))
                }) { Text("Start commitment") }
            }
            if (task != null && active == null) TextButton(onClick = {
                activity.start(task, current.expectedDurationMinutes)
                planning.route.value = null
            }) { Text("Open activity timer") }
            Button(enabled = !busy, onClick = { vm.selectedCheckpoint.value = null; vm.dialog.value = "report" }) { Text("Report progress") }
            TextButton(enabled = !busy, onClick = { vm.dialog.value = "terms" }) { Text("Revise commitment") }
            if (recommendation.response == AccountabilityResponse.SuggestLegitimateRecovery) {
                TextButton(onClick = { planning.openRecovery(RecoveryReason.LowCapacity) }) { Text("Review recovery options") }
            }
        }
        if (current.status == CommitmentStatus.Completed) TextButton(onClick = {
            send(AccountabilityCommand.RequestNextObjective)
        }) { Text("Review next objective") }
        if (checks.isNotEmpty()) Heading("Checkpoints")
        checks.forEach { point ->
            OutlinedButton(onClick = { vm.selectedCheckpoint.value = point.id; vm.dialog.value = "checkpoint" }) {
                Text("${point.derivedStatus(now).words()} · ${point.scheduled.localText(zone)}")
            }
        }
        if (reports.isNotEmpty()) Heading("Progress history")
        reports.filter { it.commitmentId == current.id }.forEach { ReportSummary(it, zone, simplifyPrivacy) }
    }
    if (commitments.isNotEmpty()) TextButton(onClick = { vm.dialog.value = "delete" }) { Text("Delete accountability history") }

    if (simplifyPrivacy && dialog in setOf("terms", "report", "obstacle")) {
        AlertDialog(onDismissRequest = vm::closeDialog, title = { Text("Private editor") },
            text = { PrivateEditorNotice() },
            confirmButton = { TextButton(onClick = vm::closeDialog) { Text("Back") } })
        return
    }
    when (dialog) {
        "delete" -> AlertDialog(onDismissRequest = { vm.closeDialog() },
            title = { Text("Delete accountability history?") },
            text = { Text("This deletes all commitments, checkpoints and progress reports. Tasks and activity records are kept.") },
            dismissButton = { TextButton(onClick = { vm.closeDialog() }) { Text("Keep history") } },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                send(AccountabilityCommand.DeleteHistory) { vm.closeDialog() }
            }) { Text("Delete history") } })
        "terms" -> current?.let { item ->
            TermsDialog(item, zone, busy, { vm.closeDialog() }) { terms, replacement ->
                val command = if (item.status == CommitmentStatus.Proposed) AccountabilityCommand.Accept(item.id, terms)
                    else AccountabilityCommand.Revise(item.id, replacement, terms)
                send(command) { vm.closeDialog() }
            }
        }
        "report", "obstacle" -> current?.let { item ->
            ProgressDialog(vm, item, checkpoint, dialog == "obstacle", now, zone, busy, vm::closeDialog) { report ->
                send(AccountabilityCommand.Report(report)) { vm.closeDialog() }
            }
        }
        "checkpoint" -> if (current != null && checkpoint != null) {
            DialogForm("Checkpoint details", { vm.closeDialog() }, confirm = null) {
                Text(privateLabel(simplifyPrivacy, current.objective, "Private commitment"))
                Text(checkpoint.purpose.words())
                Text(checkpoint.scheduled.localText(zone))
                Text("${checkpoint.derivedStatus(now).words()} · ${checkpoint.responseWindowMinutes} min response window")
                if (recorded > 0) Text("Recorded task activity · ${durationText(recorded)}")
                reports.firstOrNull { it.commitmentId == current.id && it.checkpointId == checkpoint.id }
                    ?.let { ReportSummary(it, zone, simplifyPrivacy) }
                    ?: reports.firstOrNull { it.commitmentId == current.id }?.let {
                        Text("Previous report")
                        ReportSummary(it, zone, simplifyPrivacy)
                    }
                if (current.status.executing() && checkpoint.derivedStatus(now).open()) {
                    Button(enabled = !busy, onClick = { vm.dialog.value = "report" }) { Text("Respond now") }
                    TextButton(onClick = { vm.dialog.value = "obstacle" }) { Text("Report an obstacle") }
                    TextButton(onClick = { vm.dialog.value = "terms" }) { Text("Request rescheduling") }
                    TextButton(enabled = !busy && checkpoint.status != CheckpointStatus.Snoozed &&
                        checkpoint.derivedStatus(now) != CheckpointStatus.Missed, onClick = {
                        send(AccountabilityCommand.Snooze(checkpoint.id,
                            minOf(10, policy.responseWindowMinutes, checkpoint.responseWindowMinutes))) { vm.closeDialog() }
                    }) { Text("Snooze") }
                    TextButton(onClick = { vm.dialog.value = "dismiss" }) { Text("Dismiss checkpoint") }
                }
            }
        }
        "dismiss" -> checkpoint?.let { point ->
            DialogForm("Dismiss this checkpoint?", { vm.dialog.value = "checkpoint" }, "Dismiss", !busy, {
                send(AccountabilityCommand.Dismiss(point.id)) { vm.closeDialog() }
            }) { Text("This closes the checkpoint and keeps its history.") }
        }
    }
}

@Composable
internal fun AccountabilityError(vm: AccountabilityViewModel, simplifyPrivacy: Boolean = false) {
    val error by vm.error.collectAsStateWithLifecycle()
    error?.let { message ->
        AlertDialog(onDismissRequest = { vm.error.value = null }, title = { Text("Accountability") },
            text = { Text(privateLabel(simplifyPrivacy, message, "Accountability operation unavailable.")) }, confirmButton = { TextButton(onClick = { vm.error.value = null }) { Text("OK") } })
    }
}

@Composable
private fun ReportSummary(report: ProgressReport, zone: ZoneId, simplifyPrivacy: Boolean) {
    Text("${report.executionStatus.words()} · ${report.timestamp.localText(zone)}")
    report.progressPercent?.let { Text("Reported progress · $it%") }
    report.remainingMinutes?.let { Text("Remaining · $it min") }
    report.obstacle?.let { Text("Obstacle · ${it.words()}") }
    report.revisedCompletion?.let { Text("Revised estimate · ${it.localText(zone)}") }
    if (!simplifyPrivacy) report.note?.let { Text(it) }
}

internal enum class ReportChoice(val label: String, val status: ProgressExecutionStatus) {
    NotStarted("Not started", ProgressExecutionStatus.NotStarted), Started("Started", ProgressExecutionStatus.Started),
    Progressing("Progressing", ProgressExecutionStatus.Progressing), Blocked("Blocked", ProgressExecutionStatus.Blocked),
    Interrupted("Interrupted", ProgressExecutionStatus.Interrupted), Completed("Completed", ProgressExecutionStatus.Completed),
    MoreTime("Need more time", ProgressExecutionStatus.Progressing),
    Reschedule("Reschedule", ProgressExecutionStatus.NeedsRescheduling),
}

internal data class ReportDraft(
    val id: String = UUID.randomUUID().toString(),
    val choice: ReportChoice,
    val obstacle: ObstacleClassification? = null,
    val expanded: Boolean,
    val percent: String = "",
    val remaining: String = "",
    val revised: String = "",
    val note: String = "",
    val error: String? = null,
)

@Composable
private fun ProgressDialog(vm: AccountabilityViewModel, commitment: OperationalCommitment,
    checkpoint: ProgressCheckpoint?, obstacleFirst: Boolean, now: Instant, zone: ZoneId,
    busy: Boolean, dismiss: () -> Unit, submit: (ProgressReport) -> Unit) {
    val stored by vm.reportDraft.collectAsStateWithLifecycle()
    val initial = remember { ReportDraft(choice = if (obstacleFirst) ReportChoice.Blocked else ReportChoice.Progressing,
        expanded = obstacleFirst) }
    val draft = stored ?: initial
    LaunchedEffect(initial) { vm.reportDraft.compareAndSet(null, initial) }
    fun update(value: ReportDraft) { vm.reportDraft.value = value }
    DialogForm(if (obstacleFirst) "Report an obstacle" else "Report progress", dismiss, "Submit report", !busy, {
        try {
            submit(ProgressReport(draft.id, commitment.id, checkpoint?.id, now, draft.choice.status,
                number(draft.percent, 0..100), number(draft.remaining, 0..Int.MAX_VALUE),
                draft.obstacle ?: if (draft.choice == ReportChoice.MoreTime) ObstacleClassification.UnderestimatedWorkload else null,
                instant(draft.revised, zone), draft.note.trim().ifEmpty { null }))
        } catch (failure: IllegalArgumentException) {
            update(draft.copy(error = failure.message ?: "Check percentage, remaining minutes and date-time."))
        }
    }) {
        Text(commitment.objective)
        Options(draft.choice.label, ReportChoice.entries, { it.label }, { update(draft.copy(choice = it)) })
        TextButton(onClick = { update(draft.copy(expanded = !draft.expanded)) }) {
            Text(if (draft.expanded) "Hide optional details" else "Add optional details")
        }
        if (draft.expanded) {
            FieldValue(draft.percent, { update(draft.copy(percent = it)) }, "Reported progress percent")
            FieldValue(draft.remaining, { update(draft.copy(remaining = it)) }, "Remaining minutes")
            FieldValue(draft.revised, { update(draft.copy(revised = it)) }, "Revised completion · YYYY-MM-DDTHH:MM")
            Options(draft.obstacle?.words() ?: "Obstacle (optional)", listOf(null) + ObstacleClassification.entries,
                { it?.words() ?: "No obstacle specified" }, { update(draft.copy(obstacle = it)) })
            FieldValue(draft.note, { update(draft.copy(note = it)) }, "Short optional note")
        }
        draft.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun TermsDialog(item: OperationalCommitment, zone: ZoneId, busy: Boolean, dismiss: () -> Unit,
    save: (CommitmentTerms, String) -> Unit) {
    val requestId = rememberSaveable(item.id) { UUID.randomUUID().toString() }
    var start by rememberSaveable(item.id) { mutableStateOf((item.acceptedStart ?: item.proposedStart).input(zone)) }
    var target by rememberSaveable(item.id) { mutableStateOf(item.targetCompletion.input(zone)) }
    var duration by rememberSaveable(item.id) { mutableStateOf(item.expectedDurationMinutes?.toString().orEmpty()) }
    var criteria by rememberSaveable(item.id) { mutableStateOf(item.successCriteria.orEmpty()) }
    var schedule by rememberSaveable(item.id) { mutableStateOf("") }
    var error by rememberSaveable(item.id) { mutableStateOf<String?>(null) }
    val proposal = item.status == CommitmentStatus.Proposed
    DialogForm(if (proposal) "Accept with modifications" else "Revise commitment", dismiss,
        if (proposal) "Accept modified commitment" else "Save revision", !busy, {
            try {
                val checkpoints = when {
                    schedule.isBlank() -> null
                    schedule.trim().equals("none", ignoreCase = true) -> emptyList()
                    else -> schedule.split(",").map { requireNotNull(instant(it, zone)) }
                }
                save(CommitmentTerms(instant(start, zone), number(duration, 1..10080), instant(target, zone),
                    criteria.trim().ifEmpty { null }, checkpoints), requestId)
            } catch (failure: IllegalArgumentException) { error = failure.message ?: "Review the commitment terms." }
        }) {
        Text("These changes apply to the commitment. Review the daily plan separately if timing changes.")
        if (!proposal) Text("The previous commitment and reports stay in history. Open checkpoints are replaced.")
        FieldValue(start, { start = it }, "Starting time · YYYY-MM-DDTHH:MM")
        FieldValue(target, { target = it }, "Target completion · YYYY-MM-DDTHH:MM")
        FieldValue(duration, { duration = it }, "Expected minutes")
        FieldValue(criteria, { criteria = it }, "Success criteria")
        FieldValue(schedule, { schedule = it }, "Checkpoint times, comma separated")
        Text("Use local date-times. Leave blank for policy defaults or enter none.")
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun PolicyForm(policy: AccountabilityPolicy, busy: Boolean, save: (AccountabilityPolicy) -> Unit) {
    var enabled by rememberSaveable { mutableStateOf(policy.assistanceEnabled) }
    var level by rememberSaveable { mutableStateOf(policy.level) }
    var frequency by rememberSaveable { mutableStateOf(policy.preferredCheckpointFrequencyMinutes.toString()) }
    var response by rememberSaveable { mutableStateOf(policy.responseWindowMinutes.toString()) }
    var permitted by rememberSaveable { mutableStateOf("${policy.permittedStartHour}-${policy.permittedEndHour}") }
    var quiet by rememberSaveable { mutableStateOf("${policy.quietStartHour}-${policy.quietEndHour}") }
    var suspension by rememberSaveable { mutableStateOf(policy.temporarySuspensionUntil.input(ZoneId.systemDefault())) }
    var directness by rememberSaveable { mutableIntStateOf(policy.preferredDirectness) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    Row { Checkbox(enabled, { enabled = it }); Text("Assistance enabled", Modifier.padding(top = 12.dp)) }
    val labels = listOf("Disabled", "Advisory", "Structured", "High")
    Options(labels[level.ordinal], AccountabilityLevel.entries, { labels[it.ordinal] }, { level = it })
    Text("Disabled turns off assistance. Advisory sets up to one checkpoint, Structured up to two, and High up to three depending on duration.")
    FieldValue(frequency, { frequency = it }, "Preferred checkpoint spacing in minutes")
    FieldValue(response, { response = it }, "Response window in minutes")
    FieldValue(permitted, { permitted = it }, "Permitted hours · start-end")
    FieldValue(quiet, { quiet = it }, "Quiet hours · start-end")
    FieldValue(suspension, { suspension = it }, "Suspend until · YYYY-MM-DDTHH:MM")
    Options("Communication directness ${directness}", listOf(1, 2, 3), { it.toString() }, { directness = it })
    Text("Directness adjusts the wording of follow-ups. Notification delivery awaits a later release.")
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(enabled = !busy, onClick = {
        try {
            fun hours(value: String): List<Int> = value.split('-').map { checkNotNull(number(it, 0..23)) }.also {
                require(it.size == 2)
            }
            val allowed = hours(permitted)
            val silence = hours(quiet)
            save(policy.copy(assistanceEnabled = enabled, level = level,
                preferredCheckpointFrequencyMinutes = requireNotNull(number(frequency, 5..1440)),
                responseWindowMinutes = requireNotNull(number(response, 1..1440)),
                permittedStartHour = allowed[0], permittedEndHour = allowed[1],
                quietStartHour = silence[0], quietEndHour = silence[1],
                temporarySuspensionUntil = instant(suspension, ZoneId.systemDefault()), preferredDirectness = directness))
            error = null
        } catch (_: Exception) { error = "Check the hour ranges, minute limits and suspension date-time." }
    }) { Text("Save accountability policy") }
}

@Composable
private fun DialogForm(title: String, dismiss: () -> Unit, confirm: String?, enabled: Boolean = true,
    submit: () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) },
        text = { Column(Modifier.imePadding().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp), content = content) },
        dismissButton = { if (confirm != null) TextButton(onClick = dismiss) { Text("Cancel") } },
        confirmButton = { TextButton(enabled = enabled, onClick = if (confirm == null) dismiss else submit) {
            Text(confirm ?: "Close")
        } })
}

@Composable
private fun FieldValue(value: String, onChange: (String) -> Unit, title: String) {
    OutlinedTextField(value, onChange, modifier = Modifier.fillMaxWidth(), label = { Text(title) })
}

private fun number(input: String, range: IntRange): Int? =
    if (input.isBlank()) null else input.trim().toIntOrNull()?.takeIf { it in range }
        ?: throw IllegalArgumentException("Enter a number in ${range.first}–${range.last}.")

private fun instant(input: String, zone: ZoneId): Instant? =
    input.takeIf { it.isNotBlank() }?.let { Instant.ofEpochMilli(parseActivityTime(it, zone)) }

private fun Instant?.input(zone: ZoneId) = this?.atZone(zone)?.toLocalDateTime()?.toString().orEmpty()
