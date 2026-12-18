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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
        ActivityFunctionalContextRow::class, SleepLogEntity::class,
        HabitEntity::class, HabitCheckInEntity::class],
    version = 12,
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
    abstract fun sleepLogs(): SleepLogDao
    abstract fun habits(): HabitDao

    companion object {
        const val NAME = "supervisor-tasks.db"

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sleep_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `localDate` TEXT NOT NULL, `bedtimeEpochMillis` INTEGER NOT NULL, `sleepEpochMillis` INTEGER NOT NULL, `wakeEpochMillis` INTEGER NOT NULL, `note` TEXT, `createdAtEpochMillis` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sleep_logs_localDate` ON `sleep_logs` (`localDate`)")
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `habits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `cadenceType` TEXT NOT NULL, `targetPerWeek` INTEGER NOT NULL, `archived` INTEGER NOT NULL, `createdAtEpochMillis` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `habit_checkins` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `habitId` INTEGER NOT NULL, `localDate` TEXT NOT NULL, `completedAtEpochMillis` INTEGER NOT NULL, FOREIGN KEY(`habitId`) REFERENCES `habits`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_habit_checkins_habitId` ON `habit_checkins` (`habitId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_habit_checkins_habitId_localDate` ON `habit_checkins` (`habitId`, `localDate`)")
            }
        }

        fun open(context: Context, name: String = NAME): TaskDatabase =
            Room.databaseBuilder(context.applicationContext, TaskDatabase::class.java, name)
                .addMigrations(MIGRATION_10_11, MIGRATION_11_12)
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
