package dev.yorozuya.app.core.ai

import java.util.Locale
import kotlin.math.roundToLong

/**
 * 本地模型单价估算与用量格式化工具（与 Portal `apps/portal/src/lib/ai-usage.ts` 保持同一口径）。
 * 仅提供参考估算值，不代表上游账单结算金额。
 */
object AiPricing {
    const val USD_TO_JPY_REF: Double = 152.0

    private data class ModelRatePerMillionUsd(
        val prefix: String,
        val inputUsd: Double,
        val outputUsd: Double,
    )

    private val rates = listOf(
        ModelRatePerMillionUsd("gemini-2.5-pro", 1.25, 10.0),
        ModelRatePerMillionUsd("gemini-2.5-flash-lite", 0.10, 0.40),
        ModelRatePerMillionUsd("gemini-2.5-flash", 0.30, 2.50),
        ModelRatePerMillionUsd("gemini-2.0-flash-lite", 0.075, 0.30),
        ModelRatePerMillionUsd("gemini-2.0-flash", 0.10, 0.40),
        ModelRatePerMillionUsd("gemini-1.5-pro", 1.25, 5.0),
        ModelRatePerMillionUsd("gemini-1.5-flash", 0.075, 0.30),
        ModelRatePerMillionUsd("gpt-4.1-nano", 0.10, 0.40),
        ModelRatePerMillionUsd("gpt-4.1-mini", 0.40, 1.60),
        ModelRatePerMillionUsd("gpt-4.1", 2.0, 8.0),
        ModelRatePerMillionUsd("gpt-4o-mini", 0.15, 0.60),
        ModelRatePerMillionUsd("gpt-4o", 2.5, 10.0),
        ModelRatePerMillionUsd("gpt-5-mini", 0.25, 2.0),
        ModelRatePerMillionUsd("gpt-5-nano", 0.05, 0.40),
        ModelRatePerMillionUsd("gpt-5", 1.25, 10.0),
        ModelRatePerMillionUsd("claude-3-5-haiku", 0.80, 4.0),
        ModelRatePerMillionUsd("claude-3-5-sonnet", 3.0, 15.0),
        ModelRatePerMillionUsd("claude-sonnet-4", 3.0, 15.0),
        ModelRatePerMillionUsd("claude-opus-4", 15.0, 75.0),
        ModelRatePerMillionUsd("deepseek-reasoner", 0.55, 2.19),
        ModelRatePerMillionUsd("deepseek-chat", 0.27, 1.10),
        ModelRatePerMillionUsd("qwen", 0.30, 1.20),
    )

    private val defaultRate = ModelRatePerMillionUsd("default", 0.30, 1.50)

    fun estimateCostMicroUsd(
        model: String?,
        inputTokens: Int?,
        outputTokens: Int?,
    ): Long {
        val safeIn = (inputTokens ?: 0).coerceAtLeast(0).toLong()
        val safeOut = (outputTokens ?: 0).coerceAtLeast(0).toLong()
        if (safeIn == 0L && safeOut == 0L) return 0L

        val normalized = model.orEmpty().trim().lowercase(Locale.US).removePrefix("models/")
        val rate = rates.firstOrNull { normalized.contains(it.prefix) } ?: defaultRate
        val microUsd = safeIn * rate.inputUsd + safeOut * rate.outputUsd
        return microUsd.roundToLong().coerceAtLeast(0L)
    }

    fun formatTokens(tokens: Long): String = when {
        tokens <= 0L -> "0"
        tokens >= 1_000_000L -> String.format(Locale.US, "%.2fM", tokens / 1_000_000.0)
        tokens >= 100_000L -> String.format(Locale.US, "%.0fK", tokens / 1_000.0)
        tokens >= 1_000L -> String.format(Locale.US, "%.1fK", tokens / 1_000.0).replace(".0K", "K")
        else -> tokens.toString()
    }

    fun formatEstimatedJpy(microUsd: Long): String {
        if (microUsd <= 0L) return "¥0"
        val jpy = (microUsd / 1_000_000.0) * USD_TO_JPY_REF
        return when {
            jpy < 0.1 -> "¥0.1"
            jpy < 10.0 -> String.format(Locale.US, "¥%.2f", jpy)
            jpy < 100.0 -> String.format(Locale.US, "¥%.1f", jpy)
            else -> "¥${jpy.roundToLong()}"
        }
    }

    fun formatCompactJpyBadge(microUsd: Long): String? {
        if (microUsd <= 0L) return null
        val jpy = (microUsd / 1_000_000.0) * USD_TO_JPY_REF
        return when {
            jpy < 1.0 -> "¥<1"
            jpy < 1000.0 -> "¥${jpy.roundToLong()}"
            else -> String.format(Locale.US, "¥%.1fk", jpy / 1000.0)
        }
    }

    fun formatEstimatedUsd(microUsd: Long): String {
        if (microUsd <= 0L) return "$0.00"
        val usd = microUsd / 1_000_000.0
        return if (usd >= 10.0) {
            String.format(Locale.US, "$%.1f", usd)
        } else {
            String.format(Locale.US, "$%.2f", usd)
        }
    }

    fun formatSceneLabel(scene: String, operation: String = ""): String = when (scene) {
        "vision" -> "拍照解读"
        "audio" -> "录音纪要"
        "lens" -> "屏幕翻译"
        "pocket_fill" -> "工具填表"
        "follow_up" -> "追问对话"
        "rename" -> "自动命名"
        "subtitle" -> "实时字幕"
        "vault_skin" -> "证件皮肤"
        else -> when (operation) {
            "follow_up" -> "追问对话"
            "audio_stt" -> "语音转写"
            "models" -> "模型列表"
            "test_connection" -> "连通测试"
            else -> "AI 解读"
        }
    }

    fun computeHeatmapLevel(tokens: Long, maxTokens: Long): Int {
        if (tokens <= 0L || maxTokens <= 0L) return 0
        val ratio = tokens.toDouble() / maxTokens.toDouble()
        return when {
            ratio >= 0.75 -> 4
            ratio >= 0.45 -> 3
            ratio >= 0.20 -> 2
            else -> 1
        }
    }
}
