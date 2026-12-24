package app.personalsupervisor.ai

import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import java.time.LocalDate
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiBudgetAndClientTest {
    @Test
    fun flashCostEstimateAndCapThresholdsWorkAsExpected() {
        val low = AiBudgetSnapshot("2026-12", 100_000L, 50_000L, estimateFlashCostUsd(100_000L, 50_000L))
        assertFalse(low.isSoftWarningReached)
        assertFalse(low.isHardCapReached)
        assertEquals(0.155, low.estimatedCostUsd, 0.001)

        val high = AiBudgetSnapshot("2026-12", 2_000_000L, 4_000_000L, estimateFlashCostUsd(2_000_000L, 4_000_000L))
        assertTrue(high.isSoftWarningReached)
        assertTrue(high.isHardCapReached)
    }

    @Test
    fun parseResponseExtractsTextToolCallsAndTokenUsage() {
        val raw = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "text": "Starting your timer now." },
                      {
                        "functionCall": {
                          "name": "start_timer",
                          "args": { "title": "Deep work", "category": "Work" }
                        }
                      }
                    ]
                  }
                }
              ],
              "usageMetadata": {
                "promptTokenCount": 320,
                "candidatesTokenCount": 48
              }
            }
        """.trimIndent()
        val result = GeminiClient.parseResponseJson(raw)
        assertTrue(result is GeminiCallResult.Success)
        val ok = (result as GeminiCallResult.Success).response
        assertEquals("Starting your timer now.", ok.text)
        assertEquals(1, ok.toolCalls.size)
        assertEquals("start_timer", ok.toolCalls.first().name)
        assertEquals("Deep work", ok.toolCalls.first().args["title"])
        assertEquals(320L, ok.promptTokens)
        assertEquals(48L, ok.candidateTokens)
        assertEquals(2, ok.rawParts.size)
    }

    @Test
    fun parseResponsePreservesThoughtSignatureAndSkipsThoughtText() {
        val raw = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "thought": true, "text": "Internal reasoning" },
                      {
                        "functionCall": { "name": "add_task", "args": { "title": "Fold clothes" } },
                        "thoughtSignature": "sig-abc123"
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val ok = (GeminiClient.parseResponseJson(raw) as GeminiCallResult.Success).response
        assertEquals(null, ok.text)
        assertEquals(1, ok.toolCalls.size)
        assertEquals("sig-abc123", ok.rawParts[1]["thoughtSignature"])
    }

    @Test
    fun parseResponseSurfacesApiErrorsCleanly() {
        val raw = """{"error":{"code":400,"message":"API key not valid."}}"""
        val result = GeminiClient.parseResponseJson(raw)
        assertTrue(result is GeminiCallResult.Error)
        assertEquals("API key not valid.", (result as GeminiCallResult.Error).message)
    }

    @Test
    fun configTransferNormalizesSupabaseUrlAndRoundTrips() {
        val raw = """
            {
              "geminiApiKey": "test-key",
              "supabaseUrl": "https://demo.supabase.co/rest/v1/",
              "supabaseAnonKey": "sb_pub_123",
              "supabaseEmail": "me@example.com",
              "supabasePassword": "pw",
              "autoSync": true
            }
        """.trimIndent()
        val parsed = ConfigTransfer.parseConfigJson(raw)
        assertTrue(parsed is ConfigImportResult.Valid)
        val cfg = (parsed as ConfigImportResult.Valid).config
        assertEquals("test-key", cfg.geminiApiKey)
        assertEquals("https://demo.supabase.co", cfg.supabaseUrl)
        assertEquals("sb_pub_123", cfg.supabaseAnonKey)
        assertEquals(true, cfg.autoSync)
    }

    @Test
    fun destructiveToolClassificationAndDescriptionsWork() {
        val today = LocalDate.of(2026, 12, 24)
        assertFalse(isDestructiveTool("add_task"))
        assertFalse(isDestructiveTool("start_timer"))
        assertTrue(isDestructiveTool("clear_focus"))
        assertTrue(isDestructiveTool("delete_task"))
        assertTrue(isDestructiveTool("delete_habit"))
        assertTrue(isDestructiveTool("delete_sleep"))
        assertTrue(isDestructiveTool("delete_maintenance"))
        assertTrue(isDestructiveTool("delete_activity"))

        assertEquals(
            "Delete task: Old draft",
            describeToolCall(GeminiToolCall("delete_task", mapOf("title" to "Old draft")), today),
        )
        assertEquals(
            "Delete sleep log(s) for 2026-12-24",
            describeToolCall(GeminiToolCall("delete_sleep", emptyMap()), today),
        )
        assertEquals(
            "Clear today's focus",
            describeToolCall(GeminiToolCall("clear_focus", emptyMap()), today),
        )
    }

    @Test
    fun configTransferStripsBomAndParsesVertexServiceAccount() {
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val kp = kpg.generateKeyPair()
        val pkcs8B64 = Base64.getEncoder().encodeToString(kp.private.encoded)
        val pem = "-----BEGIN PRIVATE KEY-----\n$pkcs8B64\n-----END PRIVATE KEY-----\n".replace("\n", "\\n")

        val rawWithBom = "\uFEFF" + """
            {
              "vertexLocation": "us-central1",
              "vertexServiceAccount": {
                "project_id": "human-agency-test",
                "client_email": "ha@human-agency-test.iam.gserviceaccount.com",
                "private_key": "$pem",
                "token_uri": "https://oauth2.googleapis.com/token"
              }
            }
        """.trimIndent()

        val parsed = ConfigTransfer.parseConfigJson(rawWithBom)
        assertTrue(parsed is ConfigImportResult.Valid)
        val cfg = (parsed as ConfigImportResult.Valid).config
        assertEquals("us-central1", cfg.vertexLocation)

        val sa = VertexAiAuth.parseServiceAccount(cfg.vertexServiceAccountJson.orEmpty())
        assertTrue(sa != null)
        assertEquals("human-agency-test", sa!!.projectId)
        assertEquals(
            "https://aiplatform.googleapis.com/v1/projects/human-agency-test/locations/global/publishers/google/models/gemini-3.5-flash-lite:generateContent",
            VertexAiAuth.buildEndpoint(sa.projectId, "global", "gemini-3.5-flash-lite"),
        )
        assertEquals(
            "https://us-central1-aiplatform.googleapis.com/v1/projects/human-agency-test/locations/us-central1/publishers/google/models/gemini-4-hydrogen:generateContent",
            VertexAiAuth.buildEndpoint(sa.projectId, "us-central1", "gemini-4-hydrogen"),
        )

        val jwt = VertexAiAuth.buildSignedJwtAssertion(sa, nowEpochSeconds = 1_700_000_000L)
        val parts = jwt.split(".")
        assertEquals(3, parts.size)
        val verifier = Signature.getInstance("SHA256withRSA").apply {
            initVerify(kp.public)
            update("${parts[0]}.${parts[1]}".toByteArray(Charsets.UTF_8))
        }
        assertTrue(verifier.verify(Base64.getUrlDecoder().decode(parts[2])))
    }

    @Test
    fun hybridRoutingSendsFlashToFreeTierAndHydrogenToVertex() {
        assertEquals(
            AiProviderRoute.AI_STUDIO_FREE,
            resolveProviderRoute("gemini-3.5-flash-lite", hasApiKey = true, hasVertex = true),
        )
        assertEquals(
            AiProviderRoute.AI_STUDIO_FREE,
            resolveProviderRoute("gemini-3.8-flash", hasApiKey = true, hasVertex = true),
        )
        assertEquals(
            AiProviderRoute.VERTEX_PAID,
            resolveProviderRoute("gemini-4-hydrogen", hasApiKey = true, hasVertex = true),
        )
        assertEquals(
            AiProviderRoute.VERTEX_PAID,
            resolveProviderRoute("gemini-3.5-flash-lite", hasApiKey = false, hasVertex = true),
        )
        assertEquals(
            AiProviderRoute.AI_STUDIO_FREE,
            resolveProviderRoute("gemini-4-hydrogen", hasApiKey = true, hasVertex = false),
        )
        assertEquals(
            null,
            resolveProviderRoute("gemini-4-hydrogen", hasApiKey = false, hasVertex = false),
        )
    }

    @Test
    fun buildRequestJsonEncodesInlineAudioPartCleanly() {
        val req = GeminiClient.buildRequestJson(
            systemInstruction = "Test",
            contents = listOf(
                mapOf(
                    "role" to "user",
                    "parts" to listOf(
                        mapOf("inlineData" to mapOf("mimeType" to "audio/mp4", "data" to "AAAA")),
                    ),
                ),
            ),
            toolDeclarations = emptyList(),
        )
        assertTrue(req.contains("\"inlineData\""))
        assertTrue(req.contains("\"audio/mp4\""))
        assertTrue(req.contains("\"AAAA\""))
    }

    @Test
    fun chatCodecRoundTripsMessagesAndActions() {
        val msgs = listOf(
            AiChatMessage(id = "m1", isUser = true, text = "Start deep work"),
            AiChatMessage(
                id = "m2",
                isUser = false,
                text = "Started!",
                actions = listOf(
                    AiActionRecord("Started timer: Deep work", succeeded = true),
                    AiActionRecord("Cancelled: Delete habit", succeeded = false),
                ),
            ),
        )
        val encoded = AiChatCodec.encode(msgs)
        val decoded = AiChatCodec.decode(encoded)
        assertEquals(2, decoded.size)
        assertEquals("m1", decoded[0].id)
        assertTrue(decoded[0].isUser)
        assertEquals("Started!", decoded[1].text)
        assertEquals(2, decoded[1].actions.size)
        assertTrue(decoded[1].actions[0].succeeded)
        assertFalse(decoded[1].actions[1].succeeded)
    }

    @Test
    fun localFileChatBackupKeepsOnlySevenDailySnapshotsAndRestoresLatest() {
        val dir: File = Files.createTempDirectory("ha_chat_backup_test").toFile()
        try {
            val baseDate = LocalDate.of(2026, 12, 1)
            for (i in 0 until 9) {
                val backup = LocalFileChatBackup(dir) { baseDate.plusDays(i.toLong()) }
                val json = AiChatCodec.encode(listOf(AiChatMessage(id = "d$i", isUser = true, text = "Day $i")))
                backup.writeBackup(json)
            }
            val reader = LocalFileChatBackup(dir) { baseDate.plusDays(8) }
            val summary = reader.summary()
            assertEquals(7, summary.backupCount)
            assertEquals(1, summary.latestMessageCount)
            val restored = reader.readLatest().orEmpty()
            assertEquals("Day 8", restored.single().text)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aiUsageEnvelopeInjectsExtractsAndMergesPerDeviceMax() {
        val base = """{"formatVersion":1,"schemaVersion":12,"payload":{}}"""
        val mapA = mapOf("Xperia_XZ3" to DeviceTokenUsage(1000L, 200L))
        val enriched = AiUsageEnvelopeCodec.injectIntoSnapshotJson(base, "2026-12", mapA)
        val extracted = AiUsageEnvelopeCodec.extractFromSnapshotJson(enriched)
        assertTrue(extracted != null)
        assertEquals("2026-12", extracted!!.first)
        assertEquals(1000L, extracted.second["Xperia_XZ3"]?.inputTokens)

        val local = mapOf(
            "Xperia_XZ3" to DeviceTokenUsage(1500L, 100L),
            "OPPO" to DeviceTokenUsage(500L, 50L),
        )
        val merged = AiUsageEnvelopeCodec.mergeUsageMaps(local, extracted.second)
        assertEquals(1500L, merged["Xperia_XZ3"]?.inputTokens)
        assertEquals(200L, merged["Xperia_XZ3"]?.outputTokens)
        assertEquals(500L, merged["OPPO"]?.inputTokens)
    }
}
