package app.personalsupervisor.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.personalsupervisor.domain.*
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OperationalAndExportRepositoryTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val utc = ZoneId.of("UTC")
    private val now = Instant.parse("2026-12-15T10:00:00Z")

    private fun openFreshDb(): Pair<String, TaskDatabase> {
        val name = "operational-test-${UUID.randomUUID()}.db"
        return name to Room.databaseBuilder(context, TaskDatabase::class.java, name).build()
    }

    private fun closeDb(name: String, db: TaskDatabase) {
        db.close()
        context.deleteDatabase(name)
    }

    @Test
    fun migratesPopulatedVersionNineToTenAndPreservesAllExistingData() = runBlocking {
        val name = "mig9to10-${UUID.randomUUID()}.db"
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        try {
            val schemaText = InstrumentationRegistry.getInstrumentation().context.assets
                .open("app.personalsupervisor.data.TaskDatabase/9.json")
                .bufferedReader().use { it.readText() }
            val schemaJson = JSONObject(schemaText).getJSONObject("database")
            val raw = SQLiteDatabase.openOrCreateDatabase(file, null)
            try {
                val entities = schemaJson.getJSONArray("entities")
                for (i in 0 until entities.length()) {
                    val entity = entities.getJSONObject(i)
                    val table = entity.getString("tableName")
                    raw.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                    val indices = entity.optJSONArray("indices")
                    if (indices != null) {
                        for (j in 0 until indices.length()) {
                            raw.execSQL(
                                indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table),
                            )
                        }
                    }
                }
                val setup = schemaJson.getJSONArray("setupQueries")
                for (i in 0 until setup.length()) {
                    raw.execSQL(setup.getString(i))
                }
                // Populate representative rows across schema-9 domains.
                raw.execSQL(
                    "INSERT INTO tasks VALUES('t-9','Schema 9 Task','notes','Education',NULL,8,30,NULL,'Pending',1000,1000,NULL)",
                )
                raw.execSQL(
                    "INSERT INTO activities (id,taskId,title,description,category,intention,evaluation,notes,start,end,plannedMinutes,actual,method,confidence,activeSlot,deviceId,created,updated,elapsedAtStart,boot) " +
                        "VALUES('a-live','t-9','Live Timer',NULL,'Education','Planned',NULL,NULL,2000,NULL,25,NULL,'Timer','Uncertain',1,'dev-secret',2000,2000,50000,9)",
                )
                raw.execSQL(
                    "INSERT INTO strategic_objectives VALUES('obj-9','Stay focused','clarity','Active',2,1000,1500)",
                )
                raw.execSQL(
                    "INSERT INTO daily_missions VALUES('mis-9','2026-12-15','UTC','Ship D1','All checks green','obj-9','t-9','Selected',3,1100,1600)",
                )
                raw.execSQL("INSERT INTO intervention_restrictions VALUES('$SUPERVISION_HISTORY_DELETED_KEY', 1800)")
                raw.execSQL("INSERT INTO intervention_restrictions VALUES('$ACCOUNTABILITY_HISTORY_DELETED_KEY', 1900)")
                raw.version = 9
            } finally {
                raw.close()
            }

            val db = Room.databaseBuilder(context, TaskDatabase::class.java, name).build()
            try {
                // Schema integrity checks
                val sdb = db.openHelper.readableDatabase
                sdb.query("PRAGMA quick_check").use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals("ok", c.getString(0))
                }
                sdb.query("PRAGMA foreign_key_check").use { c ->
                    assertEquals(0, c.count)
                }

                // Existing schema-9 rows preserved with exact fields & anchors.
                val task = db.tasks().find("t-9")
                assertNotNull(task)
                assertEquals("Schema 9 Task", task!!.title)
                val timer = db.activities().active()
                assertNotNull(timer)
                assertEquals("a-live", timer!!.id)
                assertEquals(9, timer.boot)
                assertEquals(50000L, timer.elapsedAtStart)

                val objectives = db.strategic().observeObjectives().first()
                assertEquals(1, objectives.size)
                assertEquals("Stay focused", objectives.single().label)
                assertEquals(2, objectives.single().revision)

                val missions = db.strategic().observeMissions().first()
                assertEquals(1, missions.size)
                assertEquals("Ship D1", missions.single().intention)
                assertEquals("obj-9", missions.single().objectiveId)
                assertEquals(3, missions.single().revision)

                assertEquals(1800L, db.interventions().restrictionTime(SUPERVISION_HISTORY_DELETED_KEY))
                assertEquals(1900L, db.interventions().restrictionTime(ACCOUNTABILITY_HISTORY_DELETED_KEY))

                // All 4 new schema-10 tables start empty.
                assertTrue(db.operational().allSpecs().isEmpty())
                assertTrue(db.operational().allRules().isEmpty())
                assertTrue(db.operational().allOccurrences().isEmpty())
                assertTrue(db.operational().allActivityContexts().isEmpty())

                // Normal schema-10 reads & writes succeed post-migration.
                val opRepo = OperationalRepository(db, Clock.fixed(now, utc))
                val spec = opRepo.saveExecutionSpec("t-9", "Open file", "Tests pass")
                assertEquals(1, spec.revision)
                assertEquals("Open file", db.operational().findSpec("t-9")?.nextAction)
            } finally {
                db.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun operationalSpecsRecurrenceContextAndDeletionIntegrity() = runBlocking {
        val (name, db) = openFreshDb()
        try {
            val clock = Clock.fixed(now, utc)
            val tasks = RoomTaskRepository(db, clock)
            val activities = RoomActivityRepository(db, ActivityClock { Reading(now.toEpochMilli(), 10_000L, 1) }) { "dev-1" }
            val op = OperationalRepository(db, clock)

            // D1: durable execution spec + compare-and-set revision + cleanup on task delete.
            val taskId = tasks.create(TaskDetails("Draft spec", estimatedMinutes = 20))
            val spec1 = op.saveExecutionSpec(taskId, "Write outline", "Outline reviewed")
            assertEquals(1, spec1.revision)
            val spec2 = op.saveExecutionSpec(taskId, "Write intro", "Intro reviewed", expectedRevision = 1)
            assertEquals(2, spec2.revision)
            var staleThrown = false
            try {
                op.saveExecutionSpec(taskId, "Stale write", null, expectedRevision = 1)
            } catch (_: StaleOperationalRevisionException) {
                staleThrown = true
            }
            assertTrue(staleThrown)
            tasks.delete(taskId)
            assertNull(db.operational().findSpec(taskId))

            // D2: recurrence rule + idempotent occurrence + archive preserves fulfilled history.
            val rule = op.createRecurrenceRule(
                label = "Weekly desk reset",
                cadenceDays = 7,
                anchorDate = LocalDate.of(2026, 12, 1),
                zone = utc,
            )
            val firstGen = op.ensureCurrentOccurrences(utc)
            val secondGen = op.ensureCurrentOccurrences(utc)
            assertEquals(1, firstGen.size)
            assertEquals(1, secondGen.size)
            assertEquals(firstGen.single().id, secondGen.single().id)
            assertEquals(LocalDate.of(2026, 12, 15), firstGen.single().scheduledLocalDate)

            val doneOcc = op.setOccurrenceStatus(
                id = firstGen.single().id,
                expectedRevision = 1,
                status = OccurrenceStatus.Completed,
                outcomeNote = "Cleared papers",
            )
            assertEquals(OccurrenceStatus.Completed, doneOcc.status)
            assertEquals("Cleared papers", doneOcc.outcomeNote)

            // Archiving rule preserves fulfilled occurrence history.
            val archived = op.updateRecurrenceRule(rule.id, rule.revision, rule.label, rule.cadenceDays, RecurrenceRuleStatus.Archived)
            assertEquals(RecurrenceRuleStatus.Archived, archived.status)
            assertEquals(1, db.operational().allOccurrences().size)
            assertEquals(OccurrenceStatus.Completed.name, db.operational().allOccurrences().single().status)

            // D3: durable activity functional context + cleanup on activity delete.
            val actId = UUID.randomUUID().toString()
            activities.save(
                record = null,
                details = ActivityDetails("Reading", "Education", null, 20, null, Intention.Unplanned, null, null),
                start = now.minusSeconds(1200).toEpochMilli(),
                end = now.toEpochMilli(),
                duration = 1_200_000L,
                acceptOverlap = false,
                requestedId = actId,
            )
            val ctx = op.saveActivityContext(actId, FunctionalCategory.Exploration, FunctionalIntent.Unplanned)
            assertEquals(FunctionalCategory.Exploration, ctx.functionalCategory)
            assertEquals(FunctionalIntent.Unplanned, ctx.functionalIntent)
            activities.delete(actId)
            assertNull(db.operational().findActivityContext(actId))
        } finally {
            closeDb(name, db)
        }
    }

    @Test
    fun fr10LocalExportIncludesAllDomainsExcludesDeviceIdAndClaimsAndReportsErrors() = runBlocking {
        val (name, db) = openFreshDb()
        try {
            val clock = Clock.fixed(now, utc)
            val tasks = RoomTaskRepository(db, clock)
            val activities = RoomActivityRepository(db, ActivityClock { Reading(now.toEpochMilli(), 10_000L, 1) }) { "secret-device-uuid" }
            val strategic = StrategicMissionRepository(db, clock)
            val op = OperationalRepository(db, clock)

            val tId = tasks.create(TaskDetails("Exportable task", estimatedMinutes = 15))
            op.saveExecutionSpec(tId, "First step", "Verified")
            strategic.createObjective("Health", "Long term")
            strategic.saveDailyMission(LocalDate.of(2026, 12, 15), utc, "Stay calm", "Done")
            val actId = UUID.randomUUID().toString()
            activities.save(
                record = null,
                details = ActivityDetails("Walk", "Sleep and recovery", null, 15, null, Intention.Planned, null, null),
                start = now.minusSeconds(900).toEpochMilli(),
                end = now.toEpochMilli(),
                duration = 900_000L,
                acceptOverlap = false,
                requestedId = actId,
            )
            op.saveActivityContext(actId, FunctionalCategory.Recovery, FunctionalIntent.Deliberate)
            db.interventions().saveRestriction(InterventionRestriction(SUPERVISION_HISTORY_DELETED_KEY, 12345L))
            db.interventions().saveRestriction(InterventionRestriction("supervision:claiming:transient-1", 99999L))

            val exporter = DataExportRepository(context, db, clock)
            val out = ByteArrayOutputStream()
            val result = exporter.writeToStream(out, utc)
            assertTrue(result is DataExportResult.Success)
            val jsonText = out.toString(Charsets.UTF_8.name())
            assertFalse(jsonText.contains("secret-device-uuid"))
            assertFalse(jsonText.contains("supervision:claiming:transient-1"))

            val json = JSONObject(jsonText)
            assertEquals(DATA_EXPORT_FORMAT_VERSION, json.getInt("exportFormatVersion"))
            assertEquals(10, json.getInt("schemaVersion"))
            assertEquals(1, json.getJSONArray("tasks").length())
            assertEquals(1, json.getJSONArray("taskExecutionSpecs").length())
            assertEquals(1, json.getJSONArray("strategicObjectives").length())
            assertEquals(1, json.getJSONArray("dailyMissions").length())
            assertEquals(1, json.getJSONArray("activities").length())
            assertEquals(1, json.getJSONArray("activityFunctionalContexts").length())
            assertEquals("PartialHistoryDeleted", json.getJSONObject("historyCoverage").getString("status"))
            val prefsJson = json.getJSONObject("preferences")
            assertTrue(prefsJson.has("notificationFollowUpsLimit"))
            assertTrue(prefsJson.has("notificationGapMinutes"))
            assertTrue(prefsJson.has("notificationHourlyLimit"))
            assertTrue(prefsJson.has("dashboardDensity"))
            assertTrue(prefsJson.has("dashboardClock"))

            // Write failure never reports false success.
            val failingStream = object : OutputStream() {
                override fun write(b: Int) { throw IOException("Simulated disk full") }
            }
            val failed = exporter.writeToStream(failingStream, utc)
            assertTrue(failed is DataExportResult.Failed)
        } finally {
            closeDb(name, db)
        }
    }
}
