package dev.yorozuya.app.tools.pocket

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

private val Context.fxMarketDataStore by preferencesDataStore(name = "fx_market_cache")

/**
 * 多源可选权威汇率仓库：
 * - 盘中即期现价：支持 自动（Yahoo 盘中优先 → ECB → open.er-api）/ 指定 Yahoo / 指定 ECB / 指定 open.er-api。
 * - 历史曲线：支持 欧洲央行 ECB（Frankfurter，2005-04 至今全量）/ Yahoo 银行间日线。
 * - 增量 + 按需永久缓存：首次仅拉近 1 年（~10 KB 秒开）；查看多年/历史年份时按需补齐 2005 至今并本地持久化，
 *   之后翻看任意年份 0 网络等待且离线可用，静默刷新仅增量合并近 1 年数据，绝不覆盖旧年份缓存。
 */
class FxRateRepository(
    private val context: Context,
    private val pocketToolConfigStore: PocketToolConfigStore,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val snapshotKey = stringPreferencesKey("fx_market_snapshot_v1")

    val snapshotFlow: Flow<FxMarketSnapshot> = context.fxMarketDataStore.data.map { prefs ->
        val raw = prefs[snapshotKey]
        if (raw.isNullOrBlank()) {
            FxMarketSnapshot()
        } else {
            runCatching { json.decodeFromString<FxMarketSnapshot>(raw) }.getOrDefault(FxMarketSnapshot())
        }
    }

    suspend fun currentSnapshot(): FxMarketSnapshot = snapshotFlow.first()

    /**
     * 按需静默刷新：
     * - force = false：仅在现价 > 15 分钟、历史 > 6 小时（或缺失）、或历史源变更时发起网络请求。
     * - force = true：立即按所选数据源强制刷新现价与近 1 年增量历史。
     */
    suspend fun refreshIfStale(
        force: Boolean = false,
        spotSource: FxSpotSourcePreference = FxSpotSourcePreference.AUTO,
        historySource: FxHistorySourcePreference = FxHistorySourcePreference.ECB,
    ): Result<FxMarketSnapshot> = withContext(Dispatchers.IO) {
        val current = currentSnapshot()
        val now = System.currentTimeMillis()
        val sourceChanged = current.history.isNotEmpty() && current.historySourceId != historySource.id
        val needSpot = force || !current.hasLiveSpot || (now - current.spotUpdatedAtMs) >= SPOT_TTL_MS
        val needHistory = force || sourceChanged || current.history.size < 20 || (now - current.historyUpdatedAtMs) >= HISTORY_TTL_MS

        if (!needSpot && !needHistory) {
            return@withContext Result.success(current)
        }

        var next = current
        var anySuccess = false
        var lastError: Throwable? = null

        coroutineScope {
            val spotDeferred = if (needSpot) async { fetchSpotByPreference(spotSource) } else null
            val historyDeferred = if (needHistory) {
                async {
                    // 若历史源变更且原本已有多年缓存，按新源直接拉齐多年；否则首刷只拉近 1 年保证速度
                    val keepMultiYear = sourceChanged && current.resolvedEarliestYear in 1991..(FxMarketEngine.currentUtcYear() - 2)
                    fetchHistory(
                        source = historySource,
                        startIso = if (keepMultiYear) "${FxMarketEngine.EARLIEST_HISTORY_YEAR}-04-01" else daysAgoIso(370),
                        endIso = todayUtcIso(),
                        yahooRange = if (keepMultiYear) "max" else "1y",
                    )
                }
            } else {
                null
            }

            spotDeferred?.await()?.onSuccess { (usdJpy, usdCny, sourceLabel) ->
                next = next.copy(
                    usdToJpy = usdJpy,
                    usdToCny = usdCny,
                    spotUpdatedAtMs = System.currentTimeMillis(),
                    spotSource = sourceLabel,
                )
                anySuccess = true
            }?.onFailure { err -> lastError = err }

            historyDeferred?.await()?.onSuccess { points ->
                val merged = if (sourceChanged || current.historySourceId != historySource.id) {
                    points.sortedBy { it.date }
                } else {
                    FxMarketEngine.mergeHistoryPoints(current.history, points)
                }
                val latest = merged.lastOrNull()
                val earliestYear = merged.firstOrNull()?.year ?: 0
                next = next.copy(
                    history = merged,
                    historyUpdatedAtMs = System.currentTimeMillis(),
                    historySource = historySource.footLabel,
                    historySourceId = historySource.id,
                    historyEarliestYear = earliestYear,
                    usdToJpy = if (next.usdToJpy > 10.0) next.usdToJpy else (latest?.usdToJpy ?: next.usdToJpy),
                    usdToCny = if (next.usdToCny > 1.0) next.usdToCny else (latest?.usdToCny ?: next.usdToCny),
                    spotUpdatedAtMs = if (next.spotUpdatedAtMs > 0L) next.spotUpdatedAtMs else System.currentTimeMillis(),
                    spotSource = next.spotSource.ifBlank { historySource.label },
                )
                anySuccess = true
            }?.onFailure { err ->
                if (lastError == null) lastError = err
            }
        }

        if (anySuccess) {
            saveSnapshot(next)
            if (next.jpyToCny in 0.005..1.0) {
                pocketToolConfigStore.setExchangeRate(next.jpyToCny)
            }
            Result.success(next)
        } else {
            Result.failure(lastError ?: IllegalStateException("网络不可用，已沿用本地缓存"))
        }
    }

    /**
     * 当用户切换到多年周期（3Y/5Y/10Y/全部）、回看历史年份（如 2025）或打开「按年总览」时，
     * 按需补齐历史覆盖；若本地缓存已覆盖且来源匹配，直接零网络返回。
     */
    suspend fun ensureHistoryCoverage(
        requiredStartYear: Int,
        historySource: FxHistorySourcePreference = FxHistorySourcePreference.ECB,
    ): Result<FxMarketSnapshot> = withContext(Dispatchers.IO) {
        val targetYear = requiredStartYear.coerceAtLeast(FxMarketEngine.EARLIEST_HISTORY_YEAR)
        val current = currentSnapshot()
        val sameSource = current.historySourceId == historySource.id
        val covered = sameSource &&
            current.history.size >= 20 &&
            current.resolvedEarliestYear in FxMarketEngine.EARLIEST_HISTORY_YEAR..targetYear

        if (covered) {
            return@withContext Result.success(current)
        }

        // 实测 ECB 2005–2026 完整 21 年仅 ~220 KB（单次 ~2s），一步补齐至 2005 后后续任意翻年 0 等待
        val fetchStartIso = "${FxMarketEngine.EARLIEST_HISTORY_YEAR}-04-01"
        val fetchEndIso = if (sameSource && current.history.isNotEmpty()) {
            // 仅补齐早于已缓存最早日期的区段，避免重复传输当年数据
            val earliestDate = current.history.minOf { it.date }
            earliestDate.ifBlank { todayUtcIso() }
        } else {
            todayUtcIso()
        }
        val yahooRange = when {
            targetYear <= FxMarketEngine.currentUtcYear() - 9 -> "max"
            targetYear <= FxMarketEngine.currentUtcYear() - 4 -> "10y"
            else -> "5y"
        }

        val fetched = fetchHistory(
            source = historySource,
            startIso = fetchStartIso,
            endIso = fetchEndIso,
            yahooRange = yahooRange,
        )

        fetched.fold(
            onSuccess = { points ->
                val merged = if (sameSource) {
                    FxMarketEngine.mergeHistoryPoints(current.history, points)
                } else {
                    points.sortedBy { it.date }
                }
                val latest = merged.lastOrNull()
                val next = current.copy(
                    history = merged,
                    historyUpdatedAtMs = System.currentTimeMillis(),
                    historySource = historySource.footLabel,
                    historySourceId = historySource.id,
                    historyEarliestYear = merged.firstOrNull()?.year ?: targetYear,
                    usdToJpy = if (current.usdToJpy > 10.0) current.usdToJpy else (latest?.usdToJpy ?: current.usdToJpy),
                    usdToCny = if (current.usdToCny > 1.0) current.usdToCny else (latest?.usdToCny ?: current.usdToCny),
                )
                saveSnapshot(next)
                Result.success(next)
            },
            onFailure = { err -> Result.failure(err) },
        )
    }

    private suspend fun saveSnapshot(snapshot: FxMarketSnapshot) {
        context.fxMarketDataStore.edit { prefs ->
            prefs[snapshotKey] = json.encodeToString(snapshot)
        }
    }

    private suspend fun fetchSpotByPreference(
        preference: FxSpotSourcePreference,
    ): Result<Triple<Double, Double, String>> = when (preference) {
        FxSpotSourcePreference.AUTO -> fetchHybridSpot()
        FxSpotSourcePreference.YAHOO -> fetchYahooSpot()
        FxSpotSourcePreference.ECB -> fetchEcbSpot()
        FxSpotSourcePreference.OPEN_ER_API -> fetchOpenErApiSpot()
    }

    private suspend fun fetchHybridSpot(): Result<Triple<Double, Double, String>> {
        val yahooAttempt = fetchYahooSpot()
        if (yahooAttempt.isSuccess) return yahooAttempt

        val ecbAttempt = fetchEcbSpot()
        if (ecbAttempt.isSuccess) return ecbAttempt

        return fetchOpenErApiSpot()
    }

    private suspend fun fetchYahooSpot(): Result<Triple<Double, Double, String>> = coroutineScope {
        runCatching {
            val jpyReq = async { httpGet("https://query1.finance.yahoo.com/v8/finance/chart/USDJPY=X?range=1d&interval=15m", timeoutMs = 6_000) }
            val cnyReq = async { httpGet("https://query1.finance.yahoo.com/v8/finance/chart/USDCNY=X?range=1d&interval=15m", timeoutMs = 6_000) }
            val jpy = FxMarketEngine.parseYahooChartQuote(jpyReq.await()).getOrThrow()
            val cny = FxMarketEngine.parseYahooChartQuote(cnyReq.await()).getOrThrow()
            require(jpy in 50.0..400.0 && cny in 2.0..20.0) { "Yahoo 盘中汇率数值异常" }
            Triple(jpy, cny, "Yahoo 盘中即期")
        }
    }

    private fun fetchEcbSpot(): Result<Triple<Double, Double, String>> = runCatching {
        val body = httpGet("https://api.frankfurter.dev/v1/latest?base=USD&symbols=JPY,CNY", timeoutMs = 7_000)
        val (jpy, cny) = FxMarketEngine.parseFrankfurterLatest(body).getOrThrow()
        Triple(jpy, cny, "欧洲央行 ECB")
    }

    private fun fetchOpenErApiSpot(): Result<Triple<Double, Double, String>> = runCatching {
        val body = httpGet("https://open.er-api.com/v6/latest/USD", timeoutMs = 7_000)
        val (jpy, cny) = FxMarketEngine.parseOpenErApiUsd(body).getOrThrow()
        Triple(jpy, cny, "open.er-api")
    }

    private suspend fun fetchHistory(
        source: FxHistorySourcePreference,
        startIso: String,
        endIso: String,
        yahooRange: String,
    ): Result<List<FxHistoryPoint>> = when (source) {
        FxHistorySourcePreference.ECB -> fetchFrankfurterHistory(startIso, endIso)
        FxHistorySourcePreference.YAHOO -> fetchYahooHistory(yahooRange)
    }

    private fun fetchFrankfurterHistory(
        startIso: String,
        endIso: String,
    ): Result<List<FxHistoryPoint>> = runCatching {
        val url = "https://api.frankfurter.dev/v1/$startIso..$endIso?base=USD&symbols=JPY,CNY"
        val body = httpGet(url, timeoutMs = 15_000)
        FxMarketEngine.parseFrankfurterSeries(body).getOrThrow()
    }

    private suspend fun fetchYahooHistory(range: String): Result<List<FxHistoryPoint>> = coroutineScope {
        runCatching {
            val jpyReq = async {
                httpGet("https://query1.finance.yahoo.com/v8/finance/chart/USDJPY=X?range=$range&interval=1d", timeoutMs = 12_000)
            }
            val cnyReq = async {
                httpGet("https://query1.finance.yahoo.com/v8/finance/chart/USDCNY=X?range=$range&interval=1d", timeoutMs = 12_000)
            }
            FxMarketEngine.parseYahooChartHistory(jpyReq.await(), cnyReq.await()).getOrThrow()
        }
    }

    private fun todayUtcIso(): String = daysAgoIso(0)

    private fun daysAgoIso(daysAgo: Int): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        if (daysAgo != 0) cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
        )
    }

    private fun httpGet(urlStr: String, timeoutMs: Int): String {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.connectTimeout = timeoutMs
        conn.readTimeout = timeoutMs
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 15) Yorozuya/1.0")
        conn.setRequestProperty("Accept", "application/json")
        try {
            val code = conn.responseCode
            require(code in 200..299) { "HTTP $code ($urlStr)" }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val SPOT_TTL_MS: Long = 15 * 60 * 1000L
        const val HISTORY_TTL_MS: Long = 6 * 60 * 60 * 1000L
    }
}
