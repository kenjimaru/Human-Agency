package app.personalsupervisor.data

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncSnapshotTest {
    private class FakeTransactionalSyncStore(
        initial: Map<String, List<Map<String, Any?>>> = emptyMap(),
    ) : SyncSnapshotStore {
        private val tables = linkedMapOf<String, MutableList<Map<String, Any?>>>()
        var writeAttempts = 0
            private set
        var failOnTable: String? = null

        init {
            SYNC_SNAPSHOT_TABLES.forEach { table ->
                tables[table] = initial[table].orEmpty().map { it.toMap() }.toMutableList()
            }
        }

        fun snapshot(): Map<String, List<Map<String, Any?>>> =
            tables.mapValues { (_, rows) -> rows.map { it.toMap() } }

        override suspend fun readAllTables(tables: List<String>): Map<String, List<Map<String, Any?>>> =
            tables.associateWith { name -> this.tables[name].orEmpty().map { it.toMap() } }

        override suspend fun replaceAllTablesTransactional(
            tablesToClear: List<String>,
            rowsByTable: Map<String, List<Map<String, Any?>>>,
        ) {
            writeAttempts++
            val backup = tables.mapValues { (_, rows) -> rows.map { it.toMap() }.toMutableList() }
            try {
                tablesToClear.forEach { table ->
                    if (table in tables) tables[table]?.clear()
                }
                for (table in SYNC_SNAPSHOT_TABLES) {
                    if (table == failOnTable) {
                        throw IllegalStateException("Simulated SQLite write failure on $table")
                    }
                    tables[table] = rowsByTable[table].orEmpty().map { it.toMap() }.toMutableList()
                }
            } catch (failure: Exception) {
                tables.clear()
                tables.putAll(backup)
                throw failure
            }
        }
    }

    @Test
    fun exportParseImportRoundTripPreservesAllRecords() = runBlocking {
        val sourceData = mapOf(
            "tasks" to listOf(
                mapOf(
                    "id" to "t1",
                    "title" to "Review architecture \"v1\"",
                    "description" to null,
                    "category" to "Work",
                    "goalId" to null,
                    "importance" to 8L,
                    "estimatedMinutes" to 45L,
                    "deadline" to 1765900800000L,
                    "status" to "InProgress",
                    "createdAt" to 1765800000000L,
                    "updatedAt" to 1765800500000L,
                    "completedAt" to null,
                ),
            ),
            "daily_missions" to listOf(
                mapOf(
                    "id" to "m1",
                    "localDate" to "2026-12-16",
                    "zoneId" to "Europe/Berlin",
                    "intention" to "Ship 008H.1",
                    "completionCriterion" to "Tests pass",
                    "objectiveId" to null,
                    "taskId" to "t1",
                    "status" to "Selected",
                    "revision" to 2L,
                    "createdAt" to 1765800000000L,
                    "updatedAt" to 1765800500000L,
                ),
            ),
            "activities" to listOf(
                mapOf(
                    "id" to "a1",
                    "title" to "Coding",
                    "category" to "Work",
                    "start" to 1765800100000L,
                    "end" to null,
                    "activeSlot" to 0L,
                ),
            ),
            "sleep_logs" to listOf(
                mapOf(
                    "id" to 1L,
                    "localDate" to "2026-12-16",
                    "bedtimeEpochMillis" to 1765837800000L,
                    "sleepEpochMillis" to 1765840200000L,
                    "wakeEpochMillis" to 1765866000000L,
                    "note" to "Restful night",
                    "createdAtEpochMillis" to 1765866100000L,
                ),
            ),
            "habits" to listOf(
                mapOf(
                    "id" to 10L,
                    "title" to "Read 20 pages",
                    "cadenceType" to "DAILY",
                    "targetPerWeek" to 7L,
                    "archived" to 0L,
                    "createdAtEpochMillis" to 1765800000000L,
                ),
            ),
            "habit_checkins" to listOf(
                mapOf(
                    "id" to 100L,
                    "habitId" to 10L,
                    "localDate" to "2026-12-16",
                    "completedAtEpochMillis" to 1765866200000L,
                ),
            ),
        )
        val sourceStore = FakeTransactionalSyncStore(sourceData)
        val fixedClock = Clock.fixed(Instant.parse("2026-12-16T19:00:00Z"), ZoneOffset.UTC)
        val sourceRepo = SyncSnapshotRepository(sourceStore, fixedClock) { "Xperia XZ3" }

        val (rawJson, exportSummary) = sourceRepo.exportSnapshot()
        assertEquals("Xperia XZ3", exportSummary.sourceDevice)
        assertEquals("2026-12-16T19:00:00Z", exportSummary.exportedAtUtc)
        assertEquals(6, exportSummary.totalRecords)
        assertEquals(1, exportSummary.tableCounts["sleep_logs"])
        assertEquals(1, exportSummary.tableCounts["habits"])
        assertEquals(1, exportSummary.tableCounts["habit_checkins"])

        val validation = SyncSnapshotCodec.parseAndValidate(rawJson)
        assertTrue(validation is SyncSnapshotValidationResult.Valid)
        val valid = validation as SyncSnapshotValidationResult.Valid

        val targetStore = FakeTransactionalSyncStore(
            mapOf("tasks" to listOf(mapOf("id" to "stale-task", "title" to "Old"))),
        )
        val targetRepo = SyncSnapshotRepository(targetStore, fixedClock) { "Acer P10-11" }
        val importResult = targetRepo.importSnapshotOverwrite(valid.snapshot)

        assertTrue(importResult is SyncImportResult.Success)
        val imported = targetStore.snapshot()
        assertEquals(sourceStore.snapshot(), imported)
        assertEquals(1, targetStore.writeAttempts)
    }

    @Test
    fun tamperedPayloadFailsChecksumAndPerformsZeroWrites() = runBlocking {
        val sourceStore = FakeTransactionalSyncStore(
            mapOf("tasks" to listOf(mapOf("id" to "t1", "title" to "Original Title"))),
        )
        val fixedClock = Clock.fixed(Instant.parse("2026-12-16T19:00:00Z"), ZoneOffset.UTC)
        val repo = SyncSnapshotRepository(sourceStore, fixedClock) { "Xperia XZ3" }
        val (rawJson, _) = repo.exportSnapshot()

        val tamperedJson = rawJson.replace("Original Title", "Tampered Title")
        val validation = SyncSnapshotCodec.parseAndValidate(tamperedJson)
        assertTrue(validation is SyncSnapshotValidationResult.Invalid)
        val invalid = validation as SyncSnapshotValidationResult.Invalid
        assertTrue(invalid.reason.contains("SHA-256"))

        val targetStore = FakeTransactionalSyncStore(
            mapOf("tasks" to listOf(mapOf("id" to "keep", "title" to "Preserved"))),
        )
        val targetRepo = SyncSnapshotRepository(targetStore, fixedClock) { "Acer P10-11" }
        // Even if someone mutates an in-memory SyncSnapshot object directly, importSnapshotOverwrite rejects it.
        val parsedValid = (SyncSnapshotCodec.parseAndValidate(rawJson) as SyncSnapshotValidationResult.Valid).snapshot
        val tamperedSnapshot = parsedValid.copy(
            payload = parsedValid.payload + ("tasks" to listOf(mapOf("id" to "t1", "title" to "Tampered"))),
        )
        val importResult = targetRepo.importSnapshotOverwrite(tamperedSnapshot)
        assertTrue(importResult is SyncImportResult.Failed)
        assertEquals(0, targetStore.writeAttempts)
        assertEquals("Preserved", targetStore.snapshot()["tasks"]?.single()?.get("title"))
    }

    @Test
    fun unsupportedSchemaVersionIsRejectedCleanly() = runBlocking {
        val sourceStore = FakeTransactionalSyncStore(
            mapOf("tasks" to listOf(mapOf("id" to "t1", "title" to "Task"))),
        )
        val fixedClock = Clock.fixed(Instant.parse("2026-12-16T19:00:00Z"), ZoneOffset.UTC)
        val (rawJson, _) = SyncSnapshotRepository(sourceStore, fixedClock) { "Xperia XZ3" }.exportSnapshot()

        val v11 = rawJson.replace("\"schemaVersion\":12", "\"schemaVersion\":11")
        val v13 = rawJson.replace("\"schemaVersion\":12", "\"schemaVersion\":13")

        val res11 = SyncSnapshotCodec.parseAndValidate(v11)
        val res13 = SyncSnapshotCodec.parseAndValidate(v13)
        assertTrue(res11 is SyncSnapshotValidationResult.Invalid)
        assertTrue(res13 is SyncSnapshotValidationResult.Invalid)
        assertTrue((res11 as SyncSnapshotValidationResult.Invalid).reason.contains("schemaVersion"))
        assertTrue((res13 as SyncSnapshotValidationResult.Invalid).reason.contains("schemaVersion"))
    }

    @Test
    fun failedTransactionRollsBackWithoutWipingExistingRecords() = runBlocking {
        val sourceStore = FakeTransactionalSyncStore(
            mapOf(
                "tasks" to listOf(mapOf("id" to "new-task", "title" to "Incoming")),
                "daily_missions" to listOf(mapOf("id" to "new-mission", "intention" to "Incoming mission")),
            ),
        )
        val fixedClock = Clock.fixed(Instant.parse("2026-12-16T19:00:00Z"), ZoneOffset.UTC)
        val (rawJson, _) = SyncSnapshotRepository(sourceStore, fixedClock) { "Xperia XZ3" }.exportSnapshot()
        val validSnapshot = (SyncSnapshotCodec.parseAndValidate(rawJson) as SyncSnapshotValidationResult.Valid).snapshot

        val existingData = mapOf(
            "tasks" to listOf(mapOf("id" to "local-1", "title" to "Existing Local Task")),
            "daily_missions" to listOf(mapOf("id" to "local-m1", "intention" to "Existing Mission")),
        )
        val targetStore = FakeTransactionalSyncStore(existingData).apply {
            failOnTable = "daily_missions"
        }
        val targetRepo = SyncSnapshotRepository(targetStore, fixedClock) { "Acer P10-11" }

        val importResult = targetRepo.importSnapshotOverwrite(validSnapshot)
        assertTrue(importResult is SyncImportResult.Failed)
        assertEquals(1, targetStore.writeAttempts)
        assertEquals("Existing Local Task", targetStore.snapshot()["tasks"]?.single()?.get("title"))
        assertEquals("Existing Mission", targetStore.snapshot()["daily_missions"]?.single()?.get("intention"))
    }
}
