package app.personalsupervisor.ai

import java.time.LocalDate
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
}
