package app.personalsupervisor.ai

import android.content.Context
import androidx.core.content.edit
import java.time.YearMonth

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
}

internal class SharedPrefsAiConfigStore(context: Context) : AiConfigStore {
    private val prefs = context.getSharedPreferences("human_agency_ai_v2", Context.MODE_PRIVATE)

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

    override fun readBudget(currentMonth: YearMonth): AiBudgetSnapshot {
        val monthKey = currentMonth.toString()
        val storedMonth = prefs.getString("budget_month", null)
        if (storedMonth != monthKey) {
            return AiBudgetSnapshot(monthKey = monthKey, inputTokens = 0L, outputTokens = 0L, estimatedCostUsd = 0.0)
        }
        val inTok = prefs.getLong("budget_in_tokens", 0L)
        val outTok = prefs.getLong("budget_out_tokens", 0L)
        return AiBudgetSnapshot(
            monthKey = monthKey,
            inputTokens = inTok,
            outputTokens = outTok,
            estimatedCostUsd = estimateFlashCostUsd(inTok, outTok),
        )
    }

    override fun recordUsage(inputTokens: Long, outputTokens: Long, currentMonth: YearMonth): AiBudgetSnapshot {
        val current = readBudget(currentMonth)
        val nextIn = current.inputTokens + inputTokens.coerceAtLeast(0L)
        val nextOut = current.outputTokens + outputTokens.coerceAtLeast(0L)
        prefs.edit {
            putString("budget_month", current.monthKey)
            putLong("budget_in_tokens", nextIn)
            putLong("budget_out_tokens", nextOut)
        }
        return AiBudgetSnapshot(
            monthKey = current.monthKey,
            inputTokens = nextIn,
            outputTokens = nextOut,
            estimatedCostUsd = estimateFlashCostUsd(nextIn, nextOut),
        )
    }

    override fun resetBudget(currentMonth: YearMonth): AiBudgetSnapshot {
        val monthKey = currentMonth.toString()
        prefs.edit {
            putString("budget_month", monthKey)
            putLong("budget_in_tokens", 0L)
            putLong("budget_out_tokens", 0L)
        }
        return AiBudgetSnapshot(monthKey, 0L, 0L, 0.0)
    }
}
