package app.personalsupervisor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalsupervisor.domain.ActivityRecord
import app.personalsupervisor.domain.OccurrenceStatus
import app.personalsupervisor.domain.Task
import app.personalsupervisor.domain.TaskStatus
import app.personalsupervisor.domain.computeHabitProgress
import app.personalsupervisor.domain.computeSleepAnalysis
import app.personalsupervisor.domain.formatSleepDuration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIMELINE_CLOCK_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal fun formatClockRange(startMillis: Long, endMillis: Long, zone: ZoneId): String {
    val start = Instant.ofEpochMilli(startMillis).atZone(zone).toLocalTime().format(TIMELINE_CLOCK_FMT)
    val end = Instant.ofEpochMilli(endMillis).atZone(zone).toLocalTime().format(TIMELINE_CLOCK_FMT)
    return "$start – $end"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TodayTimelineScreen(
    modifier: Modifier,
    records: List<ActivityRecord>,
    tasks: List<Task>,
    habitsVm: HabitsViewModel,
    sleepVm: SleepViewModel,
    operationalVm: OperationalViewModel?,
    today: LocalDate,
    zone: ZoneId,
    simplifyPrivacy: Boolean,
    onOpenHistory: () -> Unit,
    onOpenSleep: () -> Unit,
    onOpenMaintenance: () -> Unit,
) {
    val habits by habitsVm.habits.collectAsStateWithLifecycle()
    val checkIns by habitsVm.checkIns.collectAsStateWithLifecycle()
    val sleepLogs by sleepVm.logs.collectAsStateWithLifecycle()
    val occurrences = operationalVm?.occurrences?.collectAsStateWithLifecycle()?.value.orEmpty()
    val rules = operationalVm?.rules?.collectAsStateWithLifecycle()?.value.orEmpty()

    val dayStart = remember(today, zone) { today.atStartOfDay(zone).toInstant().toEpochMilli() }
    val dayEnd = remember(today, zone) { today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() }

    val todayActivities = remember(records, dayStart, dayEnd) {
        records
            .filter { !it.active && it.start < dayEnd && ((it.end ?: it.start) > dayStart || it.start >= dayStart) }
            .sortedByDescending { it.start }
    }
    val totalFocusMillis = remember(todayActivities) {
        todayActivities.sumOf { it.actual ?: 0L }
    }
    val categoryTotals = remember(todayActivities) {
        todayActivities
            .groupBy { it.details.category }
            .mapValues { (_, list) -> list.sumOf { it.actual ?: 0L } }
            .entries
            .sortedByDescending { it.value }
    }
    val finishedTodayTasks = remember(tasks, today, zone) {
        tasks
            .filter { it.status == TaskStatus.Completed && it.completedAt?.atZone(zone)?.toLocalDate() == today }
            .sortedByDescending { it.completedAt }
    }
    val activeHabits = remember(habits) { habits.filter { !it.archived } }
    val habitsDoneToday = remember(activeHabits, checkIns, today) {
        activeHabits.count { computeHabitProgress(it, checkIns, today).completedToday }
    }
    val sleep7d = remember(sleepLogs, today, zone) { computeSleepAnalysis(sleepLogs, today, zone, 7) }
    val dueMaintenance = remember(occurrences, today) {
        occurrences.filter { it.status == OccurrenceStatus.Open && !it.scheduledLocalDate.isAfter(today) }
    }
    val ruleById = remember(rules) { rules.associateBy { it.id } }

    Column(
        modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Heading("Today")
                Text(
                    today.toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = false, onClick = onOpenSleep, label = { Text("Sleep") })
                FilterChip(selected = false, onClick = onOpenMaintenance, label = { Text("Chores") })
                FilterChip(selected = false, onClick = onOpenHistory, label = { Text("History") })
            }
        }

        // Daily Snapshot Metrics
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SurfaceCard(Modifier.weight(1f)) {
                Text(
                    durationText(totalFocusMillis),
                    style = MaterialTheme.typography.titleLarge.tabular(),
                    color = MaterialTheme.colorScheme.primary,
                )
                Text("Logged today", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SurfaceCard(Modifier.weight(1f)) {
                Text(
                    if (activeHabits.isEmpty()) "—" else "$habitsDoneToday / ${activeHabits.size}",
                    style = MaterialTheme.typography.titleLarge.tabular(),
                    color = MaterialTheme.colorScheme.primary,
                )
                Text("Habits done", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SurfaceCard(Modifier.weight(1f)) {
                Text(
                    sleep7d.averageDurationMinutes?.let(::formatSleepDuration) ?: "—",
                    style = MaterialTheme.typography.titleLarge.tabular(),
                    color = MaterialTheme.colorScheme.primary,
                )
                Text("7d sleep avg", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Category Focus Breakdown Bar Chart
        if (categoryTotals.isNotEmpty() && totalFocusMillis > 0L) {
            SurfaceCard(Modifier.fillMaxWidth()) {
                SectionHeading("Time by category")
                categoryTotals.take(5).forEach { (cat, ms) ->
                    val fraction = (ms.toFloat() / totalFocusMillis.toFloat()).coerceIn(0.05f, 1f)
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                privateLabel(simplifyPrivacy, cat, "Private"),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                durationText(ms),
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                    }
                }
            }
        }

        // Today's Activities
        SurfaceCard(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionHeading("Activities (${todayActivities.size})")
                TextButton(onClick = onOpenHistory) { Text("All history") }
            }
            if (todayActivities.isEmpty()) {
                Text(
                    "No finished timers logged today yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                todayActivities.forEach { rec ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                        Column(Modifier.weight(1f)) {
                            Text(
                                privateLabel(simplifyPrivacy, rec.details.title, "Private activity"),
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                            )
                            Text(
                                "${formatClockRange(rec.start, rec.end ?: rec.start, zone)} · ${privateLabel(simplifyPrivacy, rec.details.category, "Private")}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            durationText(rec.actual ?: 0L),
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        // Completed Tasks Today (with Finished timestamps)
        if (finishedTodayTasks.isNotEmpty()) {
            SurfaceCard(Modifier.fillMaxWidth()) {
                SectionHeading("Finished tasks (${finishedTodayTasks.size})")
                finishedTodayTasks.forEach { task ->
                    val ts = task.completedAt?.atZone(zone)?.toLocalTime()?.format(TIMELINE_CLOCK_FMT).orEmpty()
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "✓ " + privateLabel(simplifyPrivacy, task.details.title, "Private task"),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            ts,
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        // Due Maintenance Summary
        if (dueMaintenance.isNotEmpty()) {
            SurfaceCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionHeading("Due maintenance (${dueMaintenance.size})")
                    TextButton(onClick = onOpenMaintenance) { Text("Open") }
                }
                dueMaintenance.take(4).forEach { occ ->
                    val label = ruleById[occ.ruleId]?.label ?: "Chore"
                    Text(
                        "• " + privateLabel(simplifyPrivacy, label, "Private chore") + " (${occ.scheduledLocalDate})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
