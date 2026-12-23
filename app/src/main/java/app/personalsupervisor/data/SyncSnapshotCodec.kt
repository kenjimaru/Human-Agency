package app.personalsupervisor.data

import java.security.MessageDigest
import java.util.TreeMap

internal const val SYNC_SNAPSHOT_FORMAT_VERSION = 1
internal const val SYNC_SNAPSHOT_SCHEMA_VERSION = 12

internal val SYNC_SNAPSHOT_TABLES: List<String> = listOf(
    "tasks",
    "activities",
    "activity_category_names",
    "planning_settings",
    "task_planning",
    "plan_revisions",
    "recovery_history",
    "commitments",
    "progress_checkpoints",
    "progress_reports",
    "accountability_policy",
    "interventions",
    "intervention_restrictions",
    "strategic_objectives",
    "daily_missions",
    "task_execution_specs",
    "recurrence_rules",
    "recurrence_occurrences",
    "activity_functional_context",
    "sleep_logs",
    "habits",
    "habit_checkins",
)

internal val SYNC_CLEAR_TABLES: List<String> = listOf("reminder_delivery") + SYNC_SNAPSHOT_TABLES.reversed()

internal data class SyncSnapshot(
    val formatVersion: Int,
    val schemaVersion: Int,
    val exportedAtUtc: String,
    val sourceDevice: String,
    val payloadSha256: String,
    val payload: Map<String, List<Map<String, Any?>>>,
)

internal data class SyncSnapshotSummary(
    val exportedAtUtc: String,
    val sourceDevice: String,
    val tableCounts: Map<String, Int>,
    val totalRecords: Int,
)

internal sealed interface SyncSnapshotValidationResult {
    data class Valid(val snapshot: SyncSnapshot, val summary: SyncSnapshotSummary) : SyncSnapshotValidationResult
    data class Invalid(val reason: String) : SyncSnapshotValidationResult
}

internal object SyncSnapshotCodec {
    fun encode(
        exportedAtUtc: String,
        sourceDevice: String,
        payload: Map<String, List<Map<String, Any?>>>,
    ): Pair<String, SyncSnapshotSummary> {
        val normalized = normalizePayload(payload)
        val canonicalPayloadJson = encodeJsonValue(normalized)
        val sha256 = sha256Hex(canonicalPayloadJson)
        val envelope = linkedMapOf<String, Any?>(
            "formatVersion" to SYNC_SNAPSHOT_FORMAT_VERSION.toLong(),
            "schemaVersion" to SYNC_SNAPSHOT_SCHEMA_VERSION.toLong(),
            "exportedAtUtc" to exportedAtUtc,
            "sourceDevice" to sourceDevice,
            "payloadSha256" to sha256,
            "payload" to normalized,
        )
        return encodeJsonValue(envelope) to summarize(exportedAtUtc, sourceDevice, normalized)
    }

    fun parseAndValidate(rawJson: String): SyncSnapshotValidationResult {
        if (rawJson.isBlank()) {
            return SyncSnapshotValidationResult.Invalid("Snapshot file is empty.")
        }
        val parsed = try {
            JsonParser(rawJson).parseRoot()
        } catch (failure: IllegalArgumentException) {
            return SyncSnapshotValidationResult.Invalid("Malformed JSON snapshot: ${failure.message ?: "parse error"}")
        }
        val root = parsed as? Map<*, *>
            ?: return SyncSnapshotValidationResult.Invalid("Snapshot root must be a JSON object.")

        val formatVersion = (root["formatVersion"] as? Number)?.toLong()
            ?: return SyncSnapshotValidationResult.Invalid("Missing or invalid formatVersion.")
        if (formatVersion != SYNC_SNAPSHOT_FORMAT_VERSION.toLong()) {
            return SyncSnapshotValidationResult.Invalid("Unsupported formatVersion: $formatVersion.")
        }

        val schemaVersion = (root["schemaVersion"] as? Number)?.toLong()
            ?: return SyncSnapshotValidationResult.Invalid("Missing or invalid schemaVersion.")
        if (schemaVersion != SYNC_SNAPSHOT_SCHEMA_VERSION.toLong()) {
            return SyncSnapshotValidationResult.Invalid(
                "Unsupported schemaVersion: $schemaVersion (expected $SYNC_SNAPSHOT_SCHEMA_VERSION).",
            )
        }

        val exportedAtUtc = (root["exportedAtUtc"] as? String)?.takeIf { it.isNotBlank() }
            ?: return SyncSnapshotValidationResult.Invalid("Missing exportedAtUtc.")
        val sourceDevice = (root["sourceDevice"] as? String)?.takeIf { it.isNotBlank() }
            ?: return SyncSnapshotValidationResult.Invalid("Missing sourceDevice.")
        val payloadSha256 = (root["payloadSha256"] as? String)?.lowercase()?.takeIf { it.length == 64 }
            ?: return SyncSnapshotValidationResult.Invalid("Missing or invalid payloadSha256.")

        val rawPayload = root["payload"] as? Map<*, *>
            ?: return SyncSnapshotValidationResult.Invalid("Missing or invalid payload object.")

        val allowedTables = SYNC_SNAPSHOT_TABLES.toSet()
        val extracted = linkedMapOf<String, List<Map<String, Any?>>>()
        for ((k, v) in rawPayload) {
            val tableName = k as? String
                ?: return SyncSnapshotValidationResult.Invalid("Invalid table name in payload.")
            if (tableName !in allowedTables) {
                return SyncSnapshotValidationResult.Invalid("Unsupported table in payload: $tableName.")
            }
            val rowList = v as? List<*>
                ?: return SyncSnapshotValidationResult.Invalid("Table '$tableName' must be a JSON array.")
            val normalizedRows = ArrayList<Map<String, Any?>>(rowList.size)
            for (rowAny in rowList) {
                val rowMap = rowAny as? Map<*, *>
                    ?: return SyncSnapshotValidationResult.Invalid("Row in '$tableName' must be a JSON object.")
                val sortedRow = TreeMap<String, Any?>()
                for ((colK, colV) in rowMap) {
                    val colName = colK as? String
                        ?: return SyncSnapshotValidationResult.Invalid("Invalid column name in '$tableName'.")
                    sortedRow[colName] = colV
                }
                normalizedRows.add(sortedRow)
            }
            extracted[tableName] = normalizedRows
        }

        val normalized = normalizePayload(extracted)
        val recomputedSha = sha256Hex(encodeJsonValue(normalized))
        if (recomputedSha != payloadSha256) {
            return SyncSnapshotValidationResult.Invalid("Snapshot integrity check failed (SHA-256 mismatch).")
        }

        val snapshot = SyncSnapshot(
            formatVersion = formatVersion.toInt(),
            schemaVersion = schemaVersion.toInt(),
            exportedAtUtc = exportedAtUtc,
            sourceDevice = sourceDevice,
            payloadSha256 = payloadSha256,
            payload = normalized,
        )
        return SyncSnapshotValidationResult.Valid(snapshot, summarize(exportedAtUtc, sourceDevice, normalized))
    }

    fun verifySnapshotChecksum(snapshot: SyncSnapshot): Boolean {
        if (snapshot.formatVersion != SYNC_SNAPSHOT_FORMAT_VERSION) return false
        if (snapshot.schemaVersion != SYNC_SNAPSHOT_SCHEMA_VERSION) return false
        val normalized = normalizePayload(snapshot.payload)
        return sha256Hex(encodeJsonValue(normalized)) == snapshot.payloadSha256.lowercase()
    }

    private fun summarize(
        exportedAtUtc: String,
        sourceDevice: String,
        payload: Map<String, List<Map<String, Any?>>>,
    ): SyncSnapshotSummary {
        val counts = linkedMapOf<String, Int>()
        var total = 0
        for (table in SYNC_SNAPSHOT_TABLES) {
            val size = payload[table]?.size ?: 0
            counts[table] = size
            total += size
        }
        return SyncSnapshotSummary(
            exportedAtUtc = exportedAtUtc,
            sourceDevice = sourceDevice,
            tableCounts = counts,
            totalRecords = total,
        )
    }

    private fun normalizePayload(payload: Map<String, List<Map<String, Any?>>>): Map<String, List<Map<String, Any?>>> {
        val ordered = linkedMapOf<String, List<Map<String, Any?>>>()
        for (table in SYNC_SNAPSHOT_TABLES) {
            val rows = payload[table].orEmpty().map { row ->
                TreeMap<String, Any?>().apply {
                    row.forEach { (k, v) -> put(k, v) }
                }
            }
            ordered[table] = rows
        }
        return ordered
    }

    internal fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format("%02x", b))
        }
        return sb.toString()
    }

    internal fun parseJsonValue(raw: String): Any? = JsonParser(raw).parseRoot()

    internal fun encodeJsonValue(value: Any?): String {
        val sb = StringBuilder()
        appendJson(sb, value)
        return sb.toString()
    }

    private fun appendJson(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (value) "true" else "false")
            is Int -> sb.append(value.toString())
            is Long -> sb.append(value.toString())
            is Float -> sb.append(value.toString())
            is Double -> sb.append(value.toString())
            is Number -> sb.append(value.toString())
            is String -> appendEscapedString(sb, value)
            is List<*> -> {
                sb.append('[')
                value.forEachIndexed { index, item ->
                    if (index > 0) sb.append(',')
                    appendJson(sb, item)
                }
                sb.append(']')
            }
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) sb.append(',')
                    first = false
                    appendEscapedString(sb, k.toString())
                    sb.append(':')
                    appendJson(sb, v)
                }
                sb.append('}')
            }
            else -> appendEscapedString(sb, value.toString())
        }
    }

    private fun appendEscapedString(sb: StringBuilder, text: String) {
        sb.append('"')
        for (ch in text) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format("\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
    }
}

private class JsonParser(private val input: String) {
    private var pos = 0

    fun parseRoot(): Any? {
        skipWhitespace()
        val value = parseValue()
        skipWhitespace()
        if (pos < input.length) {
            throw IllegalArgumentException("Unexpected trailing characters at index $pos")
        }
        return value
    }

    private fun parseValue(): Any? {
        skipWhitespace()
        if (pos >= input.length) throw IllegalArgumentException("Unexpected end of input")
        return when (val ch = input[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> parseLiteral("true", true)
            'f' -> parseLiteral("false", false)
            'n' -> parseLiteral("null", null)
            '-', in '0'..'9' -> parseNumber()
            else -> throw IllegalArgumentException("Unexpected character '$ch' at index $pos")
        }
    }

    private fun parseObject(): Map<String, Any?> {
        pos++ // '{'
        skipWhitespace()
        val map = linkedMapOf<String, Any?>()
        if (pos < input.length && input[pos] == '}') {
            pos++
            return map
        }
        while (true) {
            skipWhitespace()
            if (pos >= input.length || input[pos] != '"') {
                throw IllegalArgumentException("Expected string key at index $pos")
            }
            val key = parseString()
            skipWhitespace()
            if (pos >= input.length || input[pos] != ':') {
                throw IllegalArgumentException("Expected ':' at index $pos")
            }
            pos++
            val value = parseValue()
            map[key] = value
            skipWhitespace()
            if (pos >= input.length) throw IllegalArgumentException("Unterminated object")
            when (input[pos]) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return map
                }
                else -> throw IllegalArgumentException("Expected ',' or '}' at index $pos")
            }
        }
    }

    private fun parseArray(): List<Any?> {
        pos++ // '['
        skipWhitespace()
        val list = mutableListOf<Any?>()
        if (pos < input.length && input[pos] == ']') {
            pos++
            return list
        }
        while (true) {
            list.add(parseValue())
            skipWhitespace()
            if (pos >= input.length) throw IllegalArgumentException("Unterminated array")
            when (input[pos]) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return list
                }
                else -> throw IllegalArgumentException("Expected ',' or ']' at index $pos")
            }
        }
    }

    private fun parseString(): String {
        pos++ // '"'
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= input.length) throw IllegalArgumentException("Unterminated escape")
                    when (val esc = input[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > input.length) throw IllegalArgumentException("Invalid unicode escape")
                            val hex = input.substring(pos, pos + 4)
                            pos += 4
                            sb.append(hex.toInt(16).toChar())
                        }
                        else -> throw IllegalArgumentException("Invalid escape '\\$esc'")
                    }
                }
                else -> sb.append(ch)
            }
        }
        throw IllegalArgumentException("Unterminated string")
    }

    private fun parseLiteral(expected: String, result: Any?): Any? {
        if (!input.startsWith(expected, pos)) {
            throw IllegalArgumentException("Expected '$expected' at index $pos")
        }
        pos += expected.length
        return result
    }

    private fun parseNumber(): Number {
        val start = pos
        if (input[pos] == '-') pos++
        while (pos < input.length && input[pos].isDigit()) pos++
        var isFloat = false
        if (pos < input.length && input[pos] == '.') {
            isFloat = true
            pos++
            while (pos < input.length && input[pos].isDigit()) pos++
        }
        if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
            isFloat = true
            pos++
            if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
            while (pos < input.length && input[pos].isDigit()) pos++
        }
        val token = input.substring(start, pos)
        return try {
            if (isFloat) token.toDouble() else token.toLong()
        } catch (failure: NumberFormatException) {
            throw IllegalArgumentException("Invalid number '$token'", failure)
        }
    }

    private fun skipWhitespace() {
        while (pos < input.length && input[pos].isWhitespace()) pos++
    }
}
