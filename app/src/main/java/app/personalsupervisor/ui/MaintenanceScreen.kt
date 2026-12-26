package app.personalsupervisor.ui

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalsupervisor.domain.OccurrenceStatus
import app.personalsupervisor.domain.RecurrenceRule
import app.personalsupervisor.domain.RecurrenceRuleStatus
import app.personalsupervisor.domain.currentCanonicalOccurrenceDate
import java.time.Instant
import java.time.ZoneId

private enum class MaintenanceCadence(val label: String, val days: Int) {
    Daily("Daily", 1),
    Weekly("Weekly", 7),
    Biweekly("Biweekly", 14),
    Monthly("Monthly", 30),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MaintenanceScreen(
    modifier: Modifier,
    operational: OperationalViewModel?,
    now: Instant,
    zone: ZoneId,
    simplifyPrivacy: Boolean,
) {
    val today = now.atZone(zone).toLocalDate()

    if (operational == null) {
        Column(modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Heading("Maintenance")
            EmptyState("Maintenance unavailable", "Recurring upkeep repository is unavailable.")
        }
        return
    }

    val rules by operational.rules.collectAsStateWithLifecycle()
    val occurrences by operational.occurrences.collectAsStateWithLifecycle()
    val busy by operational.busy.collectAsStateWithLifecycle()
    val error by operational.error.collectAsStateWithLifecycle()

    LaunchedEffect(today, zone, rules.size) {
        operational.refreshOccurrences(zone)
    }

    var titleDraft by rememberSaveable { mutableStateOf("") }
    var noteDraft by rememberSaveable { mutableStateOf("") }
    var cadenceName by rememberSaveable { mutableStateOf(MaintenanceCadence.Weekly.name) }
    var showAddForm by rememberSaveable { mutableStateOf(false) }
    val cadence = MaintenanceCadence.entries.firstOrNull { it.name == cadenceName } ?: MaintenanceCadence.Weekly
    var confirmDeleteRule by remember { mutableStateOf<RecurrenceRule?>(null) }

    val occurrenceList = occurrences.orEmpty()
    val ruleById = remember(rules) { rules.associateBy { it.id } }
    val dueOrOverdue = remember(occurrenceList, today) {
        occurrenceList
            .filter { it.status == OccurrenceStatus.Open && !it.scheduledLocalDate.isAfter(today) }
            .sortedBy { it.scheduledLocalDate }
    }
    val completedOrResolved = remember(occurrenceList) {
        occurrenceList
            .filter { it.status != OccurrenceStatus.Open }
            .sortedByDescending { it.resolvedAt ?: it.updatedAt }
    }
    val activeRulesWithoutDue = remember(rules, dueOrOverdue) {
        val dueRuleIds = dueOrOverdue.mapTo(mutableSetOf()) { it.ruleId }
        rules.filter { it.status == RecurrenceRuleStatus.Active && it.id !in dueRuleIds }
    }

    Column(
        modifier.imePadding().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Heading("Maintenance")
            if (!simplifyPrivacy && rules.isNotEmpty()) {
                Button(onClick = { showAddForm = !showAddForm }) {
                    Text(if (showAddForm) "Close" else "+ Add chore")
                }
            }
        }
        Text(
            "Recurring chores and upkeep (separate from personal habits). Completing an item records its completion timestamp and schedules the next due date.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        error?.let { msg ->
            WarningNotice(privateLabel(simplifyPrivacy, msg, "Maintenance operation unavailable."))
        }

        // Collapsible Add Maintenance Item (collapsed by default once rules exist)
        if (showAddForm || rules.isEmpty()) {
        SurfaceCard(Modifier.fillMaxWidth()) {
            SectionHeading("Add maintenance item")
            if (simplifyPrivacy) {
                PrivateEditorNotice()
            } else {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    label = { Text("Item title (e.g. Wash dishes, Laundry)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MaintenanceCadence.entries.forEach { option ->
                        FilterChip(
                            selected = cadence == option,
                            onClick = { cadenceName = option.name },
                            label = { Text(option.label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    label = { Text("Optional notes") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    enabled = !busy && titleDraft.isNotBlank(),
                    onClick = {
                        val cleanTitle = titleDraft.trim()
                        val cleanNote = noteDraft.trim().takeIf { it.isNotEmpty() }
                        val combinedLabel = if (cleanNote != null) "$cleanTitle · $cleanNote" else cleanTitle
                        operational.createRule(
                            label = combinedLabel,
                            cadenceDays = cadence.days,
                            anchorDate = today,
                            zone = zone,
                            taskId = null,
                        )
                        titleDraft = ""
                        noteDraft = ""
                        showAddForm = false
                    },
                ) {
                    Text("Add maintenance item")
                }
            }
        }
        }

        // Due / Overdue Queue
        SurfaceCard(Modifier.fillMaxWidth()) {
            SectionHeading("Due / Overdue (${dueOrOverdue.size})")
            if (dueOrOverdue.isEmpty()) {
                EmptyState("No maintenance items due", "All recurring chores are up to date for today.")
            } else {
                dueOrOverdue.forEach { occ ->
                    val rule = ruleById[occ.ruleId]
                    val isOverdue = occ.scheduledLocalDate.isBefore(today)
                    val title = privateLabel(simplifyPrivacy, rule?.label ?: "Maintenance item", "Private maintenance item")
                    SurfaceCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            StatusIndicator(if (isOverdue) StatusKind.Overdue else StatusKind.Pending)
                        }
                        Text(
                            "Scheduled: ${occ.scheduledLocalDate}" +
                                (rule?.let { " · Every ${it.cadenceDays} day(s)" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !busy,
                                onClick = {
                                    operational.setOccurrenceStatus(occ, OccurrenceStatus.Completed, null)
                                },
                            ) { Text("Mark done") }
                            OutlinedButton(
                                enabled = !busy,
                                onClick = {
                                    operational.setOccurrenceStatus(occ, OccurrenceStatus.Deferred, null)
                                },
                            ) { Text("Defer") }
                            TextButton(
                                enabled = !busy,
                                onClick = {
                                    operational.setOccurrenceStatus(occ, OccurrenceStatus.Skipped, null)
                                },
                            ) { Text("Skip") }
                        }
                    }
                }
            }
        }

        // Upcoming / Completed
        SurfaceCard(Modifier.fillMaxWidth()) {
            SectionHeading("Upcoming & Completed")
            if (activeRulesWithoutDue.isEmpty() && completedOrResolved.isEmpty()) {
                EmptyState("No upcoming or completed items", "Add a recurring chore above to begin.")
            } else {
                activeRulesWithoutDue.forEach { rule ->
                    val current = currentCanonicalOccurrenceDate(rule, today)
                    val nextDue = current?.let {
                        if (!it.isAfter(today)) it.plusDays(rule.cadenceDays.toLong()) else it
                    }
                    SurfaceCard(Modifier.fillMaxWidth()) {
                        Text(
                            privateLabel(simplifyPrivacy, rule.label, "Private maintenance item"),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            "Next due: ${nextDue ?: "—"} · Every ${rule.cadenceDays} day(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            enabled = !busy,
                            onClick = { confirmDeleteRule = rule },
                        ) { Text("Delete item") }
                    }
                }
                completedOrResolved.take(15).forEach { occ ->
                    val rule = ruleById[occ.ruleId]
                    val title = privateLabel(simplifyPrivacy, rule?.label ?: "Maintenance item", "Private maintenance item")
                    SurfaceCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            StatusIndicator(
                                if (occ.status == OccurrenceStatus.Completed) StatusKind.Completed else StatusKind.Pending,
                            )
                        }
                        Text(
                            "${occ.status.name} · Scheduled ${occ.scheduledLocalDate}" +
                                (occ.resolvedAt?.let { " · Resolved ${it.localText(zone)}" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    confirmDeleteRule?.let { rule ->
        AlertDialog(
            onDismissRequest = { confirmDeleteRule = null },
            title = { Text("Delete maintenance item?") },
            text = { Text("Removes this recurring maintenance schedule and its occurrences.") },
            dismissButton = { TextButton(onClick = { confirmDeleteRule = null }) { Text("Keep") } },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteRule = null
                        operational.deleteRule(rule.id)
                    },
                ) { Text("Delete") }
            },
        )
    }
}
