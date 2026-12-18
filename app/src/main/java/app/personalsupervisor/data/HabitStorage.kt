package app.personalsupervisor.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.withTransaction
import app.personalsupervisor.domain.Habit
import app.personalsupervisor.domain.HabitCadenceType
import app.personalsupervisor.domain.HabitCheckIn
import app.personalsupervisor.domain.validateHabitInput
import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(tableName = "habits")
internal data class HabitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val cadenceType: String,
    val targetPerWeek: Int,
    val archived: Boolean = false,
    val createdAtEpochMillis: Long,
)

@Entity(
    tableName = "habit_checkins",
    foreignKeys = [
        ForeignKey(
            entity = HabitEntity::class,
            parentColumns = ["id"],
            childColumns = ["habitId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("habitId"),
        Index(value = ["habitId", "localDate"], unique = true),
    ],
)
internal data class HabitCheckInEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val habitId: Long,
    val localDate: String,
    val completedAtEpochMillis: Long,
)

@Dao
internal interface HabitDao {
    @Query("SELECT * FROM habits ORDER BY archived ASC, createdAtEpochMillis ASC, id ASC")
    fun observeHabits(): Flow<List<HabitEntity>>

    @Query("SELECT * FROM habits ORDER BY archived ASC, createdAtEpochMillis ASC, id ASC")
    suspend fun allHabits(): List<HabitEntity>

    @Query("SELECT * FROM habits WHERE id = :id")
    suspend fun findHabit(id: Long): HabitEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertHabit(row: HabitEntity): Long

    @Update
    suspend fun updateHabit(row: HabitEntity): Int

    @Query("DELETE FROM habits WHERE id = :id")
    suspend fun deleteHabitById(id: Long): Int

    @Query("SELECT * FROM habit_checkins ORDER BY localDate DESC, id DESC")
    fun observeCheckIns(): Flow<List<HabitCheckInEntity>>

    @Query("SELECT * FROM habit_checkins ORDER BY localDate DESC, id DESC")
    suspend fun allCheckIns(): List<HabitCheckInEntity>

    @Query("SELECT * FROM habit_checkins WHERE habitId = :habitId AND localDate = :localDate")
    suspend fun findCheckIn(habitId: Long, localDate: String): HabitCheckInEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCheckInIgnore(row: HabitCheckInEntity): Long

    @Query("DELETE FROM habit_checkins WHERE habitId = :habitId AND localDate = :localDate")
    suspend fun deleteCheckIn(habitId: Long, localDate: String): Int
}

internal class HabitRepository(
    private val database: TaskDatabase,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val dao = database.habits()

    val habits: Flow<List<Habit>> = dao.observeHabits().map { rows -> rows.map { it.toDomain() } }
    val checkIns: Flow<List<HabitCheckIn>> = dao.observeCheckIns().map { rows ->
        rows.mapNotNull { it.toDomainOrNull() }
    }

    suspend fun saveHabit(
        id: Long? = null,
        title: String,
        cadenceType: HabitCadenceType,
        targetPerWeek: Int,
        archived: Boolean = false,
    ): Habit {
        val cleanTitle = title.trim()
        val normalizedTarget = if (cadenceType == HabitCadenceType.DAILY) 7 else targetPerWeek
        validateHabitInput(cleanTitle, cadenceType, normalizedTarget)
        return database.withTransaction {
            if (id != null && id > 0L) {
                val existing = dao.findHabit(id)
                    ?: throw IllegalArgumentException("Habit no longer exists.")
                val updated = existing.copy(
                    title = cleanTitle,
                    cadenceType = cadenceType.storageValue,
                    targetPerWeek = normalizedTarget,
                    archived = archived,
                )
                dao.updateHabit(updated)
                updated.toDomain()
            } else {
                val row = HabitEntity(
                    title = cleanTitle,
                    cadenceType = cadenceType.storageValue,
                    targetPerWeek = normalizedTarget,
                    archived = archived,
                    createdAtEpochMillis = clock.millis(),
                )
                val insertedId = dao.insertHabit(row)
                row.copy(id = insertedId).toDomain()
            }
        }
    }

    suspend fun setArchived(id: Long, archived: Boolean): Boolean = database.withTransaction {
        val existing = dao.findHabit(id) ?: return@withTransaction false
        dao.updateHabit(existing.copy(archived = archived)) > 0
    }

    suspend fun deleteHabit(id: Long): Boolean = database.withTransaction {
        dao.deleteHabitById(id) > 0
    }

    /**
     * Idempotently toggles completion for [habitId] on [date].
     * Returns true if the day is now completed, false if cleared.
     */
    suspend fun toggleCheckIn(habitId: Long, date: LocalDate): Boolean = database.withTransaction {
        val key = date.toString()
        val existing = dao.findCheckIn(habitId, key)
        if (existing != null) {
            dao.deleteCheckIn(habitId, key)
            false
        } else {
            dao.insertCheckInIgnore(
                HabitCheckInEntity(
                    habitId = habitId,
                    localDate = key,
                    completedAtEpochMillis = clock.millis(),
                ),
            )
            true
        }
    }
}

private fun HabitEntity.toDomain(): Habit = Habit(
    id = id,
    title = title,
    cadenceType = HabitCadenceType.fromStorage(cadenceType),
    targetPerWeek = targetPerWeek,
    archived = archived,
    createdAtEpochMillis = createdAtEpochMillis,
)

private fun HabitCheckInEntity.toDomainOrNull(): HabitCheckIn? =
    runCatching { LocalDate.parse(localDate) }.getOrNull()?.let { date ->
        HabitCheckIn(
            id = id,
            habitId = habitId,
            localDate = date,
            completedAtEpochMillis = completedAtEpochMillis,
        )
    }
