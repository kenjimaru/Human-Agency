package app.personalsupervisor.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.personalsupervisor.domain.*
import java.util.UUID
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

internal data class ActivityEditor(
    val timer: Boolean,
    val task: Task? = null,
    val record: ActivityRecord? = null,
    val plannedOverride: Int? = null,
    val requestId: String = UUID.randomUUID().toString(),
)

internal class ActivityViewModel(
    private val repository: ActivityRepository,
    private val clock: ActivityClock,
) : ViewModel() {
    val error = MutableStateFlow<String?>(null)
    val recordsReady = MutableStateFlow(false)
    val records = repository.observe().onEach { recordsReady.value = true }.catch { recordsReady.value = false; error.value = "Could not load activities." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val aliases = repository.categories().catch { error.value = "Could not load activity categories." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val reading = flow {
        while (true) {
            emit(clock.read())
            delay(1000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), clock.read())
    val editor = MutableStateFlow<ActivityEditor?>(null)
    val history = MutableStateFlow(false)
    val busy = MutableStateFlow(false)
    val overlap = MutableStateFlow<(suspend (Boolean) -> Unit)?>(null)
    private val timelineRange = MutableStateFlow<Pair<Long, Long>?>(null)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val timelineRecords = timelineRange.flatMapLatest { range ->
        if (range == null) flowOf(emptyList())
        else repository.observeRange(range.first, range.second)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), emptyList())

    fun selectTimelineDate(date: LocalDate, zone: ZoneId) {
        val from = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        timelineRange.value = from to to
    }

    fun start(task: Task? = null, plannedMinutes: Int? = null) {
        if (records.value.any { it.active }) {
            error.value = "Stop or cancel the current activity before starting another."
        } else {
            editor.value = ActivityEditor(timer = true, task = task, plannedOverride = plannedMinutes)
        }
    }

    fun manual(record: ActivityRecord? = null) {
        editor.value = ActivityEditor(timer = false, record = record)
    }

    fun submit(form: ActivityEditor, details: ActivityDetails, start: Long, end: Long, duration: Long) {
        if (editor.value?.requestId != form.requestId) return
        write { acceptOverlap ->
            if (form.timer) repository.start(details, form.requestId)
            else repository.save(form.record, details, start, end, duration, acceptOverlap, form.requestId)
            editor.value = null
        }
    }

    fun stop(record: ActivityRecord) = write { repository.stop(record.id, it) }
    fun cancel(record: ActivityRecord) = write { repository.cancel(record.id) }
    fun delete(record: ActivityRecord) = write { repository.delete(record.id) }
    fun rename(from: String, to: String) = write { repository.renameCategory(from, to) }

    fun acceptOverlap() {
        val operation = overlap.value ?: return
        overlap.value = null
        write(accepted = true, operation = operation)
    }

    private fun write(accepted: Boolean = false, operation: suspend (Boolean) -> Unit) {
        if (!busy.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                operation(accepted)
            } catch (conflict: ActivityOverlap) {
                overlap.value = operation
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IllegalStateException) {
                error.value = failure.message ?: "Could not save the activity."
            } catch (failure: IllegalArgumentException) {
                error.value = failure.message ?: "Check the activity details."
            } catch (_: Exception) {
                error.value = "Could not save the activity."
            } finally {
                busy.value = false
            }
        }
    }
}
