package app.personalsupervisor.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.domain.HabitCadenceType
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HabitMigrationTest {
    @Test
    fun migration11To12PreservesExistingDataAndSupportsHabitsAndCheckIns() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test-migration-11-12.db"
        val dbFile: File = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val schema11Json = InstrumentationRegistry.getInstrumentation().context.assets
            .open("app.personalsupervisor.data.TaskDatabase/11.json")
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        val entities = JSONObject(schema11Json).getJSONObject("database").getJSONArray("entities")

        val raw = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val tableName = entity.getString("tableName")
                raw.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", tableName))
                val indices = entity.optJSONArray("indices")
                if (indices != null) {
                    for (j in 0 until indices.length()) {
                        raw.execSQL(
                            indices.getJSONObject(j).getString("createSql")
                                .replace("\${TABLE_NAME}", tableName),
                        )
                    }
                }
            }
            raw.execSQL(
                "INSERT INTO `tasks` (`id`, `title`, `description`, `category`, `goalId`, `importance`, `estimatedMinutes`, `deadline`, `status`, `createdAt`, `updatedAt`, `completedAt`) VALUES ('t-11', 'Preserved Task 11', NULL, 'Work', NULL, 5, 30, NULL, 'Open', 1000, 1000, NULL)",
            )
            raw.execSQL(
                "INSERT INTO `sleep_logs` (`localDate`, `bedtimeEpochMillis`, `sleepEpochMillis`, `wakeEpochMillis`, `note`, `createdAtEpochMillis`) VALUES ('2026-12-17', 1765924200000, 1765926000000, 1765951200000, 'Kept', 1765951300000)",
            )
            raw.version = 11
        } finally {
            raw.close()
        }

        val migrated = Room.databaseBuilder(context, TaskDatabase::class.java, dbName)
            .addMigrations(TaskDatabase.MIGRATION_10_11, TaskDatabase.MIGRATION_11_12)
            .build()
        try {
            assertEquals("Preserved Task 11", migrated.tasks().find("t-11")?.title)
            val sleepRows = migrated.sleepLogs().observeAll().first()
            assertEquals(1, sleepRows.size)
            assertEquals("2026-12-17", sleepRows.single().localDate)

            val repo = HabitRepository(migrated)
            val habit = repo.saveHabit(
                title = "Evening walk",
                cadenceType = HabitCadenceType.DAILY,
                targetPerWeek = 7,
            )
            assertNotNull(habit.id)
            val today = LocalDate.of(2026, 12, 18)
            assertTrue(repo.toggleCheckIn(habit.id, today))
            assertEquals(1, repo.checkIns.first().size)
            assertFalse(repo.toggleCheckIn(habit.id, today))
            assertEquals(0, repo.checkIns.first().size)
        } finally {
            migrated.close()
            dbFile.delete()
        }
    }
}
