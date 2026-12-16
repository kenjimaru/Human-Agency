package app.personalsupervisor.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SleepMigrationTest {
    @Test
    fun migration10To11PreservesExistingDataAndCreatesSleepLogs() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test-migration-10-11.db"
        val dbFile: File = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val schema10Json = InstrumentationRegistry.getInstrumentation().context.assets
            .open("app.personalsupervisor.data.TaskDatabase/10.json")
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        val dbSchema = JSONObject(schema10Json).getJSONObject("database")
        val entities = dbSchema.getJSONArray("entities")

        // Create the full schema-10 database from exported 10.json and seed a task row.
        val raw = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val tableName = entity.getString("tableName")
                val createSql = entity.getString("createSql").replace("\${TABLE_NAME}", tableName)
                raw.execSQL(createSql)
                val indices = entity.optJSONArray("indices")
                if (indices != null) {
                    for (j in 0 until indices.length()) {
                        val idxSql = indices.getJSONObject(j).getString("createSql")
                            .replace("\${TABLE_NAME}", tableName)
                        raw.execSQL(idxSql)
                    }
                }
            }
            raw.execSQL(
                "INSERT INTO `tasks` (`id`, `title`, `description`, `category`, `goalId`, `importance`, `estimatedMinutes`, `deadline`, `status`, `createdAt`, `updatedAt`, `completedAt`) VALUES ('t-mig', 'Preserved Task', NULL, 'Work', NULL, 5, 30, NULL, 'Open', 1000, 1000, NULL)",
            )
            raw.version = 10
        } finally {
            raw.close()
        }

        val migrated = Room.databaseBuilder(context, TaskDatabase::class.java, dbName)
            .addMigrations(TaskDatabase.MIGRATION_10_11)
            .build()
        try {
            val existingTask = migrated.tasks().find("t-mig")
            assertNotNull(existingTask)
            assertEquals("Preserved Task", existingTask?.title)

            val insertedId = migrated.sleepLogs().insert(
                SleepLogEntity(
                    localDate = "2026-12-16",
                    bedtimeEpochMillis = 1765837800000L,
                    sleepEpochMillis = 1765840200000L,
                    wakeEpochMillis = 1765866000000L,
                    note = "Migrated DB",
                    createdAtEpochMillis = 1765866100000L,
                ),
            )
            val rows = migrated.sleepLogs().observeAll().first()
            assertEquals(1, rows.size)
            assertEquals(insertedId, rows.single().id)
            assertEquals("2026-12-16", rows.single().localDate)
        } finally {
            migrated.close()
            dbFile.delete()
        }
    }
}
