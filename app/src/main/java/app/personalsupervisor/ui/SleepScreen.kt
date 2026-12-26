package app.personalsupervisor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.personalsupervisor.data.SleepRepository
import app.personalsupervisor.domain.SleepLog
import app.personalsupervisor.domain.computeSleepAnalysis
import app.personalsupervisor.domain.formatMinutesOfDay
import app.personalsupervisor.domain.formatSleepDuration
import app.personalsupervisor.domain.resolveOvernightSleepWindow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal class SleepViewModel(
    private val repository: SleepRepository,
) : ViewModel() {
    val error = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)
    val logs = repository.logs.catch { error.value = "Could not load sleep logs." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun dismissError() {
        error.value = null
    }

    fun saveLog(
        id: Long?,
        localDate: LocalDate,
        bedtimeEpochMillis: Long,
        sleepEpochMillis: Long,
        wakeEpochMillis: Long,
        note: String?,
        onSuccess: () -> Unit = {},
    ) {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            error.value = null
            try {
                repository.saveLog(id, localDate, bedtimeEpochMillis, sleepEpochMillis, wakeEpochMillis, note)
                onSuccess()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                error.value = failure.message ?: "Could not save sleep log."
            } finally {
                busy.value = false
            }
        }
    }

    fun deleteLog(id: Long) {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            error.value = null
            try {
                repository.deleteLog(id)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                error.value = failure.message ?: "Could not delete sleep log."
            } finally {
                busy.value = false
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SleepScreen(
    modifier: Modifier,
    vm: SleepViewModel,
    now: Instant,
    zone: ZoneId,
    clock: ClockPresentation,
    simplifyPrivacy: Boolean,
    close: () -> Unit,
) {
    val logs by vm.logs.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val vmError by vm.error.collectAsStateWithLifecycle()
    val today = now.atZone(zone).toLocalDate()
    val twelveHour = clock == ClockPresentation.TwelveHour

    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var dateText by rememberSaveable { mutableStateOf(today.toString()) }
    var bedtimeText by rememberSaveable { mutableStateOf("23:00") }
    var sleepText by rememberSaveable { mutableStateOf("23:20") }
    var wakeText by rememberSaveable { mutableStateOf("07:00") }
    var noteText by rememberSaveable { mutableStateOf("") }
    var formError by rememberSaveable { mutableStateOf<String?>(null) }
    var analysisDays by rememberSaveable { mutableStateOf(7) }
    var confirmDeleteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showLogForm by rememberSaveable { mutableStateOf(false) }
    val formExpanded = showLogForm || editingId != null || logs.isEmpty()

    val analysis = remember(logs, today, zone, analysisDays) {
        computeSleepAnalysis(logs, today, zone, analysisDays)
    }

    BackHandler(onBack = close)

    Column(
        modifier.imePadding().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenTopBar(onBack = close)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Heading("Sleep")
            if (logs.isNotEmpty() && editingId == null) {
                Button(onClick = { showLogForm = !showLogForm }) {
                    Text(if (showLogForm) "Close" else "+ Log sleep")
                }
            }
        }
        Text(
            "Local sleep tracking and deterministic averages over recorded nights. Times use 24h HH:mm input.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        vmError?.let { msg ->
            WarningNotice(msg)
        }

        // Collapsible Quick Log Form (stays out of the way when logs exist so analysis sits at top)
        if (formExpanded) {
        SurfaceCard(Modifier.fillMaxWidth()) {
            SectionHeading(if (editingId != null) "Edit sleep log" else "Log sleep")
            OutlinedTextField(
                value = dateText,
                onValueChange = { dateText = it; formError = null },
                label = { Text("Wake date (YYYY-MM-DD)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = bedtimeText,
                    onValueChange = { bedtimeText = it; formError = null },
                    label = { Text("Bedtime") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = sleepText,
                    onValueChange = { sleepText = it; formError = null },
                    label = { Text("Asleep") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = wakeText,
                    onValueChange = { wakeText = it; formError = null },
                    label = { Text("Wake") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = if (simplifyPrivacy) ImeAction.Done else ImeAction.Next),
                    modifier = Modifier.weight(1f),
                )
            }
            if (!simplifyPrivacy) {
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Optional note") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            formError?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !busy,
                    onClick = {
                        val parsedDate = runCatching { LocalDate.parse(dateText.trim()) }.getOrNull()
                        val parsedBed = runCatching { LocalTime.parse(bedtimeText.trim()) }.getOrNull()
                        val parsedSleep = runCatching { LocalTime.parse(sleepText.trim()) }.getOrNull()
                        val parsedWake = runCatching { LocalTime.parse(wakeText.trim()) }.getOrNull()
                        if (parsedDate == null || parsedBed == null || parsedSleep == null || parsedWake == null) {
                            formError = "Enter date as YYYY-MM-DD and times as HH:mm (e.g. 23:30)."
                            return@Button
                        }
                        val window = try {
                            resolveOvernightSleepWindow(parsedDate, parsedBed, parsedSleep, parsedWake, zone)
                        } catch (failure: IllegalArgumentException) {
                            formError = failure.message ?: "Invalid sleep timestamps."
                            return@Button
                        }
                        vm.saveLog(
                            id = editingId,
                            localDate = parsedDate,
                            bedtimeEpochMillis = window.first,
                            sleepEpochMillis = window.second,
                            wakeEpochMillis = window.third,
                            note = if (simplifyPrivacy) null else noteText,
                            onSuccess = {
                                editingId = null
                                noteText = ""
                                formError = null
                                showLogForm = false
                            },
                        )
                    },
                ) {
                    Text(if (editingId != null) "Update sleep log" else "Save sleep log")
                }
                if (editingId != null) {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            editingId = null
                            noteText = ""
                            formError = null
                            showLogForm = false
                        },
                    ) { Text("Cancel edit") }
                }
            }
        }
        }

        // Simple Analysis Card
        SurfaceCard(Modifier.fillMaxWidth()) {
            SectionHeading("Sleep analysis")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(7, 14).forEach { days ->
                    FilterChip(
                        selected = analysisDays == days,
                        onClick = { analysisDays = days },
                        label = { Text("Last $days days") },
                    )
                }
            }
            Text(
                "${analysis.loggedNights} / ${analysis.daysRequested} nights logged",
                style = MaterialTheme.typography.titleSmall.tabular(),
            )
            if (analysis.loggedNights == 0) {
                EmptyState(
                    "No sleep logs in the last $analysisDays days",
                    "Log a night above to see average duration, latency, and schedule consistency.",
                )
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricDisplay(
                        "Avg sleep duration",
                        analysis.averageDurationMinutes?.let(::formatSleepDuration) ?: "—",
                        Modifier.weight(1f),
                    )
                    MetricDisplay(
                        "Avg latency",
                        analysis.averageLatencyMinutes?.let { "${it}m" } ?: "—",
                        Modifier.weight(1f),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricDisplay(
                        "Avg bedtime",
                        analysis.averageBedtimeMinutesFromMidnight?.let { formatMinutesOfDay(it, twelveHour) } ?: "—",
                        Modifier.weight(1f),
                    )
                    MetricDisplay(
                        "Avg wake-up",
                        analysis.averageWakeMinutesFromMidnight?.let { formatMinutesOfDay(it, twelveHour) } ?: "—",
                        Modifier.weight(1f),
                    )
                }
                Text(
                    "Schedule consistency (spread): bedtime ${analysis.bedtimeSpreadMinutes ?: 0}m · " +
                        "wake-up ${analysis.wakeSpreadMinutes ?: 0}m",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Recent Sleep History
        SurfaceCard(Modifier.fillMaxWidth()) {
            SectionHeading("Recent sleep history (${logs.size})")
            if (logs.isEmpty()) {
                EmptyState("No sleep logs recorded", "Your recorded nights will appear here.")
            } else {
                val timeFmt = remember(twelveHour) {
                    DateTimeFormatter.ofPattern(if (twelveHour) "h:mm a" else "HH:mm", Locale.getDefault())
                }
                logs.take(30).forEach { log ->
                    val bedLocal = Instant.ofEpochMilli(log.bedtimeEpochMillis).atZone(zone).toLocalTime()
                    val sleepLocal = Instant.ofEpochMilli(log.sleepEpochMillis).atZone(zone).toLocalTime()
                    val wakeLocal = Instant.ofEpochMilli(log.wakeEpochMillis).atZone(zone).toLocalTime()
                    SurfaceCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(log.localDate.toString(), style = MaterialTheme.typography.titleSmall.tabular())
                            Text(
                                formatSleepDuration(log.durationMinutes),
                                style = MaterialTheme.typography.titleSmall.tabular(),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            "Bed ${bedLocal.format(timeFmt)} → Asleep ${sleepLocal.format(timeFmt)} → Wake ${wakeLocal.format(timeFmt)}",
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "Time to fall asleep: ${log.latencyMinutes}m",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!simplifyPrivacy) {
                            log.note?.let { n ->
                                Text(n, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                enabled = !busy,
                                onClick = {
                                    editingId = log.id
                                    dateText = log.localDate.toString()
                                    val editFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
                                    bedtimeText = bedLocal.format(editFmt)
                                    sleepText = sleepLocal.format(editFmt)
                                    wakeText = wakeLocal.format(editFmt)
                                    noteText = log.note.orEmpty()
                                    formError = null
                                },
                            ) { Text("Edit") }
                            TextButton(
                                enabled = !busy,
                                onClick = { confirmDeleteId = log.id },
                            ) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }

    confirmDeleteId?.let { id ->
        AlertDialog(
            onDismissRequest = { confirmDeleteId = null },
            title = { Text("Delete sleep log?") },
            text = { Text("Removes this recorded night from local sleep logs and averages.") },
            dismissButton = { TextButton(onClick = { confirmDeleteId = null }) { Text("Keep") } },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteId = null
                        vm.deleteLog(id)
                    },
                ) { Text("Delete") }
            },
        )
    }
}
