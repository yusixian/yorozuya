package dev.yorozuya.app.tools.audio

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dev.yorozuya.app.AppForegroundTracker
import dev.yorozuya.app.MainActivity
import dev.yorozuya.app.YorozuyaApplication
import dev.yorozuya.app.core.data.prefs.LiveTranslateMode
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.ChunkStatus
import dev.yorozuya.app.core.model.MediaItem
import dev.yorozuya.app.core.model.MediaKind
import dev.yorozuya.app.core.model.RecordMark
import dev.yorozuya.app.core.model.RecordStatus
import dev.yorozuya.app.core.model.RecordToolType
import dev.yorozuya.app.core.speech.LiveAsrCallbacks
import dev.yorozuya.app.core.speech.LiveAsrSession
import dev.yorozuya.app.core.speech.LiveSubtitleTranslator
import dev.yorozuya.app.core.speech.LiveTranslationStage
import dev.yorozuya.app.core.speech.LocalSpeechRecognizerFactory
import dev.yorozuya.app.core.speech.SpeechModelCatalog
import dev.yorozuya.app.core.speech.SpeechModelSpec
import dev.yorozuya.app.core.util.CrashDiagnostics
import dev.yorozuya.app.core.util.HashUtil
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.ln

enum class RecordingPhase {
    IDLE,
    RECORDING,
    PAUSED,
}

data class LastSavedRecordingSummary(
    val recordId: String,
    val title: String,
    val promptPresetId: String,
    val durationMs: Long,
    val savedChunkCount: Int,
    val subtitleCount: Int,
    val markCount: Int,
)

enum class SubtitleTranslateStatus {
    TRANSLATING,
    OFFLINE_READY,
    AI_REFINING,
    DONE,
    RAW_ONLY,
}

data class LiveSubtitleLine(
    val id: String,
    val offsetMs: Long,
    val sourceText: String,
    val translatedText: String = "",
    val status: SubtitleTranslateStatus = SubtitleTranslateStatus.RAW_ONLY,
)

data class RecordingUiState(
    val phase: RecordingPhase = RecordingPhase.IDLE,
    val recordId: String? = null,
    val title: String = "",
    val promptPresetId: String = "general-long-audio",
    val elapsedMs: Long = 0L,
    val currentChunkElapsedMs: Long = 0L,
    val savedChunkCount: Int = 0,
    val amplitudeLevel: Float = 0f,
    val marks: List<RecordMark> = emptyList(),
    val errorMessage: String? = null,
    val liveSubtitlesActive: Boolean = false,
    val liveAsrPaused: Boolean = false,
    val activeAsrModelTitle: String? = null,
    val liveTranslateEnabled: Boolean = true,
    val liveTranslateMode: LiveTranslateMode = LiveTranslateMode.OFFLINE_FIRST_THEN_AI,
    val partialTranscript: String = "",
    val partialTranslatedText: String = "",
    val subtitles: List<LiveSubtitleLine> = emptyList(),
    val liveSubtitleNotice: String? = null,
    val lastSavedRecording: LastSavedRecordingSummary? = null,
)

/**
 * 后台长时稳录与实时双语字幕前台服务：
 * - 无本地语音模型或关闭实时字幕时：使用稳定 MediaRecorder (44.1kHz AAC-LC M4A) 4 分钟自动切片
 * - 开启实时字幕且已下载离线语音模型时：使用 AudioRecord (16kHz PCM) 双路并行：
 *   1) PcmAacChunkWriter 硬件编码 M4A 4 分钟切片安全落盘
 *   2) sherpa-onnx 端侧实时语音识别 + BYOK 句级流式中文翻译
 */
class AudioRecordingService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recorderMutex = Mutex()
    private val pcmWriterMutex = Mutex()

    // MediaRecorder 经典稳录路径
    private var recorder: MediaRecorder? = null
    private var currentChunkFile: File? = null

    // AudioRecord + PcmAudioChunkWriter + sherpa-onnx 实时字幕双路管线
    private var usingLivePcmMode: Boolean = false
    private var audioRecord: AudioRecord? = null
    private var pcmChunkWriter: PcmAudioChunkWriter? = null
    private var liveAsrSession: LiveAsrSession? = null
    private var pcmCaptureJob: Job? = null
    private var asrWorkerJob: Job? = null
    private var partialTranslateJob: Job? = null
    private var asrChannel: Channel<Pair<FloatArray, Long>>? = null
    private val partialInputFlow = MutableStateFlow<Pair<String, String?>>("" to null)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val partialTranslateDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val isPausedAtomic = AtomicBoolean(false)
    @Volatile
    private var latestPcmAmplitude: Float = 0.05f
    @Volatile
    private var liveTranslateEnabledRuntime: Boolean = true
    @Volatile
    private var liveTranslateModeRuntime: LiveTranslateMode = LiveTranslateMode.OFFLINE_FIRST_THEN_AI
    @Volatile
    private var liveAsrPausedRuntime: Boolean = false

    private var currentChunkIndex: Int = 0
    private var currentChunkElapsedMs: Long = 0L
    private var currentChunkStartOffsetMs: Long = 0L
    private var tickerJob: Job? = null
    private var foregroundObserverJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    @SuppressLint("WakelockTimeout")
    private fun acquireWakeLock() {
        runCatching {
            val existing = wakeLock
            if (existing?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "yorozuya:audio_recording")
            lock.setReferenceCounted(false)
            lock.acquire(WAKE_LOCK_MAX_MS)
            wakeLock = lock
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        wakeLock = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                val presetId = intent.getStringExtra(EXTRA_PRESET_ID) ?: "general-long-audio"
                startRecordingSession(title, presetId)
            }
            ACTION_PAUSE -> pauseRecording()
            ACTION_RESUME -> resumeRecording()
            ACTION_MARK -> addMark(intent.getStringExtra(EXTRA_MARK_LABEL))
            ACTION_UPDATE_MARK_LABEL -> {
                val markId = intent.getStringExtra(EXTRA_MARK_ID).orEmpty()
                val label = intent.getStringExtra(EXTRA_MARK_LABEL).orEmpty()
                if (markId.isNotBlank() && label.isNotBlank()) {
                    updateMarkLabel(markId, label)
                }
            }
            ACTION_UPDATE_TITLE -> {
                updateTitleRuntime(intent.getStringExtra(EXTRA_TITLE).orEmpty())
            }
            ACTION_UPDATE_PRESET -> {
                val presetId = intent.getStringExtra(EXTRA_PRESET_ID).orEmpty()
                if (presetId.isNotBlank()) updatePresetRuntime(presetId)
            }
            ACTION_UPDATE_LIVE_CONFIG -> {
                val transEnabled = if (intent.hasExtra(EXTRA_LIVE_TRANSLATE_ENABLED)) {
                    intent.getBooleanExtra(EXTRA_LIVE_TRANSLATE_ENABLED, liveTranslateEnabledRuntime)
                } else {
                    null
                }
                val transModeRaw = intent.getStringExtra(EXTRA_LIVE_TRANSLATE_MODE)
                val transMode = transModeRaw?.let { raw ->
                    LiveTranslateMode.entries.firstOrNull { it.name == raw }
                }
                val asrPaused = if (intent.hasExtra(EXTRA_LIVE_ASR_PAUSED)) {
                    intent.getBooleanExtra(EXTRA_LIVE_ASR_PAUSED, liveAsrPausedRuntime)
                } else {
                    null
                }
                updateLiveConfigRuntime(transEnabled, transMode, asrPaused)
            }
            ACTION_STOP -> stopRecordingSession()
            ACTION_REFRESH_NOTIFICATION -> updateNotificationFromState()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        foregroundObserverJob?.cancel()
        pcmCaptureJob?.cancel()
        asrWorkerJob?.cancel()
        partialTranslateJob?.cancel()
        asrChannel?.close()
        releaseRecorderUnsafe()
        releaseAudioRecordUnsafe()
        pcmChunkWriter?.finishAndClose()
        pcmChunkWriter = null
        liveAsrSession?.release()
        liveAsrSession = null
        releaseWakeLock()
        RecordingFloatingIsland.stopObserving()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startRecordingSession(rawTitle: String, presetId: String) {
        if (_state.value.phase == RecordingPhase.RECORDING || _state.value.phase == RecordingPhase.PAUSED) {
            return
        }
        ensureNotificationChannel()
        val recordId = UuidV7.generate()
        val now = TimeUtil.nowIsoUtc()
        val title = rawTitle.trim().ifBlank { "长录音 ${TimeUtil.formatLocalShortTime(now)}" }

        val container = (application as YorozuyaApplication).container
        val record = CaptureRecord(
            id = recordId,
            toolType = RecordToolType.AUDIO,
            title = title,
            status = RecordStatus.RECORDING,
            promptPresetId = presetId,
            tags = listOf("录音"),
            createdAt = now,
            updatedAt = now,
        )

        currentChunkIndex = 0
        currentChunkElapsedMs = 0L
        currentChunkStartOffsetMs = 0L
        isPausedAtomic.set(false)
        latestPcmAmplitude = 0.05f
        usingLivePcmMode = false
        liveAsrPausedRuntime = false

        _state.value = RecordingUiState(
            phase = RecordingPhase.RECORDING,
            recordId = recordId,
            title = title,
            promptPresetId = presetId,
            elapsedMs = 0L,
            currentChunkElapsedMs = 0L,
            savedChunkCount = 0,
            amplitudeLevel = 0f,
            marks = emptyList(),
            errorMessage = null,
            liveSubtitlesActive = false,
            liveAsrPaused = false,
            activeAsrModelTitle = null,
            liveTranslateEnabled = true,
            liveTranslateMode = LiveTranslateMode.OFFLINE_FIRST_THEN_AI,
            partialTranscript = "",
            partialTranslatedText = "",
            subtitles = emptyList(),
            liveSubtitleNotice = null,
            lastSavedRecording = null,
        )

        val notification = buildNotification(_state.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        acquireWakeLock()
        RecordingFloatingIsland.startObserving(applicationContext)
        startForegroundObserver()

        serviceScope.launch {
            container.repository.saveRecord(record)

            val prefs = container.userPreferences.preferencesFlow.first()
            liveTranslateEnabledRuntime = prefs.liveTranslateEnabled
            liveTranslateModeRuntime = prefs.liveTranslateMode
            val asrSpec = if (prefs.liveSubtitlesEnabled) resolveActiveAsrSpec(prefs.activeAsrModelId) else null

            var liveInitNotice: String? = null
            if (asrSpec != null) {
                val liveErr = startLivePcmPipeline(
                    recordId = recordId,
                    spec = asrSpec,
                    translateEnabled = prefs.liveTranslateEnabled,
                    translateMode = prefs.liveTranslateMode,
                )
                if (liveErr == null) {
                    usingLivePcmMode = true
                    val offlineNotice = if (
                        prefs.liveTranslateEnabled &&
                        prefs.liveTranslateMode == LiveTranslateMode.OFFLINE_ONLY &&
                        !container.localTranslateEngine.packStatus.value.isJaZhReady()
                    ) {
                        "离线翻译语言包未下载，当前仅显示原文（可在设置 → 离线语音字幕一键下载）"
                    } else {
                        null
                    }
                    _state.update {
                        it.copy(
                            liveSubtitlesActive = true,
                            liveAsrPaused = false,
                            activeAsrModelTitle = asrSpec.title,
                            liveTranslateEnabled = prefs.liveTranslateEnabled,
                            liveTranslateMode = prefs.liveTranslateMode,
                            liveSubtitleNotice = offlineNotice,
                        )
                    }
                    updateNotificationFromState()
                    startTickerLoop()
                    return@launch
                } else {
                    liveInitNotice = "实时字幕暂不可用，已切换普通录音"
                }
            }

            // 标准稳录路径（MediaRecorder）
            val startError = recorderMutex.withLock {
                startNewChunkRecorderUnsafe(recordId, currentChunkIndex)
            }
            if (startError != null) {
                container.repository.updateRecordStatus(recordId, RecordStatus.ERROR)
                _state.update {
                    it.copy(
                        phase = RecordingPhase.IDLE,
                        amplitudeLevel = 0f,
                        errorMessage = "麦克风启动失败：$startError",
                    )
                }
                releaseWakeLock()
                RecordingFloatingIsland.stopObserving()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return@launch
            }
            if (liveInitNotice != null) {
                _state.update { it.copy(liveSubtitleNotice = liveInitNotice) }
            }
            startTickerLoop()
        }
    }

    private fun resolveActiveAsrSpec(preferredId: String): SpeechModelSpec? {
        val manager = (application as YorozuyaApplication).container.speechModelManager
        if (preferredId.isNotBlank() && manager.isInstalled(preferredId)) {
            SpeechModelCatalog.findById(preferredId)?.let { return it }
        }
        return SpeechModelCatalog.selectableAsrModels.firstOrNull { manager.isInstalled(it.id) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun startLivePcmPipeline(
        recordId: String,
        spec: SpeechModelSpec,
        translateEnabled: Boolean,
        translateMode: LiveTranslateMode,
    ): String? {
        val container = (application as YorozuyaApplication).container
        val modelDir = container.speechModelManager.modelDir(spec.id)
        val vadPath = if (spec.requiresVad) {
            container.speechModelManager.ensureVadInstalled()
        } else {
            null
        }
        if (translateEnabled && translateMode != LiveTranslateMode.AI_ONLY) {
            runCatching { container.localTranslateEngine.refreshDownloadedModels() }
        }
        CrashDiagnostics.breadcrumb("live_init: model=${spec.id} kind=${spec.kind} vad=${vadPath != null} tMode=$translateMode")

        val session = runCatching {
            LocalSpeechRecognizerFactory.createSession(
                spec = spec,
                modelDir = modelDir,
                vadModelPath = vadPath,
                callbacks = object : LiveAsrCallbacks {
                    override fun onPartial(text: String, detectedLang: String?) {
                        _state.update {
                            it.copy(
                                partialTranscript = text,
                                partialTranslatedText = if (text.isBlank()) "" else it.partialTranslatedText,
                            )
                        }
                        if (liveTranslateEnabledRuntime && liveTranslateModeRuntime != LiveTranslateMode.AI_ONLY) {
                            partialInputFlow.value = text to detectedLang
                        }
                    }

                    override fun onFinal(text: String, offsetMs: Long, detectedLang: String?) {
                        CrashDiagnostics.breadcrumb("live_final: len=${text.length} lang=$detectedLang")
                        partialInputFlow.value = "" to null
                        _state.update { it.copy(partialTranscript = "", partialTranslatedText = "") }
                        handleFinalizedSubtitle(
                            text = text,
                            offsetMs = offsetMs,
                            translateEnabled = liveTranslateEnabledRuntime,
                            translateMode = liveTranslateModeRuntime,
                            detectedLang = detectedLang,
                        )
                    }
                },
            )
        }.getOrElse {
            CrashDiagnostics.breadcrumb("live_init_session_err: ${it.message}")
            return it.message ?: "离线语音模型加载失败"
        }
        CrashDiagnostics.breadcrumb("live_session_ready")

        val minBuf = AudioRecord.getMinBufferSize(
            PCM_SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(PCM_FRAME_SAMPLES * 4)

        val ar = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                PCM_SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2,
            )
        }.getOrElse {
            session.release()
            CrashDiagnostics.breadcrumb("live_audiorecord_err: ${it.message}")
            return it.message ?: "AudioRecord 初始化失败"
        }

        if (ar.state != AudioRecord.STATE_INITIALIZED) {
            ar.release()
            session.release()
            CrashDiagnostics.breadcrumb("live_audiorecord_uninit")
            return "AudioRecord 状态异常"
        }

        val recordDir = File(container.mediaRootDir, "records/$recordId").apply { mkdirs() }
        val writer = runCatching {
            PcmAacChunkWriter.createBestEffort(recordDir, currentChunkIndex, sampleRate = PCM_SAMPLE_RATE_HZ)
        }.getOrElse {
            ar.release()
            session.release()
            CrashDiagnostics.breadcrumb("live_writer_err: ${it.message}")
            return it.message ?: "音频写入器初始化失败"
        }
        CrashDiagnostics.breadcrumb("live_writer_ready: mime=${writer.mimeType}")

        val channel = Channel<Pair<FloatArray, Long>>(capacity = 64)
        liveAsrSession = session
        audioRecord = ar
        pcmChunkWriter = writer
        currentChunkFile = writer.outputFile
        asrChannel = channel

        asrWorkerJob = serviceScope.launch(Dispatchers.Default) {
            for ((samples, elapsedMs) in channel) {
                runCatching { session.feedSamples(samples, elapsedMs) }
            }
        }

        partialTranslateJob?.cancel()
        partialInputFlow.value = "" to null
        partialTranslateJob = serviceScope.launch(partialTranslateDispatcher) {
            var lastTranslatedSource = ""
            var lastTranslateAtMs = 0L
            partialInputFlow.collectLatest { (raw, detectedLang) ->
                if (!liveTranslateEnabledRuntime || liveTranslateModeRuntime == LiveTranslateMode.AI_ONLY) {
                    return@collectLatest
                }
                val cleaned = raw.trim()
                if (cleaned.isEmpty()) {
                    lastTranslatedSource = ""
                    _state.update { it.copy(partialTranslatedText = "") }
                    return@collectLatest
                }
                if (cleaned.length < LiveSubtitleTranslator.MIN_PARTIAL_TRANSLATE_CHARS) {
                    return@collectLatest
                }
                if (cleaned == lastTranslatedSource) return@collectLatest
                if (
                    lastTranslatedSource.isNotEmpty() &&
                    abs(cleaned.length - lastTranslatedSource.length) < PARTIAL_MIN_CHAR_DELTA &&
                    cleaned.startsWith(lastTranslatedSource.take(LiveSubtitleTranslator.MIN_PARTIAL_TRANSLATE_CHARS))
                ) {
                    return@collectLatest
                }

                val elapsedSinceLast = System.currentTimeMillis() - lastTranslateAtMs
                val waitMs = PARTIAL_TRANSLATE_MIN_INTERVAL_MS - elapsedSinceLast
                if (waitMs > 0L) delay(waitMs)

                val previewZh = runCatching {
                    container.liveSubtitleTranslator.translatePartialOffline(cleaned, detectedLang)
                }.getOrNull()

                lastTranslatedSource = cleaned
                lastTranslateAtMs = System.currentTimeMillis()

                if (!previewZh.isNullOrBlank() && _state.value.partialTranscript.trim() == cleaned) {
                    _state.update { it.copy(partialTranslatedText = previewZh) }
                }
            }
        }

        ar.startRecording()
        pcmCaptureJob = serviceScope.launch(Dispatchers.IO) {
            val shortBuf = ShortArray(PCM_FRAME_SAMPLES)
            while (isActive) {
                val read = runCatching { ar.read(shortBuf, 0, shortBuf.size) }.getOrDefault(-1)
                if (read <= 0) {
                    if (read < 0) break
                    continue
                }
                if (isPausedAtomic.get()) {
                    latestPcmAmplitude = 0.05f
                    continue
                }

                var peak = 0
                val floats = FloatArray(read)
                for (i in 0 until read) {
                    val s = shortBuf[i]
                    val a = abs(s.toInt())
                    if (a > peak) peak = a
                    floats[i] = s / 32768.0f
                }
                latestPcmAmplitude = normalizeAmplitude(peak)

                pcmWriterMutex.withLock {
                    runCatching { pcmChunkWriter?.writePcm(shortBuf, read) }
                }
                if (!liveAsrPausedRuntime) {
                    channel.trySend(floats to _state.value.elapsedMs)
                }
            }
        }

        return null
    }

    private fun handleFinalizedSubtitle(
        text: String,
        offsetMs: Long,
        translateEnabled: Boolean,
        translateMode: LiveTranslateMode,
        detectedLang: String?,
    ) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return

        val lineId = UuidV7.generate()
        val initialStatus = if (translateEnabled) {
            SubtitleTranslateStatus.TRANSLATING
        } else {
            SubtitleTranslateStatus.RAW_ONLY
        }
        val newLine = LiveSubtitleLine(
            id = lineId,
            offsetMs = offsetMs,
            sourceText = cleaned,
            translatedText = "",
            status = initialStatus,
        )
        val contextPairs = _state.value.subtitles.takeLast(3).map { it.sourceText to it.translatedText }
        _state.update { it.copy(subtitles = it.subtitles + newLine) }

        if (!translateEnabled) return

        val container = (application as YorozuyaApplication).container
        serviceScope.launch(Dispatchers.IO) {
            val result = container.liveSubtitleTranslator.translateSentence(
                sourceText = cleaned,
                recentContext = contextPairs,
                mode = translateMode,
                sourceLangHint = detectedLang,
                onUpdate = { update ->
                    updateSubtitleLine(lineId) { line ->
                        when (update.stage) {
                            LiveTranslationStage.OFFLINE_READY -> line.copy(
                                translatedText = update.text.ifBlank { line.translatedText },
                                status = if (update.text.isNotBlank()) {
                                    SubtitleTranslateStatus.OFFLINE_READY
                                } else {
                                    SubtitleTranslateStatus.RAW_ONLY
                                },
                            )
                            LiveTranslationStage.AI_STREAMING -> line.copy(
                                translatedText = update.text.ifBlank { line.translatedText },
                                status = SubtitleTranslateStatus.AI_REFINING,
                            )
                            LiveTranslationStage.AI_DONE -> line.copy(
                                translatedText = update.text.ifBlank { line.translatedText },
                                status = if (update.text.isNotBlank()) {
                                    SubtitleTranslateStatus.DONE
                                } else {
                                    SubtitleTranslateStatus.RAW_ONLY
                                },
                            )
                            LiveTranslationStage.SKIPPED_SAME_LANGUAGE -> line.copy(
                                status = SubtitleTranslateStatus.RAW_ONLY,
                            )
                        }
                    }
                },
            )
            result.fold(
                onSuccess = { finalUpdate ->
                    updateSubtitleLine(lineId) { line ->
                        val nextText = finalUpdate.text.ifBlank { line.translatedText }
                        val nextStatus = when (finalUpdate.stage) {
                            LiveTranslationStage.OFFLINE_READY ->
                                if (nextText.isNotBlank()) SubtitleTranslateStatus.OFFLINE_READY else SubtitleTranslateStatus.RAW_ONLY
                            LiveTranslationStage.AI_DONE ->
                                if (nextText.isNotBlank()) SubtitleTranslateStatus.DONE else SubtitleTranslateStatus.RAW_ONLY
                            LiveTranslationStage.AI_STREAMING ->
                                if (nextText.isNotBlank()) SubtitleTranslateStatus.DONE else SubtitleTranslateStatus.RAW_ONLY
                            LiveTranslationStage.SKIPPED_SAME_LANGUAGE -> SubtitleTranslateStatus.RAW_ONLY
                        }
                        line.copy(translatedText = nextText, status = nextStatus)
                    }
                },
                onFailure = {
                    updateSubtitleLine(lineId) { line ->
                        if (line.translatedText.isNotBlank()) {
                            line.copy(status = SubtitleTranslateStatus.OFFLINE_READY)
                        } else {
                            line.copy(status = SubtitleTranslateStatus.RAW_ONLY)
                        }
                    }
                },
            )
        }
    }

    private fun updateSubtitleLine(lineId: String, transform: (LiveSubtitleLine) -> LiveSubtitleLine) {
        _state.update { state ->
            state.copy(
                subtitles = state.subtitles.map { if (it.id == lineId) transform(it) else it },
            )
        }
    }

    private fun startForegroundObserver() {
        foregroundObserverJob?.cancel()
        foregroundObserverJob = serviceScope.launch {
            AppForegroundTracker.isInForeground.collect { inForeground ->
                if (!inForeground) {
                    // 切后台瞬间立即刷新实况岛/通知，避免出现旧时间戳
                    updateNotificationFromState()
                }
            }
        }
    }

    private fun startTickerLoop() {
        tickerJob?.cancel()
        tickerJob = serviceScope.launch {
            var tickCount = 0
            while (isActive) {
                delay(250L)
                val current = _state.value
                if (current.phase == RecordingPhase.RECORDING) {
                    val level = if (usingLivePcmMode) {
                        latestPcmAmplitude
                    } else {
                        val amp = recorderMutex.withLock {
                            runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
                        }
                        normalizeAmplitude(amp)
                    }
                    tickCount += 1

                    if (tickCount % 4 == 0) {
                        val nextElapsed = current.elapsedMs + 1000L
                        currentChunkElapsedMs += 1000L
                        _state.update {
                            it.copy(
                                elapsedMs = nextElapsed,
                                currentChunkElapsedMs = currentChunkElapsedMs,
                                amplitudeLevel = level,
                            )
                        }
                        // 切后台或锁屏时以 1Hz 静默同步实况通知与切片进度条，确保超级岛/Android 16 岛实时走字；
                        // 前台时每 15 秒低频同步，降低系统开销。
                        val inBackground = !AppForegroundTracker.isInForeground.value
                        if (inBackground || (nextElapsed / 1000L) % 15L == 0L) {
                            updateNotificationFromState()
                        }

                        if (currentChunkElapsedMs >= CHUNK_ROTATE_INTERVAL_MS) {
                            rotateChunk(current.recordId ?: continue)
                        }
                    } else {
                        _state.update { it.copy(amplitudeLevel = level) }
                    }
                } else {
                    _state.update { it.copy(amplitudeLevel = 0f) }
                }
            }
        }
    }

    private suspend fun rotateChunk(recordId: String) {
        val chunkEndOffsetMs = _state.value.elapsedMs
        val transcriptForChunk = buildChunkTranscript(currentChunkStartOffsetMs, chunkEndOffsetMs)

        if (usingLivePcmMode) {
            val container = (application as YorozuyaApplication).container
            val recordDir = File(container.mediaRootDir, "records/$recordId").apply { mkdirs() }
            val (finishedFile, finishedMime, finishedIdx, finishedDuration) = pcmWriterMutex.withLock {
                val oldWriter = pcmChunkWriter
                val file = oldWriter?.outputFile
                val mime = oldWriter?.mimeType ?: "audio/mp4"
                val idx = currentChunkIndex
                val dur = currentChunkElapsedMs
                oldWriter?.finishAndClose()

                currentChunkIndex += 1
                currentChunkElapsedMs = 0L
                currentChunkStartOffsetMs = chunkEndOffsetMs
                val nextWriter = runCatching {
                    PcmAacChunkWriter.createBestEffort(recordDir, currentChunkIndex, sampleRate = PCM_SAMPLE_RATE_HZ)
                }.getOrNull()
                currentChunkFile = nextWriter?.outputFile
                pcmChunkWriter = nextWriter
                Quad(file, mime, idx, dur)
            }
            if (finishedFile != null && finishedFile.exists() && finishedFile.length() > 0L) {
                persistChunk(recordId, finishedFile, finishedMime, finishedIdx, finishedDuration, transcriptForChunk)
            }
            _state.update { it.copy(currentChunkElapsedMs = 0L) }
            updateNotificationFromState()
            return
        }

        val (finishedFile, finishedIdx, finishedDuration) = recorderMutex.withLock {
            val file = currentChunkFile
            val idx = currentChunkIndex
            val dur = currentChunkElapsedMs
            releaseRecorderUnsafe()
            Triple(file, idx, dur)
        }

        if (finishedFile != null && finishedFile.exists() && finishedFile.length() > 0L) {
            persistChunk(recordId, finishedFile, "audio/mp4", finishedIdx, finishedDuration, transcriptForChunk)
        }

        recorderMutex.withLock {
            currentChunkIndex += 1
            currentChunkElapsedMs = 0L
            currentChunkStartOffsetMs = chunkEndOffsetMs
            startNewChunkRecorderUnsafe(recordId, currentChunkIndex)
        }
        _state.update { it.copy(currentChunkElapsedMs = 0L) }
        updateNotificationFromState()
    }

    private fun pauseRecording() {
        if (_state.value.phase != RecordingPhase.RECORDING) return
        serviceScope.launch {
            if (usingLivePcmMode) {
                isPausedAtomic.set(true)
            } else {
                recorderMutex.withLock { runCatching { recorder?.pause() } }
            }
            releaseWakeLock()
            _state.update { it.copy(phase = RecordingPhase.PAUSED, amplitudeLevel = 0f) }
            updateNotificationFromState()
        }
    }

    private fun resumeRecording() {
        if (_state.value.phase != RecordingPhase.PAUSED) return
        serviceScope.launch {
            if (usingLivePcmMode) {
                isPausedAtomic.set(false)
            } else {
                recorderMutex.withLock { runCatching { recorder?.resume() } }
            }
            acquireWakeLock()
            _state.update { it.copy(phase = RecordingPhase.RECORDING) }
            updateNotificationFromState()
        }
    }

    private fun addMark(label: String?) {
        val current = _state.value
        val recordId = current.recordId ?: return
        if (current.phase != RecordingPhase.RECORDING && current.phase != RecordingPhase.PAUSED) return

        val fallbackFromSubtitle = current.subtitles.lastOrNull()?.let { line ->
            (line.translatedText.ifBlank { line.sourceText }).take(28)
        }
        val finalLabel = label?.trim()?.takeIf { it.isNotBlank() }
            ?: fallbackFromSubtitle
            ?: "重点 #${current.marks.size + 1}"

        val mark = RecordMark(
            id = UuidV7.generate(),
            offsetMs = current.elapsedMs,
            label = finalLabel,
            createdAt = TimeUtil.nowIsoUtc(),
        )
        _state.update { it.copy(marks = it.marks + mark) }
        updateNotificationFromState()
        val container = (application as YorozuyaApplication).container
        serviceScope.launch {
            container.repository.addMark(recordId, mark)
        }
    }

    private fun updateMarkLabel(markId: String, rawLabel: String) {
        val current = _state.value
        val recordId = current.recordId ?: return
        val cleaned = rawLabel.trim()
        if (cleaned.isEmpty()) return
        val existing = current.marks.firstOrNull { it.id == markId } ?: return
        val updated = existing.copy(label = cleaned)
        _state.update { state ->
            state.copy(marks = state.marks.map { if (it.id == markId) updated else it })
        }
        val container = (application as YorozuyaApplication).container
        serviceScope.launch {
            container.repository.addMark(recordId, updated)
        }
    }

    private fun updateTitleRuntime(rawTitle: String) {
        val current = _state.value
        val recordId = current.recordId ?: return
        if (current.phase != RecordingPhase.RECORDING && current.phase != RecordingPhase.PAUSED) return
        val nextTitle = rawTitle.trim()
        if (nextTitle.isEmpty() || nextTitle == current.title) return
        _state.update { it.copy(title = nextTitle) }
        updateNotificationFromState()
        val container = (application as YorozuyaApplication).container
        serviceScope.launch {
            container.repository.updateRecordTitle(recordId, nextTitle)
        }
    }

    private fun updatePresetRuntime(presetId: String) {
        val current = _state.value
        val recordId = current.recordId ?: return
        if (current.phase != RecordingPhase.RECORDING && current.phase != RecordingPhase.PAUSED) return
        if (presetId == current.promptPresetId) return
        _state.update { it.copy(promptPresetId = presetId) }
        val container = (application as YorozuyaApplication).container
        serviceScope.launch {
            container.repository.updateRecordPromptPreset(recordId, presetId)
        }
    }

    private fun updateLiveConfigRuntime(
        translateEnabled: Boolean?,
        translateMode: LiveTranslateMode?,
        asrPaused: Boolean?,
    ) {
        val current = _state.value
        if (current.phase != RecordingPhase.RECORDING && current.phase != RecordingPhase.PAUSED) return
        val nextTranslateEnabled = translateEnabled ?: liveTranslateEnabledRuntime
        val nextTranslateMode = translateMode ?: liveTranslateModeRuntime
        val nextAsrPaused = asrPaused ?: liveAsrPausedRuntime

        liveTranslateEnabledRuntime = nextTranslateEnabled
        liveTranslateModeRuntime = nextTranslateMode
        liveAsrPausedRuntime = nextAsrPaused

        val container = (application as YorozuyaApplication).container
        if (nextTranslateEnabled && nextTranslateMode != LiveTranslateMode.AI_ONLY) {
            serviceScope.launch(Dispatchers.IO) {
                runCatching { container.localTranslateEngine.refreshDownloadedModels() }
            }
        }
        val offlineNotice = if (
            current.liveSubtitlesActive &&
            !nextAsrPaused &&
            nextTranslateEnabled &&
            nextTranslateMode == LiveTranslateMode.OFFLINE_ONLY &&
            !container.localTranslateEngine.packStatus.value.isJaZhReady()
        ) {
            "离线翻译语言包未下载，当前仅显示原文（可在设置 → 离线语音字幕一键下载）"
        } else {
            null
        }
        _state.update {
            it.copy(
                liveTranslateEnabled = nextTranslateEnabled,
                liveTranslateMode = nextTranslateMode,
                liveAsrPaused = nextAsrPaused,
                partialTranscript = if (nextAsrPaused) "" else it.partialTranscript,
                partialTranslatedText = if (nextAsrPaused || !nextTranslateEnabled) "" else it.partialTranslatedText,
                liveSubtitleNotice = offlineNotice,
            )
        }
        updateNotificationFromState()
    }

    private fun stopRecordingSession() {
        val current = _state.value
        val recordId = current.recordId ?: return
        tickerJob?.cancel()
        foregroundObserverJob?.cancel()

        val container = (application as YorozuyaApplication).container
        serviceScope.launch {
            val stopElapsedMs = _state.value.elapsedMs
            val (lastFile, lastIdx, lastDur, stopErr) = if (usingLivePcmMode) {
                pcmCaptureJob?.cancel()
                partialTranslateJob?.cancel()
                partialTranslateJob = null
                partialInputFlow.value = "" to null
                releaseAudioRecordUnsafe()
                asrChannel?.close()
                asrWorkerJob?.join()
                runCatching { liveAsrSession?.flush(stopElapsedMs) }
                liveAsrSession?.release()
                liveAsrSession = null
                asrChannel = null

                pcmWriterMutex.withLock {
                    val f = pcmChunkWriter?.outputFile ?: currentChunkFile
                    val idx = currentChunkIndex
                    val dur = currentChunkElapsedMs.coerceAtLeast(1000L)
                    pcmChunkWriter?.finishAndClose()
                    pcmChunkWriter = null
                    Quad(f, idx, dur, null as String?)
                }
            } else {
                recorderMutex.withLock {
                    val f = currentChunkFile
                    val idx = currentChunkIndex
                    val dur = currentChunkElapsedMs.coerceAtLeast(1000L)
                    val err = releaseRecorderUnsafe()
                    Quad(f, idx, dur, err)
                }
            }

            // 等待正在进行中的末句翻译短暂收敛（最多 600ms，避免卡顿停止操作）
            if (usingLivePcmMode && _state.value.subtitles.any {
                    it.status == SubtitleTranslateStatus.TRANSLATING || it.status == SubtitleTranslateStatus.AI_REFINING
                }
            ) {
                delay(600L)
            }

            val chunkTranscript = buildChunkTranscript(currentChunkStartOffsetMs, Long.MAX_VALUE)
            val chunkMime = if (lastFile?.name?.endsWith(".wav", ignoreCase = true) == true) "audio/wav" else "audio/mp4"
            val silentTailAfterLiveSubtitles = usingLivePcmMode &&
                chunkTranscript.isNullOrBlank() &&
                _state.value.subtitles.isNotEmpty()
            if (lastFile != null && lastFile.exists() && lastFile.length() > 0L) {
                persistChunk(
                    recordId = recordId,
                    file = lastFile,
                    mimeType = chunkMime,
                    index = lastIdx,
                    durationMs = lastDur,
                    chunkTranscript = chunkTranscript,
                    markDoneWhenEmpty = silentTailAfterLiveSubtitles,
                )
            }
            val totalSaved = _state.value.savedChunkCount
            if (totalSaved == 0) {
                container.repository.updateRecordStatus(recordId, RecordStatus.ERROR)
                _state.value = RecordingUiState(
                    phase = RecordingPhase.IDLE,
                    errorMessage = stopErr ?: "录音时长过短或未采集到有效音频数据，请重试",
                )
            } else {
                container.repository.updateRecordStatus(recordId, RecordStatus.PENDING)
                val finalState = _state.value
                val summary = LastSavedRecordingSummary(
                    recordId = recordId,
                    title = finalState.title.ifBlank { "长录音" },
                    promptPresetId = finalState.promptPresetId,
                    durationMs = finalState.elapsedMs.coerceAtLeast(1000L),
                    savedChunkCount = totalSaved,
                    subtitleCount = finalState.subtitles.size,
                    markCount = finalState.marks.size,
                )
                // 结束即自动保存并立即回到就绪态，彻底消除阻塞式「等待操作」僵尸态
                _state.value = RecordingUiState(
                    phase = RecordingPhase.IDLE,
                    lastSavedRecording = summary,
                )
            }
            releaseWakeLock()
            RecordingFloatingIsland.stopObserving()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun buildChunkTranscript(startOffsetMs: Long, endOffsetMs: Long): String? {
        val lines = _state.value.subtitles.filter { it.offsetMs in startOffsetMs..endOffsetMs }
        if (lines.isEmpty()) return null
        return lines.joinToString("\n") { line ->
            val ts = TimeUtil.formatDurationMs(line.offsetMs)
            if (line.translatedText.isNotBlank()) {
                "[$ts] ${line.sourceText}\n→ ${line.translatedText}"
            } else {
                "[$ts] ${line.sourceText}"
            }
        }
    }

    private suspend fun persistChunk(
        recordId: String,
        file: File,
        mimeType: String,
        index: Int,
        durationMs: Long,
        chunkTranscript: String?,
        markDoneWhenEmpty: Boolean = false,
    ) {
        val container = (application as YorozuyaApplication).container
        val hasTranscript = !chunkTranscript.isNullOrBlank()
        val item = MediaItem(
            id = UuidV7.generate(),
            kind = MediaKind.AUDIO_CHUNK,
            mimeType = mimeType,
            relativePath = "records/$recordId/${file.name}",
            sizeBytes = file.length(),
            sha256 = HashUtil.sha256Hex(file),
            durationMs = durationMs,
            chunkIndex = index,
            capturedAt = TimeUtil.nowIsoUtc(),
            chunkStatus = if (hasTranscript || markDoneWhenEmpty) ChunkStatus.DONE else ChunkStatus.SAVED,
            chunkTranscript = chunkTranscript,
        )
        container.repository.addMediaItem(recordId, item)
        _state.update { it.copy(savedChunkCount = it.savedChunkCount + 1) }
        updateNotificationFromState()
    }

    private fun createChunkFile(recordId: String, index: Int): File {
        val container = (application as YorozuyaApplication).container
        val dir = File(container.mediaRootDir, "records/$recordId").apply { mkdirs() }
        return File(dir, "chunk_${"%03d".format(index)}.m4a")
    }

    private fun startNewChunkRecorderUnsafe(recordId: String, index: Int): String? {
        val file = createChunkFile(recordId, index)
        currentChunkFile = file

        val sources = listOf(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.DEFAULT)
        var lastError: String? = null
        for (audioSource in sources) {
            val result = runCatching {
                val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    MediaRecorder(this)
                } else {
                    @Suppress("DEPRECATION")
                    MediaRecorder()
                }
                mr.setAudioSource(audioSource)
                mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                mr.setAudioSamplingRate(AUDIO_SAMPLE_RATE_HZ)
                mr.setAudioChannels(1)
                mr.setAudioEncodingBitRate(AUDIO_BIT_RATE_BPS)
                mr.setOutputFile(file.absolutePath)
                mr.prepare()
                mr.start()
                recorder = mr
            }
            if (result.isSuccess) return null
            lastError = result.exceptionOrNull()?.message ?: "MediaRecorder 启动异常"
            releaseRecorderUnsafe()
        }
        return lastError
    }

    private fun releaseRecorderUnsafe(): String? {
        val mr = recorder ?: return null
        recorder = null
        var err: String? = null
        runCatching { mr.stop() }.onFailure { err = it.message }
        runCatching { mr.reset() }
        runCatching { mr.release() }
        return err
    }

    private fun releaseAudioRecordUnsafe() {
        val ar = audioRecord ?: return
        audioRecord = null
        runCatching { ar.stop() }
        runCatching { ar.release() }
    }

    private fun normalizeAmplitude(maxAmp: Int): Float {
        if (maxAmp <= 50) return 0.05f
        val norm = (ln(maxAmp.toDouble()) / ln(32767.0)).toFloat()
        return norm.coerceIn(0.08f, 1f)
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        // 渠道 1：系统实况通知通道（IMPORTANCE_DEFAULT 且静音无震动，满足 Android 16 Live Updates 要求）
        val liveChannel = NotificationChannel(
            CHANNEL_ID_LIVE,
            "后台录音实况",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "后台录音状态、计时与快捷控制（支持系统实况岛）"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        // 渠道 2：安静常驻通道（使用万事屋自绘悬浮胶囊时走此低优先级渠道，避免系统弹出第二张实况岛叠窗）
        val quietChannel = NotificationChannel(
            CHANNEL_ID_QUIET,
            "后台录音常驻（安静）",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "使用悬浮胶囊时的安静常驻通知，不弹出系统实况横幅"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(liveChannel)
        manager.createNotificationChannel(quietChannel)
    }

    private fun updateNotificationFromState() {
        val s = _state.value
        if (s.phase != RecordingPhase.RECORDING && s.phase != RecordingPhase.PAUSED) return
        ensureNotificationChannel()
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(s))
    }

    private fun buildNotification(state: RecordingUiState): Notification {
        val isPaused = state.phase == RecordingPhase.PAUSED
        val promoteSystemLive = RecordingKeepAliveHelper.resolveEffectiveDisplay(this) ==
            EffectiveRecordingDisplay.SYSTEM_LIVE
        val channelId = if (promoteSystemLive) CHANNEL_ID_LIVE else CHANNEL_ID_QUIET

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(EXTRA_OPEN_AUDIO_TOOL, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val toggleAction = if (isPaused) ACTION_RESUME else ACTION_PAUSE
        val togglePending = PendingIntent.getService(
            this,
            1,
            Intent(this, AudioRecordingService::class.java).setAction(toggleAction),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val markPending = PendingIntent.getService(
            this,
            2,
            Intent(this, AudioRecordingService::class.java).setAction(ACTION_MARK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopPending = PendingIntent.getService(
            this,
            3,
            Intent(this, AudioRecordingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val formatted = RecordingNotificationFormatter.format(state, CHUNK_ROTATE_INTERVAL_MS)

        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(formatted.title)
            .setContentText(formatted.contentText)
            .setSubText(formatted.segmentSummary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(formatted.bigText))
            .setProgress(formatted.progressMax, formatted.progressCurrent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppIntent)
            .addAction(0, "记重点", markPending)
            .addAction(0, if (isPaused) "继续" else "暂停", togglePending)
            .addAction(0, "结束", stopPending)

        // 仅在启用「系统实况」时附加 Android 16 实况提升标记；使用「悬浮胶囊」时彻底关闭以防双窗叠影
        if (promoteSystemLive) {
            val liveExtras = Bundle().apply {
                putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
                putCharSequence(EXTRA_SHORT_CRITICAL_TEXT, formatted.shortCriticalText)
            }
            builder.addExtras(liveExtras)
        }

        if (!isPaused) {
            builder
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setWhen(System.currentTimeMillis() - state.elapsedMs)
        } else {
            builder.setShowWhen(false).setUsesChronometer(false)
        }
        return builder.build()
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    companion object {
        private const val CHANNEL_ID_LIVE = "yorozuya_audio_recording_live_v2"
        private const val CHANNEL_ID_QUIET = "yorozuya_audio_recording_quiet_v1"
        private const val NOTIFICATION_ID = 3001
        private const val WAKE_LOCK_MAX_MS = 6L * 60L * 60L * 1000L
        private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
        private const val EXTRA_SHORT_CRITICAL_TEXT = "android.shortCriticalText"
        private const val AUDIO_SAMPLE_RATE_HZ = 44_100
        private const val AUDIO_BIT_RATE_BPS = 64_000
        private const val PCM_SAMPLE_RATE_HZ = 16_000
        private const val PCM_FRAME_SAMPLES = 1_600 // 100ms
        private const val PARTIAL_TRANSLATE_MIN_INTERVAL_MS = 500L
        private const val PARTIAL_MIN_CHAR_DELTA = 2
        const val CHUNK_ROTATE_INTERVAL_MS = 240_000L

        const val ACTION_START = "dev.yorozuya.app.audio.START"
        const val ACTION_PAUSE = "dev.yorozuya.app.audio.PAUSE"
        const val ACTION_RESUME = "dev.yorozuya.app.audio.RESUME"
        const val ACTION_MARK = "dev.yorozuya.app.audio.MARK"
        const val ACTION_UPDATE_MARK_LABEL = "dev.yorozuya.app.audio.UPDATE_MARK_LABEL"
        const val ACTION_UPDATE_TITLE = "dev.yorozuya.app.audio.UPDATE_TITLE"
        const val ACTION_UPDATE_PRESET = "dev.yorozuya.app.audio.UPDATE_PRESET"
        const val ACTION_UPDATE_LIVE_CONFIG = "dev.yorozuya.app.audio.UPDATE_LIVE_CONFIG"
        const val ACTION_STOP = "dev.yorozuya.app.audio.STOP"
        const val ACTION_REFRESH_NOTIFICATION = "dev.yorozuya.app.audio.REFRESH_NOTIFICATION"

        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_PRESET_ID = "extra_preset_id"
        const val EXTRA_MARK_ID = "extra_mark_id"
        const val EXTRA_MARK_LABEL = "extra_mark_label"
        const val EXTRA_LIVE_TRANSLATE_ENABLED = "extra_live_translate_enabled"
        const val EXTRA_LIVE_TRANSLATE_MODE = "extra_live_translate_mode"
        const val EXTRA_LIVE_ASR_PAUSED = "extra_live_asr_paused"
        const val EXTRA_OPEN_AUDIO_TOOL = "extra_open_audio_tool"

        private val _state = MutableStateFlow(RecordingUiState())
        val state: StateFlow<RecordingUiState> = _state.asStateFlow()

        fun resetToIdle() {
            _state.value = RecordingUiState()
        }

        fun dismissLastSavedRecording() {
            _state.update { it.copy(lastSavedRecording = null) }
        }

        fun start(context: Context, title: String, presetId: String) {
            val intent = Intent(context, AudioRecordingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_PRESET_ID, presetId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun sendAction(context: Context, action: String, markLabel: String? = null) {
            val intent = Intent(context, AudioRecordingService::class.java).apply {
                this.action = action
                if (markLabel != null) putExtra(EXTRA_MARK_LABEL, markLabel)
            }
            context.startService(intent)
        }

        fun updateTitle(context: Context, title: String) {
            val intent = Intent(context, AudioRecordingService::class.java).apply {
                action = ACTION_UPDATE_TITLE
                putExtra(EXTRA_TITLE, title)
            }
            context.startService(intent)
        }

        fun updatePreset(context: Context, presetId: String) {
            val intent = Intent(context, AudioRecordingService::class.java).apply {
                action = ACTION_UPDATE_PRESET
                putExtra(EXTRA_PRESET_ID, presetId)
            }
            context.startService(intent)
        }

        fun updateLiveConfig(
            context: Context,
            translateEnabled: Boolean? = null,
            translateMode: LiveTranslateMode? = null,
            asrPaused: Boolean? = null,
        ) {
            val intent = Intent(context, AudioRecordingService::class.java).apply {
                action = ACTION_UPDATE_LIVE_CONFIG
                if (translateEnabled != null) putExtra(EXTRA_LIVE_TRANSLATE_ENABLED, translateEnabled)
                if (translateMode != null) putExtra(EXTRA_LIVE_TRANSLATE_MODE, translateMode.name)
                if (asrPaused != null) putExtra(EXTRA_LIVE_ASR_PAUSED, asrPaused)
            }
            context.startService(intent)
        }

        fun updateMarkLabel(context: Context, markId: String, label: String) {
            val intent = Intent(context, AudioRecordingService::class.java).apply {
                action = ACTION_UPDATE_MARK_LABEL
                putExtra(EXTRA_MARK_ID, markId)
                putExtra(EXTRA_MARK_LABEL, label)
            }
            context.startService(intent)
        }
    }
}
