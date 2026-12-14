package app.personalsupervisor.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "reminder_delivery")
internal data class ReminderRow(
    @PrimaryKey val id: String,
    val subject: String,
    val commitmentId: String,
    val checkpointId: String?,
    val purpose: String,
    val due: Long,
    val expires: Long,
    val followUp: Boolean,
    val state: String,
    val updated: Long,
    val posted: Long? = null,
    val reason: String? = null,
    val hidden: Boolean = false,
)

@Dao
internal interface ReminderDao {
    @Query("SELECT * FROM reminder_delivery WHERE expires > :cutoff OR state IN ('Scheduled','Eligible','Posted')")
    suspend fun current(cutoff: Long): List<ReminderRow>

    @Query("SELECT * FROM reminder_delivery WHERE id = :id")
    suspend fun find(id: String): ReminderRow?

    @Query("SELECT * FROM reminder_delivery WHERE hidden = 0 ORDER BY updated DESC")
    fun visible(): Flow<List<ReminderRow>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(row: ReminderRow): Long

    @Update
    suspend fun update(row: ReminderRow)

    @Query("UPDATE reminder_delivery SET hidden = 1 WHERE state NOT IN ('Scheduled','Eligible')")
    suspend fun hideHistory()

    @Query("DELETE FROM reminder_delivery WHERE hidden = 1 AND expires <= :cutoff AND state NOT IN ('Scheduled','Eligible','Posted')")
    suspend fun prune(cutoff: Long)

    @Query("DELETE FROM reminder_delivery WHERE commitmentId NOT IN (SELECT id FROM commitments)")
    suspend fun deleteOrphans()

    @Query("SELECT COUNT(*) FROM reminder_delivery WHERE hidden = 0 AND posted IS NOT NULL AND posted >= :from AND posted < :to")
    suspend fun postedCountInRange(from: Long, to: Long): Int
}
