package app.personalsupervisor.sync

import app.personalsupervisor.data.SYNC_SNAPSHOT_SCHEMA_VERSION
import app.personalsupervisor.data.SYNC_SNAPSHOT_TABLES
import app.personalsupervisor.data.SyncSnapshotCodec
import app.personalsupervisor.data.SyncSnapshotRepository
import app.personalsupervisor.data.SyncSnapshotStore
import app.personalsupervisor.data.SyncSnapshotSummary
import app.personalsupervisor.data.SyncSnapshotValidationResult
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseSyncTest {
    private class InMemoryConfigStore(var cfg: SupabaseConfig) : SupabaseConfigStore {
        private var lastSync: String? = null
        private var lastSha: String? = null
        private var lastStatus: String? = null
        override fun readConfig(): SupabaseConfig = cfg
        override fun saveConfig(config: SupabaseConfig) { cfg = config }
        override fun readLastSyncAtUtc(): String? = lastSync
        override fun saveLastSyncAtUtc(value: String) { lastSync = value }
        override fun readLastRemoteSha256(): String? = lastSha
        override fun saveLastRemoteSha256(value: String) { lastSha = value }
        override fun readLastStatus(): String? = lastStatus
        override fun saveLastStatus(value: String) { lastStatus = value }
    }

    private class FakeStore(initial: Map<String, List<Map<String, Any?>>> = emptyMap()) : SyncSnapshotStore {
        private val data = linkedMapOf<String, MutableList<Map<String, Any?>>>()
        init {
            SYNC_SNAPSHOT_TABLES.forEach { t -> data[t] = initial[t].orEmpty().map { it.toMap() }.toMutableList() }
        }
        fun dump() = data.mapValues { (_, v) -> v.map { it.toMap() } }
        override suspend fun readAllTables(tables: List<String>) =
            tables.associateWith { data[it].orEmpty().map { r -> r.toMap() } }
        override suspend fun replaceAllTablesTransactional(
            tablesToClear: List<String>,
            rowsByTable: Map<String, List<Map<String, Any?>>>,
        ) {
            tablesToClear.forEach { data[it]?.clear() }
            SYNC_SNAPSHOT_TABLES.forEach { t -> data[t] = rowsByTable[t].orEmpty().map { it.toMap() }.toMutableList() }
        }
    }

    private class FakeTransport : SupabaseTransport {
        var remote: RemoteSnapshotRecord? = null
        var pushCount = 0
        var pullCount = 0
        override suspend fun signIn(config: SupabaseConfig) =
            SupabaseAuthResult.Success(SupabaseSession("tok-1", "user-1"))
        override suspend fun push(
            config: SupabaseConfig,
            session: SupabaseSession,
            snapshotJson: String,
            payloadSha256: String,
            summary: SyncSnapshotSummary,
        ): SupabasePushResult {
            pushCount++
            remote = RemoteSnapshotRecord(
                schemaVersion = SYNC_SNAPSHOT_SCHEMA_VERSION,
                payloadSha256 = payloadSha256,
                sourceDevice = summary.sourceDevice,
                exportedAtUtc = summary.exportedAtUtc,
                snapshotJson = snapshotJson,
            )
            return SupabasePushResult.Success
        }
        override suspend fun pull(config: SupabaseConfig, session: SupabaseSession): SupabasePullResult {
            pullCount++
            return remote?.let { SupabasePullResult.Found(it) } ?: SupabasePullResult.Empty
        }
    }

    @Test
    fun parseAuthAndPullJsonWorkCorrectly() {
        val authRaw = """{"access_token":"abc","user":{"id":"u-123"}}"""
        val auth = SupabaseClient.parseAuthResponseJson(authRaw)
        assertTrue(auth is SupabaseAuthResult.Success)
        assertEquals("u-123", (auth as SupabaseAuthResult.Success).session.userId)

        assertTrue(SupabaseClient.parsePullResponseJson("[]") is SupabasePullResult.Empty)

        val rows = """[{"schema_version":12,"payload_sha256":"deadbeef","source_device":"XZ3","exported_at_utc":"2026-12-23T10:00:00Z","snapshot_json":"{}"}]"""
        val found = SupabaseClient.parsePullResponseJson(rows)
        assertTrue(found is SupabasePullResult.Found)
        assertEquals("XZ3", (found as SupabasePullResult.Found).record.sourceDevice)
    }

    @Test
    fun syncNowPerformsInitialPushThenSkipsWhenIdentical() = runBlocking {
        val cfgStore = InMemoryConfigStore(SupabaseConfig("https://x.supabase.co", "anon", "a@b.c", "pw"))
        val transport = FakeTransport()
        val localStore = FakeStore(mapOf("tasks" to listOf(mapOf("id" to "t1", "title" to "Sync me"))))
        val clock = Clock.fixed(Instant.parse("2026-12-23T22:00:00Z"), ZoneOffset.UTC)
        val snapRepo = SyncSnapshotRepository(localStore, clock) { "XZ3" }
        val syncRepo = SupabaseSyncRepository(cfgStore, transport, snapRepo)

        val first = syncRepo.syncNow()
        assertTrue(first is SupabaseSyncOutcome.Success)
        assertEquals(1, transport.pushCount)

        val second = syncRepo.syncNow()
        assertTrue(second is SupabaseSyncOutcome.Success)
        assertEquals(1, transport.pushCount) // skipped because SHA matches
        assertTrue((second as SupabaseSyncOutcome.Success).message.contains("Already in sync"))
    }

    @Test
    fun syncNowPullsWhenRemoteSnapshotIsNewer() = runBlocking {
        val cfgStore = InMemoryConfigStore(SupabaseConfig("https://x.supabase.co", "anon", "a@b.c", "pw"))
        val transport = FakeTransport()
        val localStore = FakeStore(mapOf("tasks" to listOf(mapOf("id" to "old", "title" to "Old"))))
        val remoteStore = FakeStore(mapOf("tasks" to listOf(mapOf("id" to "new", "title" to "From Tablet"))))
        val remoteClock = Clock.fixed(Instant.parse("2026-12-23T23:00:00Z"), ZoneOffset.UTC)
        val (remoteJson, remoteSummary) = SyncSnapshotRepository(remoteStore, remoteClock) { "Acer" }.exportSnapshot()
        val remoteValid = (SyncSnapshotCodec.parseAndValidate(remoteJson) as SyncSnapshotValidationResult.Valid).snapshot
        transport.remote = RemoteSnapshotRecord(
            schemaVersion = SYNC_SNAPSHOT_SCHEMA_VERSION,
            payloadSha256 = remoteValid.payloadSha256,
            sourceDevice = remoteSummary.sourceDevice,
            exportedAtUtc = remoteSummary.exportedAtUtc,
            snapshotJson = remoteJson,
        )

        val localClock = Clock.fixed(Instant.parse("2026-12-23T22:00:00Z"), ZoneOffset.UTC)
        val syncRepo = SupabaseSyncRepository(cfgStore, transport, SyncSnapshotRepository(localStore, localClock) { "XZ3" })

        val res = syncRepo.syncNow()
        assertTrue(res is SupabaseSyncOutcome.Success)
        assertEquals("From Tablet", localStore.dump()["tasks"]?.single()?.get("title"))
        assertEquals(0, transport.pushCount)
    }
}
