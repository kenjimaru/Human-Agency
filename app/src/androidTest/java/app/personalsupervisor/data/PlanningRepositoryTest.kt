package app.personalsupervisor.data

import android.database.sqlite.SQLiteDatabase
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.domain.*
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlanningRepositoryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "planning-fixture-${UUID.randomUUID()}.db"
    private val now = Instant.parse("2026-03-28T09:30:00Z")
    private val zone = ZoneOffset.UTC
    private var db: TaskDatabase? = null

    private fun open() = TaskDatabase.open(context, name).also { db = it }

    @After
    fun clean() {
        db?.close()
        context.deleteDatabase(name)
    }

    @Test
    fun migratesVersionTwoWithPopulatedTasksCategoriesHistoryAndActiveTimer() = runBlocking {
        val schema = instrumentation.context.assets.open("app.personalsupervisor.data.TaskDatabase/2.json")
            .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
        val path = context.getDatabasePath(name)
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
            sql.execSQL("INSERT INTO tasks (id,title,importance,estimatedMinutes,status,createdAt,updatedAt) " +
                "VALUES ('task','Fixture',8,30,'Pending',1000,1000)")
            sql.execSQL("INSERT INTO activity_category_names VALUES ('Education','Study')")
            sql.execSQL("INSERT INTO activities (id,title,category,taskId,start,end,actual,method,confidence," +
                "intention,deviceId,created,updated) VALUES " +
                "('history','History','Study','task',1000,61000,60000,'Manual','Estimated','Planned','fixture',1000,61000)")
            sql.execSQL("INSERT INTO activities (id,title,category,taskId,start,method,confidence,activeSlot," +
                "intention,deviceId,created,updated,elapsedAtStart,boot) VALUES " +
                "('active','Live','Study','task',62000,'Timer','Uncertain',1,'Planned','fixture',62000,62000,200,7)")
            sql.version = 2
        }
        val database = open()
        val tasks = RoomTaskRepository(database).observeTasks().first()
        assertEquals("Fixture", tasks.single().details.title)
        val activities = database.activities()
        assertEquals(2, activities.observe().first().size)
        assertEquals("Study", activities.categorySnapshot().single().label)
        val active = activities.active()!!
        assertEquals("active", active.id)
        assertEquals(200L, active.elapsedAtStart)
        assertEquals(7, active.boot)
        assertEquals(60000L, activities.find("history")?.actual)
        val repository = PlanningRepository(database, Clock.fixed(now, zone))
        assertTrue(repository.propose(zone, tasks).plan().next.title.contains("Continue"))
    }

    @Test
    fun migratesVersionFourAndPreservesExistingDataAndActiveTimer() = runBlocking {
        val schema = instrumentation.context.assets.open("app.personalsupervisor.data.TaskDatabase/4.json")
            .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
        val path = context.getDatabasePath(name)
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
            sql.execSQL("INSERT INTO tasks (id,title,importance,status,createdAt,updatedAt) " +
                "VALUES ('legacy','Migration fixture',7,'Pending',1000,1000)")
            sql.execSQL("INSERT INTO activities (id,title,category,start,method,confidence,activeSlot," +
                "intention,deviceId,created,updated,elapsedAtStart,boot) VALUES " +
                "('live','Live fixture','Education',62000,'Timer','Measured',1,'Planned','fixture',62000,62000,200,7)")
            sql.execSQL("INSERT INTO plan_revisions (id,date,evaluated,version,state,payload) " +
                "VALUES ('plan','2026-03-28',1000,2,'Accepted','{}')")
            sql.version = 4
        }
        val database = open()
        assertEquals("Migration fixture", RoomTaskRepository(database).observeTasks().first().single().details.title)
        assertEquals("live", database.activities().active()?.id)
        assertEquals("plan", database.planning().revisions().first().single().id)
        val now = Instant.parse("2026-03-28T09:30:00Z")
        val repository = AccountabilityRepository(database, Clock.fixed(now, ZoneOffset.UTC))
        val commitment = OperationalCommitment(
            "commitment", "legacy", "plan", "Synthetic objective", null, null, null,
            60, null, CommitmentStatus.Proposed, CommitmentOrigin.Planner,
            now, null, now, null,
        )
        val proposed = repository.propose(commitment)
        val accepted = repository.accept(proposed.id, zone = ZoneOffset.UTC)
        assertEquals(CommitmentStatus.Accepted, accepted.status)
        assertTrue(repository.checkpoints(accepted.id).first().isNotEmpty())
        val report = repository.report(ProgressReport(
            "report", accepted.id, null, now.plusSeconds(300),
            ProgressExecutionStatus.Progressing, 50, 30,
            null, null, null,
        ))
        assertEquals(50, report.progressPercent)
    }

    @Test
    fun migratesVersionFiveAndPreservesAcceptedAccountabilityRecords(): Unit = runBlocking {
        seedPopulatedSchema(5)
        val database = open()
        assertEquals("Migration fixture", RoomTaskRepository(database).observeTasks().first().single().details.title)
        assertEquals("live", database.activities().active()?.id)
        assertEquals("Accepted", database.planning().revisions().first().single().state)
        assertEquals("commit", database.accountability().commitments().first().single().id)
        assertEquals("point", database.accountability().checkpoints("commit").first().single().id)
        assertEquals("report", database.accountability().reports("commit").first().single().id)
        assertTrue(database.reminders().visible().first().isEmpty())
    }

    @Test
    fun migratesPopulatedVersionSixToSeven() = runBlocking {
        seedPopulatedSchema(6)
        val database = open()
        assertEquals("Migration fixture", RoomTaskRepository(database).observeTasks().first().single().details.title)
        val active = database.activities().active()
        assertEquals("live", active?.id)
        assertEquals(setOf("live", "history"), database.activities().observe().first().map { it.id }.toSet())
        assertEquals(200L, active?.elapsedAtStart)
        assertEquals(7, active?.boot)
        assertEquals("Accepted", database.planning().revisions().first().single().state)
        assertEquals("recovery", database.recoveryHistory().observe().first().single().id)
        assertEquals("commit", database.accountability().commitments().first().single().id)
        assertEquals("point", database.accountability().checkpoints("commit").first().single().id)
        assertEquals("report", database.accountability().reports("commit").first().single().id)
        assertEquals("reminder", database.reminders().visible().first().single().id)
        assertEquals("Level2Structured", database.accountability().policy().first()?.level)
        assertTrue(database.interventions().unresolved().isEmpty())
    }

    @Test
    fun migratesVersionThreeAndPreservesExistingDataAndActiveTimer() = runBlocking {
        seedPopulatedSchema(3)
        val database = open()
        assertEquals("Migration fixture", RoomTaskRepository(database).observeTasks().first().single().details.title)
        assertEquals("live", database.activities().active()?.id)
        assertEquals("plan", database.planning().revisions().first().single().id)
        val history = RecoveryHistoryRepository(database)
        history.record("r1", 2000, "Avoiding", "Synthetic", 10,
            "Activate", "Accepted", "legacy", null)
        assertEquals("Synthetic", history.observe.first().single().title)
        history.deleteAll()
        assertTrue(history.observe.first().isEmpty())
    }

    @Test
    fun migratesVersionSevenAndBackfillsRestrictions() = runBlocking {
        seedPopulatedSchema(7)
        val database = open()
        val dao = database.interventions()
        assertEquals("Declined", dao.find("old-decline")?.status)
        assertEquals(1200L, dao.restrictionTime("prior-key"))
        assertEquals(1000L, dao.restrictionTime(INTERVENTION_COOLDOWN_KEY))
        assertEquals("legacy", RoomTaskRepository(database).observeTasks().first().single().id)
        assertEquals("reminder", database.reminders().visible().first().single().id)
        assertEquals(1, InterventionRepository(database).deleteResolved())
        assertNull(dao.find("old-decline"))
        assertEquals(1200L, dao.restrictionTime("prior-key"))
    }

    private fun seedPopulatedSchema(version: Int) {
        val schema = instrumentation.context.assets.open("app.personalsupervisor.data.TaskDatabase/$version.json")
            .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
        val path = context.getDatabasePath(name)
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
            sql.execSQL("INSERT INTO tasks (id,title,importance,status,createdAt,updatedAt) " +
                "VALUES ('legacy','Migration fixture',7,'Pending',1000,1000)")
            sql.execSQL("INSERT INTO activities (id,title,category,start,method,confidence,activeSlot," +
                "intention,deviceId,created,updated,elapsedAtStart,boot) VALUES " +
                "('live','Live fixture','Education',62000,'Timer','Measured',1,'Planned','fixture',62000,62000,200,7)")
            sql.execSQL("INSERT INTO plan_revisions (id,date,evaluated,version,state,payload) " +
                "VALUES ('plan','2026-03-28',1000,2,'Accepted','{}')")
            if (version >= 5) {
                sql.execSQL("INSERT INTO commitments (id,taskId,planRevisionId,objective,status,origin,created,updated) " +
                    "VALUES ('commit','legacy','plan','Synthetic objective','Accepted','Planner',1000,1000)")
                sql.execSQL("INSERT INTO progress_checkpoints (id,commitmentId,scheduled,purpose,expectedReportType," +
                    "responseWindowMinutes,status,created,reportId) VALUES " +
                    "('point','commit',2000,'IntermediateProgress','Progressing',30,'Responded',1000,'report')")
                sql.execSQL("INSERT INTO progress_reports (id,commitmentId,checkpointId,timestamp,executionStatus) " +
                    "VALUES ('report','commit','point',2200,'Progressing')")
            }
            if (version >= 6) {
                sql.execSQL("INSERT INTO activities (id,title,category,start,end,actual,method,confidence," +
                    "intention,deviceId,created,updated) VALUES " +
                    "('history','Saved fixture','Education',1000,2000,1000,'Manual','Estimated','Planned','fixture',1000,2000)")
                sql.execSQL("INSERT INTO recovery_history (id,timestamp,reason,title,strategy,status,activityStarted) " +
                    "VALUES ('recovery',1000,'Other','Fixture','Clarify','Accepted',0)")
                sql.execSQL("INSERT INTO reminder_delivery (id,subject,commitmentId,purpose,due,expires,followUp,state,updated,hidden) " +
                    "VALUES ('reminder','subject','commit','IntermediateProgress',2000,3000,0,'Posted',2000,0)")
                sql.execSQL("INSERT INTO accountability_policy (id,assistanceEnabled,level,preferredCheckpointFrequencyMinutes," +
                    "responseWindowMinutes,maximumReminderFrequencyMinutes,permittedStartHour,permittedEndHour," +
                    "quietStartHour,quietEndHour,preferredDirectness) VALUES (1,1,'Level2Structured',60,30,120,7,22,22,7,2)")
            }
            if (version >= 7) {
                sql.execSQL("INSERT INTO interventions (id,type,trigger,equivalenceKey,policyVersion,created,expires,status,resolved) " +
                    "VALUES ('old-decline','PriorityReview','ApproachingDeadline','prior-key',1,1000,9000,'Declined',1200)")
                sql.execSQL("INSERT INTO interventions (id,type,trigger,equivalenceKey,policyVersion,created,expires,status) " +
                    "VALUES ('owner','PriorityReview','ExplicitRequest','explicit-key',1,2000,9000,'Proposed')")
            }
            sql.version = version
        }
    }

    @Test
    fun changedTaskInputsMakeAcceptedPlanStaleWithoutReplacement() = runBlocking {
        val database = open()
        val tasks = RoomTaskRepository(database)
        val id = tasks.create(TaskDetails("Stale fixture", estimatedMinutes = 30,
            deadline = now.plusSeconds(3600)))
        val repository = PlanningRepository(database, Clock.fixed(now, zone))
        val snapshot = tasks.observeTasks().first()
        val proposal = repository.propose(zone, snapshot)
        repository.accept(proposal.id)
        assertTrue(repository.staleIds(zone, snapshot).isEmpty())

        tasks.edit(id, TaskDetails("Stale fixture", estimatedMinutes = 10,
            deadline = now.plusSeconds(1800)))
        val changed = tasks.observeTasks().first()
        assertEquals(setOf(proposal.id), repository.staleIds(zone, changed))
        assertEquals("Accepted", repository.revisions.first().single { it.id == proposal.id }.state)
    }

    @Test
    fun preservesAcceptedRevisionUntilExplicitReplacementAndRejectsCycles() = runBlocking {
        val database = open()
        val tasks = RoomTaskRepository(database)
        val firstTask = tasks.create(TaskDetails("Fixture A", estimatedMinutes = 50))
        val secondTask = tasks.create(TaskDetails("Fixture B", estimatedMinutes = 50))
        val repository = PlanningRepository(database, Clock.fixed(now, zone))
        repository.save(firstTask, TaskPlanning(prerequisites = setOf(secondTask)))
        assertTrue(runCatching { repository.save(secondTask, TaskPlanning(prerequisites = setOf(firstTask))) }
            .exceptionOrNull() is IllegalArgumentException)
        val tasksBefore = tasks.observeTasks().first()
        val first = repository.propose(zone, tasksBefore)
        repository.accept(first.id)
        val next = repository.propose(zone, tasksBefore, earliest = now.plusSeconds(3600))
        val revisions = repository.revisions.first().associateBy { it.id }
        assertEquals("Accepted", revisions.getValue(first.id).state)
        assertEquals("Proposed", revisions.getValue(next.id).state)
        assertEquals(first.payload, revisions.getValue(first.id).payload)
        repository.accept(next.id)
        repository.complete(next.id)
        assertEquals(setOf("Superseded", "Completed"), repository.revisions.first().map { it.state }.toSet())
    }

    @Test
    fun measuresBoundedQueriesAndPlannerOnSyntheticLargeHistory() = runBlocking {
        val database = open()
        val sql = database.openHelper.writableDatabase
        val ack = RoomTaskRepository(database)
        val taskId = ack.create(TaskDetails("History fixture", estimatedMinutes = 180))
        val tasks = ack.observeTasks().first()
        val base = now.minusSeconds(3600).toEpochMilli()
        val dayStart = now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = dayStart + 86_400_000
        val repository = PlanningRepository(database, Clock.fixed(now, zone))
        var previous = 0
        for (size in listOf(1000, 10000, 50000)) {
            sql.execSQL(
                """WITH RECURSIVE n(i) AS (SELECT ? UNION ALL SELECT i+1 FROM n WHERE i < ?)
                   INSERT INTO activities(id,title,category,taskId,start,end,actual,method,confidence,
                   intention,deviceId,created,updated)
                   SELECT 'row-'||i,'Synthetic','Education',CASE WHEN i % 100=0 THEN ? ELSE NULL END,
                   ?-(i-1)*1800000,?-(i-1)*1800000+600000,600000,'Manual','Estimated',
                   'Unspecified','fixture',0,0 FROM n""",
                arrayOf<Any>(previous + 1, size, taskId, base, base),
            )
            previous = size
            val dao = database.activities()
            val daily = dao.forPlanningDay(dayStart, dayEnd).map(ActivityRow::record)
            assertTrue(daily.size in 1..48)
            assertEquals(size / 100, dao.forPlanningTask(taskId).size)
            val read = median { dao.forPlanningDay(dayStart, dayEnd) }
            val category = median { daily.allocationBetween(dayStart, dayEnd) }
            val task = median { repository.taskActual(taskId) }
            val rankingAndSchedule = median {
                DailyPlanner(Clock.fixed(now, zone)).generate(zone, PlanningSettings(), tasks, emptyMap(), daily, null)
            }
            val proposal = median { repository.propose(zone, tasks) }
            val processPss = Debug.getPss()
            Log.i("PlanningQualification", "rows=$size dayQueryMs=$read categoriesMs=$category " +
                "taskQueryAndAllocationMs=$task engineMs=$rankingAndSchedule proposalMs=$proposal pssKiB=$processPss")
        }
        sql.query("EXPLAIN QUERY PLAN SELECT * FROM activities WHERE end > 1 AND start < 100 AND actual > 0")
            .use { assertTrue(it.moveToFirst()); assertTrue(it.getString(3).contains("index_activities_end")) }
        sql.query("EXPLAIN QUERY PLAN SELECT * FROM activities WHERE taskId = 'synthetic' AND end IS NOT NULL")
            .use { assertTrue(it.moveToFirst()); assertTrue(it.getString(3).contains("index_activities_taskId")) }
    }

    private suspend fun median(block: suspend () -> Unit): Double {
        block()
        return List(5) {
            val start = SystemClock.elapsedRealtimeNanos()
            block()
            (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
        }.sorted()[2]
    }
}
