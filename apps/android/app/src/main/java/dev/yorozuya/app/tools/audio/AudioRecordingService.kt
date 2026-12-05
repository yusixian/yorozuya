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
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dev.yorozuya.app.MainActivity
import dev.yorozuya.app.YorozuyaApplication
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.ChunkStatus
import dev.yorozuya.app.core.model.MediaItem
import dev.yorozuya.app.core.model.MediaKind
import dev.yorozuya.app.core.model.RecordMark
import dev.yorozuya.app.core.model.RecordStatus
import dev.yorozuya.app.core.model.RecordToolType
import dev.yorozuya.app.core.speech.LiveAsrCallbacks
import dev.yorozuya.app.core.speech.LiveAsrSession
import dev.yorozuya.app.core.speech.LocalSpeechRecognizerFactory
import dev.yorozuya.app.core.speech.SpeechModelCatalog
import dev.yorozuya.app.core.speech.SpeechModelSpec
import dev.yorozuya.app.core.util.CrashDiagnostics
import dev.yorozuya.app.core.util.HashUtil
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    STOPPED_AWAITING_ACTION,
}

enum class SubtitleTranslateStatus {
    TRANSLATING,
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
    val savedChunkCount: Int = 0,
    val amplitudeLevel: Float = 0f,
    val marks: List<RecordMark> = emptyList(),
    val errorMessage: String? = null,
    val liveSubtitlesActive: Boolean = false,
    val activeAsrModelTitle: String? = null,
    val liveTranslateEnabled: Boolean = true,
    val partialTranscript: String = "",
    val subtitles: List<LiveSubtitleLine> = emptyList(),
    val liveSubtitleNotice: String? = null,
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
    private var asrChannel: Channel<Pair<FloatArray, Long>>? = null
    private val isPausedAtomic = AtomicBoolean(false)
    @Volatile
    private var latestPcmAmplitude: Float = 0.05f

    private var currentChunkIndex: Int = 0
    private var currentChunkElapsedMs: Long = 0L
    private var currentChunkStartOffsetMs: Long = 0L
    private var tickerJob: Job? = null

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
            ACTION_STOP -> stopRecordingSession()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        pcmCaptureJob?.cancel()
        asrWorkerJob?.cancel()
        asrChannel?.close()
        releaseRecorderUnsafe()
        releaseAudioRecordUnsafe()
        pcmChunkWriter?.finishAndClose()
        pcmChunkWriter = null
        liveAsrSession?.release()
        liveAsrSession = null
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

        _state.value = RecordingUiState(
            phase = RecordingPhase.RECORDING,
            recordId = recordId,
            title = title,
            promptPresetId = presetId,
            elapsedMs = 0L,
            savedChunkCount = 0,
            amplitudeLevel = 0f,
            marks = emptyList(),
            errorMessage = null,
            liveSubtitlesActive = false,
            activeAsrModelTitle = null,
            liveTranslateEnabled = true,
            partialTranscript = "",
            subtitles = emptyList(),
            liveSubtitleNotice = null,
        )

        val notification = buildNotification(isPaused = false, elapsedMs = 0L, chunks = 0)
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

        serviceScope.launch {
            container.repository.saveRecord(record)

            val prefs = container.userPreferences.preferencesFlow.first()
            val asrSpec = if (prefs.liveSubtitlesEnabled) resolveActiveAsrSpec(prefs.activeAsrModelId) else null

            var liveInitNotice: String? = null
            if (asrSpec != null) {
                val liveErr = startLivePcmPipeline(recordId, asrSpec, prefs.liveTranslateEnabled)
                if (liveErr == null) {
                    usingLivePcmMode = true
                    _state.update {
                        it.copy(
                            liveSubtitlesActive = true,
                            activeAsrModelTitle = asrSpec.title,
                            liveTranslateEnabled = prefs.liveTranslateEnabled,
                            liveSubtitleNotice = null,
                        )
                    }
                    startTickerLoop()
                    return@launch
                } else {
                    liveInitNotice = "实时字幕启动回退为标准录音：$liveErr"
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
    ): String? {
        val container = (application as YorozuyaApplication).container
        val modelDir = container.speechModelManager.modelDir(spec.id)
        val vadPath = if (spec.requiresVad) {
            container.speechModelManager.ensureVadInstalled()
        } else {
            null
        }
        CrashDiagnostics.breadcrumb("live_init: model=${spec.id} kind=${spec.kind} vad=${vadPath != null}")

        val session = runCatching {
            LocalSpeechRecognizerFactory.createSession(
                spec = spec,
                modelDir = modelDir,
                vadModelPath = vadPath,
                callbacks = object : LiveAsrCallbacks {
                    override fun onPartial(text: String) {
                        _state.update { it.copy(partialTranscript = text) }
                    }

                    override fun onFinal(text: String, offsetMs: Long) {
                        CrashDiagnostics.breadcrumb("live_final: len=${text.length}")
                        handleFinalizedSubtitle(text, offsetMs, translateEnabled)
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
                channel.trySend(floats to _state.value.elapsedMs)
            }
        }

        return null
    }

    private fun handleFinalizedSubtitle(text: String, offsetMs: Long, translateEnabled: Boolean) {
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
                onDelta = { partialZh ->
                    updateSubtitleLine(lineId) { line ->
                        line.copy(translatedText = partialZh, status = SubtitleTranslateStatus.TRANSLATING)
                    }
                },
            )
            result.fold(
                onSuccess = { finalZh ->
                    updateSubtitleLine(lineId) { line ->
                        line.copy(
                            translatedText = finalZh.ifBlank { line.translatedText },
                            status = if (finalZh.isNotBlank()) SubtitleTranslateStatus.DONE else SubtitleTranslateStatus.RAW_ONLY,
                        )
                    }
                },
                onFailure = {
                    updateSubtitleLine(lineId) { line ->
                        line.copy(status = SubtitleTranslateStatus.RAW_ONLY)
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
                        _state.update { it.copy(elapsedMs = nextElapsed, amplitudeLevel = level) }
                        updateNotification(isPaused = false, elapsedMs = nextElapsed, chunks = current.savedChunkCount)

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
    }

    private fun pauseRecording() {
        if (_state.value.phase != RecordingPhase.RECORDING) return
        serviceScope.launch {
            if (usingLivePcmMode) {
                isPausedAtomic.set(true)
            } else {
                recorderMutex.withLock { runCatching { recorder?.pause() } }
            }
            _state.update { it.copy(phase = RecordingPhase.PAUSED, amplitudeLevel = 0f) }
            updateNotification(isPaused = true, elapsedMs = _state.value.elapsedMs, chunks = _state.value.savedChunkCount)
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
            _state.update { it.copy(phase = RecordingPhase.RECORDING) }
            updateNotification(isPaused = false, elapsedMs = _state.value.elapsedMs, chunks = _state.value.savedChunkCount)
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
        val container = (application as YorozuyaApplication).container
        serviceScope.launch {
            container.repository.addMark(recordId, mark)
        }
    }

    private fun stopRecordingSession() {
        val current = _state.value
        val recordId = current.recordId ?: return
        tickerJob?.cancel()

        val container = (application as YorozuyaApplication).container
        serviceScope.launch {
            val stopElapsedMs = _state.value.elapsedMs
            val (lastFile, lastIdx, lastDur, stopErr) = if (usingLivePcmMode) {
                pcmCaptureJob?.cancel()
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
            if (usingLivePcmMode && _state.value.subtitles.any { it.status == SubtitleTranslateStatus.TRANSLATING }) {
                delay(600L)
            }

            val chunkTranscript = buildChunkTranscript(currentChunkStartOffsetMs, Long.MAX_VALUE)
            val chunkMime = if (lastFile?.name?.endsWith(".wav", ignoreCase = true) == true) "audio/wav" else "audio/mp4"
            if (lastFile != null && lastFile.exists() && lastFile.length() > 0L) {
                persistChunk(recordId, lastFile, chunkMime, lastIdx, lastDur, chunkTranscript)
            }
            val totalSaved = _state.value.savedChunkCount
            if (totalSaved == 0) {
                container.repository.updateRecordStatus(recordId, RecordStatus.ERROR)
                _state.update {
                    it.copy(
                        phase = RecordingPhase.IDLE,
                        amplitudeLevel = 0f,
                        partialTranscript = "",
                        errorMessage = stopErr ?: "录音时长过短或未采集到有效音频数据，请重试",
                    )
                }
            } else {
                container.repository.updateRecordStatus(recordId, RecordStatus.PENDING)
                _state.update {
                    it.copy(
                        phase = RecordingPhase.STOPPED_AWAITING_ACTION,
                        amplitudeLevel = 0f,
                        partialTranscript = "",
                        errorMessage = null,
                    )
                }
            }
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
            chunkStatus = if (hasTranscript) ChunkStatus.DONE else ChunkStatus.SAVED,
            chunkTranscript = chunkTranscript,
        )
        container.repository.addMediaItem(recordId, item)
        _state.update { it.copy(savedChunkCount = it.savedChunkCount + 1) }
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
        val channel = NotificationChannel(
            CHANNEL_ID,
            "万事屋后台录音",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "后台分段录音常驻控制"
        }
        manager.createNotificationChannel(channel)
    }

    private fun updateNotification(isPaused: Boolean, elapsedMs: Long, chunks: Int) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(isPaused, elapsedMs, chunks))
    }

    private fun buildNotification(isPaused: Boolean, elapsedMs: Long, chunks: Int): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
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

        val statusTitle = if (isPaused) "录音已暂停" else "万事屋录音中"
        val contentText = "${TimeUtil.formatDurationMs(elapsedMs)} · 已存 $chunks 段"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(statusTitle)
            .setContentText(contentText)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, if (isPaused) "继续" else "暂停", togglePending)
            .addAction(0, "标重点", markPending)
            .addAction(0, "停止", stopPending)
            .build()
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    companion object {
        private const val CHANNEL_ID = "yorozuya_audio_recording"
        private const val NOTIFICATION_ID = 3001
        private const val AUDIO_SAMPLE_RATE_HZ = 44_100
        private const val AUDIO_BIT_RATE_BPS = 64_000
        private const val PCM_SAMPLE_RATE_HZ = 16_000
        private const val PCM_FRAME_SAMPLES = 1_600 // 100ms
        const val CHUNK_ROTATE_INTERVAL_MS = 240_000L

        const val ACTION_START = "dev.yorozuya.app.audio.START"
        const val ACTION_PAUSE = "dev.yorozuya.app.audio.PAUSE"
        const val ACTION_RESUME = "dev.yorozuya.app.audio.RESUME"
        const val ACTION_MARK = "dev.yorozuya.app.audio.MARK"
        const val ACTION_STOP = "dev.yorozuya.app.audio.STOP"

        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_PRESET_ID = "extra_preset_id"
        const val EXTRA_MARK_LABEL = "extra_mark_label"

        private val _state = MutableStateFlow(RecordingUiState())
        val state: StateFlow<RecordingUiState> = _state.asStateFlow()

        fun resetToIdle() {
            _state.value = RecordingUiState()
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
    }
}
