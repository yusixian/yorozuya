package dev.yorozuya.app.tools.pocket

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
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

enum class FxSpotSourcePreference(
    val id: String,
    val label: String,
    val brief: String,
) {
    AUTO("auto", "自动", "Yahoo 盘中优先，自动降级 ECB / open.er-api"),
    YAHOO("yahoo", "Yahoo 即期", "银行间盘中外汇（交易日分钟级）"),
    ECB("ecb", "欧洲央行 ECB", "Frankfurter 官方每日参考价（工作日更新）"),
    OPEN_ER_API("open_er_api", "open.er-api", "每日综合中间价"),
    ;

    companion object {
        fun fromId(raw: String?): FxSpotSourcePreference =
            entries.firstOrNull { it.id == raw } ?: AUTO
    }
}

enum class FxHistorySourcePreference(
    val id: String,
    val label: String,
    val footLabel: String,
    val brief: String,
    val earliestYear: Int,
) {
    ECB(
        id = "ecb",
        label = "欧洲央行 ECB",
        footLabel = "ECB 每日基准 (Frankfurter)",
        brief = "欧洲央行官方日基准，覆盖 2005 至今",
        earliestYear = 2005,
    ),
    YAHOO(
        id = "yahoo",
        label = "Yahoo 日线",
        footLabel = "Yahoo 银行间日线",
        brief = "银行间市场日收盘价，贴近实盘波动",
        earliestYear = 2005,
    ),
    ;

    companion object {
        fun fromId(raw: String?): FxHistorySourcePreference =
            entries.firstOrNull { it.id == raw } ?: ECB
    }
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
    Y3("3年", "近 3 年", 365 * 3 + 1),
    Y5("5年", "近 5 年", 365 * 5 + 2),
    Y10("10年", "近 10 年", 365 * 10 + 3),
    ALL("全部", "全部", 365 * 25),
    ;

    val needsMultiYearHistory: Boolean
        get() = this == Y3 || this == Y5 || this == Y10 || this == ALL
}

sealed interface FxTrendWindow {
    data class Rolling(val range: FxRange) : FxTrendWindow
    data class CalendarYear(val year: Int) : FxTrendWindow
    data class CustomYears(val startYear: Int, val endYear: Int) : FxTrendWindow {
        val normalizedStart: Int get() = minOf(startYear, endYear)
        val normalizedEnd: Int get() = maxOf(startYear, endYear)
    }

    val anchorLabel: String
        get() = when (this) {
            is Rolling -> range.longLabel
            is CalendarYear -> year.toString()
            is CustomYears -> if (normalizedStart == normalizedEnd) normalizedStart.toString() else "$normalizedStart–$normalizedEnd"
        }

    fun requiredStartYear(currentYear: Int): Int = when (this) {
        is Rolling -> when (range) {
            FxRange.M1, FxRange.M3, FxRange.M6, FxRange.Y1 -> currentYear - 1
            FxRange.Y3 -> currentYear - 3
            FxRange.Y5 -> currentYear - 5
            FxRange.Y10 -> currentYear - 10
            FxRange.ALL -> FxMarketEngine.EARLIEST_HISTORY_YEAR
        }
        is CalendarYear -> year
        is CustomYears -> normalizedStart
    }.coerceAtLeast(FxMarketEngine.EARLIEST_HISTORY_YEAR)
}

@Serializable
data class FxHistoryPoint(
    val date: String,
    val usdToJpy: Double,
    val usdToCny: Double,
) {
    val year: Int
        get() = date.take(4).toIntOrNull() ?: 0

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
    val historySourceId: String = FxHistorySourcePreference.ECB.id,
    val historyEarliestYear: Int = 0,
    val history: List<FxHistoryPoint> = emptyList(),
) {
    val hasLiveSpot: Boolean
        get() = spotUpdatedAtMs > 0L && usdToJpy > 10.0 && usdToCny > 1.0

    val jpyToCny: Double
        get() = if (usdToJpy > 10.0 && usdToCny > 1.0) usdToCny / usdToJpy else 0.0

    val jpy100ToCny: Double
        get() = jpyToCny * 100.0

    val resolvedEarliestYear: Int
        get() = historyEarliestYear.takeIf { it > 1990 }
            ?: history.minOfOrNull { it.year }?.takeIf { it > 1990 }
            ?: 0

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

data class FxAnnualStat(
    val year: Int,
    val min: Double,
    val max: Double,
    val avg: Double,
    val tradingDays: Int,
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
    val windowLabel: String = range.longLabel,
    val isHistorical: Boolean = false,
    val latestSpot: Double = current,
    val totalTradingDays: Int = points.size,
    val comparePoints: List<FxSeriesPoint> = emptyList(),
    val compareLabel: String = "",
)

data class FxAdvisorMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
)

/**
 * 纯 Kotlin 汇率引擎：三币种联动换算、多源解析（Frankfurter / Yahoo Chart / open.er-api）、
 * 多年度/自然年/自定义窗口切片、同比叠加、年度区间聚合与 AI 汇率顾问实时上下文构造。
 */
object FxMarketEngine {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    const val EARLIEST_HISTORY_YEAR = 2005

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
     * 兼容接口：按滚动周期切片并统计。
     */
    fun summarizeRange(
        history: List<FxHistoryPoint>,
        pair: FxPair,
        range: FxRange,
        liveOverride: Double? = null,
    ): FxRangeSummary? = summarizeWindow(
        history = history,
        pair = pair,
        window = FxTrendWindow.Rolling(range),
        liveOverride = liveOverride,
        includeCompareOverlay = false,
    )

    /**
     * 按任意时间窗口（滚动周期 / 单个自然年 / 自定义起止年）切片并计算统计、同比叠加曲线与绘图抽样。
     */
    fun summarizeWindow(
        history: List<FxHistoryPoint>,
        pair: FxPair,
        window: FxTrendWindow,
        liveOverride: Double? = null,
        includeCompareOverlay: Boolean = false,
        maxChartPoints: Int = 360,
    ): FxRangeSummary? {
        if (history.isEmpty()) return null
        val sorted = history.sortedBy { it.date }
        val latestDate = sorted.last().date
        val latestYear = sorted.last().year.takeIf { it > 1990 } ?: currentUtcYear()

        val filtered = when (window) {
            is FxTrendWindow.Rolling -> {
                if (window.range == FxRange.ALL) {
                    sorted
                } else {
                    val cutoffDate = minusDaysIso(latestDate, window.range.approxDays)
                    sorted.filter { it.date >= cutoffDate }.ifEmpty { sorted.takeLast(2) }
                }
            }
            is FxTrendWindow.CalendarYear -> sorted.filter { it.year == window.year }
            is FxTrendWindow.CustomYears -> {
                val start = window.normalizedStart
                val end = window.normalizedEnd
                sorted.filter { it.year in start..end }
            }
        }
        if (filtered.isEmpty()) return null

        val rawSeries = filtered.mapNotNull { pt ->
            val v = pt.valueFor(pair)
            if (v.isFinite() && v > 0.0) FxSeriesPoint(pt.date, v) else null
        }.toMutableList()
        if (rawSeries.isEmpty()) return null

        val isHistorical = when (window) {
            is FxTrendWindow.Rolling -> false
            is FxTrendWindow.CalendarYear -> window.year < latestYear
            is FxTrendWindow.CustomYears -> window.normalizedEnd < latestYear
        }
        val spotVal = liveOverride?.takeIf { it.isFinite() && it > 0.0 }
            ?: sorted.last().valueFor(pair).takeIf { it.isFinite() && it > 0.0 }
            ?: rawSeries.last().value

        if (!isHistorical && liveOverride != null && liveOverride.isFinite() && liveOverride > 0.0) {
            rawSeries[rawSeries.lastIndex] = rawSeries.last().copy(value = liveOverride)
        }

        val current = if (isHistorical) rawSeries.last().value else spotVal
        val values = rawSeries.map { it.value }
        val min = values.min()
        val max = values.max()
        val avg = values.average()
        val first = values.first()
        val changePct = if (first > 0.0) ((current - first) / first) * 100.0 else 0.0
        val percentile = if (max > min) {
            (((spotVal - min) / (max - min)) * 100.0).roundToInt().coerceIn(0, 100)
        } else {
            50
        }

        val windowLabel = window.anchorLabel
        val hint = if (isHistorical) {
            val diffPct = if (current > 0.0) ((spotVal - current) / current) * 100.0 else 0.0
            String.format(Locale.US, "现价 %s (%+.1f%%)", formatRate(spotVal, pair.decimals), diffPct)
        } else {
            when (pair) {
                FxPair.JPY_100_CNY -> when {
                    percentile <= 30 -> "${windowLabel}偏低位 · 适合换日元"
                    percentile >= 75 -> "${windowLabel}偏高位 · 按需少换"
                    else -> "第 ${percentile}% 分位"
                }
                else -> "第 ${percentile}% 分位"
            }
        }

        // 可选同比叠加曲线：自然年时叠当年（若看今年则叠去年）；近 1 年时叠去年同期
        var compareLabel = ""
        val comparePoints = if (includeCompareOverlay) {
            val compareRaw = when (window) {
                is FxTrendWindow.CalendarYear -> {
                    val targetYear = if (window.year == latestYear) latestYear - 1 else latestYear
                    compareLabel = targetYear.toString()
                    sorted.filter { it.year == targetYear }
                }
                is FxTrendWindow.Rolling -> if (window.range == FxRange.Y1) {
                    val endCutoff = minusDaysIso(latestDate, 365)
                    val startCutoff = minusDaysIso(latestDate, 730)
                    compareLabel = (latestYear - 1).toString()
                    sorted.filter { it.date in startCutoff..endCutoff }
                } else {
                    emptyList()
                }
                is FxTrendWindow.CustomYears -> emptyList()
            }
            val mapped = compareRaw.mapNotNull { pt ->
                val v = pt.valueFor(pair)
                if (v.isFinite() && v > 0.0) FxSeriesPoint(pt.date, v) else null
            }
            if (mapped.size >= 2) downsamplePreservingExtrema(mapped, maxChartPoints) else emptyList()
        } else {
            emptyList()
        }

        val chartPoints = downsamplePreservingExtrema(rawSeries, maxChartPoints)
        val effectiveRange = (window as? FxTrendWindow.Rolling)?.range ?: FxRange.Y1

        return FxRangeSummary(
            pair = pair,
            range = effectiveRange,
            points = chartPoints,
            current = current,
            min = min,
            max = max,
            avg = avg,
            changePct = changePct,
            percentile = percentile,
            positionHint = hint,
            windowLabel = windowLabel,
            isHistorical = isHistorical,
            latestSpot = spotVal,
            totalTradingDays = rawSeries.size,
            comparePoints = comparePoints,
            compareLabel = if (comparePoints.isNotEmpty()) compareLabel else "",
        )
    }

    /**
     * 计算所有已缓存年份的年度统计（按年份倒序，供「按年」年度区间总览视图展示与点击下钻）。
     */
    fun summarizeAnnualStats(
        history: List<FxHistoryPoint>,
        pair: FxPair,
    ): List<FxAnnualStat> {
        if (history.isEmpty()) return emptyList()
        return history
            .groupBy { it.year }
            .entries
            .filter { (year, _) -> year >= EARLIEST_HISTORY_YEAR }
            .sortedByDescending { it.key }
            .mapNotNull { (year, pts) ->
                val values = pts.mapNotNull { pt ->
                    val v = pt.valueFor(pair)
                    if (v.isFinite() && v > 0.0) v else null
                }
                if (values.isEmpty()) {
                    null
                } else {
                    FxAnnualStat(
                        year = year,
                        min = values.min(),
                        max = values.max(),
                        avg = values.average(),
                        tradingDays = values.size,
                    )
                }
            }
    }

    /**
     * 保峰抽样：当多年曲线包含数千个交易日时，按桶保留每段内的最小值与最大值，
     * 避免 Canvas 绘制过密卡顿，同时严格不丢失真实历史高点与低点。
     */
    fun downsamplePreservingExtrema(
        points: List<FxSeriesPoint>,
        maxPoints: Int,
    ): List<FxSeriesPoint> {
        if (maxPoints < 4 || points.size <= maxPoints) return points
        val out = ArrayList<FxSeriesPoint>(maxPoints + 2)
        out.add(points.first())
        val innerCount = points.size - 2
        val bucketCount = ((maxPoints - 2) / 2).coerceAtLeast(1)
        val bucketSize = innerCount.toDouble() / bucketCount.toDouble()
        for (b in 0 until bucketCount) {
            val start = 1 + (b * bucketSize).toInt()
            val end = (1 + ((b + 1) * bucketSize).toInt()).coerceAtMost(points.size - 1)
            if (start >= end) continue
            var minIdx = start
            var maxIdx = start
            for (i in start until end) {
                if (points[i].value < points[minIdx].value) minIdx = i
                if (points[i].value > points[maxIdx].value) maxIdx = i
            }
            if (minIdx == maxIdx) {
                out.add(points[minIdx])
            } else if (minIdx < maxIdx) {
                out.add(points[minIdx])
                out.add(points[maxIdx])
            } else {
                out.add(points[maxIdx])
                out.add(points[minIdx])
            }
        }
        out.add(points.last())
        return out
    }

    /**
     * 合并新旧历史分片（按 ISO 日期去重，新数据覆盖同日旧数据，按日期升序）。
     */
    fun mergeHistoryPoints(
        existing: List<FxHistoryPoint>,
        incoming: List<FxHistoryPoint>,
    ): List<FxHistoryPoint> {
        if (existing.isEmpty()) return incoming.sortedBy { it.date }
        if (incoming.isEmpty()) return existing.sortedBy { it.date }
        val byDate = LinkedHashMap<String, FxHistoryPoint>(existing.size + incoming.size)
        existing.forEach { byDate[it.date] = it }
        incoming.forEach { byDate[it.date] = it }
        return byDate.values.sortedBy { it.date }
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
     * 解析并按 UTC 日期对齐 Yahoo Finance 历史日线（USDJPY=X & USDCNY=X）。
     */
    fun parseYahooChartHistory(
        usdJpyRawJson: String,
        usdCnyRawJson: String,
    ): Result<List<FxHistoryPoint>> = runCatching {
        val jpyByDate = extractYahooDailyCloses(usdJpyRawJson)
        val cnyByDate = extractYahooDailyCloses(usdCnyRawJson)
        val allDates = (jpyByDate.keys + cnyByDate.keys).toSortedSet()
        var lastJpy: Double? = null
        var lastCny: Double? = null
        val points = ArrayList<FxHistoryPoint>(allDates.size)
        for (date in allDates) {
            val j = jpyByDate[date] ?: lastJpy
            val c = cnyByDate[date] ?: lastCny
            if (jpyByDate[date] != null) lastJpy = jpyByDate[date]
            if (cnyByDate[date] != null) lastCny = cnyByDate[date]
            if (j != null && c != null && j in 50.0..400.0 && c in 2.0..20.0) {
                // 仅在至少一边有当日报价且两边均有有效值时产出
                points.add(FxHistoryPoint(date = date, usdToJpy = j, usdToCny = c))
            }
        }
        require(points.size >= 2) { "Yahoo 历史日线有效点不足" }
        points
    }

    private fun extractYahooDailyCloses(rawJson: String): Map<String, Double> {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val result = root["chart"]?.jsonObject
            ?.get("result")?.jsonArray?.firstOrNull()?.jsonObject
            ?: error("Yahoo 历史响应缺少 result")
        val timestamps = result["timestamp"]?.jsonArray ?: error("Yahoo 历史响应缺少 timestamp")
        val closes = result["indicators"]?.jsonObject
            ?.get("quote")?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("close")?.jsonArray
            ?: error("Yahoo 历史响应缺少 close 序列")
        val map = LinkedHashMap<String, Double>(timestamps.size)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        val count = minOf(timestamps.size, closes.size)
        for (i in 0 until count) {
            val ts = timestamps[i].jsonPrimitive.longOrNull ?: continue
            val close = closes[i].jsonPrimitive.doubleOrNull ?: continue
            if (!close.isFinite() || close <= 0.0) continue
            cal.timeInMillis = ts * 1000L
            val iso = String.format(
                Locale.US,
                "%04d-%02d-%02d",
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH),
            )
            map[iso] = close
        }
        return map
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
     * 为「汇率 AI 顾问」自动构造带实时行情、近 3M/1Y/5Y 区间统计与当前算价金额的系统上下文。
     */
    fun buildAdvisorSystemPrompt(
        snapshot: FxMarketSnapshot,
        conversion: FxConversionValues,
        manualLockEnabled: Boolean,
        manualJpyToCny: Double,
    ): String {
        val jpy100 = conversion.jpyToCny * 100.0
        val y1JpyCny = summarizeRange(snapshot.history, FxPair.JPY_100_CNY, FxRange.Y1, liveOverride = jpy100)
        val y5JpyCny = if (snapshot.history.size > 400) {
            summarizeRange(snapshot.history, FxPair.JPY_100_CNY, FxRange.Y5, liveOverride = jpy100)
        } else {
            null
        }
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
                        "- 100 JPY→CNY 近 1 年走势（%s）：涨跌 %+.1f%%，区间 %.3f–%.3f，均值 %.3f，当前第 %d%% 分位",
                        snapshot.historySource.ifBlank { "ECB 官方基准" },
                        y1JpyCny.changePct,
                        y1JpyCny.min,
                        y1JpyCny.max,
                        y1JpyCny.avg,
                        y1JpyCny.percentile,
                    ),
                )
            }
            if (y5JpyCny != null) {
                appendLine(
                    String.format(
                        Locale.US,
                        "- 100 JPY→CNY 近 5 年大周期：涨跌 %+.1f%%，区间 %.3f–%.3f，均值 %.3f，当前第 %d%% 分位",
                        y5JpyCny.changePct,
                        y5JpyCny.min,
                        y5JpyCny.max,
                        y5JpyCny.avg,
                        y5JpyCny.percentile,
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

    fun currentUtcYear(): Int =
        Calendar.getInstance(TimeZone.getTimeZone("UTC")).get(Calendar.YEAR)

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
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(Calendar.YEAR, y)
            set(Calendar.MONTH, m - 1)
            set(Calendar.DAY_OF_MONTH, d)
            add(Calendar.DAY_OF_YEAR, -days)
        }
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
        )
    }
}
