package app.personalsupervisor.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.withTransaction
import app.personalsupervisor.domain.DailyMission
import app.personalsupervisor.domain.DailyMissionStatus
import app.personalsupervisor.domain.ObjectiveStatus
import app.personalsupervisor.domain.StaleMissionRevisionException
import app.personalsupervisor.domain.StrategicObjective
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(
    tableName = "strategic_objectives",
    indices = [Index("status")],
)
internal data class StrategicObjectiveRow(
    @PrimaryKey val id: String,
    val label: String,
    val rationale: String?,
    val status: String,
    val revision: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "daily_missions",
    indices = [
        Index(value = ["localDate"], unique = true),
        Index("objectiveId"),
        Index("taskId"),
    ],
)
internal data class DailyMissionRow(
    @PrimaryKey val id: String,
    val localDate: String,
    val zoneId: String,
    val intention: String,
    val completionCriterion: String?,
    val objectiveId: String?,
    val taskId: String?,
    val status: String,
    val revision: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

@Dao
internal interface StrategicMissionDao {
    @Query("SELECT * FROM strategic_objectives ORDER BY updatedAt DESC, id ASC")
    fun observeObjectives(): Flow<List<StrategicObjectiveRow>>

    @Query("SELECT * FROM strategic_objectives WHERE id = :id")
    suspend fun findObjective(id: String): StrategicObjectiveRow?

    @Insert
    suspend fun insertObjective(row: StrategicObjectiveRow)

    @Update
    suspend fun updateObjective(row: StrategicObjectiveRow)

    @Query("DELETE FROM strategic_objectives WHERE id = :id")
    suspend fun deleteObjective(id: String): Int

    @Query("SELECT * FROM daily_missions ORDER BY localDate DESC, id ASC")
    fun observeMissions(): Flow<List<DailyMissionRow>>

    @Query("SELECT * FROM daily_missions WHERE localDate = :localDate")
    suspend fun findMissionByDate(localDate: String): DailyMissionRow?

    @Query("SELECT * FROM daily_missions WHERE id = :id")
    suspend fun findMissionById(id: String): DailyMissionRow?

    @Insert
    suspend fun insertMission(row: DailyMissionRow)

    @Update
    suspend fun updateMission(row: DailyMissionRow)

    @Query("DELETE FROM daily_missions WHERE id = :id")
    suspend fun deleteMission(id: String): Int

    @Query("DELETE FROM daily_missions")
    suspend fun deleteAllMissions(): Int
}

internal class StrategicMissionRepository(
    private val database: TaskDatabase,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val dao = database.strategic()

    val objectives: Flow<List<StrategicObjective>> =
        dao.observeObjectives().map { rows -> rows.map(StrategicObjectiveRow::toDomain) }

    val missions: Flow<List<DailyMission>> =
        dao.observeMissions().map { rows -> rows.map(DailyMissionRow::toDomain) }

    suspend fun findMissionForDate(date: LocalDate): DailyMission? =
        dao.findMissionByDate(date.toString())?.toDomain()

    suspend fun createObjective(
        label: String,
        rationale: String? = null,
        id: String = UUID.randomUUID().toString(),
    ): StrategicObjective = database.withTransaction {
        val now = clock.instant()
        val domain = StrategicObjective(
            id = id,
            label = label.trim(),
            rationale = rationale?.trim()?.takeIf { it.isNotEmpty() },
            status = ObjectiveStatus.Active,
            revision = 1,
            createdAt = now,
            updatedAt = now,
        )
        dao.insertObjective(domain.toRow())
        domain
    }

    suspend fun updateObjective(
        id: String,
        expectedRevision: Int,
        label: String,
        rationale: String?,
        status: ObjectiveStatus,
    ): StrategicObjective = database.withTransaction {
        val current = dao.findObjective(id)
            ?: throw StaleMissionRevisionException("Strategic objective no longer exists.")
        if (current.revision != expectedRevision) {
            throw StaleMissionRevisionException("Strategic objective was modified concurrently (expected rev $expectedRevision, found ${current.revision}).")
        }
        val now = clock.instant()
        val updated = StrategicObjective(
            id = current.id,
            label = label.trim(),
            rationale = rationale?.trim()?.takeIf { it.isNotEmpty() },
            status = status,
            revision = current.revision + 1,
            createdAt = Instant.ofEpochMilli(current.createdAt),
            updatedAt = now,
        )
        dao.updateObjective(updated.toRow())
        updated
    }

    suspend fun deleteObjective(id: String): Boolean = database.withTransaction {
        dao.deleteObjective(id) > 0
    }

    suspend fun saveDailyMission(
        localDate: LocalDate,
        zone: ZoneId,
        intention: String,
        completionCriterion: String? = null,
        objectiveId: String? = null,
        taskId: String? = null,
        expectedRevision: Int? = null,
        id: String = UUID.randomUUID().toString(),
    ): DailyMission = database.withTransaction {
        val trimmedIntention = intention.trim()
        val trimmedCriterion = completionCriterion?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedObj = objectiveId?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedTask = taskId?.trim()?.takeIf { it.isNotEmpty() }
        val now = clock.instant()
        val existing = dao.findMissionByDate(localDate.toString())

        if (existing == null) {
            if (expectedRevision != null && expectedRevision != 0) {
                throw StaleMissionRevisionException("Daily mission for $localDate no longer exists.")
            }
            val created = DailyMission(
                id = id,
                localDate = localDate,
                zoneId = zone.id,
                intention = trimmedIntention,
                completionCriterion = trimmedCriterion,
                objectiveId = normalizedObj,
                taskId = normalizedTask,
                status = DailyMissionStatus.Selected,
                revision = 1,
                createdAt = now,
                updatedAt = now,
            )
            dao.insertMission(created.toRow())
            return@withTransaction created
        }

        // Idempotent duplicate save when identical content is re-submitted without an explicit revision mismatch.
        if (expectedRevision == null &&
            existing.status == DailyMissionStatus.Selected.name &&
            existing.intention == trimmedIntention &&
            existing.completionCriterion == trimmedCriterion &&
            existing.objectiveId == normalizedObj &&
            existing.taskId == normalizedTask
        ) {
            return@withTransaction existing.toDomain()
        }

        if (expectedRevision != null && existing.revision != expectedRevision) {
            throw StaleMissionRevisionException(
                "Daily mission for $localDate was updated concurrently (expected rev $expectedRevision, found ${existing.revision}).",
            )
        }

        val updated = DailyMission(
            id = existing.id,
            localDate = localDate,
            zoneId = existing.zoneId,
            intention = trimmedIntention,
            completionCriterion = trimmedCriterion,
            objectiveId = normalizedObj,
            taskId = normalizedTask,
            status = DailyMissionStatus.Selected,
            revision = existing.revision + 1,
            createdAt = Instant.ofEpochMilli(existing.createdAt),
            updatedAt = now,
        )
        dao.updateMission(updated.toRow())
        updated
    }

    suspend fun setMissionStatus(
        id: String,
        expectedRevision: Int,
        status: DailyMissionStatus,
    ): DailyMission = database.withTransaction {
        val existing = dao.findMissionById(id)
            ?: throw StaleMissionRevisionException("Daily mission no longer exists.")
        if (existing.revision != expectedRevision) {
            throw StaleMissionRevisionException(
                "Daily mission was updated concurrently (expected rev $expectedRevision, found ${existing.revision}).",
            )
        }
        val now = clock.instant()
        val updated = existing.toDomain().copy(
            status = status,
            revision = existing.revision + 1,
            updatedAt = now,
        )
        dao.updateMission(updated.toRow())
        updated
    }

    suspend fun detachUnavailableLinks(
        id: String,
        expectedRevision: Int,
        detachObjective: Boolean,
        detachTask: Boolean,
    ): DailyMission = database.withTransaction {
        val existing = dao.findMissionById(id)
            ?: throw StaleMissionRevisionException("Daily mission no longer exists.")
        if (existing.revision != expectedRevision) {
            throw StaleMissionRevisionException(
                "Daily mission was updated concurrently (expected rev $expectedRevision, found ${existing.revision}).",
            )
        }
        val now = clock.instant()
        val updated = existing.toDomain().copy(
            objectiveId = if (detachObjective) null else existing.objectiveId,
            taskId = if (detachTask) null else existing.taskId,
            revision = existing.revision + 1,
            updatedAt = now,
        )
        dao.updateMission(updated.toRow())
        updated
    }

    suspend fun deleteMission(id: String): Boolean = database.withTransaction {
        dao.deleteMission(id) > 0
    }

    suspend fun deleteAllMissions(): Int = database.withTransaction {
        dao.deleteAllMissions()
    }
}

private fun StrategicObjectiveRow.toDomain() = StrategicObjective(
    id = id,
    label = label,
    rationale = rationale,
    status = ObjectiveStatus.valueOf(status),
    revision = revision,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
)

private fun StrategicObjective.toRow() = StrategicObjectiveRow(
    id = id,
    label = label,
    rationale = rationale,
    status = status.name,
    revision = revision,
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
)

private fun DailyMissionRow.toDomain() = DailyMission(
    id = id,
    localDate = LocalDate.parse(localDate),
    zoneId = zoneId,
    intention = intention,
    completionCriterion = completionCriterion,
    objectiveId = objectiveId,
    taskId = taskId,
    status = DailyMissionStatus.valueOf(status),
    revision = revision,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
)

private fun DailyMission.toRow() = DailyMissionRow(
    id = id,
    localDate = localDate.toString(),
    zoneId = zoneId,
    intention = intention,
    completionCriterion = completionCriterion,
    objectiveId = objectiveId,
    taskId = taskId,
    status = status.name,
    revision = revision,
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
)
