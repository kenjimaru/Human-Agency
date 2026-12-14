package app.personalsupervisor.data

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.R
import app.personalsupervisor.domain.TaskDetails
import app.personalsupervisor.domain.TaskStatus
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser

@RunWith(AndroidJUnit4::class)
class TaskRepositoryTest {
    private lateinit var context: Context
    private lateinit var database: TaskDatabase
    private val name = "test-tasks-${UUID.randomUUID()}.db"
    private val now = Instant.parse("2026-01-02T03:04:05Z")

    @Before
    fun openDatabase() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        database = TaskDatabase.open(context, name)
    }

    @After
    fun removeDatabase() {
        database.close()
        context.deleteDatabase(name)
    }

    @Test
    fun createsRetrievesAndObservesUpdates() = runBlocking {
        val repo = repository()
        val initial = TaskDetails("Draft a fictional plan", category = "Practice", importance = 4,
            estimatedMinutes = 0, deadline = now.plusSeconds(1200))
        val created = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeout(10_000) { repo.observeTasks().first { it.isNotEmpty() }.single() }
        }
        val id = repo.create(initial)
        val task = created.await()
        assertEquals(id, UUID.fromString(id).toString())
        assertEquals(initial, task.details)
        assertEquals(TaskStatus.Pending, task.status)
        assertEquals(now, task.createdAt)
        assertEquals(now, task.updatedAt)
        assertNull(task.completedAt)

        val edited = initial.copy(title = "Revise fictional plan", description = "Outline only",
            category = null, goalId = "fixture-goal", estimatedMinutes = null)
        repository(now.plusSeconds(30)).edit(id, edited)
        val updated = repo.observeTasks().first().single()
        assertEquals(edited, updated.details)
        assertEquals(task.createdAt, updated.createdAt)
        assertEquals(now.plusSeconds(30), updated.updatedAt)
    }

    @Test
    fun preservesDeadlineAndHistoryUntilExplicitDeletion() = runBlocking {
        val repo = repository()
        val deadline = now.plusSeconds(300)
        val id = repo.create(TaskDetails("Fictional rehearsal", deadline = deadline))
        val changes = repository(now.plusSeconds(45))

        changes.setStatus(id, TaskStatus.InProgress)
        assertEquals(TaskStatus.InProgress, repo.observeTasks().first().single().status)
        changes.setStatus(id, TaskStatus.Deferred)
        val deferred = repo.observeTasks().first().single()
        assertEquals(TaskStatus.Deferred, deferred.status)
        assertEquals(deadline, deferred.details.deadline)

        changes.setStatus(id, TaskStatus.Completed)
        val completed = repo.observeTasks().first().single()
        assertEquals(TaskStatus.Completed, completed.status)
        assertEquals(now.plusSeconds(45), completed.completedAt)

        changes.setStatus(id, TaskStatus.Cancelled)
        val cancelled = repo.observeTasks().first().single()
        assertEquals(TaskStatus.Cancelled, cancelled.status)
        assertEquals(deadline, cancelled.details.deadline)
        assertNull(cancelled.completedAt)
        changes.delete(id)
        assertTrue(repo.observeTasks().first().isEmpty())
    }

    @Test
    fun fileBackedDatabaseRetainsTaskAfterCloseAndReopen() = runBlocking {
        val repo = repository()
        val id = repo.create(TaskDetails("Fictional archive entry"))
        repo.setStatus(id, TaskStatus.Completed)
        val before = repo.observeTasks().first().single()
        database.close()
        database = TaskDatabase.open(context, name)
        assertEquals(before, repository().observeTasks().first().single())
    }

    @Test
    fun checksIntegrityAndMeasuresWarmRepositoryRead(): Unit = runBlocking {
        val repo = repository()
        repeat(250) { repo.create(TaskDetails("Qualification fixture ${it + 1}")) }
        database.openHelper.readableDatabase.query("PRAGMA quick_check").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("ok", cursor.getString(0))
            assertFalse(cursor.moveToNext())
        }
        assertEquals(250, repo.observeTasks().first().size)
        val samples = List(15) {
            val start = SystemClock.elapsedRealtimeNanos()
            val tasks = repo.observeTasks().first()
            val elapsed = SystemClock.elapsedRealtimeNanos() - start
            assertEquals(250, tasks.size)
            elapsed / 1_000.0
        }.sorted()
        Log.i("SupervisorQualification", "250-row repository read, median=${samples[7]} us, " +
            "min=${samples.first()} us, max=${samples.last()} us")
    }

    @Test
    fun installedApplicationExcludesDatabaseFromBothBackupModes() {
        assertEquals(PackageManager.PERMISSION_DENIED,
            context.checkSelfPermission(Manifest.permission.INTERNET))
        assertFalse(context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP != 0)
        val exclusions = mutableSetOf<Triple<String, String, String>>()
        context.resources.getXml(R.xml.data_extraction_rules).use { rules ->
            var mode = ""
            while (rules.next() != XmlPullParser.END_DOCUMENT) {
                if (rules.eventType != XmlPullParser.START_TAG) continue
                when (rules.name) {
                    "cloud-backup", "device-transfer" -> mode = rules.name
                    "exclude" -> {
                        val domain = rules.getAttributeValue(null, "domain") ?: ""
                        val path = rules.getAttributeValue(null, "path") ?: ""
                        exclusions += Triple(mode, domain, path)
                    }
                }
            }
        }
        assertEquals(
            setOf(
                Triple("cloud-backup", "database", "."),
                Triple("cloud-backup", "device_database", "."),
                Triple("cloud-backup", "sharedpref", "notification-consent.xml"),
                Triple("cloud-backup", "sharedpref", "personal_command_center.xml"),
                Triple("device-transfer", "database", "."),
                Triple("device-transfer", "device_database", "."),
                Triple("device-transfer", "sharedpref", "notification-consent.xml"),
                Triple("device-transfer", "sharedpref", "personal_command_center.xml"),
            ),
            exclusions,
        )
    }

    private fun repository(time: Instant = now) =
        RoomTaskRepository(database, Clock.fixed(time, ZoneOffset.UTC))
}
