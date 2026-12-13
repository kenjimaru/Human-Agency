package app.personalsupervisor.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.domain.*
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ActivityRepositoryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "activity-fixture-${UUID.randomUUID()}.db"
    private val details = ActivityDetails("Practice fixture", "Education", null, 2, null,
        Intention.Planned, null, null)
    private var now = Reading(1_800_000_000_000, 10_000, 7)
    private var database: TaskDatabase? = null

    private fun open(): TaskDatabase = TaskDatabase.open(context, name).also { database = it }
    private fun repository(db: TaskDatabase) = RoomActivityRepository(db, ActivityClock { now }) { "fixture-device" }

    @After
    fun cleanup() {
        database?.close()
        context.deleteDatabase(name)
    }

    @Test
    fun migratesPopulatedVersionOneAndKeepsHistoryAfterTaskDeletion() = runBlocking {
        val schema = instrumentation.context.assets
            .open("app.personalsupervisor.data.TaskDatabase/1.json")
            .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
        val table = schema.getJSONArray("entities").getJSONObject(0)
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { sqlite ->
            sqlite.execSQL(table.getString("createSql").replace("\${TABLE_NAME}", "tasks"))
            val setup = schema.getJSONArray("setupQueries")
            repeat(setup.length()) { sqlite.execSQL(setup.getString(it)) }
            sqlite.execSQL("INSERT INTO tasks (id,title,importance,status,createdAt,updatedAt) " +
                "VALUES ('task-fixture','Practice task',4,'Pending',1000,1000)")
            sqlite.version = 1
        }
        val db = open()
        val tasks = RoomTaskRepository(db)
        assertEquals("Practice task", tasks.observeTasks().first().single().details.title)
        val activity = repository(db)
        activity.start(details.copy(taskId = "task-fixture"), "timer")
        now = now.copy(elapsed = now.elapsed + 60_000)
        activity.stop("timer", false)
        assertEquals(TaskStatus.Pending, tasks.observeTasks().first().single().status)
        tasks.delete("task-fixture")
        val item = activity.observe().first().single()
        assertEquals("task-fixture", item.details.taskId)
        assertEquals(60_000L, item.actual)
    }

    @Test
    fun sameBootReopenAndConcurrentEventsKeepOneMeasuredRecord() = runBlocking {
        val db = open()
        val repo = repository(db)
        val attempts = (1..2).map { index ->
            async { runCatching { repo.start(details, "timer-$index") }.isSuccess }
        }.awaitAll()
        assertEquals(1, attempts.count { it })
        val id = repo.observe().first().single().id
        db.close()
        val reopened = repository(open())
        assertTrue(reopened.observe().first().single().active)
        now = now.copy(wall = now.wall - 3_600_000, elapsed = now.elapsed + 125_000)
        (1..2).map { async { reopened.stop(id, false) } }.awaitAll()
        val stopped = reopened.observe().first().single()
        assertFalse(stopped.active)
        assertEquals(125_000L, stopped.actual)
        assertEquals(2, stopped.details.plannedMinutes)
        assertEquals(Confidence.Measured, stopped.confidence)
        assertEquals(stopped.start + 125_000, stopped.end)
    }

    @Test
    fun rebootUsesUncertainDurationAndCorrectionMarksEstimate() = runBlocking {
        val repo = repository(open())
        repo.start(details, "timer")
        now = now.copy(wall = now.wall + 90_000, elapsed = 120, boot = 8)
        repo.stop("timer", false)
        val item = repo.observe().first().single()
        assertEquals(Confidence.Uncertain, item.confidence)
        assertEquals(90_000L, item.actual)
        repo.save(item, item.details.copy(evaluation = 0), item.start, item.end!!, 60_000, false, "edit")
        val edited = repo.observe().first().single()
        assertEquals(Confidence.Estimated, edited.confidence)
        assertEquals(0, edited.details.evaluation)
        repo.delete(item.id)
        assertTrue(repo.observe().first().isEmpty())
    }

    @Test
    fun validatesManualInputAndRequiresExplicitOverlapResolution() = runBlocking {
        val repo = repository(open())
        assertTrue(runCatching { repo.save(null, details, 1200, 1000, 0, false, "bad") }
            .exceptionOrNull() is IllegalArgumentException)
        repo.save(null, details, 1000, 3000, 2000, false, "a")
        assertTrue(runCatching { repo.save(null, details, 2000, 4000, 2000, false, "b") }
            .exceptionOrNull() is ActivityOverlap)
        repo.save(null, details, 2000, 4000, 2000, true, "b")
        repo.save(null, details, 2000, 4000, 2000, true, "b")
        assertEquals(2, repo.observe().first().size)
        assertEquals(3000L, repo.observe().first().allocationBetween(0, 9000).values.sum())
        repo.renameCategory("Education", "Study")
        assertEquals(setOf("Study"), repo.observe().first().map { it.details.category }.toSet())
    }

    @Test
    fun rangeQueryReturnsOnlyIntersectingOrActiveRecords() = runBlocking {
        val repo = repository(open())
        repo.save(null, details, 1_000, 2_000, 1_000, false, "before")
        repo.save(null, details, 10_000, 12_000, 2_000, false, "inside")
        repo.save(null, details, 20_000, 21_000, 1_000, false, "after")
        val ranged = repo.observeRange(9_000, 13_000).first()
        assertEquals(listOf("inside"), ranged.map { it.id })
        repo.start(details, "active")
        val withActive = repo.observeRange(30_000, 31_000).first()
        assertEquals("active", withActive.single().id)
    }

    @Test
    fun denseTimelineRangeQueryIsBounded() = runBlocking {
        val db = open()
        val repo = repository(db)
        repeat(1_000) { index ->
            val start = 1_000L + index * 60_000L
            repo.save(null, details, start, start + 30_000L, 30_000L, false, "dense-$index")
        }
        val started = System.nanoTime()
        val records = repo.observeRange(500_000L, 1_000_000L).first()
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        println("DenseTimelineRangeQueryMs=$elapsedMs records=${records.size}")
        assertTrue(records.size <= 9)
    }

    @Test
    fun installedActivityTrackerHasNoSensitivePermissions() {
        for (permission in listOf(Manifest.permission.INTERNET, Manifest.permission.RECORD_AUDIO,
            Manifest.permission.PACKAGE_USAGE_STATS, Manifest.permission.SCHEDULE_EXACT_ALARM)) {
            assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(permission))
        }
    }
}
