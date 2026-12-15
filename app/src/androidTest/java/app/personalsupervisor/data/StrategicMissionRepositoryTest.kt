package app.personalsupervisor.data

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.domain.*
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StrategicMissionRepositoryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val dbName = "strategic-mission-test-${UUID.randomUUID()}.db"
    private val now = Instant.parse("2026-12-15T09:00:00Z")
    private val utc = ZoneOffset.UTC
    private var database: TaskDatabase? = null

    @After
    fun tearDown() {
        database?.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun cm02_migratesPopulatedSchema8ToSchema9PreservingAllRecordsAndIntegrity() = runBlocking {
        seedPopulatedSchema8()

        val db = TaskDatabase.open(context, dbName).also { database = it }
        db.openHelper.readableDatabase.query("PRAGMA quick_check").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("ok", c.getString(0))
        }
        db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { c ->
            assertFalse(c.moveToFirst())
        }

        // Verify all existing schema-8 operational records survived intact.
        val task = db.tasks().find("t-mig-1")
        assertNotNull(task)
        assertEquals("Migration task", task!!.title)
        assertEquals(7, task.importance)

        val activeTimer = db.activities().active()
        assertNotNull(activeTimer)
        assertEquals("act-live", activeTimer!!.id)
        assertEquals(1, activeTimer.activeSlot)
        assertEquals(7, activeTimer.boot)

        val revisions = db.planning().revisions().first()
        assertEquals(1, revisions.size)
        assertEquals("Accepted", revisions.single().state)

        val commitments = db.accountability().commitments().first()
        assertEquals(1, commitments.size)
        assertEquals("Accepted", commitments.single().status)

        assertEquals(1, db.accountability().checkpoints("c-mig-1").first().size)
        assertEquals(1, db.accountability().reports("c-mig-1").first().size)
        assertEquals(1, db.recoveryHistory().observe().first().size)
        assertEquals(1, db.reminders().current(0L).size)
        assertEquals(2, db.interventions().unresolved().size + db.interventions().resolved().size)

        // Verify restriction & deletion-coverage markers survived intact.
        assertEquals(1500L, db.interventions().restrictionTime(INTERVENTION_COOLDOWN_KEY))
        assertEquals(1200L, db.interventions().restrictionTime("a".repeat(64)))
        assertEquals(1800L, db.interventions().restrictionTime(SUPERVISION_HISTORY_DELETED_KEY))
        assertEquals(1900L, db.interventions().restrictionTime(ACCOUNTABILITY_HISTORY_DELETED_KEY))

        // New schema-9 tables start completely empty (no fabricated historical missions).
        val repo = StrategicMissionRepository(db, Clock.fixed(now, utc))
        assertTrue(repo.objectives.first().isEmpty())
        assertTrue(repo.missions.first().isEmpty())

        // Verify post-migration reads & writes succeed on new tables.
        val obj = repo.createObjective("Post-migration objective", "Keep focus sustainable")
        val mission = repo.saveDailyMission(LocalDate.of(2026, 12, 15), utc, "Finish section A", objectiveId = obj.id)
        assertEquals(1, repo.objectives.first().size)
        assertEquals(1, repo.missions.first().size)
        assertEquals(obj.id, mission.objectiveId)
    }

    @Test
    fun cm03_cm04_cm05_persistsAcrossReopenEnforcesSingleMissionPerDayAndDetectsStaleOrDanglingLinks() = runBlocking {
        val db1 = TaskDatabase.open(context, dbName).also { database = it }
        val clock = Clock.fixed(now, utc)
        val repo1 = StrategicMissionRepository(db1, clock)
        val tasks1 = RoomTaskRepository(db1, clock)
        val accountability1 = AccountabilityRepository(db1, clock)

        val taskId = tasks1.create(TaskDetails("Draft quarterly notes", estimatedMinutes = 30))
        val obj = repo1.createObjective("Reliable delivery", "Reduce friction")
        val day = LocalDate.of(2026, 12, 15)
        val prague = ZoneId.of("Europe/Prague")

        val saved = repo1.saveDailyMission(
            localDate = day,
            zone = prague,
            intention = "Complete section 1 draft",
            completionCriterion = "Draft saved locally",
            objectiveId = obj.id,
            taskId = taskId,
        )
        assertEquals(1, saved.revision)
        assertEquals("Europe/Prague", saved.zoneId)

        // Idempotent duplicate save does not create a second row or bump revision unnecessarily.
        val dup = repo1.saveDailyMission(
            localDate = day,
            zone = prague,
            intention = "Complete section 1 draft",
            completionCriterion = "Draft saved locally",
            objectiveId = obj.id,
            taskId = taskId,
        )
        assertEquals(saved.id, dup.id)
        assertEquals(1, dup.revision)
        assertEquals(1, repo1.missions.first().size)

        // Saving a mission never creates commitments or timers.
        assertTrue(accountability1.commitments.first().isEmpty())
        assertNull(db1.activities().active())

        // Close and reopen DB (durable persistence across process restart).
        db1.close()
        val db2 = TaskDatabase.open(context, dbName).also { database = it }
        val repo2 = StrategicMissionRepository(db2, clock)
        val reloaded = repo2.findMissionForDate(day)
        assertNotNull(reloaded)
        assertEquals(saved.id, reloaded!!.id)
        assertEquals("Complete section 1 draft", reloaded.intention)
        assertEquals("Europe/Prague", reloaded.zoneId)

        // Tomorrow is unselected (no automatic carryover), and zone change does not shift historical day.
        assertNull(repo2.findMissionForDate(day.plusDays(1)))

        // Compare-and-set revision update + stale revision rejection.
        val updated = repo2.saveDailyMission(
            localDate = day,
            zone = ZoneOffset.UTC,
            intention = "Updated intention",
            objectiveId = obj.id,
            taskId = taskId,
            expectedRevision = 1,
        )
        assertEquals(2, updated.revision)
        assertEquals("Europe/Prague", updated.zoneId) // originating zone preserved

        try {
            repo2.saveDailyMission(
                localDate = day,
                zone = utc,
                intention = "Stale overwrite",
                expectedRevision = 1,
            )
            fail("Expected StaleMissionRevisionException")
        } catch (_: StaleMissionRevisionException) {
            // Expected
        }

        // Concurrent writers racing on expectedRevision = 2: exactly one succeeds, one throws stale revision.
        val ready = List(2) { CompletableDeferred<Unit>() }
        val go = CompletableDeferred<Unit>()
        val outcomes = coroutineScope {
            List(2) { idx ->
                async(Dispatchers.IO) {
                    ready[idx].complete(Unit)
                    go.await()
                    runCatching {
                        repo2.saveDailyMission(
                            localDate = day,
                            zone = utc,
                            intention = "Concurrent write $idx",
                            objectiveId = obj.id,
                            taskId = taskId,
                            expectedRevision = 2,
                        )
                    }
                }
            }.also {
                ready.forEach { it.await() }
                go.complete(Unit)
            }.awaitAll()
        }
        assertEquals(1, outcomes.count { it.isSuccess })
        assertEquals(1, outcomes.count { it.exceptionOrNull() is StaleMissionRevisionException })

        // Deleting objective removes its private text without deleting mission; link health flags missing.
        assertTrue(repo2.deleteObjective(obj.id))
        val afterObjDelete = checkNotNull(repo2.findMissionForDate(day))
        val health = resolveMissionLinks(afterObjDelete, repo2.objectives.first(), RoomTaskRepository(db2, clock).observeTasks().first())
        assertTrue(health.objectiveMissing)
        assertNull(health.objective)
        val detached = repo2.detachUnavailableLinks(afterObjDelete.id, afterObjDelete.revision, detachObjective = true, detachTask = false)
        assertNull(detached.objectiveId)
        assertEquals(taskId, detached.taskId)

        // Defer, clear, and delete mission.
        val deferred = repo2.setMissionStatus(detached.id, detached.revision, DailyMissionStatus.Deferred)
        assertEquals(DailyMissionStatus.Deferred, deferred.status)
        val cleared = repo2.setMissionStatus(deferred.id, deferred.revision, DailyMissionStatus.Cleared)
        assertEquals(DailyMissionStatus.Cleared, cleared.status)
        assertTrue(repo2.deleteMission(cleared.id))
        assertTrue(repo2.missions.first().isEmpty())
    }

    private fun seedPopulatedSchema8() {
        val schema = instrumentation.context.assets.open("app.personalsupervisor.data.TaskDatabase/8.json")
            .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
        val path = context.getDatabasePath(dbName)
        path.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { sql ->
            val entities = schema.getJSONArray("entities")
            repeat(entities.length()) { index ->
                val entity = entities.getJSONObject(index)
                val table = entity.getString("tableName")
                sql.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                entity.optJSONArray("indices")?.let { indices ->
                    repeat(indices.length()) {
                        sql.execSQL(indices.getJSONObject(it).getString("createSql").replace("\${TABLE_NAME}", table))
                    }
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            repeat(setup.length()) { sql.execSQL(setup.getString(it)) }

            sql.execSQL(
                "INSERT INTO tasks (id,title,importance,status,createdAt,updatedAt) " +
                    "VALUES ('t-mig-1','Migration task',7,'Pending',1000,1000)",
            )
            sql.execSQL(
                "INSERT INTO activities (id,title,category,start,method,confidence,activeSlot," +
                    "intention,deviceId,created,updated,elapsedAtStart,boot) VALUES " +
                    "('act-live','Live timer','Work',62000,'Timer','Measured',1,'Planned','fixture',62000,62000,200,7)",
            )
            sql.execSQL(
                "INSERT INTO activities (id,title,category,start,end,actual,method,confidence," +
                    "intention,deviceId,created,updated) VALUES " +
                    "('act-done','Finished activity','Work',1000,2000,1000,'Manual','Estimated','Planned','fixture',1000,2000)",
            )
            sql.execSQL(
                "INSERT INTO plan_revisions (id,date,evaluated,version,state,payload) " +
                    "VALUES ('rev-mig-1','2026-12-14',1000,2,'Accepted','{}')",
            )
            sql.execSQL(
                "INSERT INTO commitments (id,taskId,planRevisionId,objective,status,origin,created,updated) " +
                    "VALUES ('c-mig-1','t-mig-1','rev-mig-1','Accepted migration objective','Accepted','Planner',1000,1000)",
            )
            sql.execSQL(
                "INSERT INTO progress_checkpoints (id,commitmentId,scheduled,purpose,expectedReportType," +
                    "responseWindowMinutes,status,created,reportId) VALUES " +
                    "('cp-mig-1','c-mig-1',2000,'IntermediateProgress','Progressing',30,'Responded',1000,'rep-mig-1')",
            )
            sql.execSQL(
                "INSERT INTO progress_reports (id,commitmentId,checkpointId,timestamp,executionStatus) " +
                    "VALUES ('rep-mig-1','c-mig-1','cp-mig-1',2200,'Progressing')",
            )
            sql.execSQL(
                "INSERT INTO recovery_history (id,timestamp,reason,title,strategy,status,activityStarted) " +
                    "VALUES ('rec-mig-1',1000,'Other','Fixture','Clarify','Accepted',0)",
            )
            sql.execSQL(
                "INSERT INTO reminder_delivery (id,subject,commitmentId,purpose,due,expires,followUp,state,updated,hidden) " +
                    "VALUES ('rem-mig-1','subject','c-mig-1','IntermediateProgress',2000,3000,0,'Posted',2000,0)",
            )
            sql.execSQL(
                "INSERT INTO accountability_policy (id,assistanceEnabled,level,preferredCheckpointFrequencyMinutes," +
                    "responseWindowMinutes,maximumReminderFrequencyMinutes,permittedStartHour,permittedEndHour," +
                    "quietStartHour,quietEndHour,preferredDirectness) VALUES (1,1,'Level2Structured',60,30,120,7,22,22,7,2)",
            )
            sql.execSQL(
                "INSERT INTO interventions (id,type,trigger,equivalenceKey,policyVersion,created,expires,status,resolved) " +
                    "VALUES ('int-dec','PriorityReview','ApproachingDeadline','${"a".repeat(64)}',1,1000,9000,'Declined',1200)",
            )
            sql.execSQL(
                "INSERT INTO interventions (id,type,trigger,equivalenceKey,policyVersion,created,expires,status) " +
                    "VALUES ('int-open','PriorityReview','ExplicitRequest','explicit-key',1,2000,9000,'Proposed')",
            )
            sql.execSQL("INSERT INTO intervention_restrictions (`key`,recordedAt) VALUES ('$INTERVENTION_COOLDOWN_KEY',1500)")
            sql.execSQL("INSERT INTO intervention_restrictions (`key`,recordedAt) VALUES ('${"a".repeat(64)}',1200)")
            sql.execSQL("INSERT INTO intervention_restrictions (`key`,recordedAt) VALUES ('supervision:notified:int-open',1600)")
            sql.execSQL("INSERT INTO intervention_restrictions (`key`,recordedAt) VALUES ('$SUPERVISION_HISTORY_DELETED_KEY',1800)")
            sql.execSQL("INSERT INTO intervention_restrictions (`key`,recordedAt) VALUES ('$ACCOUNTABILITY_HISTORY_DELETED_KEY',1900)")
            sql.version = 8
        }
    }
}
