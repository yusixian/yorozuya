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
 * 混合双源权威汇率仓库：
 * - 盘中即期现价：优先并发请求 Yahoo Finance Chart (USDJPY=X & USDCNY=X)，失败自动降级 Frankfurter (ECB) → open.er-api.com。
 * - 1M–1Y 历史曲线：单次请求 Frankfurter API（欧洲央行 ECB 官方每日参考价）覆盖三组币对并本地持久化。
 * - 自动静默刷新：盘中现价超过 15 分钟自动更新；历史曲线超过 6 小时（或本地为空）自动更新。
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
     * - force = false：仅在现价 > 15 分钟或历史 > 6 小时（或缺失）时发起网络请求。
     * - force = true：立即强制刷新现价与历史曲线。
     */
    suspend fun refreshIfStale(force: Boolean = false): Result<FxMarketSnapshot> = withContext(Dispatchers.IO) {
        val current = currentSnapshot()
        val now = System.currentTimeMillis()
        val needSpot = force || !current.hasLiveSpot || (now - current.spotUpdatedAtMs) >= SPOT_TTL_MS
        val needHistory = force || current.history.size < 20 || (now - current.historyUpdatedAtMs) >= HISTORY_TTL_MS

        if (!needSpot && !needHistory) {
            return@withContext Result.success(current)
        }

        var next = current
        var anySuccess = false
        var lastError: Throwable? = null

        coroutineScope {
            val spotDeferred = if (needSpot) async { fetchHybridSpot() } else null
            val historyDeferred = if (needHistory) async { fetchFrankfurterOneYearHistory() } else null

            spotDeferred?.await()?.onSuccess { (usdJpy, usdCny, source) ->
                next = next.copy(
                    usdToJpy = usdJpy,
                    usdToCny = usdCny,
                    spotUpdatedAtMs = System.currentTimeMillis(),
                    spotSource = source,
                )
                anySuccess = true
            }?.onFailure { err -> lastError = err }

            historyDeferred?.await()?.onSuccess { points ->
                val latest = points.lastOrNull()
                next = next.copy(
                    history = points,
                    historyUpdatedAtMs = System.currentTimeMillis(),
                    historySource = "ECB 官方基准 (Frankfurter)",
                    // 若现价通道失败但历史拉取成功，用最新 ECB 参考价兜底现价，确保不显示过期值
                    usdToJpy = if (next.usdToJpy > 10.0) next.usdToJpy else (latest?.usdToJpy ?: next.usdToJpy),
                    usdToCny = if (next.usdToCny > 1.0) next.usdToCny else (latest?.usdToCny ?: next.usdToCny),
                    spotUpdatedAtMs = if (next.spotUpdatedAtMs > 0L) next.spotUpdatedAtMs else System.currentTimeMillis(),
                    spotSource = next.spotSource.ifBlank { "ECB 官方基准" },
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

    private suspend fun saveSnapshot(snapshot: FxMarketSnapshot) {
        context.fxMarketDataStore.edit { prefs ->
            prefs[snapshotKey] = json.encodeToString(snapshot)
        }
    }

    private suspend fun fetchHybridSpot(): Result<Triple<Double, Double, String>> = coroutineScope {
        // 1. 首选 Yahoo Finance Chart 盘中即期（并发拉 USD/JPY & USD/CNY）
        val yahooAttempt = runCatching {
            val jpyReq = async { httpGet("https://query1.finance.yahoo.com/v8/finance/chart/USDJPY=X?range=1d&interval=15m", timeoutMs = 6_000) }
            val cnyReq = async { httpGet("https://query1.finance.yahoo.com/v8/finance/chart/USDCNY=X?range=1d&interval=15m", timeoutMs = 6_000) }
            val jpy = FxMarketEngine.parseYahooChartQuote(jpyReq.await()).getOrThrow()
            val cny = FxMarketEngine.parseYahooChartQuote(cnyReq.await()).getOrThrow()
            require(jpy in 50.0..400.0 && cny in 2.0..20.0) { "Yahoo 盘中汇率数值异常" }
            Triple(jpy, cny, "盘中即期 + ECB")
        }
        if (yahooAttempt.isSuccess) return@coroutineScope yahooAttempt

        // 2. 自动降级：Frankfurter (ECB 官方每日参考价)
        val ecbAttempt = runCatching {
            val body = httpGet("https://api.frankfurter.dev/v1/latest?base=USD&symbols=JPY,CNY", timeoutMs = 7_000)
            val (jpy, cny) = FxMarketEngine.parseFrankfurterLatest(body).getOrThrow()
            Triple(jpy, cny, "ECB 官方基准")
        }
        if (ecbAttempt.isSuccess) return@coroutineScope ecbAttempt

        // 3. 最终兜底：open.er-api.com
        runCatching {
            val body = httpGet("https://open.er-api.com/v6/latest/USD", timeoutMs = 7_000)
            val (jpy, cny) = FxMarketEngine.parseOpenErApiUsd(body).getOrThrow()
            Triple(jpy, cny, "open.er-api 参考")
        }
    }

    private fun fetchFrankfurterOneYearHistory(): Result<List<FxHistoryPoint>> = runCatching {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        val endIso = String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
        )
        cal.add(Calendar.DAY_OF_YEAR, -370)
        val startIso = String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
        )
        val url = "https://api.frankfurter.dev/v1/$startIso..$endIso?base=USD&symbols=JPY,CNY"
        val body = httpGet(url, timeoutMs = 9_000)
        FxMarketEngine.parseFrankfurterSeries(body).getOrThrow()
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
