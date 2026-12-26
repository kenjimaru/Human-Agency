package app.personalsupervisor.ui

import android.app.DatePickerDialog
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.core.content.edit
import app.personalsupervisor.data.HabitRepository
import app.personalsupervisor.domain.Habit
import app.personalsupervisor.domain.HabitCadenceType
import app.personalsupervisor.domain.HabitDayDot
import app.personalsupervisor.domain.HabitStage
import app.personalsupervisor.domain.HABIT_FORMATION_REFERENCE_DAYS
import app.personalsupervisor.domain.HABIT_TARGET_DAY_PRESETS
import app.personalsupervisor.domain.computeHabitProgress
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal class HabitsViewModel(
    private val repository: HabitRepository,
) : ViewModel() {
    val error = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)
    val habits = repository.habits
        .catch { error.value = "Could not load habits." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val checkIns = repository.checkIns
        .catch { error.value = "Could not load habit check-ins." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun saveHabit(
        id: Long? = null,
        title: String,
        cadenceType: HabitCadenceType,
        targetPerWeek: Int,
        archived: Boolean = false,
        onSuccess: () -> Unit = {},
    ) {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            error.value = null
            try {
                repository.saveHabit(id, title, cadenceType, targetPerWeek, archived)
                onSuccess()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                error.value = failure.message ?: "Could not save habit."
            } finally {
                busy.value = false
            }
        }
    }

    fun toggleCheckIn(habitId: Long, date: LocalDate) {
        viewModelScope.launch {
            error.value = null
            try {
                repository.toggleCheckIn(habitId, date)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                error.value = failure.message ?: "Could not update check-in."
            }
        }
    }

    fun setArchived(id: Long, archived: Boolean) {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            error.value = null
            try {
                repository.setArchived(id, archived)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                error.value = failure.message ?: "Could not update habit."
            } finally {
                busy.value = false
            }
        }
    }

    fun deleteHabit(id: Long) {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            error.value = null
            try {
                repository.deleteHabit(id)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                error.value = failure.message ?: "Could not delete habit."
            } finally {
                busy.value = false
            }
        }
    }
}

@Composable
internal fun TodayHabitsCard(
    vm: HabitsViewModel,
    today: LocalDate,
    simplifyPrivacy: Boolean,
    onOpenHabits: () -> Unit,
) {
    val habits by vm.habits.collectAsStateWithLifecycle()
    val checkIns by vm.checkIns.collectAsStateWithLifecycle()
    val active = remember(habits) { habits.filter { !it.archived } }
    val doneCount = remember(active, checkIns, today) {
        active.count { h -> computeHabitProgress(h, checkIns, today).completedToday }
    }

    SurfaceCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            SectionHeading("Today's Habits")
            if (active.isNotEmpty()) {
                Text(
                    "$doneCount / ${active.size} done",
                    style = MaterialTheme.typography.labelLarge.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (active.isEmpty()) {
            Text(
                "No habits added yet. Add simple daily or weekly habits to check them off in one tap.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            active.take(6).forEach { habit ->
                val progress = computeHabitProgress(habit, checkIns, today)
                val displayTitle = privateLabel(simplifyPrivacy, habit.title, "Private habit")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable(role = Role.Checkbox) { vm.toggleCheckIn(habit.id, today) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HabitCheckCircle(completed = progress.completedToday, label = displayTitle)
                    Column(Modifier.weight(1f)) {
                        Text(displayTitle, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${progress.completedThisWeek} / ${habit.targetPerWeek} this week",
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SevenDayDots(progress.lastSevenDays)
                }
            }
        }
        FlushActionLink("Open habits", onClick = onOpenHabits)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HabitsScreen(
    modifier: Modifier,
    vm: HabitsViewModel,
    today: LocalDate,
    simplifyPrivacy: Boolean,
) {
    val habits by vm.habits.collectAsStateWithLifecycle()
    val checkIns by vm.checkIns.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()

    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var titleDraft by rememberSaveable { mutableStateOf("") }
    var cadenceName by rememberSaveable { mutableStateOf(HabitCadenceType.DAILY.storageValue) }
    var weeklyTarget by rememberSaveable { mutableIntStateOf(3) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteHabit by remember { mutableStateOf<Habit?>(null) }

    val context = LocalContext.current
    val targetPrefs = remember(context) {
        context.getSharedPreferences("human_agency_habit_targets", Context.MODE_PRIVATE)
    }
    var targetVersion by remember { mutableIntStateOf(0) }
    var targetDays by rememberSaveable { mutableIntStateOf(HABIT_FORMATION_REFERENCE_DAYS) }
    var showAddForm by rememberSaveable { mutableStateOf(false) }
    val cadence = HabitCadenceType.fromStorage(cadenceName)
    val activeHabits = remember(habits) { habits.filter { !it.archived } }
    val archivedHabits = remember(habits) { habits.filter { it.archived } }
    val formExpanded = showAddForm || editingId != null || activeHabits.isEmpty()

    Column(
        modifier.imePadding().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Heading("Habits")
            if (!simplifyPrivacy && activeHabits.isNotEmpty() && editingId == null) {
                Button(onClick = { showAddForm = !showAddForm }) {
                    Text(if (showAddForm) "Close" else "+ Add habit")
                }
            }
        }
        Text(
            "Tap a habit to check it off for today. Default is ${HABIT_FORMATION_REFERENCE_DAYS} days (Lally et al., 2009), adjustable per habit — missing a single day won't reset your progress.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        error?.let { msg -> WarningNotice(privateLabel(simplifyPrivacy, msg, "Habit update unavailable.")) }

        // Collapsible Quick Add / Edit Form (stays out of the way when you have habits)
        if (formExpanded) {
        SurfaceCard(Modifier.fillMaxWidth()) {
            SectionHeading(if (editingId != null) "Edit habit" else "Add habit")
            if (simplifyPrivacy) {
                PrivateEditorNotice()
            } else {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    label = { Text("Habit title (e.g. Read 20 pages, Walk)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = cadence == HabitCadenceType.DAILY,
                        onClick = { cadenceName = HabitCadenceType.DAILY.storageValue },
                        label = { Text("Daily") },
                    )
                    FilterChip(
                        selected = cadence == HabitCadenceType.WEEKLY_TARGET,
                        onClick = { cadenceName = HabitCadenceType.WEEKLY_TARGET.storageValue },
                        label = { Text("$weeklyTarget / week") },
                    )
                }
                if (cadence == HabitCadenceType.WEEKLY_TARGET) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..6).forEach { count ->
                            FilterChip(
                                selected = weeklyTarget == count,
                                onClick = { weeklyTarget = count },
                                label = { Text("$count") },
                            )
                        }
                    }
                }
                Text(
                    "Target formation days (simple ~21d · average 66d · complex 90–120d)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HABIT_TARGET_DAY_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = targetDays == preset,
                            onClick = { targetDays = preset },
                            label = { Text("${preset}d") },
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !busy && titleDraft.isNotBlank(),
                        onClick = {
                            val target = if (cadence == HabitCadenceType.DAILY) 7 else weeklyTarget
                            val savedEditingId = editingId
                            val chosenTargetDays = targetDays
                            vm.saveHabit(
                                id = savedEditingId,
                                title = titleDraft,
                                cadenceType = cadence,
                                targetPerWeek = target,
                                onSuccess = {
                                    if (savedEditingId != null) {
                                        targetPrefs.edit { putInt("habit_$savedEditingId", chosenTargetDays) }
                                        targetVersion++
                                    } else {
                                        targetPrefs.edit { putInt("pending_title_${titleDraft.trim().lowercase()}", chosenTargetDays) }
                                        targetVersion++
                                    }
                                    editingId = null
                                    titleDraft = ""
                                    cadenceName = HabitCadenceType.DAILY.storageValue
                                    targetDays = HABIT_FORMATION_REFERENCE_DAYS
                                    showAddForm = false
                                },
                            )
                        },
                    ) {
                        Text(if (editingId != null) "Update habit" else "Add habit")
                    }
                    if (editingId != null) {
                        TextButton(onClick = {
                            editingId = null
                            titleDraft = ""
                            cadenceName = HabitCadenceType.DAILY.storageValue
                            targetDays = HABIT_FORMATION_REFERENCE_DAYS
                            showAddForm = false
                        }) { Text("Cancel edit") }
                    }
                }
            }
        }
        }

        // Today's Habits List
        SectionHeading("Today's habits (${activeHabits.size})")
        if (activeHabits.isEmpty()) {
            EmptyState(
                "No active habits",
                "Add a daily or weekly habit above to track it with one tap.",
            )
        } else {
            activeHabits.forEach { habit ->
                val habitTargetDays = remember(habit.id, habit.title, targetVersion) {
                    val byId = targetPrefs.getInt("habit_${habit.id}", 0)
                    if (byId in 7..365) byId
                    else {
                        val byTitle = targetPrefs.getInt("pending_title_${habit.title.trim().lowercase()}", 0)
                        if (byTitle in 7..365) {
                            targetPrefs.edit {
                                putInt("habit_${habit.id}", byTitle)
                                remove("pending_title_${habit.title.trim().lowercase()}")
                            }
                            byTitle
                        } else HABIT_FORMATION_REFERENCE_DAYS
                    }
                }
                val progress = computeHabitProgress(habit, checkIns, today, habitTargetDays)
                val displayTitle = privateLabel(simplifyPrivacy, habit.title, "Private habit")
                SurfaceCard(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Checkbox) { vm.toggleCheckIn(habit.id, today) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        HabitCheckCircle(completed = progress.completedToday, label = displayTitle)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(displayTitle, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${habit.cadenceLabel} · ${progress.completedThisWeek} / ${habit.targetPerWeek} this week" +
                                    " · ${progress.currentStreakDays}-day streak (best ${progress.longestStreakDays})",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Surface(
                            color = if (progress.stage == HabitStage.STRONG) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            contentColor = if (progress.stage == HabitStage.STRONG) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            shape = CircleShape,
                        ) {
                            Text(
                                "${progress.strengthPercent}%",
                                style = MaterialTheme.typography.labelLarge.tabular(),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }

                    // 66-Day Habit Strength Bar & Diagnostics
                    Column(
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        LinearProgressIndicator(
                            progress = { (progress.strengthPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                        Text(
                            "${progress.stage.label} · ${progress.consistency30dPercent}% 30d · ${progress.targetFormationDays}d goal · ${progress.totalCheckIns} total",
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            progress.diagnosticNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    // 30-day mini heatmap strip (tap any dot to toggle past check-in)
                    if (progress.lastThirtyDays.isNotEmpty()) {
                        ThirtyDayHeatmap(progress.lastThirtyDays) { date ->
                            vm.toggleCheckIn(habit.id, date)
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SevenDayDots(progress.lastSevenDays) { date ->
                            vm.toggleCheckIn(habit.id, date)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            TextButton(onClick = {
                                val picker = DatePickerDialog(
                                    context,
                                    { _, year, month, day ->
                                        val picked = LocalDate.of(year, month + 1, day)
                                        if (!picked.isAfter(today)) {
                                            vm.toggleCheckIn(habit.id, picked)
                                        }
                                    },
                                    today.year,
                                    today.monthValue - 1,
                                    today.dayOfMonth,
                                )
                                picker.datePicker.maxDate = System.currentTimeMillis()
                                picker.show()
                            }) { Text("Past day") }
                            if (!simplifyPrivacy) {
                                TextButton(onClick = {
                                    editingId = habit.id
                                    titleDraft = habit.title
                                    cadenceName = habit.cadenceType.storageValue
                                    targetDays = habitTargetDays
                                    if (habit.cadenceType == HabitCadenceType.WEEKLY_TARGET) {
                                        weeklyTarget = habit.targetPerWeek.coerceIn(1, 6)
                                    }
                                }) { Text("Edit") }
                            }
                            TextButton(onClick = { vm.setArchived(habit.id, true) }) { Text("Archive") }
                            TextButton(onClick = { confirmDeleteHabit = habit }) { Text("Delete") }
                        }
                    }
                }
            }
        }

        // Archived Habits
        if (archivedHabits.isNotEmpty()) {
            SurfaceCard(
                Modifier.fillMaxWidth().animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
            ) {
                TextButton(onClick = { showArchived = !showArchived }) {
                    Text(
                        if (showArchived) "Hide archived habits (${archivedHabits.size})"
                        else "Archived habits (${archivedHabits.size})",
                    )
                }
                if (showArchived) {
                    archivedHabits.forEach { habit ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                privateLabel(simplifyPrivacy, habit.title, "Private habit"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { vm.setArchived(habit.id, false) }) { Text("Restore") }
                            TextButton(onClick = { confirmDeleteHabit = habit }) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }

    confirmDeleteHabit?.let { habit ->
        AlertDialog(
            onDismissRequest = { confirmDeleteHabit = null },
            title = { Text("Delete habit?") },
            text = { Text("Removes this habit and all of its check-in history from this device.") },
            dismissButton = { TextButton(onClick = { confirmDeleteHabit = null }) { Text("Keep") } },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteHabit = null
                    vm.deleteHabit(habit.id)
                }) { Text("Delete") }
            },
        )
    }
}

@Composable
private fun HabitCheckCircle(completed: Boolean, label: String) {
    val bg = if (completed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest
    val border = if (completed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.5.dp, border, CircleShape)
            .semantics {
                contentDescription = if (completed) "$label completed today" else "Mark $label done today"
            },
        contentAlignment = Alignment.Center,
    ) {
        if (completed) {
            Icon(
                AppIcons.Habits,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SevenDayDots(
    dots: List<HabitDayDot>,
    onToggleDate: (LocalDate) -> Unit = {},
) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        dots.forEach { dot ->
            val fill = if (dot.completed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest
            val stroke = if (dot.completed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Box(
                Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(fill)
                    .border(1.dp, stroke, CircleShape)
                    .clickable { onToggleDate(dot.date) }
                    .semantics {
                        contentDescription = if (dot.completed) "${dot.date}: done" else "${dot.date}: not done"
                    },
            )
        }
        Spacer(Modifier.width(2.dp))
    }
}

@Composable
private fun ThirtyDayHeatmap(
    days: List<HabitDayDot>,
    onToggleDate: (LocalDate) -> Unit = {},
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    ) {
        days.forEach { dot ->
            val fill = if (dot.completed) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHighest
            }
            Box(
                Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(fill)
                    .clickable { onToggleDate(dot.date) }
                    .semantics {
                        contentDescription = if (dot.completed) "${dot.date}: done" else "${dot.date}: missed"
                    },
            )
        }
    }
}
