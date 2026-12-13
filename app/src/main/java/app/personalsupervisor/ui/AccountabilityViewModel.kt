package app.personalsupervisor.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.personalsupervisor.data.AccountabilityRepository
import app.personalsupervisor.domain.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.util.UUID

internal class AccountabilityViewModel(
    private val repository: AccountabilityRepository,
    private val clock: Clock = Clock.systemUTC(),
) : ViewModel() {
    val error = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)
    val commitments = repository.commitments.catch { error.value = "Could not load commitments." }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), emptyList())
    val policy = repository.policy.catch { error.value = "Could not load accountability policy." }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), AccountabilityPolicy())

    fun propose(task: Task, planRevisionId: String? = null) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                val now = clock.instant()
                val commitment = OperationalCommitment(
                    id = UUID.randomUUID().toString(),
                    taskId = task.id,
                    planRevisionId = planRevisionId,
                    objective = task.details.title,
                    successCriteria = null,
                    proposedStart = null,
                    acceptedStart = null,
                    expectedDurationMinutes = task.details.estimatedMinutes,
                    targetCompletion = task.details.deadline,
                    status = CommitmentStatus.Proposed,
                    origin = if (planRevisionId == null) CommitmentOrigin.Manual else CommitmentOrigin.Planner,
                    created = now,
                    accepted = null,
                    updated = now,
                    completed = null,
                )
                repository.propose(commitment)
            } catch (_: Exception) {
                error.value = "Could not save the commitment."
            } finally {
                busy.value = false
            }
        }
    }

    fun accept(id: String) = mutate { repository.accept(id) }
    fun decline(id: String) = mutate { repository.transition(id, CommitmentStatus.Declined) }
    fun start(id: String) = mutate { repository.transition(id, CommitmentStatus.InProgress) }
    fun complete(id: String) = mutate { repository.transition(id, CommitmentStatus.Completed) }
    fun defer(id: String) = mutate { repository.transition(id, CommitmentStatus.Deferred) }
    fun cancel(id: String) = mutate { repository.transition(id, CommitmentStatus.Cancelled) }

    fun savePolicy(value: AccountabilityPolicy) {
        viewModelScope.launch {
            try {
                repository.savePolicy(value)
            } catch (_: Exception) {
                error.value = "Could not save accountability policy."
            }
        }
    }

    fun report(commitmentId: String, status: ProgressExecutionStatus,
        remainingMinutes: Int?, obstacle: ObstacleClassification?, note: String?) {
        viewModelScope.launch {
            try {
                repository.report(
                    ProgressReport(
                        UUID.randomUUID().toString(),
                        commitmentId,
                        null,
                        clock.instant(),
                        status,
                        null,
                        remainingMinutes,
                        obstacle,
                        null,
                        note?.trim()?.ifEmpty { null },
                    ),
                )
            } catch (_: Exception) {
                error.value = "Could not save the progress report."
            }
        }
    }

    fun deleteHistory() {
        viewModelScope.launch {
            try {
                repository.deleteHistory()
            } catch (_: Exception) {
                error.value = "Could not delete accountability history."
            }
        }
    }

    private fun mutate(operation: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                operation()
            } catch (_: Exception) {
                error.value = "Could not update the commitment."
            } finally {
                busy.value = false
            }
        }
    }
}
