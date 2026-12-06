package dev.yorozuya.app.tools.pocket

import dev.yorozuya.app.core.ai.AiClient
import dev.yorozuya.app.core.ai.AiConnectionTestResult
import dev.yorozuya.app.core.ai.AiRequest
import dev.yorozuya.app.core.ai.AiStreamEvent
import dev.yorozuya.app.core.ai.ProviderModelCatalog
import dev.yorozuya.app.core.model.ProviderCapabilities
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ProviderProtocol
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FxMarketAndModelCatalogTest {

    @Test
    fun `three currency conversion stays consistent across jpy cny and usd inputs`() {
        val usdToJpy = 165.40
        val usdToCny = 6.881
        val jpyToCny = usdToCny / usdToJpy

        val fromJpy = FxMarketEngine.convertAll(FxCurrency.JPY, 5800.0, jpyToCny, usdToJpy, usdToCny)
        assertEquals(5800.0, fromJpy.jpy, 0.01)
        assertEquals(5800.0 * jpyToCny, fromJpy.cny, 0.01)
        assertEquals(5800.0 / usdToJpy, fromJpy.usd, 0.01)

        val fromUsd = FxMarketEngine.convertAll(FxCurrency.USD, 100.0, jpyToCny, usdToJpy, usdToCny)
        assertEquals(16540.0, fromUsd.jpy, 0.01)
        assertEquals(688.1, fromUsd.cny, 0.01)

        val fromCny = FxMarketEngine.convertAll(FxCurrency.CNY, 688.1, jpyToCny, usdToJpy, usdToCny)
        assertEquals(100.0, fromCny.usd, 0.01)
        assertEquals(16540.0, fromCny.jpy, 0.5)
    }

    @Test
    fun `parses frankfurter series yahoo chart quote and open er api cleanly`() {
        val frankfurterJson = """
            {
              "amount": 1.0,
              "base": "USD",
              "start_date": "2026-01-01",
              "end_date": "2026-12-06",
              "rates": {
                "2026-09-01": { "JPY": 156.2, "CNY": 7.10 },
                "2026-12-06": { "JPY": 165.4, "CNY": 6.881 }
              }
            }
        """.trimIndent()
        val series = FxMarketEngine.parseFrankfurterSeries(frankfurterJson).getOrThrow()
        assertEquals(2, series.size)
        assertEquals("2026-09-01", series[0].date)
        assertEquals(165.4, series[1].usdToJpy, 0.001)
        assertEquals(4.160, series[1].valueFor(FxPair.JPY_100_CNY), 0.002)

        val yahooJson = """
            {
              "chart": {
                "result": [
                  { "meta": { "regularMarketPrice": 165.42, "previousClose": 165.10 } }
                ]
              }
            }
        """.trimIndent()
        assertEquals(165.42, FxMarketEngine.parseYahooChartQuote(yahooJson).getOrThrow(), 0.001)

        val erJson = """
            { "result": "success", "base_code": "USD", "rates": { "JPY": 165.40, "CNY": 6.881 } }
        """.trimIndent()
        val (jpy, cny) = FxMarketEngine.parseOpenErApiUsd(erJson).getOrThrow()
        assertEquals(165.40, jpy, 0.001)
        assertEquals(6.881, cny, 0.001)
    }

    @Test
    fun `range summary computes min max avg percentile and advisor prompt injects live context`() {
        val history = listOf(
            FxHistoryPoint("2026-01-05", usdToJpy = 150.0, usdToCny = 7.05), // 100 JPY = 4.700
            FxHistoryPoint("2026-06-05", usdToJpy = 158.0, usdToCny = 6.95), // 100 JPY = 4.399
            FxHistoryPoint("2026-10-05", usdToJpy = 162.0, usdToCny = 6.90), // 100 JPY = 4.259
            FxHistoryPoint("2026-12-06", usdToJpy = 165.4, usdToCny = 6.881), // 100 JPY = 4.160
        )
        val summary = FxMarketEngine.summarizeRange(history, FxPair.JPY_100_CNY, FxRange.Y1)
        assertNotNull(summary)
        assertEquals(4.160, summary!!.min, 0.005)
        assertEquals(4.700, summary.max, 0.005)
        assertEquals(0, summary.percentile)
        assertTrue(summary.positionHint.contains("偏低位"))

        val snapshot = FxMarketSnapshot(
            usdToJpy = 165.4,
            usdToCny = 6.881,
            spotUpdatedAtMs = 1_700_000_000_000L,
            spotSource = "盘中即期 + ECB",
            history = history,
        )
        val conv = FxMarketEngine.convertAll(FxCurrency.JPY, 50_000.0, snapshot.jpyToCny, snapshot.usdToJpy, snapshot.usdToCny)
        val prompt = FxMarketEngine.buildAdvisorSystemPrompt(snapshot, conv, manualLockEnabled = false, manualJpyToCny = 0.0)
        assertTrue(prompt.contains("100 JPY = 4.160 CNY"))
        assertTrue(prompt.contains("USD/JPY") || prompt.contains("165.40"))
        assertTrue(prompt.contains("50,000"))
        assertTrue(prompt.contains("近 1 年"))
    }

    @Test
    fun `provider model catalog caches fetched models and supports force refresh`() = runBlocking {
        var fetchCalls = 0
        val fakeClient = object : AiClient {
            override fun streamAnalyze(request: AiRequest, apiKey: String): Flow<AiStreamEvent> = emptyFlow()
            override suspend fun fetchModels(profile: ProviderProfile, apiKey: String): Result<List<String>> {
                fetchCalls++
                return Result.success(listOf("gpt-4.1-mini", "gpt-5-mini", "gpt-4.1-mini"))
            }

            override suspend fun testConnection(profile: ProviderProfile, apiKey: String): AiConnectionTestResult =
                AiConnectionTestResult(ok = true, latencyMs = 10, message = "ok")
        }
        var currentTime = 1_000L
        val catalog = ProviderModelCatalog(
            aiClient = fakeClient,
            getApiKey = { "test-key" },
            nowMs = { currentTime },
            cacheTtlMs = 60_000L,
        )
        val profile = ProviderProfile(
            id = "p1",
            name = "Test Gateway",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            baseUrl = "https://example.invalid/v1",
            defaultModel = "gpt-4.1-mini",
            secretRef = "sec_p1",
            capabilities = ProviderCapabilities(
                vision = true,
                audio = false,
                streaming = true,
                stt = false,
            ),
            createdAt = "2026-12-06T00:00:00Z",
            updatedAt = "2026-12-06T00:00:00Z",
        )

        val first = catalog.fetchModels(profile, forceRefresh = false).getOrThrow()
        assertEquals(listOf("gpt-4.1-mini", "gpt-5-mini"), first)
        assertEquals(1, fetchCalls)

        // Within TTL: uses memory cache without refetching
        currentTime += 5_000L
        val second = catalog.fetchModels(profile, forceRefresh = false).getOrThrow()
        assertEquals(first, second)
        assertEquals(1, fetchCalls)

        // Force refresh triggers network call
        catalog.fetchModels(profile, forceRefresh = true).getOrThrow()
        assertEquals(2, fetchCalls)
    }
}
