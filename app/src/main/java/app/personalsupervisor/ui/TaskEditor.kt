package app.personalsupervisor.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.personalsupervisor.domain.Task
import app.personalsupervisor.domain.TaskDetails
import app.personalsupervisor.domain.resolveDeadline
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

@Composable
internal fun TaskEditor(
    modifier: Modifier,
    task: Task?,
    zone: ZoneId,
    busy: Boolean,
    onClose: () -> Unit,
    onSave: (String?, TaskDetails) -> Unit,
) {
    val details = task?.details
    var title by rememberSaveable(task?.id) { mutableStateOf(details?.title.orEmpty()) }
    var description by rememberSaveable(task?.id) { mutableStateOf(details?.description.orEmpty()) }
    var category by rememberSaveable(task?.id) { mutableStateOf(details?.category.orEmpty()) }
    var goalId by rememberSaveable(task?.id) { mutableStateOf(details?.goalId.orEmpty()) }
    var importance by rememberSaveable(task?.id) { mutableIntStateOf(details?.importance ?: 0) }
    var estimate by rememberSaveable(task?.id) { mutableStateOf(details?.estimatedMinutes?.toString().orEmpty()) }
    var deadlineMillis by rememberSaveable(task?.id) { mutableStateOf(details?.deadline?.toEpochMilli()) }
    var error by rememberSaveable(task?.id) { mutableStateOf<String?>(null) }
    var invalidDeadline by rememberSaveable(task?.id) { mutableStateOf(false) }
    val deadline = deadlineMillis?.let(Instant::ofEpochMilli)
    val context = LocalContext.current

    Column(
        modifier.imePadding().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Heading(if (task == null) "New task" else "Edit task")
        Field(title, { title = it }, "Title (required)", busy)
        Field(description, { description = it }, "Description", busy, singleLine = false)
        Field(category, { category = it }, "Category", busy)
        Field(goalId, { goalId = it }, "Goal ID", busy)
        Text("Importance: $importance/10")
        Slider(
            value = importance.toFloat(),
            modifier = Modifier.semantics { contentDescription = "Importance" },
            onValueChange = { importance = it.roundToInt() },
            valueRange = 0f..10f,
            steps = 9,
            enabled = !busy,
        )
        Field(estimate, { estimate = it }, "Estimated minutes", busy, numeric = true, imeAction = ImeAction.Done)
        Text(deadline?.let { "Deadline: ${it.localText(zone)}" } ?: "No deadline")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !busy, onClick = {
                val initial = (deadline ?: Instant.now()).atZone(zone)
                DatePickerDialog(context, { _, year, month, day ->
                    TimePickerDialog(context, { _, hour, minute ->
                        val local = LocalDateTime.of(year, month + 1, day, hour, minute)
                        val selected = local.resolveDeadline(zone)
                        invalidDeadline = selected == null
                        if (selected != null) deadlineMillis = selected.toEpochMilli()
                    }, initial.hour, initial.minute, DateFormat.is24HourFormat(context)).show()
                }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
            }) { Text("Choose deadline") }
            if (deadline != null || invalidDeadline) {
                TextButton(enabled = !busy, onClick = { deadlineMillis = null; invalidDeadline = false }) {
                    Text("Clear")
                }
            }
        }
        if (invalidDeadline) {
            Text("That local time does not exist. Choose another time or clear the deadline.",
                color = MaterialTheme.colorScheme.error)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && !invalidDeadline, onClick = {
                val duration = estimate.trim()
                val minutes = duration.toIntOrNull()
                if (duration.isNotEmpty() && minutes == null) {
                    error = "Enter a whole number of minutes."
                } else {
                    val validated = try {
                        TaskDetails(title.trim(), description.optional(), category.optional(),
                            goalId.optional(), importance, minutes, deadline)
                    } catch (invalid: IllegalArgumentException) {
                        error = invalid.message
                        null
                    }
                    if (validated != null) {
                        error = null
                        onSave(task?.id, validated)
                    }
                }
            }) { Text("Save task") }
            TextButton(enabled = !busy, onClick = onClose) { Text("Cancel") }
        }
    }
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    busy: Boolean,
    singleLine: Boolean = true,
    numeric: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        enabled = !busy,
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text,
            imeAction = imeAction,
        ),
    )
}

private fun String.optional(): String? = trim().ifEmpty { null }
