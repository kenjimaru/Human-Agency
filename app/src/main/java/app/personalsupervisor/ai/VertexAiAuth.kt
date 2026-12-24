package app.personalsupervisor.ai

import app.personalsupervisor.data.SyncSnapshotCodec
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val DEFAULT_VERTEX_LOCATION = "global"
internal val AVAILABLE_VERTEX_LOCATIONS = listOf("global", "us-central1", "europe-west1")

internal data class VertexServiceAccount(
    val projectId: String,
    val clientEmail: String,
    val privateKeyPem: String,
    val tokenUri: String = "https://oauth2.googleapis.com/token",
)

internal object VertexAiAuth {
    private const val SCOPE = "https://www.googleapis.com/auth/cloud-platform"

    private data class CachedToken(
        val cacheKey: String,
        val accessToken: String,
        val expiresAtEpochSec: Long,
    )

    @Volatile
    private var cachedToken: CachedToken? = null

    fun parseServiceAccount(rawJson: String): VertexServiceAccount? {
        val clean = rawJson.trimStart('\uFEFF').trim()
        if (clean.isEmpty()) return null
        val root = runCatching { SyncSnapshotCodec.parseJsonValue(clean) as? Map<*, *> }.getOrNull() ?: return null
        val projectId = (root["project_id"] as? String)?.trim().orEmpty()
        val clientEmail = (root["client_email"] as? String)?.trim().orEmpty()
        val privateKey = (root["private_key"] as? String)?.trim().orEmpty()
        val tokenUri = (root["token_uri"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            ?: "https://oauth2.googleapis.com/token"
        if (projectId.isEmpty() || clientEmail.isEmpty() || privateKey.isEmpty()) return null
        return VertexServiceAccount(
            projectId = projectId,
            clientEmail = clientEmail,
            privateKeyPem = privateKey,
            tokenUri = tokenUri,
        )
    }

    fun buildEndpoint(projectId: String, location: String, model: String): String {
        val loc = location.trim().ifBlank { DEFAULT_VERTEX_LOCATION }
        val host = if (loc.equals("global", ignoreCase = true)) {
            "aiplatform.googleapis.com"
        } else {
            "$loc-aiplatform.googleapis.com"
        }
        return "https://$host/v1/projects/$projectId/locations/$loc/publishers/google/models/$model:generateContent"
    }

    fun buildSignedJwtAssertion(
        sa: VertexServiceAccount,
        nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
    ): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val headerJson = SyncSnapshotCodec.encodeJsonValue(
            linkedMapOf("alg" to "RS256", "typ" to "JWT"),
        )
        val claimsJson = SyncSnapshotCodec.encodeJsonValue(
            linkedMapOf(
                "iss" to sa.clientEmail,
                "scope" to SCOPE,
                "aud" to sa.tokenUri,
                "iat" to nowEpochSeconds,
                "exp" to (nowEpochSeconds + 3600L),
            ),
        )
        val headerB64 = encoder.encodeToString(headerJson.toByteArray(Charsets.UTF_8))
        val claimsB64 = encoder.encodeToString(claimsJson.toByteArray(Charsets.UTF_8))
        val signingInput = "$headerB64.$claimsB64"

        val pemBody = sa.privateKeyPem
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replace("\\s+".toRegex(), "")
        val keyBytes = Base64.getDecoder().decode(pemBody)
        val privateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyBytes))
        val signature = Signature.getInstance("SHA256withRSA").apply {
            initSign(privateKey)
            update(signingInput.toByteArray(Charsets.UTF_8))
        }.sign()

        return "$signingInput.${encoder.encodeToString(signature)}"
    }

    suspend fun fetchAccessToken(sa: VertexServiceAccount): Result<String> = withContext(Dispatchers.IO) {
        val nowSec = System.currentTimeMillis() / 1000L
        val key = "${sa.projectId}|${sa.clientEmail}"
        val existing = cachedToken
        if (existing != null && existing.cacheKey == key && existing.expiresAtEpochSec - 300L > nowSec) {
            return@withContext Result.success(existing.accessToken)
        }

        var conn: HttpURLConnection? = null
        try {
            val assertion = buildSignedJwtAssertion(sa, nowSec)
            val formBody = "grant_type=" + URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", "UTF-8") +
                "&assertion=" + URLEncoder.encode(assertion, "UTF-8")

            conn = (URL(sa.tokenUri).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 20_000
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            conn.outputStream.use { out ->
                out.write(formBody.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() }.orEmpty()
            if (code !in 200..299) {
                val parsedErr = runCatching { SyncSnapshotCodec.parseJsonValue(body) as? Map<*, *> }.getOrNull()
                val msg = (parsedErr?.get("error_description") as? String)
                    ?: (parsedErr?.get("error") as? String)
                    ?: "OAuth token HTTP $code"
                return@withContext Result.failure(IllegalStateException("Vertex auth failed: $msg"))
            }
            val json = SyncSnapshotCodec.parseJsonValue(body) as? Map<*, *>
            val token = (json?.get("access_token") as? String)?.takeIf { it.isNotBlank() }
                ?: return@withContext Result.failure(IllegalStateException("Vertex auth returned no access token."))
            val expiresIn = (json["expires_in"] as? Number)?.toLong() ?: 3600L
            cachedToken = CachedToken(
                cacheKey = key,
                accessToken = token,
                expiresAtEpochSec = nowSec + expiresIn,
            )
            Result.success(token)
        } catch (failure: Exception) {
            Result.failure(IllegalStateException("Vertex auth error: ${failure.message ?: "failed to sign or fetch token"}"))
        } finally {
            conn?.disconnect()
        }
    }

    fun clearTokenCache() {
        cachedToken = null
    }
}
