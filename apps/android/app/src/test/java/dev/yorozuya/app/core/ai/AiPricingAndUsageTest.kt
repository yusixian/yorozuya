package dev.yorozuya.app.core.ai

import dev.yorozuya.app.core.data.db.RequestLogEntity
import dev.yorozuya.app.ui.settings.UsageSourceFilter
import dev.yorozuya.app.ui.settings.UsageTimeRange
import dev.yorozuya.app.ui.settings.computeAiUsageSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class AiPricingAndUsageTest {

    @Test
    fun estimateCostMicroUsdMatchesKnownModels() {
        // gemini-2.5-flash: input $0.30/1M, output $2.50/1M
        assertEquals(55_000L, AiPricing.estimateCostMicroUsd("gemini-2.5-flash", 100_000, 10_000))
        assertEquals(55_000L, AiPricing.estimateCostMicroUsd("models/gemini-2.5-flash", 100_000, 10_000))
        // gpt-4o-mini: input $0.15/1M, output $0.60/1M
        assertEquals(450_000L, AiPricing.estimateCostMicroUsd("gpt-4o-mini", 1_000_000, 500_000))
        assertEquals(0L, AiPricing.estimateCostMicroUsd("gpt-4o", 0, 0))
        assertEquals(0L, AiPricing.estimateCostMicroUsd("gpt-4o", -10, -5))
    }

    @Test
    fun formattersProduceCompactReadableStrings() {
        assertEquals("0", AiPricing.formatTokens(0L))
        assertEquals("850", AiPricing.formatTokens(850L))
        assertEquals("18.4K", AiPricing.formatTokens(18_400L))
        assertEquals("240K", AiPricing.formatTokens(240_000L))
        assertEquals("1.84M", AiPricing.formatTokens(1_840_000L))
        assertEquals("¥0", AiPricing.formatEstimatedJpy(0L))
        assertNull(AiPricing.formatCompactJpyBadge(0L))
        assertEquals(4, AiPricing.computeHeatmapLevel(900L, 1000L))
        assertEquals(0, AiPricing.computeHeatmapLevel(0L, 1000L))
    }

    @Test
    fun computeAiUsageSummaryFiltersRangeSourceAndAggregatesByModelAndScene() {
        val today = LocalDate.of(2026, 12, 6)
        val logs = listOf(
            RequestLogEntity(
                id = "1",
                providerName = "家庭共享 Gemini",
                protocol = "gemini_native",
                operation = "chat_stream",
                endpoint = "https://example.invalid/v1beta/models/gemini-2.5-flash:streamGenerateContent",
                model = "gemini-2.5-flash",
                httpStatus = 200,
                success = true,
                latencyMs = 1600L,
                inputTokens = 100_000,
                outputTokens = 10_000,
                requestSummary = "promptChars=200",
                responseSummary = "ok",
                createdAt = "2026-12-06T08:00:00Z",
                source = "cloud",
                cloudProfileId = "prof-1",
                scene = "vision",
                estimatedCostMicroUsd = 55_000L,
            ),
            RequestLogEntity(
                id = "2",
                providerName = "自配 OpenAI",
                protocol = "openai_compatible",
                operation = "chat_stream",
                endpoint = "https://example.invalid/v1/chat/completions",
                model = "gpt-4o-mini",
                httpStatus = 200,
                success = true,
                latencyMs = 1200L,
                inputTokens = 50_000,
                outputTokens = 5_000,
                requestSummary = "promptChars=100",
                responseSummary = "ok",
                createdAt = "2026-12-05T10:00:00Z",
                source = "local",
                cloudProfileId = null,
                scene = "pocket_fill",
                estimatedCostMicroUsd = 10_500L,
            ),
            // 超过 7 天范围
            RequestLogEntity(
                id = "3",
                providerName = "家庭共享 Gemini",
                protocol = "gemini_native",
                operation = "chat_stream",
                endpoint = "https://example.invalid/v1beta/models/gemini-2.5-flash:streamGenerateContent",
                model = "gemini-2.5-flash",
                httpStatus = 200,
                success = true,
                latencyMs = 2000L,
                inputTokens = 200_000,
                outputTokens = 20_000,
                requestSummary = "promptChars=200",
                responseSummary = "ok",
                createdAt = "2026-11-20T10:00:00Z",
                source = "cloud",
                cloudProfileId = "prof-1",
                scene = "audio",
                estimatedCostMicroUsd = 110_000L,
            ),
            // 非用量操作（拉取模型列表）应自动排除
            RequestLogEntity(
                id = "4",
                providerName = "家庭共享 Gemini",
                protocol = "gemini_native",
                operation = "models",
                endpoint = "https://example.invalid/v1beta/models",
                model = "gemini-2.5-flash",
                httpStatus = 200,
                success = true,
                latencyMs = 300L,
                inputTokens = null,
                outputTokens = null,
                requestSummary = "GET models",
                responseSummary = "ok",
                createdAt = "2026-12-06T07:00:00Z",
                source = "cloud",
            ),
        )

        val summary7dAll = computeAiUsageSummary(
            logs = logs,
            timeRange = UsageTimeRange.DAYS_7,
            sourceFilter = UsageSourceFilter.ALL,
            today = today,
            zoneId = ZoneOffset.UTC,
        )
        assertEquals(165_000L, summary7dAll.totalTokens)
        assertEquals(65_500L, summary7dAll.totalCostMicroUsd)
        assertEquals(2, summary7dAll.requestCount)
        assertEquals(67, summary7dAll.cloudSharePercent)
        assertEquals(33, summary7dAll.localSharePercent)
        assertEquals("gemini-2.5-flash", summary7dAll.byModel.first().label)
        // 日历包含历史全部月份
        assertEquals(3, summary7dAll.byDate.size)

        val summary7dCloud = computeAiUsageSummary(
            logs = logs,
            timeRange = UsageTimeRange.DAYS_7,
            sourceFilter = UsageSourceFilter.CLOUD,
            today = today,
            zoneId = ZoneOffset.UTC,
        )
        assertEquals(110_000L, summary7dCloud.totalTokens)
        assertEquals(1, summary7dCloud.requestCount)
        assertEquals(2, summary7dCloud.byDate.size)
    }
}
