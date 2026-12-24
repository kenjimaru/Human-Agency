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
import app.personalsupervisor.domain.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(tableName = "activities", indices = [Index(value = ["activeSlot"], unique = true), Index("end"), Index("taskId")])
internal data class ActivityRow(
    @PrimaryKey val id: String,
    val title: String,
    val category: String,
    val taskId: String?,
    val plannedMinutes: Int?,
    val description: String?,
    val intention: String,
    val evaluation: Int?,
    val notes: String?,
    val start: Long,
    val end: Long?,
    val actual: Long?,
    val method: String,
    val confidence: String,
    val activeSlot: Int?,
    val deviceId: String,
    val created: Long,
    val updated: Long,
    val elapsedAtStart: Long?,
    val boot: Int?,
)

@Entity(tableName = "activity_category_names")
internal data class CategoryRow(@PrimaryKey val original: String, val label: String)

@Dao
internal interface ActivityDao {
    @Query("SELECT * FROM activities ORDER BY start DESC, id")
    fun observe(): Flow<List<ActivityRow>>

    @Query("SELECT * FROM activities WHERE (activeSlot = 1) OR (end IS NOT NULL AND end > :from AND start < :to) OR (end IS NULL AND activeSlot IS NULL AND start < :to)")
    fun observeRange(from: Long, to: Long): Flow<List<ActivityRow>>

    @Query("SELECT * FROM activities WHERE (activeSlot = 1) OR (end IS NOT NULL AND end > :from AND start < :to) OR (end IS NULL AND activeSlot IS NULL AND start < :to)")
    suspend fun inRange(from: Long, to: Long): List<ActivityRow>

    @Query("SELECT * FROM activities WHERE end > :from AND start < :to AND actual > 0")
    suspend fun forPlanningDay(from: Long, to: Long): List<ActivityRow>

    @Query("SELECT * FROM activities WHERE end IS NOT NULL ORDER BY end DESC, id LIMIT 10")
    suspend fun recentForPlanning(): List<ActivityRow>

    @Query("SELECT * FROM activities WHERE taskId = :taskId AND end IS NOT NULL")
    suspend fun forPlanningTask(taskId: String): List<ActivityRow>

    @Query("SELECT * FROM activity_category_names")
    suspend fun categorySnapshot(): List<CategoryRow>

    @Query("SELECT * FROM activities WHERE id = :id")
    suspend fun find(id: String): ActivityRow?

    @Query("SELECT * FROM activities WHERE activeSlot = 1")
    suspend fun active(): ActivityRow?

    @Query("SELECT * FROM activities WHERE actual > 0 AND start < :end AND start + actual > :start AND id != :id LIMIT 1")
    suspend fun overlap(id: String, start: Long, end: Long): ActivityRow?

    @Insert
    suspend fun insert(row: ActivityRow)

    @Update
    suspend fun update(row: ActivityRow)

    @Query("DELETE FROM activities WHERE id = :id AND activeSlot IS NULL")
    suspend fun delete(id: String)

    @Query("DELETE FROM activities WHERE id = :id AND activeSlot = 1")
    suspend fun cancel(id: String)

    @Query("SELECT * FROM activity_category_names")
    fun categories(): Flow<List<CategoryRow>>

    @Query("UPDATE activities SET category = :label, updated = :updated WHERE category = :from")
    suspend fun renameActivities(from: String, label: String, updated: Long)

    @Query("UPDATE activity_category_names SET label = :label WHERE label = :from")
    suspend fun renameAliases(from: String, label: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putCategory(row: CategoryRow)
}

internal class RoomActivityRepository(
    private val database: TaskDatabase,
    private val clock: ActivityClock,
    private val deviceId: () -> String,
) : ActivityRepository {
    private val dao = database.activities()
    override fun observe() = dao.observe().map { rows -> rows.map(ActivityRow::record) }
    override fun observeRange(from: Long, to: Long) =
        dao.observeRange(from, to).map { rows -> rows.map(ActivityRow::record) }
    override fun categories() = dao.categories().map { rows ->
        rows.map { ActivityCategory(it.original, it.label) }
    }

    override suspend fun start(details: ActivityDetails, requestedId: String) = database.withTransaction {
        if (dao.find(requestedId) != null) return@withTransaction
        check(dao.active() == null) { "Stop or cancel the current activity before starting another." }
        require(details.evaluation == null) { "Rate the activity after it ends." }
        val now = clock.read()
        dao.insert(ActivityRecord(requestedId, details, now.wall, null, null, Recording.Timer,
            Confidence.Uncertain, true, deviceId(), now.wall, now.wall, now.elapsed, now.boot).row())
    }

    suspend fun startAt(details: ActivityDetails, startEpochMillis: Long, requestedId: String) = database.withTransaction {
        if (dao.find(requestedId) != null) return@withTransaction
        check(dao.active() == null) { "Stop or cancel the current activity before starting another." }
        require(details.evaluation == null) { "Rate the activity after it ends." }
        val now = clock.read()
        val clampedStart = startEpochMillis.coerceAtMost(now.wall)
        dao.insert(ActivityRecord(requestedId, details, clampedStart, null, null, Recording.Timer,
            Confidence.Estimated, true, deviceId(), now.wall, now.wall, null, null).row())
    }

    override suspend fun stop(id: String, acceptOverlap: Boolean) = database.withTransaction {
        val current = dao.find(id)?.record()?.takeIf { it.active } ?: return@withTransaction
        val now = clock.read()
        val (duration, confidence) = current.timing(now)
        val result = current.copy(end = current.start + duration, actual = duration, active = false,
            confidence = confidence, updated = now.wall)
        checkOverlap(result, acceptOverlap)
        dao.update(result.row())
    }

    suspend fun stopAt(id: String, endEpochMillis: Long, acceptOverlap: Boolean) = database.withTransaction {
        val current = dao.find(id)?.record()?.takeIf { it.active } ?: return@withTransaction
        val now = clock.read().wall
        require(endEpochMillis >= current.start) {
            "Stop time must be after the timer started."
        }
        val clampedEnd = endEpochMillis.coerceAtMost(now)
        val duration = (clampedEnd - current.start).coerceAtLeast(0L)
        val result = current.copy(
            end = clampedEnd,
            actual = duration,
            active = false,
            confidence = Confidence.Estimated,
            updated = now,
        )
        checkOverlap(result, acceptOverlap)
        dao.update(result.row())
    }

    override suspend fun cancel(id: String) = database.withTransaction {
        dao.cancel(id)
        database.operational().deleteActivityContext(id)
        Unit
    }

    override suspend fun delete(id: String) = database.withTransaction {
        dao.delete(id)
        database.operational().deleteActivityContext(id)
        Unit
    }

    override suspend fun save(record: ActivityRecord?, details: ActivityDetails, start: Long, end: Long,
        duration: Long, acceptOverlap: Boolean, requestedId: String) = database.withTransaction {
        require(end >= start && duration in 0..(end - start)) {
            "End must follow start and the duration must fit within that interval."
        }
        val now = clock.read().wall
        val existing = record?.let {
            checkNotNull(dao.find(it.id)?.record()?.takeUnless(ActivityRecord::active)) {
                "This activity is no longer available for editing."
            }
        }
        if (existing == null && dao.find(requestedId) != null) return@withTransaction
        val unchanged = existing?.let { it.start == start && it.end == end && it.actual == duration } == true
        val result = ActivityRecord(existing?.id ?: requestedId, details, start, end, duration,
            existing?.method ?: Recording.Manual,
            if (unchanged) existing!!.confidence else Confidence.Estimated, false,
            existing?.deviceId ?: deviceId(), existing?.created ?: now, now)
        if (!unchanged) checkOverlap(result, acceptOverlap)
        if (existing == null) dao.insert(result.row()) else dao.update(result.row())
    }

    override suspend fun renameCategory(from: String, to: String) = database.withTransaction {
        require(to.isNotBlank()) { "Enter a category name." }
        if (from != to) {
            dao.renameActivities(from, to, clock.read().wall)
            dao.renameAliases(from, to)
            dao.putCategory(CategoryRow(from, to))
        }
    }

    private suspend fun checkOverlap(record: ActivityRecord, accepted: Boolean) {
        val end = record.accountedEnd() ?: return
        if (!accepted && end > record.start && dao.overlap(record.id, record.start, end) != null) {
            throw ActivityOverlap()
        }
    }
}

internal fun ActivityRow.record() = ActivityRecord(
    id, ActivityDetails(title, category, taskId, plannedMinutes, description, Intention.valueOf(intention),
        evaluation, notes), start, end, actual, Recording.valueOf(method), Confidence.valueOf(confidence),
    activeSlot != null, deviceId, created, updated, elapsedAtStart, boot,
)

private fun ActivityRecord.row() = ActivityRow(
    id, details.title, details.category, details.taskId, details.plannedMinutes, details.description,
    details.intention.name, details.evaluation, details.notes, start, end, actual, method.name,
    confidence.name, if (active) 1 else null, deviceId, created, updated, elapsedAtStart, boot,
)
