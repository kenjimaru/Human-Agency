package app.personalsupervisor.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(tableName = "recovery_history")
internal data class RecoveryHistoryRow(
    @PrimaryKey val id: String,
    val timestamp: Long,
    val reason: String,
    val title: String,
    val durationMinutes: Int?,
    val strategy: String,
    val status: String,
    val taskId: String?,
    val activityId: String?,
    val activityStarted: Boolean,
    val delayMs: Long?,
)

@Dao
internal interface RecoveryHistoryDao {
    @Query("SELECT * FROM recovery_history ORDER BY timestamp DESC")
    fun observe(): Flow<List<RecoveryHistoryRow>>

    @Insert
    suspend fun insert(row: RecoveryHistoryRow)

    @Query("UPDATE recovery_history SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("UPDATE recovery_history SET activityStarted = 1, delayMs = :delayMs WHERE id = :id")
    suspend fun markStarted(id: String, delayMs: Long?)

    @Query("DELETE FROM recovery_history")
    suspend fun deleteAll()
}

internal data class RecoveryHistoryItem(
    val id: String,
    val timestamp: Long,
    val reason: String,
    val title: String,
    val durationMinutes: Int?,
    val strategy: String,
    val status: String,
    val taskId: String?,
    val activityId: String?,
    val activityStarted: Boolean,
    val delayMs: Long?,
)

internal class RecoveryHistoryRepository(private val database: TaskDatabase) {
    val observe = database.recoveryHistory().observe().map { rows ->
        rows.map {
            RecoveryHistoryItem(it.id, it.timestamp, it.reason, it.title, it.durationMinutes,
                it.strategy, it.status, it.taskId, it.activityId, it.activityStarted, it.delayMs)
        }
    }

    suspend fun record(
        id: String,
        timestamp: Long,
        reason: String,
        title: String,
        durationMinutes: Int?,
        strategy: String,
        status: String,
        taskId: String?,
        activityId: String?,
    ) = database.recoveryHistory().insert(
        RecoveryHistoryRow(id, timestamp, reason, title, durationMinutes, strategy, status,
            taskId, activityId, false, null)
    )

    suspend fun update(id: String, status: String) =
        database.recoveryHistory().updateStatus(id, status)

    suspend fun markStarted(id: String, delayMs: Long?) =
        database.recoveryHistory().markStarted(id, delayMs)

    suspend fun deleteAll() = database.recoveryHistory().deleteAll()
}
