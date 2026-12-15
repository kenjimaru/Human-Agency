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
import app.personalsupervisor.domain.ActivityFunctionalContext
import app.personalsupervisor.domain.FunctionalCategory
import app.personalsupervisor.domain.FunctionalIntent
import app.personalsupervisor.domain.OccurrenceStatus
import app.personalsupervisor.domain.RecurrenceOccurrence
import app.personalsupervisor.domain.RecurrenceRule
import app.personalsupervisor.domain.RecurrenceRuleStatus
import app.personalsupervisor.domain.StaleOperationalRevisionException
import app.personalsupervisor.domain.TaskExecutionSpec
import app.personalsupervisor.domain.currentCanonicalOccurrenceDate
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(tableName = "task_execution_specs")
internal data class TaskExecutionSpecRow(
    @PrimaryKey val taskId: String,
    val nextAction: String?,
    val completionCriterion: String?,
    val revision: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "recurrence_rules",
    indices = [Index("status"), Index("taskId")],
)
internal data class RecurrenceRuleRow(
    @PrimaryKey val id: String,
    val taskId: String?,
    val label: String,
    val cadenceDays: Int,
    val anchorDate: String,
    val zoneId: String,
    val status: String,
    val revision: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "recurrence_occurrences",
    indices = [
        Index(value = ["ruleId", "scheduledLocalDate"], unique = true),
        Index("ruleId"),
        Index("status"),
    ],
)
internal data class RecurrenceOccurrenceRow(
    @PrimaryKey val id: String,
    val ruleId: String,
    val scheduledLocalDate: String,
    val zoneId: String,
    val status: String,
    val outcomeNote: String?,
    val linkedTaskId: String?,
    val linkedActivityId: String?,
    val resolvedAt: Long?,
    val revision: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "activity_functional_context")
internal data class ActivityFunctionalContextRow(
    @PrimaryKey val activityId: String,
    val functionalCategory: String,
    val functionalIntent: String,
    val revision: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

@Dao
internal interface OperationalDao {
    @Query("SELECT * FROM task_execution_specs ORDER BY updatedAt DESC")
    fun observeSpecs(): Flow<List<TaskExecutionSpecRow>>

    @Query("SELECT * FROM task_execution_specs ORDER BY updatedAt DESC")
    suspend fun allSpecs(): List<TaskExecutionSpecRow>

    @Query("SELECT * FROM task_execution_specs WHERE taskId = :taskId")
    suspend fun findSpec(taskId: String): TaskExecutionSpecRow?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSpec(row: TaskExecutionSpecRow)

    @Update
    suspend fun updateSpec(row: TaskExecutionSpecRow): Int

    @Query("DELETE FROM task_execution_specs WHERE taskId = :taskId")
    suspend fun deleteSpec(taskId: String): Int

    @Query("SELECT * FROM recurrence_rules ORDER BY updatedAt DESC, id ASC")
    fun observeRules(): Flow<List<RecurrenceRuleRow>>

    @Query("SELECT * FROM recurrence_rules ORDER BY updatedAt DESC, id ASC")
    suspend fun allRules(): List<RecurrenceRuleRow>

    @Query("SELECT * FROM recurrence_rules WHERE id = :id")
    suspend fun findRule(id: String): RecurrenceRuleRow?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRule(row: RecurrenceRuleRow)

    @Update
    suspend fun updateRule(row: RecurrenceRuleRow): Int

    @Query("DELETE FROM recurrence_rules WHERE id = :id")
    suspend fun deleteRule(id: String): Int

    @Query("SELECT * FROM recurrence_occurrences ORDER BY scheduledLocalDate DESC, id ASC")
    fun observeOccurrences(): Flow<List<RecurrenceOccurrenceRow>>

    @Query("SELECT * FROM recurrence_occurrences ORDER BY scheduledLocalDate DESC, id ASC")
    suspend fun allOccurrences(): List<RecurrenceOccurrenceRow>

    @Query("SELECT * FROM recurrence_occurrences WHERE id = :id")
    suspend fun findOccurrence(id: String): RecurrenceOccurrenceRow?

    @Query("SELECT * FROM recurrence_occurrences WHERE ruleId = :ruleId AND scheduledLocalDate = :date")
    suspend fun findOccurrenceByRuleAndDate(ruleId: String, date: String): RecurrenceOccurrenceRow?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOccurrenceIgnore(row: RecurrenceOccurrenceRow): Long

    @Update
    suspend fun updateOccurrence(row: RecurrenceOccurrenceRow): Int

    @Query("DELETE FROM recurrence_occurrences WHERE id = :id")
    suspend fun deleteOccurrence(id: String): Int

    @Query("DELETE FROM recurrence_occurrences WHERE ruleId = :ruleId")
    suspend fun deleteOccurrencesForRule(ruleId: String): Int

    @Query("SELECT * FROM activity_functional_context ORDER BY updatedAt DESC")
    fun observeActivityContexts(): Flow<List<ActivityFunctionalContextRow>>

    @Query("SELECT * FROM activity_functional_context ORDER BY updatedAt DESC")
    suspend fun allActivityContexts(): List<ActivityFunctionalContextRow>

    @Query("SELECT * FROM activity_functional_context WHERE activityId = :activityId")
    suspend fun findActivityContext(activityId: String): ActivityFunctionalContextRow?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertActivityContext(row: ActivityFunctionalContextRow)

    @Update
    suspend fun updateActivityContext(row: ActivityFunctionalContextRow): Int

    @Query("DELETE FROM activity_functional_context WHERE activityId = :activityId")
    suspend fun deleteActivityContext(activityId: String): Int
}

internal class OperationalRepository(
    private val database: TaskDatabase,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val dao = database.operational()

    val specs: Flow<List<TaskExecutionSpec>> = dao.observeSpecs().map { rows -> rows.map { it.toDomain() } }
    val rules: Flow<List<RecurrenceRule>> = dao.observeRules().map { rows -> rows.map { it.toDomain() } }
    val occurrences: Flow<List<RecurrenceOccurrence>> =
        dao.observeOccurrences().map { rows -> rows.map { it.toDomain() } }
    val activityContexts: Flow<List<ActivityFunctionalContext>> =
        dao.observeActivityContexts().map { rows -> rows.map { it.toDomain() } }

    suspend fun saveExecutionSpec(
        taskId: String,
        nextAction: String?,
        completionCriterion: String?,
        expectedRevision: Int? = null,
    ): TaskExecutionSpec = database.withTransaction {
        val cleanAction = nextAction?.trim()?.takeIf { it.isNotEmpty() }
        val cleanCriterion = completionCriterion?.trim()?.takeIf { it.isNotEmpty() }
        val now = clock.instant()
        val existing = dao.findSpec(taskId)?.toDomain()
        if (existing == null) {
            if (expectedRevision != null) {
                throw StaleOperationalRevisionException("Execution spec no longer exists.")
            }
            val created = TaskExecutionSpec(
                taskId = taskId,
                nextAction = cleanAction,
                completionCriterion = cleanCriterion,
                revision = 1,
                createdAt = now,
                updatedAt = now,
            )
            dao.insertSpec(created.toRow())
            created
        } else {
            if (expectedRevision != null && existing.revision != expectedRevision) {
                throw StaleOperationalRevisionException("Execution spec changed concurrently. Refresh and retry.")
            }
            if (existing.nextAction == cleanAction && existing.completionCriterion == cleanCriterion) {
                return@withTransaction existing
            }
            val updated = existing.copy(
                nextAction = cleanAction,
                completionCriterion = cleanCriterion,
                revision = existing.revision + 1,
                updatedAt = now,
            )
            dao.updateSpec(updated.toRow())
            updated
        }
    }

    suspend fun clearExecutionSpec(taskId: String): Boolean = database.withTransaction {
        dao.deleteSpec(taskId) > 0
    }

    suspend fun createRecurrenceRule(
        label: String,
        cadenceDays: Int,
        anchorDate: LocalDate,
        zone: ZoneId,
        taskId: String? = null,
        id: String = UUID.randomUUID().toString(),
    ): RecurrenceRule = database.withTransaction {
        val now = clock.instant()
        val rule = RecurrenceRule(
            id = id,
            taskId = taskId?.takeIf { it.isNotBlank() },
            label = label.trim(),
            cadenceDays = cadenceDays,
            anchorDate = anchorDate,
            zoneId = zone.id,
            status = RecurrenceRuleStatus.Active,
            revision = 1,
            createdAt = now,
            updatedAt = now,
        )
        dao.insertRule(rule.toRow())
        rule
    }

    suspend fun updateRecurrenceRule(
        id: String,
        expectedRevision: Int,
        label: String,
        cadenceDays: Int,
        status: RecurrenceRuleStatus,
    ): RecurrenceRule = database.withTransaction {
        val existing = dao.findRule(id)?.toDomain()
            ?: throw StaleOperationalRevisionException("Recurrence rule no longer exists.")
        if (existing.revision != expectedRevision) {
            throw StaleOperationalRevisionException("Recurrence rule changed concurrently.")
        }
        val cleanLabel = label.trim()
        if (existing.label == cleanLabel && existing.cadenceDays == cadenceDays && existing.status == status) {
            return@withTransaction existing
        }
        val updated = existing.copy(
            label = cleanLabel,
            cadenceDays = cadenceDays,
            status = status,
            revision = existing.revision + 1,
            updatedAt = clock.instant(),
        )
        dao.updateRule(updated.toRow())
        updated
    }

    /**
     * Deletes a rule. If [deleteOccurrences] is false, existing occurrence history rows are preserved
     * (though no future occurrences will be generated). If true, associated occurrences are also deleted.
     */
    suspend fun deleteRecurrenceRule(id: String, deleteOccurrences: Boolean = true): Boolean =
        database.withTransaction {
            if (deleteOccurrences) {
                dao.deleteOccurrencesForRule(id)
            }
            dao.deleteRule(id) > 0
        }

    /**
     * Idempotently ensures at most one occurrence row for each active rule's current canonical local date.
     * Never backfills stacked missed occurrences; never creates commitments, tasks, or notifications.
     */
    suspend fun ensureCurrentOccurrences(zone: ZoneId): List<RecurrenceOccurrence> = database.withTransaction {
        val now = clock.instant()
        val activeRules = dao.allRules().map { it.toDomain() }.filter { it.status == RecurrenceRuleStatus.Active }
        val ensured = mutableListOf<RecurrenceOccurrence>()
        for (rule in activeRules) {
            val ruleZone = runCatching { ZoneId.of(rule.zoneId) }.getOrElse { zone }
            val todayInRuleZone = now.atZone(ruleZone).toLocalDate()
            val scheduledDate = currentCanonicalOccurrenceDate(rule, todayInRuleZone) ?: continue
            val existing = dao.findOccurrenceByRuleAndDate(rule.id, scheduledDate.toString())?.toDomain()
            if (existing != null) {
                ensured += existing
            } else {
                val created = RecurrenceOccurrence(
                    id = UUID.randomUUID().toString(),
                    ruleId = rule.id,
                    scheduledLocalDate = scheduledDate,
                    zoneId = rule.zoneId,
                    status = OccurrenceStatus.Open,
                    linkedTaskId = rule.taskId,
                    revision = 1,
                    createdAt = now,
                    updatedAt = now,
                )
                val inserted = dao.insertOccurrenceIgnore(created.toRow())
                if (inserted != -1L) {
                    ensured += created
                } else {
                    dao.findOccurrenceByRuleAndDate(rule.id, scheduledDate.toString())?.toDomain()?.let {
                        ensured += it
                    }
                }
            }
        }
        ensured
    }

    suspend fun setOccurrenceStatus(
        id: String,
        expectedRevision: Int,
        status: OccurrenceStatus,
        outcomeNote: String? = null,
        linkedActivityId: String? = null,
    ): RecurrenceOccurrence = database.withTransaction {
        val existing = dao.findOccurrence(id)?.toDomain()
            ?: throw StaleOperationalRevisionException("Occurrence no longer exists.")
        if (existing.revision != expectedRevision) {
            throw StaleOperationalRevisionException("Occurrence changed concurrently.")
        }
        val cleanNote = outcomeNote?.trim()?.takeIf { it.isNotEmpty() }
        val now = clock.instant()
        val resolved = if (status == OccurrenceStatus.Open) null else (existing.resolvedAt ?: now)
        val updated = existing.copy(
            status = status,
            outcomeNote = cleanNote ?: existing.outcomeNote,
            linkedActivityId = linkedActivityId ?: existing.linkedActivityId,
            resolvedAt = resolved,
            revision = existing.revision + 1,
            updatedAt = now,
        )
        dao.updateOccurrence(updated.toRow())
        updated
    }

    suspend fun deleteOccurrence(id: String): Boolean = database.withTransaction {
        dao.deleteOccurrence(id) > 0
    }

    suspend fun saveActivityContext(
        activityId: String,
        category: FunctionalCategory,
        intent: FunctionalIntent,
        expectedRevision: Int? = null,
    ): ActivityFunctionalContext = database.withTransaction {
        val now = clock.instant()
        val existing = dao.findActivityContext(activityId)?.toDomain()
        if (existing == null) {
            if (expectedRevision != null) {
                throw StaleOperationalRevisionException("Activity context no longer exists.")
            }
            val created = ActivityFunctionalContext(
                activityId = activityId,
                functionalCategory = category,
                functionalIntent = intent,
                revision = 1,
                createdAt = now,
                updatedAt = now,
            )
            dao.insertActivityContext(created.toRow())
            created
        } else {
            if (expectedRevision != null && existing.revision != expectedRevision) {
                throw StaleOperationalRevisionException("Activity context changed concurrently.")
            }
            if (existing.functionalCategory == category && existing.functionalIntent == intent) {
                return@withTransaction existing
            }
            val updated = existing.copy(
                functionalCategory = category,
                functionalIntent = intent,
                revision = existing.revision + 1,
                updatedAt = now,
            )
            dao.updateActivityContext(updated.toRow())
            updated
        }
    }

    suspend fun clearActivityContext(activityId: String): Boolean = database.withTransaction {
        dao.deleteActivityContext(activityId) > 0
    }
}

private fun TaskExecutionSpecRow.toDomain() = TaskExecutionSpec(
    taskId = taskId,
    nextAction = nextAction,
    completionCriterion = completionCriterion,
    revision = revision,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
)

private fun TaskExecutionSpec.toRow() = TaskExecutionSpecRow(
    taskId = taskId,
    nextAction = nextAction,
    completionCriterion = completionCriterion,
    revision = revision,
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
)

private fun RecurrenceRuleRow.toDomain() = RecurrenceRule(
    id = id,
    taskId = taskId,
    label = label,
    cadenceDays = cadenceDays,
    anchorDate = LocalDate.parse(anchorDate),
    zoneId = zoneId,
    status = runCatching { RecurrenceRuleStatus.valueOf(status) }.getOrDefault(RecurrenceRuleStatus.Active),
    revision = revision,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
)

private fun RecurrenceRule.toRow() = RecurrenceRuleRow(
    id = id,
    taskId = taskId,
    label = label,
    cadenceDays = cadenceDays,
    anchorDate = anchorDate.toString(),
    zoneId = zoneId,
    status = status.name,
    revision = revision,
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
)

private fun RecurrenceOccurrenceRow.toDomain() = RecurrenceOccurrence(
    id = id,
    ruleId = ruleId,
    scheduledLocalDate = LocalDate.parse(scheduledLocalDate),
    zoneId = zoneId,
    status = runCatching { OccurrenceStatus.valueOf(status) }.getOrDefault(OccurrenceStatus.Unknown),
    outcomeNote = outcomeNote,
    linkedTaskId = linkedTaskId,
    linkedActivityId = linkedActivityId,
    resolvedAt = resolvedAt?.let(Instant::ofEpochMilli),
    revision = revision,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
)

private fun RecurrenceOccurrence.toRow() = RecurrenceOccurrenceRow(
    id = id,
    ruleId = ruleId,
    scheduledLocalDate = scheduledLocalDate.toString(),
    zoneId = zoneId,
    status = status.name,
    outcomeNote = outcomeNote,
    linkedTaskId = linkedTaskId,
    linkedActivityId = linkedActivityId,
    resolvedAt = resolvedAt?.toEpochMilli(),
    revision = revision,
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
)

private fun ActivityFunctionalContextRow.toDomain() = ActivityFunctionalContext(
    activityId = activityId,
    functionalCategory = runCatching { FunctionalCategory.valueOf(functionalCategory) }
        .getOrDefault(FunctionalCategory.Unknown),
    functionalIntent = runCatching { FunctionalIntent.valueOf(functionalIntent) }
        .getOrDefault(FunctionalIntent.Unknown),
    revision = revision,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
)

private fun ActivityFunctionalContext.toRow() = ActivityFunctionalContextRow(
    activityId = activityId,
    functionalCategory = functionalCategory.name,
    functionalIntent = functionalIntent.name,
    revision = revision,
    createdAt = createdAt.toEpochMilli(),
    updatedAt = updatedAt.toEpochMilli(),
)
