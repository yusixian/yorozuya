package dev.yorozuya.app.tools.pocket

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale
import kotlin.math.roundToInt

enum class FxCurrency(
    val code: String,
    val zhName: String,
    val symbol: String,
    val displayDecimals: Int,
) {
    JPY("JPY", "日元", "¥", 0),
    CNY("CNY", "人民币", "¥", 1),
    USD("USD", "美元", "$", 2),
}

enum class FxPair(
    val shortLabel: String,
    val fullLabel: String,
    val unit: String,
    val decimals: Int,
) {
    JPY_100_CNY("JPY / CNY", "100 日元 → 人民币", "CNY", 3),
    USD_JPY("USD / JPY", "1 美元 → 日元", "JPY", 2),
    USD_CNY("USD / CNY", "1 美元 → 人民币", "CNY", 3),
}

enum class FxRange(
    val label: String,
    val longLabel: String,
    val approxDays: Int,
) {
    M1("1月", "近 1 月", 30),
    M3("3月", "近 3 月", 90),
    M6("6月", "近 6 月", 180),
    Y1("1年", "近 1 年", 365),
}

@Serializable
data class FxHistoryPoint(
    val date: String,
    val usdToJpy: Double,
    val usdToCny: Double,
) {
    fun valueFor(pair: FxPair): Double = when (pair) {
        FxPair.JPY_100_CNY -> if (usdToJpy > 0.0) (usdToCny / usdToJpy) * 100.0 else 0.0
        FxPair.USD_JPY -> usdToJpy
        FxPair.USD_CNY -> usdToCny
    }
}

@Serializable
data class FxMarketSnapshot(
    val usdToJpy: Double = 0.0,
    val usdToCny: Double = 0.0,
    val spotUpdatedAtMs: Long = 0L,
    val spotSource: String = "",
    val historyUpdatedAtMs: Long = 0L,
    val historySource: String = "",
    val history: List<FxHistoryPoint> = emptyList(),
) {
    val hasLiveSpot: Boolean
        get() = spotUpdatedAtMs > 0L && usdToJpy > 10.0 && usdToCny > 1.0

    val jpyToCny: Double
        get() = if (usdToJpy > 10.0 && usdToCny > 1.0) usdToCny / usdToJpy else 0.0

    val jpy100ToCny: Double
        get() = jpyToCny * 100.0

    fun currentRateFor(pair: FxPair): Double = when (pair) {
        FxPair.JPY_100_CNY -> jpy100ToCny
        FxPair.USD_JPY -> usdToJpy
        FxPair.USD_CNY -> usdToCny
    }
}

data class FxConversionValues(
    val jpy: Double,
    val cny: Double,
    val usd: Double,
    val jpyToCny: Double,
    val usdToJpy: Double,
    val usdToCny: Double,
)

data class FxSeriesPoint(
    val date: String,
    val value: Double,
)

data class FxRangeSummary(
    val pair: FxPair,
    val range: FxRange,
    val points: List<FxSeriesPoint>,
    val current: Double,
    val min: Double,
    val max: Double,
    val avg: Double,
    val changePct: Double,
    val percentile: Int,
    val positionHint: String,
)

data class FxAdvisorMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
)

/**
 * 纯 Kotlin 汇率引擎：三币种联动换算、多源解析（Frankfurter / Yahoo Chart / open.er-api）、
 * 1M–1Y 区间统计与 AI 汇率顾问实时上下文构造。
 */
object FxMarketEngine {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // 仅在设备从未联网成功过时使用的中性兜底（UI 会明确标明「尚未校准」）
    const val FALLBACK_USD_TO_JPY = 155.0
    const val FALLBACK_USD_TO_CNY = 7.20
    const val FALLBACK_JPY_TO_CNY = FALLBACK_USD_TO_CNY / FALLBACK_USD_TO_JPY

    fun effectiveRates(
        snapshot: FxMarketSnapshot,
        fallbackJpyToCny: Double,
        manualLockEnabled: Boolean,
        manualJpyToCny: Double,
    ): Triple<Double, Double, Double> {
        val baseUsdCny = snapshot.usdToCny.takeIf { it in 2.0..20.0 } ?: FALLBACK_USD_TO_CNY
        val baseUsdJpy = snapshot.usdToJpy.takeIf { it in 50.0..400.0 }
            ?: run {
                val j2c = fallbackJpyToCny.takeIf { it in 0.01..0.2 } ?: FALLBACK_JPY_TO_CNY
                baseUsdCny / j2c
            }
        val baseJpyCny = if (snapshot.hasLiveSpot) {
            baseUsdCny / baseUsdJpy
        } else {
            fallbackJpyToCny.takeIf { it in 0.01..0.2 } ?: (baseUsdCny / baseUsdJpy)
        }
        return if (manualLockEnabled && manualJpyToCny in 0.01..0.2) {
            val lockedUsdJpy = baseUsdCny / manualJpyToCny
            Triple(manualJpyToCny, lockedUsdJpy, baseUsdCny)
        } else {
            Triple(baseJpyCny, baseUsdJpy, baseUsdCny)
        }
    }

    fun convertAll(
        inputCurrency: FxCurrency,
        amount: Double,
        jpyToCny: Double,
        usdToJpy: Double,
        usdToCny: Double,
    ): FxConversionValues {
        val safeAmt = amount.coerceAtLeast(0.0)
        val safeJ2C = jpyToCny.coerceIn(0.005, 1.0)
        val safeU2J = usdToJpy.coerceIn(20.0, 500.0)
        val safeU2C = usdToCny.coerceIn(1.0, 30.0)
        val (jpy, cny, usd) = when (inputCurrency) {
            FxCurrency.JPY -> Triple(safeAmt, safeAmt * safeJ2C, safeAmt / safeU2J)
            FxCurrency.CNY -> Triple(safeAmt / safeJ2C, safeAmt, safeAmt / safeU2C)
            FxCurrency.USD -> Triple(safeAmt * safeU2J, safeAmt * safeU2C, safeAmt)
        }
        return FxConversionValues(
            jpy = jpy,
            cny = cny,
            usd = usd,
            jpyToCny = safeJ2C,
            usdToJpy = safeU2J,
            usdToCny = safeU2C,
        )
    }

    /**
     * 按时间窗切片并计算最高/最低/均值/涨跌幅/当前所处分位与语义提示。
     */
    fun summarizeRange(
        history: List<FxHistoryPoint>,
        pair: FxPair,
        range: FxRange,
        liveOverride: Double? = null,
    ): FxRangeSummary? {
        if (history.isEmpty()) return null
        val sorted = history.sortedBy { it.date }
        val latestDate = sorted.last().date
        val cutoffDate = minusDaysIso(latestDate, range.approxDays)
        val filtered = sorted.filter { it.date >= cutoffDate }.ifEmpty { sorted.takeLast(2) }
        val series = filtered.mapNotNull { pt ->
            val v = pt.valueFor(pair)
            if (v.isFinite() && v > 0.0) FxSeriesPoint(pt.date, v) else null
        }.toMutableList()
        if (series.isEmpty()) return null

        val current = liveOverride?.takeIf { it.isFinite() && it > 0.0 } ?: series.last().value
        if (liveOverride != null && liveOverride.isFinite() && liveOverride > 0.0) {
            series[series.lastIndex] = series.last().copy(value = liveOverride)
        }

        val values = series.map { it.value }
        val min = values.min()
        val max = values.max()
        val avg = values.average()
        val first = values.first()
        val changePct = if (first > 0.0) ((current - first) / first) * 100.0 else 0.0
        val percentile = if (max > min) {
            (((current - min) / (max - min)) * 100.0).roundToInt().coerceIn(0, 100)
        } else {
            50
        }
        val hint = when (pair) {
            FxPair.JPY_100_CNY -> when {
                percentile <= 30 -> "${range.longLabel}偏低位 · 适合换日元"
                percentile >= 75 -> "${range.longLabel}偏高位 · 按需少换"
                else -> "${range.longLabel}区间中位"
            }
            else -> when {
                percentile <= 25 -> "${range.longLabel}偏低位（第 ${percentile}% 分位）"
                percentile >= 75 -> "${range.longLabel}偏高位（第 ${percentile}% 分位）"
                else -> "${range.longLabel}第 ${percentile}% 分位"
            }
        }
        return FxRangeSummary(
            pair = pair,
            range = range,
            points = series,
            current = current,
            min = min,
            max = max,
            avg = avg,
            changePct = changePct,
            percentile = percentile,
            positionHint = hint,
        )
    }

    /**
     * 解析 Frankfurter v1 时间序列：
     * GET https://api.frankfurter.dev/v1/{start}..{end}?base=USD&symbols=JPY,CNY
     */
    fun parseFrankfurterSeries(rawJson: String): Result<List<FxHistoryPoint>> = runCatching {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val ratesObj = root["rates"]?.jsonObject ?: error("Frankfurter 响应缺少 rates 字段")
        val points = ratesObj.entries.mapNotNull { (date, elem) ->
            val dayObj = runCatching { elem.jsonObject }.getOrNull() ?: return@mapNotNull null
            val jpy = dayObj["JPY"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val cny = dayObj["CNY"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            if (jpy in 50.0..400.0 && cny in 2.0..20.0) {
                FxHistoryPoint(date = date, usdToJpy = jpy, usdToCny = cny)
            } else {
                null
            }
        }.sortedBy { it.date }
        require(points.isNotEmpty()) { "Frankfurter 历史曲线为空" }
        points
    }

    /**
     * 解析 Frankfurter v1 最新日参考价：
     * GET https://api.frankfurter.dev/v1/latest?base=USD&symbols=JPY,CNY
     */
    fun parseFrankfurterLatest(rawJson: String): Result<Pair<Double, Double>> = runCatching {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val ratesObj = root["rates"]?.jsonObject ?: error("Frankfurter latest 缺少 rates")
        val jpy = ratesObj["JPY"]?.jsonPrimitive?.doubleOrNull ?: error("缺少 JPY")
        val cny = ratesObj["CNY"]?.jsonPrimitive?.doubleOrNull ?: error("缺少 CNY")
        require(jpy in 50.0..400.0 && cny in 2.0..20.0) { "Frankfurter 汇率超出合理范围" }
        jpy to cny
    }

    /**
     * 解析 Yahoo Finance Chart 盘中即期价：
     * GET https://query1.finance.yahoo.com/v8/finance/chart/USDJPY=X?range=1d&interval=15m
     */
    fun parseYahooChartQuote(rawJson: String): Result<Double> = runCatching {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val chart = root["chart"]?.jsonObject ?: error("Yahoo 响应缺少 chart")
        val first = chart["result"]?.jsonArray?.firstOrNull()?.jsonObject ?: error("Yahoo 响应缺少 result")
        val meta = first["meta"]?.jsonObject ?: error("Yahoo 响应缺少 meta")
        val price = meta["regularMarketPrice"]?.jsonPrimitive?.doubleOrNull
            ?: meta["previousClose"]?.jsonPrimitive?.doubleOrNull
            ?: error("Yahoo 响应缺少价格")
        require(price.isFinite() && price > 0.0) { "Yahoo 价格无效：$price" }
        price
    }

    /**
     * 解析 open.er-api.com USD 基准兜底：
     * GET https://open.er-api.com/v6/latest/USD
     */
    fun parseOpenErApiUsd(rawJson: String): Result<Pair<Double, Double>> = runCatching {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val ratesObj = root["rates"]?.jsonObject ?: error("open.er-api 缺少 rates")
        val jpy = ratesObj["JPY"]?.jsonPrimitive?.doubleOrNull ?: error("缺少 JPY")
        val cny = ratesObj["CNY"]?.jsonPrimitive?.doubleOrNull ?: error("缺少 CNY")
        require(jpy in 50.0..400.0 && cny in 2.0..20.0) { "open.er-api 数值异常" }
        jpy to cny
    }

    /**
     * 为「汇率 AI 顾问」自动构造带实时行情、近 1M/3M/1Y 区间统计与当前算价金额的系统上下文。
     */
    fun buildAdvisorSystemPrompt(
        snapshot: FxMarketSnapshot,
        conversion: FxConversionValues,
        manualLockEnabled: Boolean,
        manualJpyToCny: Double,
    ): String {
        val jpy100 = conversion.jpyToCny * 100.0
        val y1JpyCny = summarizeRange(snapshot.history, FxPair.JPY_100_CNY, FxRange.Y1, liveOverride = jpy100)
        val m3JpyCny = summarizeRange(snapshot.history, FxPair.JPY_100_CNY, FxRange.M3, liveOverride = jpy100)
        val y1UsdJpy = summarizeRange(snapshot.history, FxPair.USD_JPY, FxRange.Y1, liveOverride = conversion.usdToJpy)
        val y1UsdCny = summarizeRange(snapshot.history, FxPair.USD_CNY, FxRange.Y1, liveOverride = conversion.usdToCny)

        return buildString {
            appendLine("你是「万事屋」的随身汇率与日本生活消费顾问。回答必须简洁、直给结论、使用中文，不讲空话，不做投资承诺。")
            appendLine()
            appendLine("【当前已自动注入的权威汇率上下文】")
            appendLine(
                String.format(
                    Locale.US,
                    "- 当前换算基准：100 JPY = %.3f CNY ｜ 1 USD = %.2f JPY ｜ 1 USD = %.3f CNY",
                    jpy100,
                    conversion.usdToJpy,
                    conversion.usdToCny,
                ),
            )
            appendLine("- 现价来源：${snapshot.spotSource.ifBlank { "尚未联网校准（离线参考）" }}")
            if (manualLockEnabled && manualJpyToCny > 0.0) {
                appendLine(String.format(Locale.US, "- 注意：用户当前开启了手动锁定记账汇率（100 JPY = %.3f CNY）", manualJpyToCny * 100.0))
            }
            if (m3JpyCny != null) {
                appendLine(
                    String.format(
                        Locale.US,
                        "- 100 JPY→CNY 近 3 月走势：涨跌 %+.1f%%，区间 %.3f–%.3f，均值 %.3f，当前第 %d%% 分位",
                        m3JpyCny.changePct,
                        m3JpyCny.min,
                        m3JpyCny.max,
                        m3JpyCny.avg,
                        m3JpyCny.percentile,
                    ),
                )
            }
            if (y1JpyCny != null) {
                appendLine(
                    String.format(
                        Locale.US,
                        "- 100 JPY→CNY 近 1 年走势（ECB 官方基准）：涨跌 %+.1f%%，区间 %.3f–%.3f，均值 %.3f，当前第 %d%% 分位",
                        y1JpyCny.changePct,
                        y1JpyCny.min,
                        y1JpyCny.max,
                        y1JpyCny.avg,
                        y1JpyCny.percentile,
                    ),
                )
            }
            if (y1UsdJpy != null) {
                appendLine(
                    String.format(
                        Locale.US,
                        "- USD→JPY 近 1 年：涨跌 %+.1f%%，区间 %.2f–%.2f（第 %d%% 分位）",
                        y1UsdJpy.changePct,
                        y1UsdJpy.min,
                        y1UsdJpy.max,
                        y1UsdJpy.percentile,
                    ),
                )
            }
            if (y1UsdCny != null) {
                appendLine(
                    String.format(
                        Locale.US,
                        "- USD→CNY 近 1 年：涨跌 %+.1f%%，区间 %.3f–%.3f（第 %d%% 分位）",
                        y1UsdCny.changePct,
                        y1UsdCny.min,
                        y1UsdCny.max,
                        y1UsdCny.percentile,
                    ),
                )
            }
            appendLine(
                String.format(
                    Locale.US,
                    "- 用户当前计算器金额：¥%,.0f JPY ≈ ¥%.1f CNY / $%.2f USD",
                    conversion.jpy,
                    conversion.cny,
                    conversion.usd,
                ),
            )
            appendLine()
            appendLine("【回答准则】")
            appendLine("1. 第一行直接给简短加粗结论（例如：**偏贵（点差 +5.3%），仅建议换少量应急** 或 **处于近 1 年低位，可分批入手**）。")
            appendLine("2. 若用户报出街边/机场换汇牌价或问「在这里换日元 OK 吗」，请对照上方权威中间价精确计算点差百分比与每换 5 万/10 万日元多花的金额，并对比免货转信用卡 / 支付宝微信 / 7-11 ATM 银联取现给出具体建议。")
            appendLine("3. 篇幅控制在 4~6 行以内，方便手机单手快速扫读。")
        }.trim()
    }

    fun formatValue(value: Double, decimals: Int): String =
        String.format(Locale.US, "%,.${decimals}f", value)

    fun formatRate(value: Double, decimals: Int): String =
        String.format(Locale.US, "%.${decimals}f", value)

    private fun minusDaysIso(isoDate: String, days: Int): String {
        val parts = isoDate.split("-")
        if (parts.size != 3) return isoDate
        val y = parts[0].toIntOrNull() ?: return isoDate
        val m = parts[1].toIntOrNull() ?: return isoDate
        val d = parts[2].toIntOrNull() ?: return isoDate
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            set(java.util.Calendar.YEAR, y)
            set(java.util.Calendar.MONTH, m - 1)
            set(java.util.Calendar.DAY_OF_MONTH, d)
            add(java.util.Calendar.DAY_OF_YEAR, -days)
        }
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(java.util.Calendar.YEAR),
            cal.get(java.util.Calendar.MONTH) + 1,
            cal.get(java.util.Calendar.DAY_OF_MONTH),
        )
    }
}
