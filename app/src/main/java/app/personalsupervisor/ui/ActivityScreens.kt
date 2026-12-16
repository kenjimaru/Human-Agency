package app.personalsupervisor.ui

import android.app.DatePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalsupervisor.domain.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.util.Locale

@Composable
internal fun TimerDiscardAction(vm: ActivityViewModel, active: ActivityRecord, busy: Boolean) {
    var confirm by rememberSaveable(active.id) { mutableStateOf(false) }
    TextButton(enabled = !busy, onClick = { confirm = true }) { Text("Cancel timer") }
    if (confirm) {
        ConfirmActivity("Discard this timer?", "Discard timer", { confirm = false }) {
            confirm = false
            vm.cancel(active)
        }
    }
}

@Composable
internal fun ActivityHistory(
    modifier: Modifier,
    vm: ActivityViewModel,
    records: List<ActivityRecord>,
    tasks: List<Task>,
    categories: List<String>,
    zone: ZoneId,
    commitments: List<OperationalCommitment> = emptyList(),
    simplifyPrivacy: Boolean = false,
    layout: AdaptiveLayout = AdaptiveLayout.Compact,
) {
    val now by vm.reading.collectAsStateWithLifecycle()
    val today = Instant.ofEpochMilli(now.wall).atZone(zone).toLocalDate()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val date = selected?.let(LocalDate::parse) ?: today
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var showEvidence by rememberSaveable { mutableStateOf(false) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var rename by rememberSaveable { mutableStateOf<String?>(null) }
    var newName by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val visible = records.asReversed().filter {
        !it.active && (category == null || it.details.category == category) &&
            it.start < dayEnd && ((it.end ?: it.start) > dayStart || it.start >= dayStart)
    }
    val observationSummary = remember(showEvidence, date, zone, commitments, records, tasks) {
        if (showEvidence) deriveDailyBehavioralObservations(date, zone, commitments, records, tasks) else null
    }
    BackHandler { vm.history.value = false }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Heading("Activity history")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { vm.history.value = false }) { Text("Dashboard") }
                OutlinedButton(onClick = { showEvidence = !showEvidence }) {
                    Text(if (showEvidence) "Hide behavioral evidence" else "Behavioral evidence")
                }
            }
            TextButton(onClick = {
                DatePickerDialog(context, { _, year, month, day ->
                    selected = LocalDate.of(year, month + 1, day).toString()
                }, date.year, date.monthValue - 1, date.dayOfMonth).show()
            }) { Text("Date $date") }
            if (!simplifyPrivacy) {
                Options(category ?: "All categories", listOf(null) + categories, { it ?: "All categories" },
                    { category = it })
                category?.let { current ->
                    TextButton(onClick = { rename = current; newName = current }) { Text("Rename category") }
                }
            } else if (category != null) {
                TextButton(onClick = { category = null }) { Text("Clear private category filter") }
            }
            if (visible.isEmpty()) Text("No activities for this date and category.")
        }
        if (observationSummary != null) {
            item {
                BehavioralObservationSection(observationSummary, simplifyPrivacy, layout)
            }
        }
        items(visible, key = { it.id }) { record ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(privateLabel(simplifyPrivacy, record.details.title, "Private activity"), style = MaterialTheme.typography.titleLarge)
                    Text(privateLabel(simplifyPrivacy, record.details.category, "Private category"))
                    Text("${localActivityTime(record.start, zone)} → ${localActivityTime(record.end!!, zone)}")
                    Text("${durationText(record.actual ?: 0)} · ${record.method.name} · ${record.confidence.name}")
                    val portion = (minOf(record.accountedEnd() ?: record.start, dayEnd) -
                        maxOf(record.start, dayStart)).coerceAtLeast(0)
                    if (portion != record.actual) Text("${durationText(portion)} on this date before overlap adjustment")
                    record.details.plannedMinutes?.let { Text("Planned $it min") }
                    Text("${record.details.intention.name} · ${ratingLabel(record.details.evaluation)}")
                    record.details.taskId?.let { id ->
                        Text("Task · ${privateLabel(simplifyPrivacy, tasks.find { it.id == id }?.details?.title ?: "Deleted task", "Private task")}")
                    }
                    if (!simplifyPrivacy) {
                        record.details.description?.let { Text(it) }
                        record.details.notes?.let { Text(it) }
                    }
                    Row {
                        TextButton(onClick = { vm.manual(record) }) { Text("Edit activity") }
                        TextButton(onClick = { deleteId = record.id }) { Text("Delete activity") }
                    }
                }
            }
        }
    }
    deleteId?.let { id ->
        ConfirmActivity("Delete this activity?", "Delete", { deleteId = null }) {
            records.firstOrNull { it.id == id }?.let(vm::delete)
            deleteId = null
        }
    }
    rename?.let { from ->
        AlertDialog(onDismissRequest = { rename = null }, title = { Text("Rename category") },
            text = {
                if (simplifyPrivacy) PrivateEditorNotice()
                else OutlinedTextField(newName, { newName = it }, label = { Text("Category name") })
            },
            dismissButton = { TextButton(onClick = { rename = null }) { Text("Cancel") } },
            confirmButton = {
                TextButton(enabled = !simplifyPrivacy && newName.isNotBlank(), onClick = {
                    vm.rename(from, newName.trim())
                    category = null
                    rename = null
                }) { Text("Rename") }
            })
    }
}

@Composable
internal fun ActivityForm(
    modifier: Modifier, vm: ActivityViewModel, form: ActivityEditor,
    tasks: List<Task>, categories: List<String>, zone: ZoneId,
    simplifyPrivacy: Boolean = false,
) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val record = form.record
    val details = record?.details
    var title by rememberSaveable(form.requestId) { mutableStateOf(details?.title ?: form.task?.details?.title.orEmpty()) }
    var description by rememberSaveable(form.requestId) { mutableStateOf(details?.description.orEmpty()) }
    var category by rememberSaveable(form.requestId) { mutableStateOf(details?.category ?: "Unclassified") }
    var task by rememberSaveable(form.requestId) { mutableStateOf(details?.taskId ?: form.task?.id) }
    var planned by rememberSaveable(form.requestId) {
        mutableStateOf((details?.plannedMinutes ?: form.plannedOverride ?: form.task?.details?.estimatedMinutes)?.toString().orEmpty())
    }
    var intention by rememberSaveable(form.requestId) { mutableStateOf(details?.intention ?: Intention.Unspecified) }
    var rating by rememberSaveable(form.requestId) { mutableStateOf(details?.evaluation) }
    var notes by rememberSaveable(form.requestId) { mutableStateOf(details?.notes.orEmpty()) }
    var start by rememberSaveable(form.requestId) {
        mutableStateOf(localActivityTime(record?.start ?: System.currentTimeMillis(), zone))
    }
    var end by rememberSaveable(form.requestId) {
        mutableStateOf(localActivityTime(record?.end ?: System.currentTimeMillis(), zone))
    }
    var estimate by rememberSaveable(form.requestId) { mutableStateOf("") }
    var error by rememberSaveable(form.requestId) { mutableStateOf<String?>(null) }
    var showOptional by rememberSaveable(form.requestId) { mutableStateOf(!form.timer) }
    BackHandler { if (!busy) vm.editor.value = null }
    Column(modifier.imePadding().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Heading(if (form.timer) "Start activity" else if (record == null) "Log activity" else "Edit activity")
        ActivityField(title, { title = it }, "Activity title", imeAction = if (form.timer && !showOptional) ImeAction.Done else ImeAction.Next)
        val taskChoices = (listOf(null) + tasks.map { it.id } + listOfNotNull(task)).distinct()
        val taskName: (String?) -> String = { id ->
            if (id == null) "No associated task" else tasks.find { it.id == id }?.details?.title ?: "Deleted task"
        }
        val submitForm = {
            try {
                val input = ActivityDetails(title.trim(), category.trim(), task, minutes(planned),
                    description.trim().ifEmpty { null }, intention, rating, notes.trim().ifEmpty { null })
                val from = if (form.timer) 0 else parseActivityTime(start, zone)
                val to = if (form.timer) 0 else parseActivityTime(end, zone)
                require(form.timer || to <= System.currentTimeMillis()) { "End must be in the past." }
                val actual = minutes(estimate)?.times(60_000L)
                    ?: record?.actual?.takeIf { from == record.start && to == record.end } ?: (to - from)
                vm.submit(form, input, from, to, actual)
            } catch (failure: IllegalArgumentException) {
                error = failure.message
            }
        }
        if (form.timer) {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = submitForm) { Text("Start timer") }
                TextButton(enabled = !busy, onClick = { vm.editor.value = null }) { Text("Back") }
            }
            TextButton(onClick = { showOptional = !showOptional }) {
                Text(if (showOptional) "Hide optional details" else "Optional details (category, plan, notes)")
            }
        }
        Column(Modifier.fillMaxWidth().animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (showOptional) {
                ActivityField(description, { description = it }, "Description")
                Options("Choose category", categories, { it }, { category = it })
                ActivityField(category, { category = it }, "Category")
                if (!simplifyPrivacy) Options(taskName(task), taskChoices, taskName, { task = it })
                ActivityField(planned, { planned = it }, "Planned minutes", numeric = true)
                Options(intention.name, Intention.entries, { it.name }, { intention = it })
                if (!form.timer) {
                    Text("Enter local date and time as YYYY-MM-DDTHH:MM. Include the UTC offset when a time occurs twice.")
                    ActivityField(start, { start = it }, "Start date and time")
                    ActivityField(end, { end = it }, "End date and time")
                    ActivityField(estimate, { estimate = it }, "Estimated minutes (optional)", numeric = true)
                    Text(if (record == null) "A blank estimate uses the time between start and end."
                        else "A blank estimate preserves the duration if the timestamps are unchanged.")
                    Options(ratingLabel(rating), listOf(null, 2, 1, 0, -1, -2), ::ratingLabel, { rating = it })
                }
                ActivityField(notes, { notes = it }, "Notes", imeAction = ImeAction.Done)
            }
        }
        if (!form.timer) {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = submitForm) { Text("Save activity") }
                TextButton(enabled = !busy, onClick = { vm.editor.value = null }) { Text("Back") }
            }
        }
    }
}

@Composable
internal fun ActivityMessages(vm: ActivityViewModel, simplifyPrivacy: Boolean = false) {
    val message by vm.error.collectAsStateWithLifecycle()
    val overlap by vm.overlap.collectAsStateWithLifecycle()
    message?.let {
        AlertDialog(onDismissRequest = { vm.error.value = null }, title = { Text("Activity") },
            text = { Text(privateLabel(simplifyPrivacy, it, "Activity operation unavailable.")) },
            confirmButton = { TextButton(onClick = { vm.error.value = null }) { Text("OK") } })
    }
    if (overlap != null) {
        AlertDialog(onDismissRequest = { vm.overlap.value = null }, title = { Text("Overlapping activity") },
            text = { Text("Keep both records, or go back to adjust the timing. Daily totals count shared time once.") },
            dismissButton = { TextButton(onClick = { vm.overlap.value = null }) { Text("Go back") } },
            confirmButton = { TextButton(onClick = vm::acceptOverlap) { Text("Keep both") } })
    }
}

@Composable
private fun ConfirmActivity(title: String, action: String, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) },
        dismissButton = { TextButton(onClick = dismiss) { Text("Keep") } },
        confirmButton = { TextButton(onClick = confirm) { Text(action) } })
}

@Composable
private fun ActivityField(
    value: String,
    change: (String) -> Unit,
    label: String,
    numeric: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
) {
    OutlinedTextField(
        value = value,
        onValueChange = change,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text,
            imeAction = imeAction,
        ),
    )
}

private fun minutes(input: String): Int? {
    if (input.isBlank()) return null
    return input.trim().toIntOrNull()?.takeIf { it >= 0 }
        ?: throw IllegalArgumentException("Enter a nonnegative whole number of minutes.")
}

@Composable
private fun BehavioralObservationSection(
    summary: DailyObservationSummary,
    simplifyPrivacy: Boolean,
    layout: AdaptiveLayout,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeading("Behavioral evidence · ${summary.date} (${summary.zone.id})")
            Text(
                "Read-only summary derived from existing local commitments and activities. Inspecting this view never writes records or changes policies. Optional cue, functional intent, and subjective ratings remain private in your manual note.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (simplifyPrivacy) {
                Text(
                    "Privacy mode active: action and activity titles are redacted.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (!summary.hasAnyObservation) {
                EmptyState(
                    "No behavioral observations for ${summary.date}",
                    "No owner-endorsed commitments or recorded activities were found for this date.",
                )
            } else if (layout == AdaptiveLayout.Expanded && summary.items.size > 1) {
                summary.items.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        pair.forEach { item ->
                            Box(Modifier.weight(1f)) {
                                BehavioralObservationItemCard(item, summary.zone, simplifyPrivacy)
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                summary.items.forEach { item ->
                    BehavioralObservationItemCard(item, summary.zone, simplifyPrivacy)
                }
            }
        }
    }
}

@Composable
private fun BehavioralObservationItemCard(
    item: BehavioralObservationItem,
    zone: ZoneId,
    simplifyPrivacy: Boolean,
) {
    val intendedLabel = when {
        item.intendedActionTitle == null -> "None / unknown"
        simplifyPrivacy -> "Private commitment"
        else -> item.intendedActionTitle
    }
    val actualLabel = when {
        item.actualActivityTitle == null -> "None recorded"
        simplifyPrivacy -> "Private activity"
        else -> item.actualActivityTitle
    }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.linkState.label, style = MaterialTheme.typography.labelLarge)
            Text("Intended action: $intendedLabel (${item.intendedActionSource.label})")
            Text(
                "Intended start: " + (item.intendedStart?.let { localActivityTime(it.toEpochMilli(), zone) }
                    ?: "Unknown (not set)"),
            )
            Text("Actual activity: $actualLabel (${item.actualStartSource.label})")
            Text(
                "Actual start: " + (item.actualStart?.let {
                    val conf = item.timingConfidence?.name ?: "Unknown"
                    "${localActivityTime(it.toEpochMilli(), zone)} · $conf"
                } ?: "Unknown (no recorded start)"),
            )
            Text("Initiation difference: ${item.initiationDifferenceLabel}")
            Text("Cue: ${item.cueLabel}")
            Text("Outcome: ${item.outcomeLabel}")
        }
    }
}

private fun localActivityTime(epoch: Long, zone: ZoneId): String =
    Instant.ofEpochMilli(epoch).atZone(zone).toOffsetDateTime().toString()

internal fun parseActivityTime(input: String, zone: ZoneId): Long {
    val value = input.trim().replace(' ', 'T')
    val offset = runCatching { OffsetDateTime.parse(value) }.getOrNull()
    val local = offset?.toLocalDateTime() ?: try {
        LocalDateTime.parse(value)
    } catch (_: DateTimeParseException) {
        throw IllegalArgumentException("Enter a valid local date and time.")
    }
    require(local.year in 1900..9999) { "Enter a year from 1900 through 9999." }
    val offsets = zone.rules.getValidOffsets(local)
    require(offsets.isNotEmpty()) { "This local time falls in a daylight-saving gap." }
    require(offset == null || offset.offset in offsets) { "That UTC offset is invalid for this local time." }
    require(offset != null || offsets.size == 1) {
        "This time occurs twice. Add an offset of ${offsets.joinToString(" or ")}."
    }
    return local.toInstant(offset?.offset ?: offsets.single()).toEpochMilli()
}

private fun ratingLabel(rating: Int?): String = when (rating) {
    2 -> "+2 Highly valuable"
    1 -> "+1 Beneficial"
    0 -> "0 Neutral"
    -1 -> "−1 Poorly aligned"
    -2 -> "−2 Strongly counterproductive"
    else -> "Unrated"
}

internal fun durationText(milliseconds: Long): String {
    val seconds = milliseconds / 1000
    return String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
}
