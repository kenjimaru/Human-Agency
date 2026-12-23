package app.personalsupervisor.sync

import android.content.Context
import androidx.core.content.edit
import app.personalsupervisor.data.SyncSnapshotCodec
import app.personalsupervisor.data.SyncSnapshotSummary
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class SupabaseConfig(
    val url: String = "",
    val anonKey: String = "",
    val email: String = "",
    val password: String = "",
    val autoSync: Boolean = false,
) {
    val isConfigured: Boolean
        get() = url.isNotBlank() && anonKey.isNotBlank() && email.isNotBlank() && password.isNotBlank()

    fun normalizedUrl(): String = url.trim().trimEnd('/')
}

internal data class SupabaseSession(
    val accessToken: String,
    val userId: String,
)

internal data class RemoteSnapshotRecord(
    val schemaVersion: Int,
    val payloadSha256: String,
    val sourceDevice: String,
    val exportedAtUtc: String,
    val snapshotJson: String,
)

internal sealed interface SupabaseAuthResult {
    data class Success(val session: SupabaseSession) : SupabaseAuthResult
    data class Error(val message: String) : SupabaseAuthResult
}

internal sealed interface SupabasePushResult {
    data object Success : SupabasePushResult
    data class Error(val message: String) : SupabasePushResult
}

internal sealed interface SupabasePullResult {
    data class Found(val record: RemoteSnapshotRecord) : SupabasePullResult
    data object Empty : SupabasePullResult
    data class Error(val message: String) : SupabasePullResult
}

internal interface SupabaseConfigStore {
    fun readConfig(): SupabaseConfig
    fun saveConfig(config: SupabaseConfig)
    fun readLastSyncAtUtc(): String?
    fun saveLastSyncAtUtc(value: String)
    fun readLastRemoteSha256(): String?
    fun saveLastRemoteSha256(value: String)
    fun readLastStatus(): String?
    fun saveLastStatus(value: String)
}

internal class SharedPrefsSupabaseConfigStore(context: Context) : SupabaseConfigStore {
    private val prefs = context.getSharedPreferences("human_agency_supabase_v2", Context.MODE_PRIVATE)

    override fun readConfig(): SupabaseConfig = SupabaseConfig(
        url = prefs.getString("url", "")?.trim().orEmpty(),
        anonKey = prefs.getString("anon_key", "")?.trim().orEmpty(),
        email = prefs.getString("email", "")?.trim().orEmpty(),
        password = prefs.getString("password", "").orEmpty(),
        autoSync = prefs.getBoolean("auto_sync", false),
    )

    override fun saveConfig(config: SupabaseConfig) {
        prefs.edit {
            putString("url", config.normalizedUrl())
            putString("anon_key", config.anonKey.trim())
            putString("email", config.email.trim())
            putString("password", config.password)
            putBoolean("auto_sync", config.autoSync)
        }
    }

    override fun readLastSyncAtUtc(): String? = prefs.getString("last_sync_at_utc", null)
    override fun saveLastSyncAtUtc(value: String) = prefs.edit { putString("last_sync_at_utc", value) }
    override fun readLastRemoteSha256(): String? = prefs.getString("last_remote_sha256", null)
    override fun saveLastRemoteSha256(value: String) = prefs.edit { putString("last_remote_sha256", value) }
    override fun readLastStatus(): String? = prefs.getString("last_status", null)
    override fun saveLastStatus(value: String) = prefs.edit { putString("last_status", value) }
}

internal interface SupabaseTransport {
    suspend fun signIn(config: SupabaseConfig): SupabaseAuthResult
    suspend fun push(
        config: SupabaseConfig,
        session: SupabaseSession,
        snapshotJson: String,
        payloadSha256: String,
        summary: SyncSnapshotSummary,
    ): SupabasePushResult

    suspend fun pull(config: SupabaseConfig, session: SupabaseSession): SupabasePullResult
}

internal object SupabaseClient : SupabaseTransport {
    fun buildAuthRequestJson(email: String, password: String): String =
        SyncSnapshotCodec.encodeJsonValue(
            linkedMapOf("email" to email.trim(), "password" to password),
        )

    fun parseAuthResponseJson(rawJson: String): SupabaseAuthResult {
        val root = try {
            SyncSnapshotCodec.parseJsonValue(rawJson) as? Map<*, *>
        } catch (_: Exception) {
            null
        } ?: return SupabaseAuthResult.Error("Invalid auth response from Supabase.")

        val err = (root["error_description"] as? String) ?: (root["msg"] as? String) ?: (root["error"] as? String)
        if (!err.isNullOrBlank()) return SupabaseAuthResult.Error(err)

        val token = root["access_token"] as? String
        val user = root["user"] as? Map<*, *>
        val userId = user?.get("id") as? String
        if (token.isNullOrBlank() || userId.isNullOrBlank()) {
            return SupabaseAuthResult.Error("Supabase auth response missing access_token or user.id.")
        }
        return SupabaseAuthResult.Success(SupabaseSession(accessToken = token, userId = userId))
    }

    fun buildPushBodyJson(
        ownerId: String,
        schemaVersion: Int,
        payloadSha256: String,
        summary: SyncSnapshotSummary,
        snapshotJson: String,
    ): String = SyncSnapshotCodec.encodeJsonValue(
        linkedMapOf(
            "owner_id" to ownerId,
            "schema_version" to schemaVersion,
            "payload_sha256" to payloadSha256,
            "source_device" to summary.sourceDevice,
            "exported_at_utc" to summary.exportedAtUtc,
            "snapshot_json" to snapshotJson,
        ),
    )

    fun parsePullResponseJson(rawJson: String): SupabasePullResult {
        val parsed = try {
            SyncSnapshotCodec.parseJsonValue(rawJson)
        } catch (_: Exception) {
            return SupabasePullResult.Error("Invalid response from Supabase.")
        }
        if (parsed is Map<*, *>) {
            val msg = (parsed["message"] as? String) ?: (parsed["error"] as? String)
            return SupabasePullResult.Error(msg ?: "Supabase returned an error.")
        }
        val rows = parsed as? List<*>
            ?: return SupabasePullResult.Error("Unexpected Supabase rows response.")
        val first = rows.firstOrNull() as? Map<*, *>
            ?: return SupabasePullResult.Empty
        val snapshotJson = first["snapshot_json"] as? String
            ?: return SupabasePullResult.Error("Remote row missing snapshot_json.")
        val payloadSha = first["payload_sha256"] as? String
            ?: return SupabasePullResult.Error("Remote row missing payload_sha256.")
        val sourceDevice = first["source_device"] as? String ?: "Unknown"
        val exportedAtUtc = first["exported_at_utc"] as? String ?: ""
        val schemaVersion = (first["schema_version"] as? Number)?.toInt() ?: -1
        return SupabasePullResult.Found(
            RemoteSnapshotRecord(
                schemaVersion = schemaVersion,
                payloadSha256 = payloadSha,
                sourceDevice = sourceDevice,
                exportedAtUtc = exportedAtUtc,
                snapshotJson = snapshotJson,
            ),
        )
    }

    override suspend fun signIn(config: SupabaseConfig): SupabaseAuthResult = withContext(Dispatchers.IO) {
        if (!config.isConfigured) return@withContext SupabaseAuthResult.Error("Configure Supabase URL, key, email, and password in Settings.")
        val endpoint = "${config.normalizedUrl()}/auth/v1/token?grant_type=password"
        val body = buildAuthRequestJson(config.email, config.password)
        val (code, resp) = executeHttp(
            endpoint = endpoint,
            method = "POST",
            headers = mapOf(
                "apikey" to config.anonKey,
                "Content-Type" to "application/json; charset=utf-8",
            ),
            body = body,
        ) ?: return@withContext SupabaseAuthResult.Error("Network error contacting Supabase Auth.")
        if (code !in 200..299) {
            val parsed = parseAuthResponseJson(resp)
            return@withContext if (parsed is SupabaseAuthResult.Error) parsed else SupabaseAuthResult.Error("Supabase Auth HTTP $code")
        }
        parseAuthResponseJson(resp)
    }

    override suspend fun push(
        config: SupabaseConfig,
        session: SupabaseSession,
        snapshotJson: String,
        payloadSha256: String,
        summary: SyncSnapshotSummary,
    ): SupabasePushResult = withContext(Dispatchers.IO) {
        val endpoint = "${config.normalizedUrl()}/rest/v1/human_agency_snapshots?on_conflict=owner_id"
        val body = buildPushBodyJson(
            ownerId = session.userId,
            schemaVersion = app.personalsupervisor.data.SYNC_SNAPSHOT_SCHEMA_VERSION,
            payloadSha256 = payloadSha256,
            summary = summary,
            snapshotJson = snapshotJson,
        )
        val (code, resp) = executeHttp(
            endpoint = endpoint,
            method = "POST",
            headers = mapOf(
                "apikey" to config.anonKey,
                "Authorization" to "Bearer ${session.accessToken}",
                "Content-Type" to "application/json; charset=utf-8",
                "Prefer" to "resolution=merge-duplicates,return=minimal",
            ),
            body = body,
        ) ?: return@withContext SupabasePushResult.Error("Network error pushing snapshot to Supabase.")
        if (code !in 200..299) {
            return@withContext SupabasePushResult.Error("Supabase push failed (HTTP $code): ${resp.take(180)}")
        }
        SupabasePushResult.Success
    }

    override suspend fun pull(config: SupabaseConfig, session: SupabaseSession): SupabasePullResult = withContext(Dispatchers.IO) {
        val encodedId = URLEncoder.encode(session.userId, Charsets.UTF_8.name())
        val endpoint = "${config.normalizedUrl()}/rest/v1/human_agency_snapshots" +
            "?owner_id=eq.$encodedId&select=schema_version,payload_sha256,source_device,exported_at_utc,snapshot_json"
        val (code, resp) = executeHttp(
            endpoint = endpoint,
            method = "GET",
            headers = mapOf(
                "apikey" to config.anonKey,
                "Authorization" to "Bearer ${session.accessToken}",
                "Accept" to "application/json",
            ),
            body = null,
        ) ?: return@withContext SupabasePullResult.Error("Network error pulling snapshot from Supabase.")
        if (code !in 200..299) {
            return@withContext SupabasePullResult.Error("Supabase pull failed (HTTP $code): ${resp.take(180)}")
        }
        parsePullResponseJson(resp)
    }

    private fun executeHttp(
        endpoint: String,
        method: String,
        headers: Map<String, String>,
        body: String?,
    ): Pair<Int, String>? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15_000
                readTimeout = 30_000
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
                if (body != null) {
                    doOutput = true
                    outputStream.use { out ->
                        out.write(body.toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() }.orEmpty()
            code to text
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
