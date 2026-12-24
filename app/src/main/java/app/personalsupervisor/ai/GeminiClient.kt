package app.personalsupervisor.ai

import app.personalsupervisor.data.SyncSnapshotCodec
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class GeminiToolCall(
    val name: String,
    val args: Map<String, Any?>,
)

internal data class GeminiResponse(
    val text: String?,
    val toolCalls: List<GeminiToolCall>,
    val promptTokens: Long,
    val candidateTokens: Long,
    val rawParts: List<Map<String, Any?>> = emptyList(),
)

internal sealed interface GeminiCallResult {
    data class Success(val response: GeminiResponse) : GeminiCallResult
    data class Error(val message: String) : GeminiCallResult
}

internal object GeminiClient {
    fun buildRequestJson(
        systemInstruction: String,
        contents: List<Map<String, Any?>>,
        toolDeclarations: List<Map<String, Any?>>,
    ): String {
        val root = linkedMapOf<String, Any?>(
            "systemInstruction" to mapOf(
                "parts" to listOf(mapOf("text" to systemInstruction)),
            ),
            "contents" to contents,
            "generationConfig" to mapOf(
                "temperature" to 0.4,
                "maxOutputTokens" to 2048,
            ),
        )
        if (toolDeclarations.isNotEmpty()) {
            root["tools"] = listOf(mapOf("functionDeclarations" to toolDeclarations))
        }
        return SyncSnapshotCodec.encodeJsonValue(root)
    }

    fun parseResponseJson(rawJson: String): GeminiCallResult {
        val parsed = try {
            SyncSnapshotCodec.parseJsonValue(rawJson)
        } catch (failure: Exception) {
            return GeminiCallResult.Error("Invalid response from Gemini API.")
        }
        val root = parsed as? Map<*, *>
            ?: return GeminiCallResult.Error("Unexpected Gemini API response format.")

        val errorObj = root["error"] as? Map<*, *>
        if (errorObj != null) {
            val msg = errorObj["message"] as? String ?: "Gemini API error"
            return GeminiCallResult.Error(msg)
        }

        val usage = root["usageMetadata"] as? Map<*, *>
        val promptTokens = (usage?.get("promptTokenCount") as? Number)?.toLong() ?: 0L
        val candidateTokens = (usage?.get("candidatesTokenCount") as? Number)?.toLong() ?: 0L

        val candidates = root["candidates"] as? List<*>
        val firstCandidate = candidates?.firstOrNull() as? Map<*, *>
        val content = firstCandidate?.get("content") as? Map<*, *>
        val parts = content?.get("parts") as? List<*> ?: emptyList<Any?>()

        val textParts = mutableListOf<String>()
        val toolCalls = mutableListOf<GeminiToolCall>()
        val rawParts = mutableListOf<Map<String, Any?>>()
        for (partAny in parts) {
            val part = partAny as? Map<*, *> ?: continue
            val copied = linkedMapOf<String, Any?>()
            part.forEach { (k, v) -> if (k is String) copied[k] = v }
            if (copied.isNotEmpty()) {
                rawParts.add(copied)
            }
            val text = part["text"] as? String
            val isThought = (part["thought"] as? Boolean) == true
            if (!text.isNullOrBlank() && !isThought) {
                textParts.add(text.trim())
            }
            val fnCall = part["functionCall"] as? Map<*, *>
            if (fnCall != null) {
                val name = fnCall["name"] as? String
                val rawArgs = fnCall["args"] as? Map<*, *>
                if (!name.isNullOrBlank()) {
                    val args = linkedMapOf<String, Any?>()
                    rawArgs?.forEach { (k, v) -> if (k is String) args[k] = v }
                    toolCalls.add(GeminiToolCall(name = name, args = args))
                }
            }
        }

        return GeminiCallResult.Success(
            GeminiResponse(
                text = textParts.joinToString("\n\n").takeIf { it.isNotBlank() },
                toolCalls = toolCalls,
                promptTokens = promptTokens,
                candidateTokens = candidateTokens,
                rawParts = rawParts,
            ),
        )
    }

    suspend fun generateContent(
        apiKey: String,
        model: String,
        requestJson: String,
    ): GeminiCallResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext GeminiCallResult.Error("Add your Gemini API key in Settings to use the AI assistant.")
        }
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 30_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("x-goog-api-key", apiKey)
            }
            conn.outputStream.use { out ->
                out.write(requestJson.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() }.orEmpty()
            if (code !in 200..299) {
                val parsedErr = parseResponseJson(body)
                return@withContext if (parsedErr is GeminiCallResult.Error) parsedErr
                else GeminiCallResult.Error("Gemini API HTTP $code")
            }
            parseResponseJson(body)
        } catch (failure: Exception) {
            GeminiCallResult.Error("Network error: ${failure.message ?: "could not reach Gemini API"}")
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun generateContentVertex(
        serviceAccountJson: String,
        location: String,
        model: String,
        requestJson: String,
    ): GeminiCallResult = withContext(Dispatchers.IO) {
        val sa = VertexAiAuth.parseServiceAccount(serviceAccountJson)
            ?: return@withContext GeminiCallResult.Error("Invalid Vertex AI service account JSON.")
        val token = VertexAiAuth.fetchAccessToken(sa).getOrElse { err ->
            return@withContext GeminiCallResult.Error(err.message ?: "Vertex AI authentication failed.")
        }
        val endpoint = VertexAiAuth.buildEndpoint(sa.projectId, location, model)
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 30_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer $token")
            }
            conn.outputStream.use { out ->
                out.write(requestJson.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() }.orEmpty()
            if (code !in 200..299) {
                if (code == 401) VertexAiAuth.clearTokenCache()
                val parsedErr = parseResponseJson(body)
                return@withContext if (parsedErr is GeminiCallResult.Error) parsedErr
                else GeminiCallResult.Error("Vertex AI HTTP $code")
            }
            parseResponseJson(body)
        } catch (failure: Exception) {
            GeminiCallResult.Error("Network error: ${failure.message ?: "could not reach Vertex AI"}")
        } finally {
            conn?.disconnect()
        }
    }
}
