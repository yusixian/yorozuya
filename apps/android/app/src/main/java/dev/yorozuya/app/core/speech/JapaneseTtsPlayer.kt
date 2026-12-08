package dev.yorozuya.app.core.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

enum class TtsLang(val code: String) {
    JA("ja"),
    ZH("zh-CN"),
}

data class TtsPlaybackState(
    val isSpeaking: Boolean = false,
    val activeText: String = "",
    val lang: TtsLang = TtsLang.JA,
)

/**
 * 全应用统一的日语朗读播放器（便携小工具、全屏出示卡、五十音与浮镜译共用）。
 *
 * 四重可靠保障，解决 Android 11+ 及国产 ROM 上点击朗读无声音的问题：
 * 1. 配合 AndroidManifest `<queries> TTS_SERVICE`，走 `USAGE_MEDIA / CONTENT_TYPE_SPEECH` 媒体通道；
 * 2. 若系统默认引擎（如部分国产自带引擎）缺失日语语音包，自动探测并切换到本机其他支持日语的引擎（如 Google Speech Services）；
 * 3. 首次点击时若引擎仍在异步初始化，自动排队并在就绪后立即补播（附 2.5s 初始化超时防卡死）；
 * 4. 监听 `UtteranceProgressListener.onError`，当本机确实无任何可用日语语音包或合成失败时，无缝降级到在线免费日语发音（本地缓存 MP3 + MediaPlayer 慢速变速播放）。
 */
object JapaneseTtsPlayer {

    private const val TAG = "JapaneseTtsPlayer"
    private const val SLOW_RATE = 0.78f
    private const val NORMAL_RATE = 1.0f
    private const val INIT_WATCHDOG_MS = 2500L
    private const val START_WATCHDOG_MS = 1600L
    private const val CACHE_DIR_NAME = "ja_tts_cache"
    private const val MAX_CACHE_BYTES = 20L * 1024L * 1024L

    private enum class EngineState {
        IDLE,
        INITIALIZING,
        READY_JAPANESE,
        UNAVAILABLE,
    }

    private data class SpeakRequest(
        val text: String,
        val slow: Boolean,
        val seq: Long,
        val lang: TtsLang = TtsLang.JA,
    )

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val playSeq = AtomicLong(0L)
    private val _playbackState = MutableStateFlow(TtsPlaybackState())
    val playbackState: StateFlow<TtsPlaybackState> = _playbackState.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var state: EngineState = EngineState.IDLE

    @Volatile
    private var pendingRequest: SpeakRequest? = null

    private val attemptedEngines = LinkedHashSet<String>()
    private val candidateEngines = ArrayDeque<String>()
    private val activeUtterances = HashMap<String, SpeakRequest>()

    @Volatile
    private var fallbackJob: Job? = null

    @Volatile
    private var watchdogJob: Job? = null

    @Volatile
    private var startWatchdogJob: Job? = null

    @Volatile
    private var mediaPlayer: MediaPlayer? = null

    @Volatile
    private var lastToastAtMs: Long = 0L

    private val speechAudioAttributes: AudioAttributes by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    /**
     * 预热本机日语 TTS 引擎，避免进入工具页后第一次点击等待冷启动。
     */
    fun warmUp(context: Context) {
        val app = context.applicationContext
        synchronized(lock) {
            appContext = app
            if (state == EngineState.IDLE) {
                state = EngineState.INITIALIZING
                attemptedEngines.clear()
                candidateEngines.clear()
                initEngineLocked(app, enginePackage = null)
            }
        }
    }

    /**
     * 切换朗读/停止：若当前正在朗读同一段文本则立即打断停止，否则打断旧播报并朗读新文本。
     */
    fun toggleSpeak(
        context: Context,
        text: String,
        slow: Boolean = false,
        lang: TtsLang = TtsLang.JA,
    ) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val cur = _playbackState.value
        if (cur.isSpeaking && cur.activeText == trimmed && cur.lang == lang) {
            stop()
            return
        }
        speak(context, trimmed, slow, lang)
    }

    /**
     * 朗读日文或中文文本。
     * @param slow true 为慢速（0.78x，适合外放给对方听或跟读），false 为常速（1.0x）。
     * @param lang 播报语种（默认日语 JA，面对面同传支持中/日双语）。
     */
    fun speak(
        context: Context,
        text: String,
        slow: Boolean = false,
        lang: TtsLang = TtsLang.JA,
    ) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return

        val app = context.applicationContext
        val seq = playSeq.incrementAndGet()
        warnIfMediaVolumeMuted(app)
        stopAudioOnly()
        _playbackState.value = TtsPlaybackState(isSpeaking = true, activeText = trimmed, lang = lang)

        var action: (() -> Unit)? = null
        synchronized(lock) {
            appContext = app
            val req = SpeakRequest(trimmed, slow, seq, lang)
            when (state) {
                EngineState.READY_JAPANESE -> {
                    val engine = tts
                    if (engine != null) {
                        action = { speakViaLocalTts(app, engine, req) }
                    } else {
                        state = EngineState.INITIALIZING
                        pendingRequest = req
                        attemptedEngines.clear()
                        candidateEngines.clear()
                        initEngineLocked(app, enginePackage = null)
                        armWatchdog(app, req)
                    }
                }
                EngineState.UNAVAILABLE -> {
                    action = { launchNetworkFallback(app, req) }
                }
                EngineState.INITIALIZING -> {
                    pendingRequest = req
                    armWatchdog(app, req)
                }
                EngineState.IDLE -> {
                    state = EngineState.INITIALIZING
                    pendingRequest = req
                    attemptedEngines.clear()
                    candidateEngines.clear()
                    initEngineLocked(app, enginePackage = null)
                    armWatchdog(app, req)
                }
            }
        }
        action?.invoke()
    }

    /**
     * 停止当前正在播放的朗读（不销毁共享引擎实例）。
     */
    fun stop() {
        playSeq.incrementAndGet()
        synchronized(lock) {
            pendingRequest = null
            activeUtterances.clear()
        }
        stopAudioOnly()
        _playbackState.value = TtsPlaybackState()
    }

    private fun clearStateIfSeqMatches(seq: Long) {
        if (playSeq.get() == seq) {
            _playbackState.value = TtsPlaybackState()
        }
    }

    private fun stopAudioOnly() {
        watchdogJob?.cancel()
        watchdogJob = null
        startWatchdogJob?.cancel()
        startWatchdogJob = null
        fallbackJob?.cancel()
        fallbackJob = null
        runCatching { tts?.stop() }
        releaseMediaPlayer()
    }

    private fun releaseMediaPlayer() {
        val player = synchronized(lock) {
            val existing = mediaPlayer
            mediaPlayer = null
            existing
        }
        if (player != null) {
            runCatching {
                if (player.isPlaying) player.stop()
            }
            runCatching { player.reset() }
            runCatching { player.release() }
        }
    }

    private fun armWatchdog(app: Context, req: SpeakRequest) {
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            delay(INIT_WATCHDOG_MS)
            val shouldFallback = synchronized(lock) {
                state == EngineState.INITIALIZING &&
                    pendingRequest?.seq == req.seq &&
                    playSeq.get() == req.seq
            }
            if (shouldFallback) {
                Log.w(TAG, "Local TTS init timed out after ${INIT_WATCHDOG_MS}ms, falling back to network TTS")
                synchronized(lock) {
                    if (pendingRequest?.seq == req.seq) pendingRequest = null
                }
                launchNetworkFallback(app, req)
            }
        }
    }

    private fun initEngineLocked(app: Context, enginePackage: String?) {
        val engineKey = enginePackage ?: "__default__"
        attemptedEngines.add(engineKey)

        var created: TextToSpeech? = null
        val listener = TextToSpeech.OnInitListener { status ->
            onEngineInitialized(app, created, enginePackage, status)
        }
        created = runCatching {
            if (enginePackage.isNullOrBlank()) {
                TextToSpeech(app, listener)
            } else {
                TextToSpeech(app, listener, enginePackage)
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed to construct TextToSpeech($enginePackage): ${err.message}")
        }.getOrNull()

        if (created == null) {
            onEngineInitialized(app, null, enginePackage, TextToSpeech.ERROR)
        }
    }

    private fun onEngineInitialized(
        app: Context,
        instance: TextToSpeech?,
        enginePackage: String?,
        status: Int,
    ) {
        var nextLocalPlay: Pair<TextToSpeech, SpeakRequest>? = null
        var nextNetworkPlay: SpeakRequest? = null

        synchronized(lock) {
            if (instance != null && status == TextToSpeech.SUCCESS) {
                collectFallbackEnginesLocked(instance)
                val defaultPkg = runCatching { instance.defaultEngine }.getOrNull()
                if (!defaultPkg.isNullOrBlank()) attemptedEngines.add(defaultPkg)

                runCatching { instance.setAudioAttributes(speechAudioAttributes) }
                val hasJapanese = configureJapaneseLanguage(instance)
                val hasBetterUntriedCandidate = hasJapanese &&
                    !hasExplicitJapaneseVoice(instance) &&
                    candidateEngines.any { pkg ->
                        pkg !in attemptedEngines && isPreferredJapaneseEngine(pkg)
                    }

                if (hasJapanese && !hasBetterUntriedCandidate) {
                    val previous = tts
                    if (previous != null && previous !== instance) {
                        runCatching { previous.shutdown() }
                    }
                    tts = instance
                    attachUtteranceListener(app, instance)
                    state = EngineState.READY_JAPANESE
                    watchdogJob?.cancel()
                    val pending = pendingRequest
                    pendingRequest = null
                    if (pending != null && pending.seq == playSeq.get()) {
                        nextLocalPlay = instance to pending
                    }
                    Log.i(TAG, "Local Japanese TTS ready: engine=${enginePackage ?: defaultPkg}")
                } else {
                    Log.w(TAG, "TTS engine ${enginePackage ?: defaultPkg} lacks Japanese support, trying next engine")
                    runCatching { instance.shutdown() }
                    val nextEngine = popNextCandidateEngineLocked()
                    if (nextEngine != null) {
                        initEngineLocked(app, nextEngine)
                    } else if (hasJapanese) {
                        // 虽然没检测到明确 ja voice，但没有其他候选引擎，重新用当前结果兜底
                        state = EngineState.UNAVAILABLE
                        watchdogJob?.cancel()
                        val pending = pendingRequest
                        pendingRequest = null
                        if (pending != null && pending.seq == playSeq.get()) {
                            nextNetworkPlay = pending
                        }
                    } else {
                        state = EngineState.UNAVAILABLE
                        watchdogJob?.cancel()
                        val pending = pendingRequest
                        pendingRequest = null
                        if (pending != null && pending.seq == playSeq.get()) {
                            nextNetworkPlay = pending
                        }
                    }
                }
            } else {
                Log.w(TAG, "TTS init failed (status=$status) for engine=${enginePackage ?: "default"}")
                runCatching { instance?.shutdown() }
                val nextEngine = popNextCandidateEngineLocked()
                if (nextEngine != null) {
                    initEngineLocked(app, nextEngine)
                } else {
                    state = EngineState.UNAVAILABLE
                    watchdogJob?.cancel()
                    val pending = pendingRequest
                    pendingRequest = null
                    if (pending != null && pending.seq == playSeq.get()) {
                        nextNetworkPlay = pending
                    }
                }
            }
        }

        nextLocalPlay?.let { (engine, req) ->
            speakViaLocalTts(app, engine, req)
        }
        nextNetworkPlay?.let { req ->
            launchNetworkFallback(app, req)
        }
    }

    private fun collectFallbackEnginesLocked(instance: TextToSpeech) {
        val installed = runCatching { instance.engines }.getOrNull().orEmpty()
        val sorted = installed
            .mapNotNull { it.name?.takeIf(String::isNotBlank) }
            .distinct()
            .sortedByDescending { enginePriorityScore(it) }
        for (pkg in sorted) {
            if (pkg !in attemptedEngines && pkg !in candidateEngines) {
                candidateEngines.addLast(pkg)
            }
        }
    }

    private fun popNextCandidateEngineLocked(): String? {
        while (candidateEngines.isNotEmpty()) {
            val next = candidateEngines.removeFirst()
            if (next !in attemptedEngines) return next
        }
        return null
    }

    private fun enginePriorityScore(pkg: String): Int = when {
        pkg.contains("com.google.android.tts", ignoreCase = true) -> 100
        pkg.contains("samsung", ignoreCase = true) -> 80
        pkg.contains("kddilabs", ignoreCase = true) || pkg.contains("n2tts", ignoreCase = true) -> 75
        pkg.contains("iflytek", ignoreCase = true) -> 60
        else -> 10
    }

    private fun isPreferredJapaneseEngine(pkg: String): Boolean =
        enginePriorityScore(pkg) >= 75

    private fun configureLanguage(instance: TextToSpeech, lang: TtsLang): Boolean {
        val locales = when (lang) {
            TtsLang.JA -> listOf(Locale.JAPAN, Locale.JAPANESE)
            TtsLang.ZH -> listOf(Locale.SIMPLIFIED_CHINESE, Locale.CHINESE)
        }
        var ok = false
        for (loc in locales) {
            val res = runCatching { instance.setLanguage(loc) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (res >= TextToSpeech.LANG_AVAILABLE) {
                ok = true
                break
            }
        }
        if (!ok) return false

        val voices = runCatching { instance.voices }.getOrNull().orEmpty()
        val matchingVoices = voices.filter { voice ->
            val vLang = voice.locale?.language.orEmpty()
            when (lang) {
                TtsLang.JA -> vLang.equals("ja", ignoreCase = true) || vLang.equals("jpn", ignoreCase = true)
                TtsLang.ZH -> vLang.equals("zh", ignoreCase = true) || vLang.equals("cmn", ignoreCase = true) || vLang.equals("zho", ignoreCase = true)
            }
        }
        val preferredCountry = if (lang == TtsLang.JA) "JP" else "CN"
        val bestVoice = matchingVoices.minByOrNull { voice ->
            val networkPenalty = if (voice.isNetworkConnectionRequired) 10 else 0
            val countryPenalty = if (voice.locale?.country.equals(preferredCountry, ignoreCase = true)) 0 else 2
            val qualityBonus = -voice.quality / 100
            networkPenalty + countryPenalty + qualityBonus
        }
        if (bestVoice != null) {
            runCatching { instance.voice = bestVoice }
        }
        return true
    }

    private fun configureJapaneseLanguage(instance: TextToSpeech): Boolean =
        configureLanguage(instance, TtsLang.JA)

    private fun hasExplicitJapaneseVoice(instance: TextToSpeech): Boolean {
        val voices = runCatching { instance.voices }.getOrNull() ?: return true
        if (voices.isEmpty()) return true
        return voices.any { voice ->
            val lang = voice.locale?.language.orEmpty()
            lang.equals("ja", ignoreCase = true) || lang.equals("jpn", ignoreCase = true)
        }
    }

    private fun attachUtteranceListener(app: Context, instance: TextToSpeech) {
        instance.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                startWatchdogJob?.cancel()
                startWatchdogJob = null
            }

            override fun onDone(utteranceId: String?) {
                startWatchdogJob?.cancel()
                startWatchdogJob = null
                val finished = if (utteranceId != null) {
                    synchronized(lock) { activeUtterances.remove(utteranceId) }
                } else null
                if (finished != null) {
                    clearStateIfSeqMatches(finished.seq)
                }
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                startWatchdogJob?.cancel()
                startWatchdogJob = null
                val stopped = if (utteranceId != null) {
                    synchronized(lock) { activeUtterances.remove(utteranceId) }
                } else null
                if (stopped != null) {
                    clearStateIfSeqMatches(stopped.seq)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                handleSynthesisError(app, utteranceId, -1)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                handleSynthesisError(app, utteranceId, errorCode)
            }
        })
    }

    private fun handleSynthesisError(app: Context, utteranceId: String?, errorCode: Int) {
        Log.w(TAG, "Local TTS synthesis failed (utterance=$utteranceId, code=$errorCode), switching to fallback")
        val req = synchronized(lock) {
            utteranceId?.let { activeUtterances.remove(it) }
        } ?: return
        if (req.seq != playSeq.get()) return
        // 如果本机引擎报错（常见于未下载语音包 ERROR_NOT_INSTALLED_YET = -8），后续直接走在线兜底避免每次失败重试
        if (errorCode == TextToSpeech.ERROR_NOT_INSTALLED_YET || errorCode == TextToSpeech.ERROR_SYNTHESIS) {
            synchronized(lock) {
                state = EngineState.UNAVAILABLE
            }
        }
        launchNetworkFallback(app, req)
    }

    private fun speakViaLocalTts(app: Context, engine: TextToSpeech, req: SpeakRequest) {
        if (req.seq != playSeq.get()) return
        if (!configureLanguage(engine, req.lang)) {
            launchNetworkFallback(app, req)
            return
        }
        val utteranceId = "yorozuya_${req.lang.code}_${req.seq}"
        synchronized(lock) {
            activeUtterances[utteranceId] = req
        }
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        val result = runCatching {
            engine.setAudioAttributes(speechAudioAttributes)
            engine.setPitch(1.0f)
            engine.setSpeechRate(if (req.slow) SLOW_RATE else NORMAL_RATE)
            engine.speak(req.text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        }.getOrDefault(TextToSpeech.ERROR)

        if (result == TextToSpeech.ERROR) {
            Log.w(TAG, "Local tts.speak() returned ERROR, switching to network fallback")
            synchronized(lock) {
                activeUtterances.remove(utteranceId)
                if (req.lang == TtsLang.JA) {
                    state = EngineState.UNAVAILABLE
                }
            }
            launchNetworkFallback(app, req)
        } else {
            // 防国产引擎谎报 SUCCESS 却静默无输出：若 1.6s 内仍未回调 onStart，自动切到在线兜底
            startWatchdogJob?.cancel()
            startWatchdogJob = scope.launch {
                delay(START_WATCHDOG_MS)
                val stillWaiting = synchronized(lock) {
                    activeUtterances.containsKey(utteranceId) && playSeq.get() == req.seq
                }
                if (stillWaiting) {
                    Log.w(TAG, "Local TTS did not trigger onStart within ${START_WATCHDOG_MS}ms, switching to fallback")
                    synchronized(lock) { activeUtterances.remove(utteranceId) }
                    runCatching { engine.stop() }
                    launchNetworkFallback(app, req)
                }
            }
        }
    }

    private fun launchNetworkFallback(app: Context, req: SpeakRequest) {
        fallbackJob?.cancel()
        fallbackJob = scope.launch {
            try {
                if (req.seq != playSeq.get()) return@launch
                val segments = splitJapaneseForTts(req.text)
                if (segments.isEmpty()) return@launch

                val cacheDir = File(app.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
                val files = ArrayList<File>(segments.size)
                for (segment in segments) {
                    if (req.seq != playSeq.get()) return@launch
                    val audioFile = fetchOrGetCachedAudio(cacheDir, segment, req.lang)
                    if (audioFile != null) {
                        files += audioFile
                    }
                }

                if (files.isEmpty()) {
                    if (req.seq == playSeq.get()) {
                        val langLabel = if (req.lang == TtsLang.ZH) "中文" else "日语"
                        showToastThrottled(
                            app,
                            "本机未安装${langLabel}语音包且当前无法联网播报，请在系统「文字转语音」设置中下载语音",
                        )
                    }
                    return@launch
                }

                for (file in files) {
                    if (req.seq != playSeq.get()) return@launch
                    val ok = playAudioFile(file, req.slow, req.seq)
                    if (!ok) break
                }
                trimCacheIfNeeded(cacheDir)
            } finally {
                clearStateIfSeqMatches(req.seq)
            }
        }
    }

    private suspend fun playAudioFile(file: File, slow: Boolean, seq: Long): Boolean =
        withContext(Dispatchers.Main) {
            if (seq != playSeq.get()) return@withContext false
            suspendCancellableCoroutine { cont ->
                releaseMediaPlayer()
                val player = MediaPlayer()
                synchronized(lock) { mediaPlayer = player }
                var finished = false
                fun finish(ok: Boolean) {
                    if (finished) return
                    finished = true
                    releaseMediaPlayer()
                    if (cont.isActive) cont.resume(ok)
                }

                cont.invokeOnCancellation {
                    releaseMediaPlayer()
                }

                try {
                    player.setAudioAttributes(speechAudioAttributes)
                    player.setDataSource(file.absolutePath)
                    player.setOnCompletionListener { finish(true) }
                    player.setOnErrorListener { _, what, extra ->
                        Log.w(TAG, "MediaPlayer error what=$what extra=$extra")
                        runCatching { file.delete() }
                        finish(false)
                        true
                    }
                    player.setOnPreparedListener { mp ->
                        if (seq != playSeq.get()) {
                            finish(false)
                            return@setOnPreparedListener
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            runCatching {
                                mp.playbackParams = mp.playbackParams.setSpeed(
                                    if (slow) SLOW_RATE else NORMAL_RATE,
                                )
                            }
                        }
                        runCatching { mp.start() }.onFailure { finish(false) }
                    }
                    player.prepareAsync()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to play cached Japanese TTS audio: ${e.message}")
                    finish(false)
                }
            }
        }

    private fun fetchOrGetCachedAudio(cacheDir: File, segment: String, lang: TtsLang = TtsLang.JA): File? {
        val key = sha256Hex("${lang.code}:$segment")
        val target = File(cacheDir, "$key.mp3")
        if (target.exists() && target.length() > 256L) {
            target.setLastModified(System.currentTimeMillis())
            return target
        }

        val encoded = runCatching { URLEncoder.encode(segment, "UTF-8") }.getOrNull() ?: return null
        val urls = buildList {
            // 首选：自然整句合成（支持日语敬语与简体中文）
            add("https://translate.googleapis.com/translate_tts?ie=UTF-8&client=tw-ob&tl=${lang.code}&q=$encoded")
            if (lang == TtsLang.JA) {
                // 备选：国内/日本直连词条发音（适合日语单词、假名与短语）
                val cleaned = sanitizeForShortDictVoice(segment)
                if (cleaned.isNotEmpty()) {
                    val encodedShort = runCatching { URLEncoder.encode(cleaned, "UTF-8") }.getOrNull()
                    if (!encodedShort.isNullOrBlank()) {
                        add("https://dict.youdao.com/dictvoice?le=jap&audio=$encodedShort")
                    }
                }
            }
        }

        for (endpoint in urls) {
            val bytes = downloadAudioBytes(endpoint)
            if (bytes != null && bytes.size > 256) {
                val tmp = File(cacheDir, "$key.tmp")
                runCatching {
                    tmp.writeBytes(bytes)
                    if (!tmp.renameTo(target)) {
                        target.writeBytes(bytes)
                        tmp.delete()
                    }
                }
                if (target.exists() && target.length() > 256L) return target
            }
        }
        return null
    }

    private fun downloadAudioBytes(endpoint: String): ByteArray? = runCatching {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 3000
            readTimeout = 6000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            setRequestProperty("Accept", "audio/mpeg, audio/*;q=0.9, */*;q=0.1")
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun trimCacheIfNeeded(cacheDir: File) {
        runCatching {
            val files = cacheDir.listFiles()?.filter { it.isFile } ?: return
            var total = files.sumOf { it.length() }
            if (total <= MAX_CACHE_BYTES) return
            for (f in files.sortedBy { it.lastModified() }) {
                if (total <= MAX_CACHE_BYTES * 3 / 4) break
                val len = f.length()
                if (f.delete()) total -= len
            }
        }
    }

    private fun warnIfMediaVolumeMuted(app: Context) {
        val audioManager = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val vol = runCatching { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(1)
        if (vol == 0) {
            showToastThrottled(app, "当前媒体音量为 0，请调大手机音量后再听朗读")
        }
    }

    private fun showToastThrottled(app: Context, message: String) {
        val now = System.currentTimeMillis()
        if (now - lastToastAtMs < 2200L) return
        lastToastAtMs = now
        mainHandler.post {
            Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    /**
     * 将长日文按句号、感叹号、问号或换行拆分为适合 TTS 接口的短句（单段不超过 maxChars 字符）。
     */
    internal fun splitJapaneseForTts(raw: String, maxChars: Int = 150): List<String> {
        val normalized = raw
            .replace("\r\n", "\n")
            .replace(Regex("[ \t]+"), " ")
            .trim()
        if (normalized.isEmpty()) return emptyList()
        if (normalized.length <= maxChars) return listOf(normalized)

        val result = ArrayList<String>()
        val current = StringBuilder()

        fun flushCurrent() {
            val s = current.toString().trim()
            if (s.isNotEmpty()) result += s
            current.clear()
        }

        val sentences = normalized.split(Regex("(?<=[。！？!?\\n])"))
        for (piece in sentences) {
            val trimmed = piece.trim()
            if (trimmed.isEmpty()) continue
            if (current.length + trimmed.length <= maxChars) {
                if (current.isNotEmpty()) current.append(' ')
                current.append(trimmed)
            } else {
                flushCurrent()
                if (trimmed.length <= maxChars) {
                    current.append(trimmed)
                } else {
                    // 超长无标点段落按顿号/逗号或定长兜底切片
                    var offset = 0
                    while (offset < trimmed.length) {
                        val end = (offset + maxChars).coerceAtMost(trimmed.length)
                        val chunk = trimmed.substring(offset, end).trim()
                        if (chunk.isNotEmpty()) result += chunk
                        offset = end
                    }
                }
            }
        }
        flushCurrent()
        return result
    }

    /**
     * 清洗短词条发音接口不接受的全角标点，仅用于有道 dictvoice 备选兜底。
     */
    internal fun sanitizeForShortDictVoice(segment: String): String {
        val cleaned = segment
            .replace(Regex("[。、・！？!?「」『』（）()\\[\\]【】\\n\\r]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.length <= 24) cleaned else ""
    }
}
