package app.personalsupervisor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.personalsupervisor.data.OperationalRepository
import app.personalsupervisor.data.StrategicMissionRepository
import app.personalsupervisor.data.plan
import app.personalsupervisor.domain.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal class StrategicMissionViewModel(
    private val repository: StrategicMissionRepository,
) : ViewModel() {
    val busy = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    val objectives = repository.objectives
        .catch { error.value = "Could not load strategic objectives." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val missions = repository.missions
        .map<List<DailyMission>, List<DailyMission>?> { it }
        .catch { error.value = "Could not load daily missions."; emit(null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun dismissError() {
        error.value = null
    }

    fun createObjective(label: String, rationale: String? = null, onSuccess: () -> Unit = {}) = runAction(onSuccess) {
        repository.createObjective(label, rationale)
    }

    fun updateObjectiveStatus(objective: StrategicObjective, status: ObjectiveStatus) = runAction {
        repository.updateObjective(
            id = objective.id,
            expectedRevision = objective.revision,
            label = objective.label,
            rationale = objective.rationale,
            status = status,
        )
    }

    fun deleteObjective(id: String) = runAction {
        repository.deleteObjective(id)
    }

    fun saveMission(
        date: LocalDate,
        zone: ZoneId,
        intention: String,
        completionCriterion: String? = null,
        objectiveId: String? = null,
        taskId: String? = null,
        expectedRevision: Int? = null,
        onSuccess: () -> Unit = {},
    ) = runAction(onSuccess) {
        repository.saveDailyMission(
            localDate = date,
            zone = zone,
            intention = intention,
            completionCriterion = completionCriterion,
            objectiveId = objectiveId,
            taskId = taskId,
            expectedRevision = expectedRevision,
        )
    }

    fun setMissionStatus(mission: DailyMission, status: DailyMissionStatus) = runAction {
        repository.setMissionStatus(mission.id, mission.revision, status)
    }

    fun detachUnavailableLinks(mission: DailyMission, detachObjective: Boolean, detachTask: Boolean) = runAction {
        repository.detachUnavailableLinks(mission.id, mission.revision, detachObjective, detachTask)
    }

    fun deleteMission(id: String) = runAction {
        repository.deleteMission(id)
    }

    private fun runAction(onSuccess: () -> Unit = {}, block: suspend () -> Unit) {
        if (!busy.compareAndSet(false, true)) return
        error.value = null
        viewModelScope.launch {
            try {
                block()
                onSuccess()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (stale: StaleMissionRevisionException) {
                error.value = stale.message ?: "Mission changed concurrently. Review and retry."
            } catch (invalid: IllegalArgumentException) {
                error.value = invalid.message ?: "Check the mission details."
            } catch (_: Exception) {
                error.value = "Could not save strategic mission changes."
            } finally {
                busy.value = false
            }
        }
    }
}

internal class OperationalViewModel(
    private val repository: OperationalRepository,
) : ViewModel() {
    val busy = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    val specs = repository.specs
        .catch { error.value = "Could not load execution specs." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val rules = repository.rules
        .catch { error.value = "Could not load recurrence rules." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val occurrences = repository.occurrences
        .map<List<RecurrenceOccurrence>, List<RecurrenceOccurrence>?> { it }
        .catch { error.value = "Could not load recurrence occurrences."; emit(null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val activityContexts = repository.activityContexts
        .catch { error.value = "Could not load activity contexts." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun dismissError() { error.value = null }

    fun saveSpec(taskId: String, nextAction: String?, criterion: String?, expectedRevision: Int?) = runAction {
        repository.saveExecutionSpec(taskId, nextAction, criterion, expectedRevision)
    }

    fun clearSpec(taskId: String) = runAction {
        repository.clearExecutionSpec(taskId)
    }

    fun createRule(label: String, cadenceDays: Int, anchorDate: LocalDate, zone: ZoneId, taskId: String? = null) = runAction {
        repository.createRecurrenceRule(label, cadenceDays, anchorDate, zone, taskId)
        repository.ensureCurrentOccurrences(zone)
    }

    fun updateRuleStatus(rule: RecurrenceRule, status: RecurrenceRuleStatus) = runAction {
        repository.updateRecurrenceRule(rule.id, rule.revision, rule.label, rule.cadenceDays, status)
    }

    fun deleteRule(id: String, deleteOccurrences: Boolean = true) = runAction {
        repository.deleteRecurrenceRule(id, deleteOccurrences)
    }

    fun refreshOccurrences(zone: ZoneId) = runAction {
        repository.ensureCurrentOccurrences(zone)
    }

    fun setOccurrenceStatus(occ: RecurrenceOccurrence, status: OccurrenceStatus, note: String? = null) = runAction {
        repository.setOccurrenceStatus(occ.id, occ.revision, status, note)
    }

    fun deleteOccurrence(id: String) = runAction {
        repository.deleteOccurrence(id)
    }

    fun saveActivityContext(activityId: String, category: FunctionalCategory, intent: FunctionalIntent, expectedRevision: Int?) = runAction {
        repository.saveActivityContext(activityId, category, intent, expectedRevision)
    }

    fun clearActivityContext(activityId: String) = runAction {
        repository.clearActivityContext(activityId)
    }

    private fun runAction(block: suspend () -> Unit) {
        if (!busy.compareAndSet(false, true)) return
        error.value = null
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (stale: StaleOperationalRevisionException) {
                error.value = stale.message ?: "Record changed concurrently. Refresh and retry."
            } catch (invalid: IllegalArgumentException) {
                error.value = invalid.message ?: "Check the entered details."
            } catch (_: Exception) {
                error.value = "Could not save operational changes."
            } finally {
                busy.value = false
            }
        }
    }
}

internal data class MissionDraftState(
    val intention: String = "",
    val criterion: String = "",
    val objectiveId: String? = null,
    val taskId: String? = null,
    val dirty: Boolean = false,
    val prefilledKey: String? = null,
)

internal fun syncMissionDraft(
    current: MissionDraftState,
    todayMission: DailyMission?,
    simplifyPrivacy: Boolean,
): MissionDraftState {
    if (simplifyPrivacy) {
        // Never prefill or retain auto-populated private mission text under Privacy Mode,
        // while preserving any review-selected taskId owned by "Choose for review".
        return if (!current.dirty && current.prefilledKey != null) {
            MissionDraftState(taskId = current.taskId)
        } else {
            current
        }
    }
    if (todayMission != null) {
        val key = "${todayMission.id}:${todayMission.revision}"
        if (current.prefilledKey != key && !current.dirty) {
            return MissionDraftState(
                intention = todayMission.intention,
                criterion = todayMission.completionCriterion.orEmpty(),
                objectiveId = todayMission.objectiveId,
                taskId = todayMission.taskId ?: current.taskId,
                dirty = false,
                prefilledKey = key,
            )
        }
        return current
    }
    return if (current.prefilledKey != null && !current.dirty) {
        MissionDraftState(taskId = current.taskId)
    } else {
        current
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DecisionSupportScreen(
    modifier: Modifier,
    tasks: List<Task>,
    records: List<ActivityRecord>,
    planning: PlanningViewModel,
    accountability: AccountabilityViewModel,
    activity: ActivityViewModel,
    strategic: StrategicMissionViewModel? = null,
    operational: OperationalViewModel? = null,
    now: Instant,
    zone: ZoneId,
    layout: AdaptiveLayout,
    simplifyPrivacy: Boolean,
    close: () -> Unit,
    decisionInputsReady: Boolean = true,
    openMaintenance: Boolean = false,
) {
    val settings by planning.settings.collectAsStateWithLifecycle()
    val revisions by planning.revisions.collectAsStateWithLifecycle()
    val staleIds by planning.staleIds.collectAsStateWithLifecycle()
    val commitments by accountability.commitments.collectAsStateWithLifecycle()
    val busy by accountability.busy.collectAsStateWithLifecycle()
    val activityBusy by activity.busy.collectAsStateWithLifecycle()
    val reading by activity.reading.collectAsStateWithLifecycle()
    val objectives = strategic?.objectives?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val observedMissions = strategic?.missions?.collectAsStateWithLifecycle()?.value
    val missions = observedMissions.orEmpty()
    val strategicBusy = strategic?.busy?.collectAsStateWithLifecycle()?.value ?: false
    val strategicError = strategic?.error?.collectAsStateWithLifecycle()?.value
    val savedSpecs = operational?.specs?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val savedRules = operational?.rules?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val savedOccurrences = operational?.occurrences?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val savedActivityContexts = operational?.activityContexts?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val opBusy = operational?.busy?.collectAsStateWithLifecycle()?.value ?: false
    val opError = operational?.error?.collectAsStateWithLifecycle()?.value

    val decisionMetadata by planning.decisionMetadata.collectAsStateWithLifecycle()
    val metadata = decisionMetadata.orEmpty()

    val today = now.atZone(zone).toLocalDate()
    val yesterday = today.minusDays(1)
    val todayMission = missions.firstOrNull { it.localDate == today }
    val yesterdayMission = missions.firstOrNull { it.localDate == yesterday }
    val acceptedRev = acceptedPlanForHome(revisions, today)
    val proposedRev = revisions.firstOrNull { it.date == today.toString() && it.state == "Proposed" }
    val acceptedPlan = remember(acceptedRev) { acceptedRev?.plan() }
    val proposedPlan = remember(proposedRev) { proposedRev?.plan() }
    val active = records.firstOrNull { it.active }
    val endorsedCommitment = commitments.firstOrNull { it.status.executing() }
    val proposedCommitment = commitments.firstOrNull { it.status == CommitmentStatus.Proposed }

    val snapshot = remember(
        now, zone, tasks, metadata, settings, records, active,
        acceptedPlan, acceptedRev, staleIds, proposedPlan, endorsedCommitment, proposedCommitment,
    ) {
        deriveStrategicDecisionSupport(
            now = now,
            zone = zone,
            tasks = tasks,
            metadata = metadata,
            settings = settings ?: PlanningSettings(),
            recentActivities = records.filter { !it.active }.takeLast(10),
            active = active,
            acceptedPlanTitle = acceptedPlan?.next?.title,
            acceptedPlanTaskId = acceptedPlan?.next?.taskId,
            acceptedPlanStale = isStaleAcceptedPlan(acceptedRev, today, today.atStartOfDay(zone).toInstant()) ||
                staleIds?.contains(acceptedRev?.id) == true,
            proposedPlanTitle = proposedPlan?.next?.title,
            endorsedCommitment = endorsedCommitment,
            proposedCommitment = proposedCommitment,
        )
    }

    var selectedTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var missionDraft by rememberSaveable(today.toString()) { mutableStateOf("") }
    var criterionDraft by rememberSaveable(today.toString()) { mutableStateOf("") }
    var linkedObjectiveId by rememberSaveable(today.toString()) { mutableStateOf<String?>(null) }
    var missionDirty by rememberSaveable(today.toString()) { mutableStateOf(false) }
    var prefilledMissionKey by rememberSaveable(today.toString()) { mutableStateOf<String?>(null) }
    var confirmClearMission by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteMissionId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDeleteObjectiveId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDeleteRuleId by rememberSaveable { mutableStateOf<String?>(null) }
    var showObjectives by rememberSaveable { mutableStateOf(false) }
    var showActionMaintenance by rememberSaveable(openMaintenance) { mutableStateOf(openMaintenance) }
    var nextActionDraft by rememberSaveable(selectedTaskId ?: "none") { mutableStateOf("") }
    var executionCriterionDraft by rememberSaveable(selectedTaskId ?: "none") { mutableStateOf("") }
    var previewCategory by rememberSaveable { mutableStateOf(FunctionalCategory.Unknown.name) }
    var previewIntent by rememberSaveable { mutableStateOf(FunctionalIntent.Unknown.name) }
    var newObjectiveLabel by rememberSaveable { mutableStateOf("") }
    var showExcluded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(todayMission?.id, todayMission?.revision, simplifyPrivacy) {
        val synced = syncMissionDraft(
            current = MissionDraftState(
                intention = missionDraft,
                criterion = criterionDraft,
                objectiveId = linkedObjectiveId,
                taskId = selectedTaskId,
                dirty = missionDirty,
                prefilledKey = prefilledMissionKey,
            ),
            todayMission = todayMission,
            simplifyPrivacy = simplifyPrivacy,
        )
        missionDraft = synced.intention
        criterionDraft = synced.criterion
        linkedObjectiveId = synced.objectiveId
        selectedTaskId = synced.taskId
        missionDirty = synced.dirty
        prefilledMissionKey = synced.prefilledKey
    }

    BackHandler(onBack = close)

    Column(
        modifier.imePadding().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenTopBar(onBack = close) {
            TextButton(onClick = { planning.route.value = "plan" }) { Text("Daily plan") }
            TextButton(onClick = { planning.route.value = "recovery" }) { Text("I'm losing direction") }
        }
        Heading("Decision options")
        Text(
            "Owner-invoked decision support (v${snapshot.version}). Viewing options, typing a draft, or saving a daily mission never creates a commitment, changes plans, or stops active timers.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (simplifyPrivacy) {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    "Privacy mode active: missions, objectives, task titles, and reasons are redacted.",
                    Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        strategicError?.let { msg ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(privateLabel(simplifyPrivacy, msg, "Mission operation unavailable."), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { strategic?.dismissError() }) { Text("Dismiss") }
                }
            }
        }

        // Durable Daily Mission Card (Schema 9)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeading("Daily mission ($today)")
                if (todayMission != null) {
                    val health = resolveMissionLinks(todayMission, objectives, tasks)
                    Text(
                        "Saved daily mission · ${todayMission.status.name} (rev ${todayMission.revision} · ${todayMission.zoneId})",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Text(
                        if (simplifyPrivacy) "Private daily mission" else todayMission.intention,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    todayMission.completionCriterion?.let { crit ->
                        Text(
                            if (simplifyPrivacy) "Completion criterion hidden in privacy mode" else "Criterion: $crit",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (!simplifyPrivacy) {
                        health.objective?.let { obj ->
                            Text("Objective: ${obj.label} (${obj.status.name})", style = MaterialTheme.typography.bodySmall)
                        }
                        if (health.objectiveMissing) {
                            WarningNotice("Linked objective was deleted. Review or detach this link.")
                        } else if (health.objectiveInactive) {
                            WarningNotice("Linked objective is ${health.objective?.status?.name?.lowercase()}.")
                        }
                        health.task?.let { linked ->
                            Text("Linked task: ${linked.details.title} (${linked.status.name})", style = MaterialTheme.typography.bodySmall)
                        }
                        if (health.taskMissing) {
                            WarningNotice("Linked task was deleted. Review or detach this link.")
                        } else if (health.taskUnavailable) {
                            WarningNotice("Linked task is ${health.task?.status?.name?.lowercase()}.")
                        }
                    } else if (health.hasWarning) {
                        WarningNotice("One or more linked items need review.")
                    }
                    if (strategic != null) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (todayMission.status != DailyMissionStatus.Deferred) {
                                TextButton(
                                    enabled = !strategicBusy,
                                    onClick = { strategic.setMissionStatus(todayMission, DailyMissionStatus.Deferred) },
                                ) { Text("Defer mission") }
                            }
                            if (todayMission.status != DailyMissionStatus.Cleared) {
                                TextButton(
                                    enabled = !strategicBusy,
                                    onClick = { confirmClearMission = true },
                                ) { Text("Clear mission") }
                            }
                            if (health.objectiveMissing || health.taskMissing) {
                                TextButton(
                                    enabled = !strategicBusy,
                                    onClick = {
                                        strategic.detachUnavailableLinks(
                                            todayMission,
                                            detachObjective = health.objectiveMissing,
                                            detachTask = health.taskMissing,
                                        )
                                    },
                                ) { Text("Detach unavailable link") }
                            }
                            TextButton(
                                enabled = !strategicBusy,
                                onClick = { confirmDeleteMissionId = todayMission.id },
                            ) { Text("Delete mission") }
                        }
                    }
                } else {
                    Text(
                        if (observedMissions == null) "Mission status unavailable or still loading."
                        else "No daily mission saved for $today. Choose one only if useful; a mission is not an obligation or timer.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                if (yesterdayMission != null) {
                    Text(
                        if (simplifyPrivacy) "Yesterday ($yesterday): private mission recorded (not carried over)"
                        else "Yesterday ($yesterday, not carried over): ${yesterdayMission.intention} (${yesterdayMission.status.name})",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                if (simplifyPrivacy && strategic != null) PrivateEditorNotice()
                if (!simplifyPrivacy && strategic != null && observedMissions != null) {
                    OutlinedTextField(
                        value = missionDraft,
                        onValueChange = {
                            missionDraft = it
                            missionDirty = true
                        },
                        label = { Text("Mission intention (unsaved draft)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = criterionDraft,
                        onValueChange = {
                            criterionDraft = it
                            missionDirty = true
                        },
                        label = { Text("Optional completion criterion") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val activeObjectives = objectives.filter { it.status == ObjectiveStatus.Active }
                    if (activeObjectives.isNotEmpty()) {
                        val currentObjLabel = activeObjectives.firstOrNull { it.id == linkedObjectiveId }?.label
                            ?: "No linked objective"
                        Options(
                            "Link objective: $currentObjLabel",
                            listOf<StrategicObjective?>(null) + activeObjectives,
                            { it?.label ?: "No linked objective" },
                            {
                                linkedObjectiveId = it?.id
                                missionDirty = true
                            },
                        )
                    }
                    if (missionDirty && missionDraft.isNotBlank()) {
                        Text("Unsaved draft — tap Save daily mission to persist.", style = MaterialTheme.typography.bodySmall)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !strategicBusy && missionDraft.isNotBlank(),
                            onClick = {
                                strategic.saveMission(
                                    date = today,
                                    zone = zone,
                                    intention = missionDraft,
                                    completionCriterion = criterionDraft.takeIf { it.isNotBlank() },
                                    objectiveId = linkedObjectiveId,
                                    taskId = selectedTaskId,
                                    expectedRevision = todayMission?.revision,
                                    onSuccess = {
                                        missionDirty = false
                                        prefilledMissionKey = null
                                        missionDraft = ""
                                        criterionDraft = ""
                                    },
                                )
                            },
                        ) { Text(if (todayMission == null) "Save daily mission" else "Replace daily mission") }
                        if (missionDirty && todayMission != null) {
                            TextButton(
                                onClick = {
                                    missionDraft = todayMission.intention
                                    criterionDraft = todayMission.completionCriterion.orEmpty()
                                    linkedObjectiveId = todayMission.objectiveId
                                    selectedTaskId = todayMission.taskId
                                    missionDirty = false
                                    prefilledMissionKey = "${todayMission.id}:${todayMission.revision}"
                                },
                            ) { Text("Reset to saved") }
                        } else if (missionDraft.isNotBlank() || criterionDraft.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    missionDraft = ""
                                    criterionDraft = ""
                                    missionDirty = false
                                },
                            ) { Text("Discard draft") }
                        }
                    }
                }
            }
        }

        // Optional Strategic Objectives management (Schema 9)
        if (strategic != null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { showObjectives = !showObjectives }) {
                        Text(
                            if (showObjectives) "Hide strategic objectives (${objectives.size})"
                            else "Strategic objectives (${objectives.size})",
                        )
                    }
                    if (showObjectives) {
                        if (simplifyPrivacy) {
                            Text("${objectives.size} objective(s) stored; labels hidden in privacy mode.")
                        } else {
                            OutlinedTextField(
                                value = newObjectiveLabel,
                                onValueChange = { newObjectiveLabel = it },
                                label = { Text("New strategic objective (optional)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                enabled = !strategicBusy && newObjectiveLabel.isNotBlank(),
                                onClick = {
                                    strategic.createObjective(newObjectiveLabel, onSuccess = { newObjectiveLabel = "" })
                                },
                            ) { Text("Add objective") }
                            objectives.forEach { obj ->
                                OutlinedCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("${obj.label} · ${obj.status.name} (rev ${obj.revision})")
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (obj.status != ObjectiveStatus.Active) {
                                                TextButton(
                                                    enabled = !strategicBusy,
                                                    onClick = { strategic.updateObjectiveStatus(obj, ObjectiveStatus.Active) },
                                                ) { Text("Activate") }
                                            }
                                            if (obj.status != ObjectiveStatus.Deferred) {
                                                TextButton(
                                                    enabled = !strategicBusy,
                                                    onClick = { strategic.updateObjectiveStatus(obj, ObjectiveStatus.Deferred) },
                                                ) { Text("Defer") }
                                            }
                                            if (obj.status != ObjectiveStatus.Archived) {
                                                TextButton(
                                                    enabled = !strategicBusy,
                                                    onClick = { strategic.updateObjectiveStatus(obj, ObjectiveStatus.Archived) },
                                                ) { Text("Archive") }
                                            }
                                            TextButton(
                                                enabled = !strategicBusy,
                                                onClick = { confirmDeleteObjectiveId = obj.id },
                                            ) { Text("Delete") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Situational awareness & authority card
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionHeading("Current situation")
                Text(if (settings == null || !decisionInputsReady) "Available work time unknown"
                    else "Available working time: ${snapshot.availableMinutes} min")
                Text(
                    "Reported capacity: " + (snapshot.knownCapacity?.let { "$it/10" } ?: "Unknown (not reported)"),
                )
                if (snapshot.insideProtectedPeriod) {
                    Text("Protected recovery or fixed commitment window is active.")
                }
                if (snapshot.paused) {
                    Text("Unsolicited planning assistance is paused; manual owner-invoked review remains available.")
                }
                snapshot.authority.currentAction?.let { act ->
                    val label = if (simplifyPrivacy) "Private active timer" else act.title
                    Text("${DecisionRole.CurrentAction.label}: $label")
                    if (act.relationship != ActionRelationship.None) {
                        Text(act.relationship.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                snapshot.authority.endorsedDecision?.let { endorsed ->
                    val label = if (simplifyPrivacy) "Private owner-endorsed objective" else endorsed.title
                    Text(
                        "${endorsed.source}: $label" + if (endorsed.stale) " (stale)" else "",
                    )
                } ?: Text("No owner-endorsed daily commitment or accepted plan is active.")
            }
        }

        val optionsReady = decisionMetadata != null && settings != null && !snapshot.paused &&
            !snapshot.insideProtectedPeriod && decisionInputsReady
        // Competing deadlines / greedy counterexample honesty
        snapshot.competingDeadlineWarning?.takeIf { optionsReady }?.let { warning ->
            Card(Modifier.fillMaxWidth()) {
                Text(
                    if (simplifyPrivacy) {
                        "Competing deadlines detected among feasible tasks; heuristic ordering is not globally optimal."
                    } else {
                        warning
                    },
                    Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        // Neutral empty / protected guidance
        when {
            snapshot.paused -> Text("Planning assistance is paused. Manual actions remain available.")
            snapshot.insideProtectedPeriod -> Text("Protected rest or commitment is active.")
            !optionsReady -> Text("Decision inputs unavailable or still loading.")
        }
        snapshot.neutralGuidance?.takeIf { optionsReady }?.let { guidance ->
            EmptyState("No guaranteed feasible option right now", guidance)
        }

        // 0 to 3 feasible alternatives
        if (optionsReady && snapshot.options.isNotEmpty()) {
            SectionHeading("Feasible options (${snapshot.options.size} of up to 3) · ${DecisionRole.Suggestion.label}")
            val renderCard: @Composable (DecisionCandidate) -> Unit = { option ->
                val isSelected = selectedTaskId == option.taskId
                val task = tasks.firstOrNull { it.id == option.taskId && it.isActive }
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            if (simplifyPrivacy) "Private feasible option" else option.title,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            if (simplifyPrivacy) "Duration estimate: ${option.estimatedMinutes} min"
                            else option.estimateUncertainty,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        option.deadline?.let { Text("Deadline: ${it.localText(zone)}") }
                        if (!simplifyPrivacy) {
                            Text(option.reason, style = MaterialTheme.typography.bodyMedium)
                            option.smallestStep?.let { Text("Next step: $it", style = MaterialTheme.typography.bodySmall) }
                            option.goalId?.let { Text("Linked objective: $it", style = MaterialTheme.typography.bodySmall) }
                            option.constraints.forEach { WarningNotice(it) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!isSelected) {
                                OutlinedButton(onClick = { selectedTaskId = option.taskId }) {
                                    Text("Choose for review")
                                }
                            } else {
                                TextButton(onClick = { selectedTaskId = null }) { Text("Clear choice") }
                                if (task != null) {
                                    Button(
                                        enabled = !busy,
                                        onClick = {
                                            val block = acceptedRev?.blockFor(task.id)
                                            accountability.propose(task, acceptedRev?.takeIf { block != null }, block)
                                            planning.route.value = "accountability"
                                        },
                                    ) { Text("Propose commitment") }
                                    if (active == null) {
                                        OutlinedButton(
                                            enabled = !activityBusy,
                                            onClick = {
                                                activity.start(task, option.estimatedMinutes)
                                                close()
                                            },
                                        ) { Text("Start activity") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (layout == AdaptiveLayout.Expanded && snapshot.options.size > 1) {
                snapshot.options.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        pair.forEach { option -> Box(Modifier.weight(1f)) { renderCard(option) } }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                snapshot.options.forEach { renderCard(it) }
            }
        }

        // Conditional clarification options (unknown duration / fit)
        if (optionsReady && snapshot.conditionalOptions.isNotEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionHeading("Needs clarification (not guaranteed feasible)")
                    snapshot.conditionalOptions.take(5).forEach { item ->
                        Text(
                            (if (simplifyPrivacy) "Private task" else item.title) + " · " + item.missingInfoReason,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        // Excluded / blocked task explanations
        if (optionsReady && snapshot.excludedTasks.isNotEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { showExcluded = !showExcluded }) {
                        Text(
                            if (showExcluded) "Hide excluded tasks (${snapshot.excludedTasks.size})"
                            else "Show excluded tasks (${snapshot.excludedTasks.size})",
                        )
                    }
                    if (showExcluded) {
                        snapshot.excludedTasks.forEach { item ->
                            Text(
                                (if (simplifyPrivacy) "Private excluded task" else item.title) +
                                    if (simplifyPrivacy) " · Excluded by current constraints" else " · ${item.reason}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }

        // Order 008D: Collapsible owner-invoked Action, Maintenance & Recovery review (zero extra taps on normal flows)
        val maintenanceOverview = remember(tasks, metadata, now, zone) {
            deriveMaintenanceOverview(tasks, metadata, now, zone)
        }
        val recoverySummary = remember(settings, records, active, reading, now, zone) {
            deriveRecoveryAndRecreationSummary(
                settings = settings ?: PlanningSettings(),
                records = records,
                active = active,
                reading = reading,
                now = now,
                zone = zone,
            )
        }
        val reviewTask = remember(selectedTaskId, tasks, active, todayMission) {
            tasks.firstOrNull { it.id == selectedTaskId }
                ?: active?.details?.taskId?.let { id -> tasks.firstOrNull { it.id == id } }
                ?: todayMission?.taskId?.let { id -> tasks.firstOrNull { it.id == id } }
                ?: tasks.firstOrNull { it.isActive }
        }
        val reviewCommitmentId = remember(reviewTask, commitments) {
            reviewTask?.let { t ->
                commitments.firstOrNull {
                    it.taskId == t.id && (it.status == CommitmentStatus.Accepted || it.status == CommitmentStatus.InProgress)
                }?.id ?: commitments.firstOrNull { it.taskId == t.id }?.id
            }
        }
        val reviewReports by remember(reviewCommitmentId) {
            reviewCommitmentId?.let { accountability.reports(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList())
        }.collectAsStateWithLifecycle(initialValue = emptyList())
        val executionReview = remember(reviewTask, todayMission, commitments, reviewReports, records, active, now, zone) {
            reviewTask?.let {
                deriveExecutionReview(
                    task = it,
                    mission = todayMission,
                    commitments = commitments,
                    reports = reviewReports,
                    activities = records,
                    activeActivity = active,
                    now = now,
                    zone = zone,
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { showActionMaintenance = !showActionMaintenance }) {
                    Text(
                        if (showActionMaintenance) "Hide action, maintenance & recovery"
                        else "Action, maintenance & recovery",
                    )
                }
                if (showActionMaintenance) {
                    // D1: Concrete next action & observable outcome evidence
                    SectionHeading("Execution & outcome review")
                    if (executionReview == null) {
                        Text(
                            "No active task selected. Choose any option above or create a task to review action and outcome evidence.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        Text(
                            (if (simplifyPrivacy) "Private task" else executionReview.taskTitle) +
                                " · Status: ${executionReview.taskStatus.name}",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        val recordedMins = executionReview.recordedDurationMillis / 60_000L
                        Text(
                            "Recorded effort (not completion): ${executionReview.recordedActivityCount} session(s), $recordedMins min" +
                                if (executionReview.hasUncertainTiming) " (includes uncertain timing)" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (!simplifyPrivacy) {
                            executionReview.taskNotes?.let {
                                Text("Task notes (not a dedicated next-action field): $it", style = MaterialTheme.typography.bodySmall)
                            }
                            executionReview.missionCriterion?.let {
                                Text(
                                    "Mission criterion (${executionReview.linkedMissionStatus?.name ?: "Selected"} — owner-evaluated, never inferred from task status): $it",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            executionReview.commitmentCriteria?.let {
                                Text("Commitment criteria: $it", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        executionReview.outcomeEvidence.forEach { ev ->
                            val line = when (ev) {
                                is OutcomeEvidence.OwnerDeclaredTaskCompleted ->
                                    "Outcome: Owner marked task completed."
                                is OutcomeEvidence.OwnerReportedProgress ->
                                    if (simplifyPrivacy) "Outcome: Owner submitted progress report (${ev.status.name})."
                                    else "Outcome: Progress report (${ev.status.name})" + (ev.note?.let { " — $it" } ?: "")
                                is OutcomeEvidence.OwnerDeclaredCommitmentCompleted ->
                                    "Outcome: Owner marked linked commitment completed."
                                OutcomeEvidence.NoRecordedOutcome ->
                                    "Outcome: None recorded yet (session duration does not imply completion)."
                            }
                            Text(line, style = MaterialTheme.typography.bodySmall)
                        }
                        if (!simplifyPrivacy) {
                            val savedSpec = savedSpecs.firstOrNull { it.taskId == executionReview.taskId }
                            if (savedSpec != null) {
                                Text(
                                    "Saved execution spec (rev ${savedSpec.revision}): " +
                                        (savedSpec.nextAction ?: "No next action") + " · " +
                                        (savedSpec.completionCriterion ?: "No criterion"),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            OutlinedTextField(
                                value = nextActionDraft,
                                onValueChange = { nextActionDraft = it },
                                label = { Text("Smallest next action") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = executionCriterionDraft,
                                onValueChange = { executionCriterionDraft = it },
                                label = { Text("Completion criterion") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (operational != null) {
                                    Button(
                                        enabled = !opBusy && (nextActionDraft.isNotBlank() || executionCriterionDraft.isNotBlank()),
                                        onClick = {
                                            operational.saveSpec(
                                                executionReview.taskId,
                                                nextActionDraft,
                                                executionCriterionDraft,
                                                savedSpec?.revision,
                                            )
                                        },
                                    ) { Text(if (savedSpec == null) "Save execution spec" else "Update spec") }
                                    if (savedSpec != null) {
                                        TextButton(
                                            enabled = !opBusy,
                                            onClick = {
                                                operational.clearSpec(executionReview.taskId)
                                                nextActionDraft = ""
                                                executionCriterionDraft = ""
                                            },
                                        ) { Text("Clear spec") }
                                    }
                                }
                            }
                            Text(
                                "Unsaved edits remain drafts until saved; saving never creates a commitment or starts a timer.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }

                    // D2: Durable recurrence rules & occurrences (Room schema 10)
                    SectionHeading("Maintenance & recurring responsibilities (${savedRules.size})")
                    opError?.let { WarningNotice(privateLabel(simplifyPrivacy, it, "Maintenance operation unavailable.")) }
                    var newRuleLabel by rememberSaveable { mutableStateOf("") }
                    var newRuleDays by rememberSaveable { mutableStateOf("7") }
                    if (operational != null && simplifyPrivacy) PrivateEditorNotice()
                    if (operational != null && !simplifyPrivacy) {
                        OutlinedTextField(
                            value = newRuleLabel,
                            onValueChange = { newRuleLabel = it },
                            label = { Text("New recurring responsibility") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = newRuleDays,
                                onValueChange = { newRuleDays = it.filter(Char::isDigit).take(4) },
                                label = { Text("Every N days") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                                singleLine = true,
                            )
                            Button(
                                enabled = !opBusy && newRuleLabel.isNotBlank() && (newRuleDays.toIntOrNull() ?: 0) in 1..3650,
                                onClick = {
                                    operational.createRule(
                                        label = newRuleLabel,
                                        cadenceDays = newRuleDays.toInt(),
                                        anchorDate = today,
                                        zone = zone,
                                    )
                                    newRuleLabel = ""
                                },
                            ) { Text("Save rule") }
                            OutlinedButton(
                                enabled = !opBusy,
                                onClick = { operational.refreshOccurrences(zone) },
                            ) { Text("Check due occurrences") }
                        }
                    }
                    if (savedRules.isEmpty() && maintenanceOverview.items.isEmpty()) {
                        Text(
                            "No recurring responsibilities saved yet.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        savedRules.take(6).forEach { rule ->
                            val latestOcc = savedOccurrences.firstOrNull { it.ruleId == rule.id }
                            OutlinedCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        (if (simplifyPrivacy) "Private recurring responsibility" else rule.label) +
                                            " · every ${rule.cadenceDays}d · ${rule.status.name} (rev ${rule.revision})",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    latestOcc?.let { occ ->
                                        Text(
                                            "Occurrence ${occ.scheduledLocalDate} (${occ.zoneId}): ${occ.status.name}",
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                        if (operational != null && occ.status == OccurrenceStatus.Open) {
                                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                TextButton(
                                                    enabled = !opBusy,
                                                    onClick = { operational.setOccurrenceStatus(occ, OccurrenceStatus.Completed) },
                                                ) { Text("Complete") }
                                                TextButton(
                                                    enabled = !opBusy,
                                                    onClick = { operational.setOccurrenceStatus(occ, OccurrenceStatus.Skipped) },
                                                ) { Text("Skip") }
                                                TextButton(
                                                    enabled = !opBusy,
                                                    onClick = { operational.setOccurrenceStatus(occ, OccurrenceStatus.Deferred) },
                                                ) { Text("Defer") }
                                            }
                                        }
                                    }
                                    if (operational != null) {
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (rule.status == RecurrenceRuleStatus.Active) {
                                                TextButton(
                                                    enabled = !opBusy,
                                                    onClick = { operational.updateRuleStatus(rule, RecurrenceRuleStatus.Paused) },
                                                ) { Text("Pause") }
                                            } else if (rule.status == RecurrenceRuleStatus.Paused) {
                                                TextButton(
                                                    enabled = !opBusy,
                                                    onClick = { operational.updateRuleStatus(rule, RecurrenceRuleStatus.Active) },
                                                ) { Text("Resume") }
                                            }
                                            if (rule.status != RecurrenceRuleStatus.Archived) {
                                                TextButton(
                                                    enabled = !opBusy,
                                                    onClick = { operational.updateRuleStatus(rule, RecurrenceRuleStatus.Archived) },
                                                ) { Text("Archive") }
                                            }
                                            TextButton(
                                                enabled = !opBusy,
                                                onClick = { confirmDeleteRuleId = rule.id },
                                            ) { Text("Delete") }
                                        }
                                    }
                                }
                            }
                        }
                        if (maintenanceOverview.items.isNotEmpty()) {
                            Text(
                                "Legacy task cadences (${maintenanceOverview.items.size} — adopt explicitly to track occurrences):",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            maintenanceOverview.items.take(3).forEach { item ->
                                Text(
                                    (if (simplifyPrivacy) "Private legacy cadence" else item.title) +
                                        " · ${item.state.name} (every ${item.recurrenceDays}d)",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                if (operational != null && savedRules.none { it.taskId == item.taskId }) {
                                    TextButton(
                                        enabled = !opBusy,
                                        onClick = {
                                            operational.createRule(
                                                label = item.title,
                                                cadenceDays = item.recurrenceDays,
                                                anchorDate = item.lastAnchorDate ?: today,
                                                zone = zone,
                                                taskId = item.taskId,
                                            )
                                        },
                                    ) { Text("Adopt as durable rule") }
                                }
                            }
                        }
                    }

                    // D3: Recovery, intentional recreation & durable optional functional context
                    SectionHeading("Recovery, recreation & activity context")
                    Text(
                        "Protected recovery blocks today: ${recoverySummary.protectedRecoveryCount} · " +
                            "Intentional recreation: ${recoverySummary.recreationRecordedMinutes} / ${recoverySummary.recreationBudgetMinutes} min",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    when (val res = recoverySummary.timerResumption) {
                        TimerResumptionState.None ->
                            Text("Active timer: None.", style = MaterialTheme.typography.bodySmall)
                        is TimerResumptionState.MeasurableOnCurrentBoot ->
                            Text(
                                "Active timer (measured on current boot): " +
                                    (if (simplifyPrivacy) "Private timer" else res.title) +
                                    " · ${res.elapsedMillis / 60_000L} min",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        is TimerResumptionState.UncertainAfterRestartOrReboot ->
                            Text(
                                "Active timer (uncertain after restart/reboot — elapsed time not invented): " +
                                    (if (simplifyPrivacy) "Private timer" else res.title) +
                                    " · ~${res.fallbackElapsedMillis / 60_000L} min wall delta",
                                style = MaterialTheme.typography.bodySmall,
                            )
                    }
                    OutlinedButton(onClick = {
                        planning.openRecovery(RecoveryReason.NeedRecovery)
                        planning.route.value = "recovery"
                    }) {
                        Text("Review recovery options")
                    }
                    val targetActivity = active ?: records.maxByOrNull { it.start }
                    val savedCtx = targetActivity?.let { act -> savedActivityContexts.firstOrNull { it.activityId == act.id } }
                    Text(
                        "Optional functional context (legacy records remain Unknown; unplanned is not displacement):",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (targetActivity != null) {
                        Text(
                            "Target activity: " + (if (simplifyPrivacy) "Private activity" else targetActivity.details.title) +
                                " · Saved: " + (savedCtx?.let { "${it.functionalCategory.label} / ${it.functionalIntent.label}" } ?: "Unknown"),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FunctionalCategory.entries.forEach { cat ->
                            TextButton(onClick = { previewCategory = cat.name }) {
                                Text(if (previewCategory == cat.name) "[${cat.label}]" else cat.label)
                            }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FunctionalIntent.entries.forEach { intent ->
                            TextButton(onClick = { previewIntent = intent.name }) {
                                Text(if (previewIntent == intent.name) "[${intent.label}]" else intent.label)
                            }
                        }
                    }
                    if (operational != null && targetActivity != null) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !opBusy,
                                onClick = {
                                    operational.saveActivityContext(
                                        activityId = targetActivity.id,
                                        category = FunctionalCategory.valueOf(previewCategory),
                                        intent = FunctionalIntent.valueOf(previewIntent),
                                        expectedRevision = savedCtx?.revision,
                                    )
                                },
                            ) { Text("Save context") }
                            if (savedCtx != null) {
                                TextButton(
                                    enabled = !opBusy,
                                    onClick = { operational.clearActivityContext(targetActivity.id) },
                                ) { Text("Clear context") }
                            }
                        }
                    } else {
                        Text(
                            "Selected preview: $previewCategory / $previewIntent (no activity available to attach).",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }

    if (confirmClearMission && todayMission != null && strategic != null) {
        AlertDialog(
            onDismissRequest = { confirmClearMission = false },
            title = { Text("Clear daily mission?") },
            text = { Text("Clearing marks today's mission as cleared. You can set a new one anytime.") },
            dismissButton = { TextButton(onClick = { confirmClearMission = false }) { Text("Keep") } },
            confirmButton = {
                TextButton(
                    enabled = !strategicBusy,
                    onClick = {
                        confirmClearMission = false
                        strategic.setMissionStatus(todayMission, DailyMissionStatus.Cleared)
                    },
                ) { Text("Clear mission") }
            },
        )
    }
    confirmDeleteMissionId?.let { id ->
        if (strategic != null) {
            AlertDialog(
                onDismissRequest = { confirmDeleteMissionId = null },
                title = { Text("Delete daily mission?") },
                text = { Text("This removes today's saved daily mission without creating missed-day debt.") },
                dismissButton = { TextButton(onClick = { confirmDeleteMissionId = null }) { Text("Keep") } },
                confirmButton = {
                    TextButton(
                        enabled = !strategicBusy,
                        onClick = {
                            confirmDeleteMissionId = null
                            strategic.deleteMission(id)
                        },
                    ) { Text("Delete mission") }
                },
            )
        }
    }
    confirmDeleteObjectiveId?.let { id ->
        if (strategic != null) {
            AlertDialog(
                onDismissRequest = { confirmDeleteObjectiveId = null },
                title = { Text("Delete strategic objective?") },
                text = { Text("Linked daily missions will show a missing-link warning until detached.") },
                dismissButton = { TextButton(onClick = { confirmDeleteObjectiveId = null }) { Text("Keep") } },
                confirmButton = {
                    TextButton(
                        enabled = !strategicBusy,
                        onClick = {
                            confirmDeleteObjectiveId = null
                            strategic.deleteObjective(id)
                        },
                    ) { Text("Delete objective") }
                },
            )
        }
    }
    confirmDeleteRuleId?.let { id ->
        if (operational != null) {
            AlertDialog(
                onDismissRequest = { confirmDeleteRuleId = null },
                title = { Text("Delete recurring rule?") },
                text = { Text("This deletes the recurring rule and its tracked occurrences.") },
                dismissButton = { TextButton(onClick = { confirmDeleteRuleId = null }) { Text("Keep") } },
                confirmButton = {
                    TextButton(
                        enabled = !opBusy,
                        onClick = {
                            confirmDeleteRuleId = null
                            operational.deleteRule(id, deleteOccurrences = true)
                        },
                    ) { Text("Delete rule") }
                },
            )
        }
    }
}
