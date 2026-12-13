package app.personalsupervisor.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.personalsupervisor.data.AccountabilityRepository
import app.personalsupervisor.data.PlanRevision
import app.personalsupervisor.data.plan
import app.personalsupervisor.domain.*
import java.time.Clock
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

internal class AccountabilityViewModel(
    private val repository: AccountabilityRepository,
    private val clock: Clock = Clock.systemUTC(),
) : ViewModel() {
    val error = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)
    val selection = MutableStateFlow<String?>(null)
    val dialog = MutableStateFlow<String?>(null)
    val selectedCheckpoint = MutableStateFlow<String?>(null)
    val reportDraft = MutableStateFlow<ReportDraft?>(null)

    fun closeDialog() {
        dialog.value = null
        selectedCheckpoint.value = null
        reportDraft.value = null
    }
    val commitments = repository.commitments.catch { error.value = "Could not load commitments." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val checkpoints = repository.checkpoints.catch { error.value = "Could not load checkpoints." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val policy = repository.policy.catch { error.value = "Could not load accountability policy." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AccountabilityPolicy())

    fun reports(id: String) = repository.reports(id).catch { error.value = "Could not load progress history." }

    fun propose(task: Task, revision: PlanRevision?, planned: PlanBlock?) = action {
        val now = clock.instant()
        val commitment = OperationalCommitment(
            id = UUID.randomUUID().toString(), taskId = task.id, planRevisionId = revision?.id,
            objective = task.details.title, successCriteria = task.details.description,
            proposedStart = planned?.window?.start, acceptedStart = null,
            expectedDurationMinutes = planned?.window?.minutes?.takeIf { it > 0 }?.toInt()
                ?: task.details.estimatedMinutes,
            targetCompletion = planned?.window?.end ?: task.details.deadline,
            status = CommitmentStatus.Proposed,
            origin = if (planned == null) CommitmentOrigin.Manual else CommitmentOrigin.Planner,
            created = now, accepted = null, updated = now, completed = null,
        )
        selection.value = repository.propose(commitment).id
    }

    /** Touch and future voice callers use the same validated commands. */
    fun execute(command: AccountabilityCommand, zone: ZoneId, settings: PlanningSettings,
        next: () -> Unit = {}, onSuccess: () -> Unit = {}) = action {
        when (command) {
            is AccountabilityCommand.Accept -> repository.accept(command.id, command.terms, zone, settings)
            is AccountabilityCommand.ChangeStatus -> repository.transition(command.id, command.status)
            is AccountabilityCommand.Revise ->
                selection.value = repository.revise(command.id, command.replacementId, command.terms, zone, settings).id
            is AccountabilityCommand.Report -> repository.report(command.value)
            is AccountabilityCommand.Snooze -> repository.snooze(command.id, command.minutes, zone, settings)
            is AccountabilityCommand.Dismiss -> repository.dismiss(command.id)
            is AccountabilityCommand.UpdatePolicy -> repository.savePolicy(command.value)
            AccountabilityCommand.RequestNextObjective -> next()
            AccountabilityCommand.DeleteHistory -> {
                repository.deleteHistory()
                selection.value = null
            }
        }
        onSuccess()
    }

    private fun action(operation: suspend () -> Unit) {
        if (!busy.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (problem: IllegalArgumentException) {
                error.value = problem.message ?: "Check the accountability details."
            } catch (problem: IllegalStateException) {
                error.value = problem.message ?: "The accountability action is unavailable."
            } catch (_: Exception) {
                error.value = "Could not complete the accountability action."
            } finally {
                busy.value = false
            }
        }
    }
}

internal fun PlanRevision.blockFor(taskId: String): PlanBlock? =
    plan().blocks.firstOrNull { it.taskId == taskId && it.kind == BlockKind.Work }
