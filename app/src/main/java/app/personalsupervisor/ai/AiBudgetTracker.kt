package app.personalsupervisor.ai

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import app.personalsupervisor.data.SyncSnapshotCodec
import java.time.YearMonth

internal data class DeviceTokenUsage(
    val inputTokens: Long,
    val outputTokens: Long,
)

internal object AiUsageEnvelopeCodec {
    fun mergeUsageMaps(
        local: Map<String, DeviceTokenUsage>,
        remote: Map<String, DeviceTokenUsage>,
    ): Map<String, DeviceTokenUsage> {
        val merged = linkedMapOf<String, DeviceTokenUsage>()
        (local.keys + remote.keys).forEach { device ->
            val l = local[device]
            val r = remote[device]
            merged[device] = DeviceTokenUsage(
                inputTokens = maxOf(l?.inputTokens ?: 0L, r?.inputTokens ?: 0L),
                outputTokens = maxOf(l?.outputTokens ?: 0L, r?.outputTokens ?: 0L),
            )
        }
        return merged
    }

    fun encodeMap(map: Map<String, DeviceTokenUsage>): String =
        SyncSnapshotCodec.encodeJsonValue(
            map.mapValues { (_, u) ->
                linkedMapOf<String, Any?>(
                    "in" to u.inputTokens.coerceAtLeast(0L),
                    "out" to u.outputTokens.coerceAtLeast(0L),
                )
            },
        )

    fun decodeMap(rawJson: String): Map<String, DeviceTokenUsage> {
        if (rawJson.isBlank()) return emptyMap()
        val obj = runCatching { SyncSnapshotCodec.parseJsonValue(rawJson) as? Map<*, *> }.getOrNull()
            ?: return emptyMap()
        val out = linkedMapOf<String, DeviceTokenUsage>()
        obj.forEach { (k, v) ->
            val name = k as? String ?: return@forEach
            val entry = v as? Map<*, *> ?: return@forEach
            val inTok = (entry["in"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
            val outTok = (entry["out"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
            out[name] = DeviceTokenUsage(inTok, outTok)
        }
        return out
    }

    fun injectIntoSnapshotJson(
        snapshotJson: String,
        monthKey: String,
        usageMap: Map<String, DeviceTokenUsage>,
    ): String {
        if (usageMap.isEmpty()) return snapshotJson
        val root = runCatching { SyncSnapshotCodec.parseJsonValue(snapshotJson) as? Map<*, *> }.getOrNull()
            ?: return snapshotJson
        val copy = linkedMapOf<String, Any?>()
        root.forEach { (k, v) -> if (k is String) copy[k] = v }
        copy["aiUsage"] = linkedMapOf<String, Any?>(
            "month" to monthKey,
            "devices" to usageMap.mapValues { (_, u) ->
                linkedMapOf<String, Any?>("in" to u.inputTokens, "out" to u.outputTokens)
            },
        )
        return SyncSnapshotCodec.encodeJsonValue(copy)
    }

    fun extractFromSnapshotJson(snapshotJson: String): Pair<String, Map<String, DeviceTokenUsage>>? {
        val root = runCatching { SyncSnapshotCodec.parseJsonValue(snapshotJson) as? Map<*, *> }.getOrNull()
            ?: return null
        val aiUsage = root["aiUsage"] as? Map<*, *> ?: return null
        val month = (aiUsage["month"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val devices = aiUsage["devices"] as? Map<*, *> ?: return null
        val map = linkedMapOf<String, DeviceTokenUsage>()
        devices.forEach { (k, v) ->
            val name = k as? String ?: return@forEach
            val entry = v as? Map<*, *> ?: return@forEach
            val inTok = (entry["in"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
            val outTok = (entry["out"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
            map[name] = DeviceTokenUsage(inTok, outTok)
        }
        return month to map
    }
}

internal data class AiBudgetSnapshot(
    val monthKey: String,
    val inputTokens: Long,
    val outputTokens: Long,
    val estimatedCostUsd: Double,
    val softWarningUsd: Double = DEFAULT_SOFT_WARNING_USD,
    val hardCapUsd: Double = DEFAULT_HARD_CAP_USD,
) {
    val isSoftWarningReached: Boolean get() = estimatedCostUsd >= softWarningUsd
    val isHardCapReached: Boolean get() = estimatedCostUsd >= hardCapUsd
}

internal const val DEFAULT_SOFT_WARNING_USD = 7.00
internal const val DEFAULT_HARD_CAP_USD = 9.50
internal const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"

internal data class GeminiModelOption(
    val id: String,
    val label: String,
    val hint: String,
)

internal val AVAILABLE_GEMINI_MODELS: List<GeminiModelOption> = listOf(
    GeminiModelOption("gemini-3.5-flash-lite", "Flash-Lite", "AI Studio Free Tier · fast & cheap"),
    GeminiModelOption("gemini-3.8-flash", "3.8 Flash", "AI Studio Free Tier · balanced"),
    GeminiModelOption("gemini-4-hydrogen", "Hydrogen", "Vertex AI credits · smartest (~\$1.50/\$7.50)"),
)

// Conservative Gemini 2.5 Flash pricing estimate ($0.30 / 1M input, $2.50 / 1M output)
internal fun estimateFlashCostUsd(inputTokens: Long, outputTokens: Long): Double =
    (inputTokens.coerceAtLeast(0L) / 1_000_000.0) * 0.30 +
        (outputTokens.coerceAtLeast(0L) / 1_000_000.0) * 2.50

internal interface AiConfigStore {
    fun getApiKey(): String
    fun setApiKey(key: String)
    fun getModel(): String
    fun setModel(model: String)
    fun getVertexServiceAccountJson(): String = ""
    fun setVertexServiceAccountJson(json: String) {}
    fun getVertexLocation(): String = DEFAULT_VERTEX_LOCATION
    fun setVertexLocation(location: String) {}
    fun readBudget(currentMonth: YearMonth = YearMonth.now()): AiBudgetSnapshot
    fun recordUsage(inputTokens: Long, outputTokens: Long, currentMonth: YearMonth = YearMonth.now()): AiBudgetSnapshot
    fun resetBudget(currentMonth: YearMonth = YearMonth.now()): AiBudgetSnapshot
    fun readDeviceUsageMap(currentMonth: YearMonth = YearMonth.now()): Map<String, DeviceTokenUsage> = emptyMap()
    fun mergeRemoteUsageMap(monthKey: String, remote: Map<String, DeviceTokenUsage>, currentMonth: YearMonth = YearMonth.now()) {}
}

internal class SharedPrefsAiConfigStore(context: Context) : AiConfigStore {
    private val prefs = context.getSharedPreferences("human_agency_ai_v2", Context.MODE_PRIVATE)
    private val deviceKey: String = Build.MODEL?.trim()?.takeIf { it.isNotEmpty() } ?: "device"

    override fun getApiKey(): String = prefs.getString("gemini_api_key", "")?.trim().orEmpty()

    override fun setApiKey(key: String) {
        prefs.edit { putString("gemini_api_key", key.trim()) }
    }

    override fun getModel(): String =
        prefs.getString("gemini_model", DEFAULT_GEMINI_MODEL)?.takeIf { it.isNotBlank() } ?: DEFAULT_GEMINI_MODEL

    override fun setModel(model: String) {
        prefs.edit { putString("gemini_model", model.trim().ifBlank { DEFAULT_GEMINI_MODEL }) }
    }

    override fun getVertexServiceAccountJson(): String =
        prefs.getString("vertex_service_account_json", "")?.trim().orEmpty()

    override fun setVertexServiceAccountJson(json: String) {
        VertexAiAuth.clearTokenCache()
        prefs.edit { putString("vertex_service_account_json", json.trim()) }
    }

    override fun getVertexLocation(): String =
        prefs.getString("vertex_location", DEFAULT_VERTEX_LOCATION)?.takeIf { it.isNotBlank() }
            ?: DEFAULT_VERTEX_LOCATION

    override fun setVertexLocation(location: String) {
        prefs.edit { putString("vertex_location", location.trim().ifBlank { DEFAULT_VERTEX_LOCATION }) }
    }

    override fun readDeviceUsageMap(currentMonth: YearMonth): Map<String, DeviceTokenUsage> {
        val monthKey = currentMonth.toString()
        val storedMonth = prefs.getString("budget_month", null)
        if (storedMonth != monthKey) return emptyMap()
        val peers = AiUsageEnvelopeCodec.decodeMap(prefs.getString("budget_peer_usage_json", "").orEmpty())
            .toMutableMap()
        val ownIn = prefs.getLong("budget_in_tokens", 0L).coerceAtLeast(0L)
        val ownOut = prefs.getLong("budget_out_tokens", 0L).coerceAtLeast(0L)
        if (ownIn > 0L || ownOut > 0L) {
            peers[deviceKey] = DeviceTokenUsage(ownIn, ownOut)
        }
        return peers
    }

    override fun mergeRemoteUsageMap(
        monthKey: String,
        remote: Map<String, DeviceTokenUsage>,
        currentMonth: YearMonth,
    ) {
        if (monthKey != currentMonth.toString() || remote.isEmpty()) return
        val local = readDeviceUsageMap(currentMonth)
        val merged = AiUsageEnvelopeCodec.mergeUsageMaps(local, remote)
        val own = merged[deviceKey] ?: DeviceTokenUsage(0L, 0L)
        prefs.edit {
            putString("budget_month", monthKey)
            putLong("budget_in_tokens", own.inputTokens)
            putLong("budget_out_tokens", own.outputTokens)
            putString("budget_peer_usage_json", AiUsageEnvelopeCodec.encodeMap(merged))
        }
    }

    override fun readBudget(currentMonth: YearMonth): AiBudgetSnapshot {
        val monthKey = currentMonth.toString()
        val map = readDeviceUsageMap(currentMonth)
        val totalIn = map.values.sumOf { it.inputTokens }
        val totalOut = map.values.sumOf { it.outputTokens }
        return AiBudgetSnapshot(
            monthKey = monthKey,
            inputTokens = totalIn,
            outputTokens = totalOut,
            estimatedCostUsd = estimateFlashCostUsd(totalIn, totalOut),
        )
    }

    override fun recordUsage(inputTokens: Long, outputTokens: Long, currentMonth: YearMonth): AiBudgetSnapshot {
        val monthKey = currentMonth.toString()
        val storedMonth = prefs.getString("budget_month", null)
        val prevIn = if (storedMonth == monthKey) prefs.getLong("budget_in_tokens", 0L) else 0L
        val prevOut = if (storedMonth == monthKey) prefs.getLong("budget_out_tokens", 0L) else 0L
        val nextIn = prevIn + inputTokens.coerceAtLeast(0L)
        val nextOut = prevOut + outputTokens.coerceAtLeast(0L)
        val peers = if (storedMonth == monthKey) {
            AiUsageEnvelopeCodec.decodeMap(prefs.getString("budget_peer_usage_json", "").orEmpty()).toMutableMap()
        } else mutableMapOf()
        peers[deviceKey] = DeviceTokenUsage(nextIn, nextOut)
        prefs.edit {
            putString("budget_month", monthKey)
            putLong("budget_in_tokens", nextIn)
            putLong("budget_out_tokens", nextOut)
            putString("budget_peer_usage_json", AiUsageEnvelopeCodec.encodeMap(peers))
        }
        return readBudget(currentMonth)
    }

    override fun resetBudget(currentMonth: YearMonth): AiBudgetSnapshot {
        val monthKey = currentMonth.toString()
        prefs.edit {
            putString("budget_month", monthKey)
            putLong("budget_in_tokens", 0L)
            putLong("budget_out_tokens", 0L)
            remove("budget_peer_usage_json")
        }
        return AiBudgetSnapshot(monthKey, 0L, 0L, 0.0)
    }
}
