package app.personalsupervisor.ai

import app.personalsupervisor.data.SyncSnapshotCodec
import app.personalsupervisor.sync.SupabaseConfig

internal data class ImportedAppConfig(
    val geminiApiKey: String? = null,
    val vertexServiceAccountJson: String? = null,
    val vertexLocation: String? = null,
    val supabaseUrl: String? = null,
    val supabaseAnonKey: String? = null,
    val supabaseEmail: String? = null,
    val supabasePassword: String? = null,
    val autoSync: Boolean? = null,
)

internal sealed interface ConfigImportResult {
    data class Valid(val config: ImportedAppConfig) : ConfigImportResult
    data class Invalid(val reason: String) : ConfigImportResult
}

internal object ConfigTransfer {
    fun normalizeSupabaseUrl(raw: String): String {
        var clean = raw.trim().trimEnd('/')
        if (clean.endsWith("/rest/v1", ignoreCase = true)) {
            clean = clean.removeSuffix("/rest/v1").trimEnd('/')
        }
        return clean
    }

    fun parseConfigJson(rawJson: String): ConfigImportResult {
        val cleanRaw = rawJson.trimStart('\uFEFF')
        if (cleanRaw.isBlank()) return ConfigImportResult.Invalid("Config file is empty.")
        val root = try {
            SyncSnapshotCodec.parseJsonValue(cleanRaw) as? Map<*, *>
        } catch (failure: Exception) {
            return ConfigImportResult.Invalid("Malformed JSON: ${failure.message ?: "parse error"}")
        } ?: return ConfigImportResult.Invalid("Config root must be a JSON object.")

        val url = (root["supabaseUrl"] as? String)?.let(::normalizeSupabaseUrl)?.takeIf { it.isNotBlank() }
        val autoSync = root["autoSync"] as? Boolean
        val vertexSaJson = when (val rawVertex = root["vertexServiceAccount"]) {
            is Map<*, *> -> SyncSnapshotCodec.encodeJsonValue(rawVertex)
            is String -> rawVertex.trim().takeIf { it.isNotEmpty() }
            else -> null
        }
        if (vertexSaJson != null && VertexAiAuth.parseServiceAccount(vertexSaJson) == null) {
            return ConfigImportResult.Invalid("vertexServiceAccount is missing project_id, client_email, or private_key.")
        }

        val cfg = ImportedAppConfig(
            geminiApiKey = (root["geminiApiKey"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
            vertexServiceAccountJson = vertexSaJson,
            vertexLocation = (root["vertexLocation"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
            supabaseUrl = url,
            supabaseAnonKey = (root["supabaseAnonKey"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
            supabaseEmail = (root["supabaseEmail"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
            supabasePassword = (root["supabasePassword"] as? String)?.takeIf { it.isNotEmpty() },
            autoSync = autoSync,
        )
        return ConfigImportResult.Valid(cfg)
    }

    fun encodeConfigJson(
        geminiApiKey: String,
        supabase: SupabaseConfig,
        vertexServiceAccountJson: String = "",
        vertexLocation: String = DEFAULT_VERTEX_LOCATION,
    ): String {
        val map = linkedMapOf<String, Any?>(
            "geminiApiKey" to geminiApiKey.trim(),
            "vertexLocation" to vertexLocation.trim().ifBlank { DEFAULT_VERTEX_LOCATION },
            "supabaseUrl" to normalizeSupabaseUrl(supabase.url),
            "supabaseAnonKey" to supabase.anonKey.trim(),
            "supabaseEmail" to supabase.email.trim(),
            "supabasePassword" to supabase.password,
            "autoSync" to supabase.autoSync,
        )
        val cleanVertex = vertexServiceAccountJson.trim()
        if (cleanVertex.isNotEmpty()) {
            val parsed = runCatching { SyncSnapshotCodec.parseJsonValue(cleanVertex) }.getOrNull()
            map["vertexServiceAccount"] = parsed ?: cleanVertex
        }
        return SyncSnapshotCodec.encodeJsonValue(map)
    }
}
