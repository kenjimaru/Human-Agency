package app.personalsupervisor.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import app.personalsupervisor.data.RecoveryHistoryRow
import app.personalsupervisor.data.CommitmentRow
import app.personalsupervisor.data.ProgressCheckpointRow
import app.personalsupervisor.data.ProgressReportRow
import app.personalsupervisor.data.AccountabilityPolicyRow

@Entity(tableName = "tasks")
internal data class TaskRow(
    @PrimaryKey val id: String,
    val title: String,
    val description: String?,
    val category: String?,
    val goalId: String?,
    val importance: Int,
    val estimatedMinutes: Int?,
    val deadline: Long?,
    val status: String,
    val createdAt: Long,
    val updatedAt: Long,
    val completedAt: Long?,
)

@Dao
internal interface TaskDao {
    @Query("SELECT * FROM tasks")
    fun observeAll(): Flow<List<TaskRow>>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun find(id: String): TaskRow?

    @Insert
    suspend fun insert(task: TaskRow)

    @Update
    suspend fun update(task: TaskRow)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun delete(id: String): Int

    @Query("SELECT * FROM tasks WHERE status = 'Completed' AND completedAt IS NOT NULL AND completedAt >= :from AND completedAt < :to")
    suspend fun completedInRange(from: Long, to: Long): List<TaskRow>
}

@Database(
    entities = [TaskRow::class, ActivityRow::class, CategoryRow::class, PlanningSettingsRow::class,
        TaskPlanningRow::class, PlanRevision::class, RecoveryHistoryRow::class,
        CommitmentRow::class, ProgressCheckpointRow::class, ProgressReportRow::class,
        AccountabilityPolicyRow::class, ReminderRow::class, InterventionRow::class, InterventionRestriction::class,
        StrategicObjectiveRow::class, DailyMissionRow::class,
        TaskExecutionSpecRow::class, RecurrenceRuleRow::class, RecurrenceOccurrenceRow::class,
        ActivityFunctionalContextRow::class],
    version = 10,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8, spec = InterventionRestrictionMigration::class),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10)],
)
internal abstract class TaskDatabase : RoomDatabase() {
    abstract fun tasks(): TaskDao
    abstract fun activities(): ActivityDao
    abstract fun planning(): PlanningDao
    abstract fun recoveryHistory(): RecoveryHistoryDao
    abstract fun accountability(): AccountabilityDao

    abstract fun reminders(): ReminderDao
    abstract fun interventions(): InterventionDao
    abstract fun strategic(): StrategicMissionDao
    abstract fun operational(): OperationalDao

    companion object {
        const val NAME = "supervisor-tasks.db"

        fun open(context: Context, name: String = NAME): TaskDatabase =
            Room.databaseBuilder(context.applicationContext, TaskDatabase::class.java, name)
                .build()
    }
}

internal class InterventionRestrictionMigration : androidx.room.migration.AutoMigrationSpec {
    override fun onPostMigrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("""
            INSERT INTO intervention_restrictions
            SELECT 'cooldown', created FROM interventions
            WHERE trigger IS NULL OR trigger != 'ExplicitRequest'
            ORDER BY created DESC LIMIT 1
        """.trimIndent())
        db.execSQL("""
            INSERT INTO intervention_restrictions
            SELECT equivalenceKey, MAX(COALESCE(resolved, created)) FROM interventions
            WHERE status = 'Declined' AND (trigger IS NULL OR trigger != 'ExplicitRequest')
              AND equivalenceKey != 'cooldown'
            GROUP BY equivalenceKey
        """.trimIndent())
    }
}
