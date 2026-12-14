package app.personalsupervisor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.personalsupervisor.data.*
import app.personalsupervisor.domain.*
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

internal class SupervisionViewModel(
    private val repository: InterventionRepository,
    accountability: AccountabilityRepository,
    private val clock: Clock = Clock.systemUTC(),
) : ViewModel() {
    val policy = accountability.policy
    val unresolved = repository.observeUnresolved()
    val state = MutableStateFlow(SupervisionPresentation())
    var selected: String? = null
        private set

    private var refreshPending: ZoneId? = null
    private var actionPending: (() -> Unit)? = null

    fun refresh(zone: ZoneId) {
        if (state.value.busy) refreshPending = zone
        else perform(zone) { }
    }

    fun select(zone: ZoneId, id: String) {
        selected = id
        refresh(zone)
    }

    fun millisUntil(boundary: Long): Long = (boundary - clock.millis()).coerceAtLeast(0)

    fun review(zone: ZoneId, alternative: Boolean = false) = perform(zone) {
        val prior = state.value.row
        val snapshot = repository.supervisionContext(setOf(SupervisionTrigger.ExplicitRequest), zone)
        if (snapshot.context.settings.paused) return@perform
        val generated = repository.generateAssignment(UUID.randomUUID().toString(),
            snapshot.context.triggers, zone, prior?.taskId.takeIf { alternative })
        if (generated != null) {
            selected = generated.id
            if (alternative && prior != null && prior.id != generated.id) {
                val ready = repository.reconcile(zone).any { it.id == prior.id && it.state == ReconciliationState.Ready }
                if (ready) repository.transition(prior.id, InterventionStatus.Dismissed, clock.instant())
            }
            state.value = state.value.copy(message = null, accepted = null)
        } else {
            val decision = SupervisionEngine(Clock.fixed(snapshot.now, zone)).evaluate(snapshot.context)
            state.value = state.value.copy(message = if (alternative) "No other eligible assignment is available."
                else if (decision.assignment != null) "No eligible assignment is available."
                else supervisionMessage(decision.type, snapshot.context.policy.accountability.preferredDirectness) +
                    " " + decision.explanation)
        }
    }

    fun presented(zone: ZoneId, id: String) = perform(zone) {
        if (repository.reconcile(zone).any { it.id == id && it.state == ReconciliationState.Ready } &&
            repository.find(id)?.status != InterventionStatus.Presented.name) {
            repository.transition(id, InterventionStatus.Presented, clock.instant())
        }
    }

    fun respond(zone: ZoneId, id: String, status: InterventionStatus) = perform(zone) {
        ready(zone, id)
        val row = repository.find(id) ?: throw AssignmentRejected(AssignmentRejection.Unavailable)
        val isAssignment = row.isAssignmentRow()
        if (status == InterventionStatus.Declined && isAssignment) repository.declineAssignment(id, zone)
        else {
            val now = clock.instant()
            val until = if (status == InterventionStatus.Snoozed) now.plusSeconds(60) else null
            repository.transition(id, status, now, until)
        }
        val noun = if (isAssignment) "Assignment" else "Intervention"
        state.value = state.value.copy(message = when (status) {
            InterventionStatus.Declined -> "$noun declined."
            InterventionStatus.Dismissed -> "$noun dismissed."
            else -> "$noun snoozed for one minute."
        })
    }

    fun accept(zone: ZoneId, id: String) = perform(zone) {
        repository.reconcile(zone)
        val outcome = repository.acceptAssignment(AcceptInterventionAssignment(id), zone)
        selected = null
        state.value = state.value.copy(accepted = outcome, acceptedObjective = state.value.row?.proposal?.let {
            runCatching { JSONObject(it).getString("objective") }.getOrNull()
        }, message = null)
    }

    fun modify(zone: ZoneId, id: String, minutes: Int) = perform(zone) {
        ready(zone, id)
        repository.modifyAssignment(id, minutes, zone)
        state.value = state.value.copy(message = "Duration updated. Accept to create the commitment.")
    }

    fun pause(zone: ZoneId, paused: Boolean) = perform(zone) {
        repository.setPaused(paused)
        state.value = state.value.copy(message = null)
    }

    private suspend fun ready(zone: ZoneId, id: String) {
        if (repository.reconcile(zone).none { it.id == id && it.state == ReconciliationState.Ready }) {
            throw AssignmentRejected(AssignmentRejection.Unavailable)
        }
    }

    private fun perform(zone: ZoneId, operation: suspend () -> Unit) {
        if (state.value.busy) {
            if (actionPending == null) actionPending = { perform(zone, operation) }
            return
        }
        state.value = state.value.copy(busy = true)
        viewModelScope.launch {
            try {
                operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                state.value = state.value.copy(message = supervisionError(error))
            }
            try {
                val items = repository.reconcile(zone)
                val existing = repository.unresolved().filter {
                    it.status in setOf("Proposed", "Presented", "Snoozed")
                }
                val actionable = items.filter { it.state in setOf(ReconciliationState.Ready,
                    ReconciliationState.Snoozed, ReconciliationState.Suppressed) }.associateBy { it.id }
                val row = existing.firstOrNull { it.id == selected && it.id in actionable }
                    ?: existing.lastOrNull { it.id in actionable && it.isAssignmentRow() }
                    ?: existing.lastOrNull { it.id in actionable }
                val last = items.lastOrNull { it.id == selected || (selected == null && it.id == existing.lastOrNull()?.id) }
                    ?: items.lastOrNull()
                val snapshot = repository.supervisionContext(emptySet(), zone)
                state.value = state.value.copy(row = row, state = actionable[row?.id]?.state ?: last?.state ?: state.value.state?.takeIf {
                        it == ReconciliationState.Expired || it == ReconciliationState.Superseded
                    },
                    paused = snapshot.context.settings.paused, unavailable = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state.value = state.value.copy(row = null, unavailable = true)
            } finally {
                state.value = state.value.copy(busy = false)
                val pending = refreshPending
                refreshPending = null
                val action = actionPending
                actionPending = null
                if (action != null) action()
                else if (pending != null) refresh(pending)
            }
        }
    }
}

internal data class SupervisionPresentation(
    val row: InterventionRow? = null, val state: ReconciliationState? = null,
    val paused: Boolean = false, val busy: Boolean = false, val unavailable: Boolean = false,
    val accepted: String? = null, val acceptedObjective: String? = null, val message: String? = null,
)

private fun supervisionError(error: Exception): String = when ((error as? AssignmentRejected)?.reason) {
    AssignmentRejection.IneligibleTask -> "This task is no longer eligible."
    AssignmentRejection.UnresolvedPrerequisite -> "A prerequisite must be completed first."
    AssignmentRejection.InsufficientTime -> "The duration no longer fits the available time."
    AssignmentRejection.ProtectedPeriod -> "The assignment overlaps protected time."
    AssignmentRejection.CommitmentConflict -> "An activity or commitment conflicts with this assignment."
    AssignmentRejection.Policy -> "Current supervision policy prevents this action."
    AssignmentRejection.Obsolete -> "This assignment is out of date. Request a new review."
    AssignmentRejection.Unavailable, AssignmentRejection.InvalidProposal -> "This assignment is no longer available."
    null -> "Supervision could not complete this action."
}

internal fun supervisionMessage(type: InterventionType, directness: Int): String = when (type) {
    InterventionType.InitialAssignment, InterventionType.NextAssignment -> when (directness) {
        1 -> "Here is an assignment you can consider."
        3 -> "Review the proposed assignment."
        else -> "Recommended assignment"
    }
    InterventionType.StartConfirmation -> "Confirm when you start the commitment."
    InterventionType.ProgressInquiry -> "Review the outstanding checkpoint."
    InterventionType.PriorityReview -> "Review the approaching deadline and its priority."
    InterventionType.DurationReview -> "Check the activity duration and decide whether to continue."
    InterventionType.TransitionRecommendation -> "Review whether to transition to the accepted objective."
    InterventionType.ActivationSession -> "Consider a short session to get started."
    InterventionType.ObstacleResolution -> "Review the reported obstacle and available options."
    InterventionType.ReplanningProposal -> "Review the schedule and available time."
    InterventionType.RecoveryRecommendation -> "Consider recovery time based on the capacity you reported."
    InterventionType.CompletionConfirmation -> "Confirm the current commitment’s completion status."
    InterventionType.ClarificationRequest -> "Review the missing or uncertain information."
    InterventionType.NoIntervention -> "No assignment recommended."
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun SupervisionPanel(vm: SupervisionViewModel, zone: ZoneId, privateMode: Boolean,
    dedicated: Boolean = false, onCommitment: (String) -> Unit = {}) {
    val state by vm.state.collectAsStateWithLifecycle()
    val rows by vm.unresolved.collectAsStateWithLifecycle(initialValue = emptyList())
    val policy by vm.policy.collectAsStateWithLifecycle(initialValue = AccountabilityPolicy())
    val row = state.row
    val ready = !state.paused && state.state == ReconciliationState.Ready
    val boundary = row?.let { minOf(it.expires, it.snoozedUntil?.takeIf { wake ->
        state.state == ReconciliationState.Snoozed
    } ?: it.expires) }
    LaunchedEffect(zone, rows, policy) { vm.refresh(zone) }
    LaunchedEffect(boundary) {
        if (boundary != null) {
            delay(vm.millisUntil(boundary))
            vm.refresh(zone)
        }
    }
    LaunchedEffect(row?.id, ready, privateMode, dedicated, state.busy) {
        if (row != null && ready && !privateMode && !dedicated && !state.busy &&
            row.status != InterventionStatus.Presented.name) vm.presented(zone, row.id)
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeading("Supervision")
            Text(when {
                state.unavailable -> "Supervision unavailable"
                state.paused -> "Supervision paused"
                state.accepted != null -> "Assignment accepted"
                policy.level == AccountabilityLevel.Level0Disabled && row == null -> "Unsolicited supervision disabled"
                state.state == ReconciliationState.Suppressed -> "Assignment temporarily unavailable"
                state.state == ReconciliationState.Snoozed -> "Assignment snoozed"
                state.state == ReconciliationState.Expired -> "Assignment expired"
                state.state == ReconciliationState.Superseded -> "Assignment out of date"
                ready -> "Assignment ready for review"
                else -> "No assignment to review"
            })
            if (!privateMode && !dedicated) {
                Text("Accountability level · " + when (policy.level) {
                    AccountabilityLevel.Level0Disabled -> "Disabled"
                    AccountabilityLevel.Level1Advisory -> "Advisory"
                    AccountabilityLevel.Level2Structured -> "Structured"
                    AccountabilityLevel.Level3High -> "High"
                })
                state.message?.let { Text(it) }
                state.accepted?.let { id ->
                    state.acceptedObjective?.let { Text(it) }
                    TextButton(onClick = { onCommitment(id) }) { Text("View accepted commitment") }
                }
                if (row != null && (ready || state.state == ReconciliationState.Snoozed)) {
                    if (row.isAssignmentRow()) {
                        AssignmentDetails(row, zone, policy, vm, ready, state.busy)
                    } else {
                        AdvisoryDetails(row, zone, policy, vm, ready, state.busy)
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !state.busy && !state.paused, onClick = { vm.review(zone) }) {
                        Text("Request supervision review")
                    }
                    TextButton(enabled = !state.busy, onClick = { vm.pause(zone, !state.paused) }) {
                        Text(if (state.paused) "Resume supervision" else "Pause supervision")
                    }
                }
            }
        }
    }
}

private fun InterventionRow.isAssignmentRow(): Boolean =
    type == InterventionType.InitialAssignment.name || type == InterventionType.NextAssignment.name

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AdvisoryDetails(row: InterventionRow, zone: ZoneId, policy: AccountabilityPolicy,
    vm: SupervisionViewModel, ready: Boolean, busy: Boolean) {
    val payload = remember(row.proposal) {
        row.proposal?.let { runCatching { JSONObject(it) }.getOrNull() }
    }
    val formatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(zone)
    val type = runCatching { InterventionType.valueOf(row.type) }.getOrDefault(InterventionType.NoIntervention)
    val provenance = resolveInterventionProvenance(row.trigger)
    Text("${DecisionRole.Suggestion.label} · ${provenance.label}")
    Text(supervisionMessage(type, policy.preferredDirectness))
    payload?.optString("explanation")?.takeIf { it.isNotBlank() }?.let { Text(it) }
    Text("Valid until · " + formatter.format(Instant.ofEpochMilli(row.expires)))
    if (ready) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(enabled = !busy, onClick = { vm.respond(zone, row.id, InterventionStatus.Dismissed) }) { Text("Dismiss") }
            TextButton(enabled = !busy, onClick = { vm.respond(zone, row.id, InterventionStatus.Snoozed) }) { Text("Snooze") }
            TextButton(enabled = !busy, onClick = { vm.respond(zone, row.id, InterventionStatus.Declined) }) { Text("Decline") }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AssignmentDetails(row: InterventionRow, zone: ZoneId, policy: AccountabilityPolicy,
    vm: SupervisionViewModel, ready: Boolean, busy: Boolean) {
    val payload = remember(row.proposal) {
        row.proposal?.let { runCatching { JSONObject(it) }.getOrNull() }
    } ?: return
    val formatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(zone)
    fun date(key: String) = payload.optString(key).takeIf { it.isNotBlank() }?.let {
        runCatching { formatter.format(Instant.parse(it)) }.getOrNull()
    } ?: "Unknown"
    var reasoning by rememberSaveable(row.id) { mutableStateOf(false) }
    var editing by rememberSaveable(row.id) { mutableStateOf(false) }
    var duration by rememberSaveable(row.id, row.proposal) { mutableStateOf(payload.optInt("durationMinutes").toString()) }
    val provenance = resolveInterventionProvenance(row.trigger)
    Text("${DecisionRole.Suggestion.label} · ${provenance.label}")
    Text(supervisionMessage(InterventionType.valueOf(row.type), policy.preferredDirectness))
    Text(payload.optString("objective", "Objective unavailable"))
    Text("${payload.optInt("durationMinutes")} min · ${date("start")} to ${date("stoppingPoint")}")
    Text("Deadline · " + if (payload.has("deadline")) date("deadline") else "No deadline recorded")
    Text("Accept by · " + formatter.format(Instant.ofEpochMilli(row.expires)))
    if (reasoning) {
        Text(payload.optString("reason").ifBlank { "Selection reason unavailable." })
        for (key in listOf("constraints", "uncertainty")) {
            payload.optJSONArray(key)?.let { values ->
                for (index in 0 until values.length()) Text(values.getString(index))
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { reasoning = !reasoning }) { Text(if (reasoning) "Hide reasoning" else "Inspect reasoning") }
        if (ready) {
            Button(enabled = !busy, onClick = { vm.accept(zone, row.id) }) { Text("Accept assignment") }
            TextButton(enabled = !busy, onClick = { editing = true }) { Text("Modify duration") }
            TextButton(enabled = !busy, onClick = { vm.respond(zone, row.id, InterventionStatus.Declined) }) { Text("Decline") }
            TextButton(enabled = !busy, onClick = { vm.respond(zone, row.id, InterventionStatus.Dismissed) }) { Text("Dismiss") }
            TextButton(enabled = !busy, onClick = { vm.respond(zone, row.id, InterventionStatus.Snoozed) }) { Text("Snooze") }
            TextButton(enabled = !busy, onClick = { vm.review(zone, alternative = true) }) { Text("Request alternative") }
        }
    }
    if (editing && ready) {
        AlertDialog(onDismissRequest = { editing = false }, title = { Text("Modify proposed duration") },
            text = { OutlinedTextField(duration, { duration = it }, label = { Text("Minutes") }, singleLine = true) },
            confirmButton = {
                Button(enabled = !busy && duration.toIntOrNull()?.let { it in 1..payload.optInt("durationMinutes") } == true,
                    onClick = { editing = false; vm.modify(zone, row.id, duration.toInt()) }) { Text("Validate duration") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } })
    }
}
