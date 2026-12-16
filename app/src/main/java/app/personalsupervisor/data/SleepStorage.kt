package app.personalsupervisor.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.withTransaction
import app.personalsupervisor.domain.SleepLog
import app.personalsupervisor.domain.validateSleepTimestamps
import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(
    tableName = "sleep_logs",
    indices = [Index("localDate")],
)
internal data class SleepLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val localDate: String,
    val bedtimeEpochMillis: Long,
    val sleepEpochMillis: Long,
    val wakeEpochMillis: Long,
    val note: String?,
    val createdAtEpochMillis: Long,
)

@Dao
internal interface SleepLogDao {
    @Query("SELECT * FROM sleep_logs ORDER BY localDate DESC, wakeEpochMillis DESC, id DESC")
    fun observeAll(): Flow<List<SleepLogEntity>>

    @Query("SELECT * FROM sleep_logs ORDER BY localDate DESC, wakeEpochMillis DESC, id DESC")
    suspend fun all(): List<SleepLogEntity>

    @Query("SELECT * FROM sleep_logs WHERE id = :id")
    suspend fun find(id: Long): SleepLogEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: SleepLogEntity): Long

    @Update
    suspend fun update(row: SleepLogEntity): Int

    @Query("DELETE FROM sleep_logs WHERE id = :id")
    suspend fun deleteById(id: Long): Int
}

internal class SleepRepository(
    private val database: TaskDatabase,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val dao = database.sleepLogs()

    val logs: Flow<List<SleepLog>> = dao.observeAll().map { rows -> rows.mapNotNull { it.toDomainOrNull() } }

    suspend fun saveLog(
        id: Long? = null,
        localDate: LocalDate,
        bedtimeEpochMillis: Long,
        sleepEpochMillis: Long,
        wakeEpochMillis: Long,
        note: String? = null,
    ): SleepLog {
        validateSleepTimestamps(bedtimeEpochMillis, sleepEpochMillis, wakeEpochMillis)
        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }
        return database.withTransaction {
            val nowMs = clock.millis()
            if (id != null && id > 0L) {
                val existing = dao.find(id)
                    ?: throw IllegalArgumentException("Sleep log no longer exists.")
                val updated = existing.copy(
                    localDate = localDate.toString(),
                    bedtimeEpochMillis = bedtimeEpochMillis,
                    sleepEpochMillis = sleepEpochMillis,
                    wakeEpochMillis = wakeEpochMillis,
                    note = cleanNote,
                )
                dao.update(updated)
                checkNotNull(updated.toDomainOrNull())
            } else {
                val row = SleepLogEntity(
                    localDate = localDate.toString(),
                    bedtimeEpochMillis = bedtimeEpochMillis,
                    sleepEpochMillis = sleepEpochMillis,
                    wakeEpochMillis = wakeEpochMillis,
                    note = cleanNote,
                    createdAtEpochMillis = nowMs,
                )
                val insertedId = dao.insert(row)
                checkNotNull(row.copy(id = insertedId).toDomainOrNull())
            }
        }
    }

    suspend fun deleteLog(id: Long): Boolean = database.withTransaction {
        dao.deleteById(id) > 0
    }
}

private fun SleepLogEntity.toDomainOrNull(): SleepLog? =
    runCatching { LocalDate.parse(localDate) }.getOrNull()?.let { date ->
        SleepLog(
            id = id,
            localDate = date,
            bedtimeEpochMillis = bedtimeEpochMillis,
            sleepEpochMillis = sleepEpochMillis,
            wakeEpochMillis = wakeEpochMillis,
            note = note,
            createdAtEpochMillis = createdAtEpochMillis,
        )
    }
