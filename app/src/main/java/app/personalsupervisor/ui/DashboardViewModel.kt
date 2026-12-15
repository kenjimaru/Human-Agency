package app.personalsupervisor.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.personalsupervisor.domain.Task
import app.personalsupervisor.domain.TaskDetails
import app.personalsupervisor.domain.TaskRepository
import app.personalsupervisor.domain.TaskStatus
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DashboardViewModel(private val repository: TaskRepository) : ViewModel() {
    private val currentTasks = MutableStateFlow<List<Task>?>(null)
    val tasks = currentTasks.asStateFlow()

    private val currentEditor = MutableStateFlow<String?>(null)
    val editor = currentEditor.asStateFlow()

    private val currentError = MutableStateFlow<String?>(null)
    val error = currentError.asStateFlow()
    val taskReadError = MutableStateFlow<String?>(null)

    private val writing = MutableStateFlow(false)
    val busy = writing.asStateFlow()

    val now = flow {
        while (true) {
            emit(Instant.now())
            delay(15_000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), Instant.now())

    init {
        viewModelScope.launch {
            repository.observeTasks()
                .catch {
                    taskReadError.value = "Could not load tasks. Close and reopen the app to retry."
                    currentError.value = taskReadError.value
                }
                .collect { currentTasks.value = it }
        }
    }

    fun openEditor(id: String = "") {
        currentEditor.value = id
    }

    fun closeEditor() {
        currentEditor.value = null
    }

    fun dismissError() {
        currentError.value = null
    }

    fun save(id: String?, details: TaskDetails) {
        if (currentEditor.value != id.orEmpty()) return
        write {
            if (id == null) repository.create(details) else repository.edit(id, details)
            closeEditor()
        }
    }

    fun setStatus(id: String, status: TaskStatus) = write { repository.setStatus(id, status) }

    fun delete(id: String) = write { repository.delete(id) }

    private fun write(operation: suspend () -> Unit) {
        if (!writing.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentError.value = "Could not save the change. Try again."
            } finally {
                writing.value = false
            }
        }
    }
}
