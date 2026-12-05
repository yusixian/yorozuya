package dev.yorozuya.app.tools.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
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
import dev.yorozuya.app.core.util.HashUtil
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.math.ln

enum class RecordingPhase {
    IDLE,
    RECORDING,
    PAUSED,
    STOPPED_AWAITING_ACTION,
}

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
)

/**
 * 后台长时稳录前台服务：
 * - M4A (AAC-LC, 44.1kHz, Mono, 64kbps)，兼容主流国产与旗舰机型硬件编码器
 * - 所有 MediaRecorder 生命周期操作严格通过 Mutex 串行执行，杜绝并发 stop 导致空文件/损坏
 * - 每 4 分钟（240s）自动无缝切片落盘并计算 SHA-256 写入 Room
 * - 实时采集麦克风音量电平供 UI 直观反馈收音状态
 */
class AudioRecordingService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recorderMutex = Mutex()

    private var recorder: MediaRecorder? = null
    private var currentChunkFile: File? = null
    private var currentChunkIndex: Int = 0
    private var currentChunkElapsedMs: Long = 0L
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
        releaseRecorderUnsafe()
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
            startTickerLoop()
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
                    val amp = recorderMutex.withLock {
                        runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
                    }
                    val level = normalizeAmplitude(amp)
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
        val (finishedFile, finishedIdx, finishedDuration) = recorderMutex.withLock {
            val file = currentChunkFile
            val idx = currentChunkIndex
            val dur = currentChunkElapsedMs
            releaseRecorderUnsafe()
            Triple(file, idx, dur)
        }

        if (finishedFile != null && finishedFile.exists() && finishedFile.length() > 0L) {
            persistChunk(recordId, finishedFile, finishedIdx, finishedDuration)
        }

        recorderMutex.withLock {
            currentChunkIndex += 1
            currentChunkElapsedMs = 0L
            startNewChunkRecorderUnsafe(recordId, currentChunkIndex)
        }
    }

    private fun pauseRecording() {
        if (_state.value.phase != RecordingPhase.RECORDING) return
        serviceScope.launch {
            recorderMutex.withLock { runCatching { recorder?.pause() } }
            _state.update { it.copy(phase = RecordingPhase.PAUSED, amplitudeLevel = 0f) }
            updateNotification(isPaused = true, elapsedMs = _state.value.elapsedMs, chunks = _state.value.savedChunkCount)
        }
    }

    private fun resumeRecording() {
        if (_state.value.phase != RecordingPhase.PAUSED) return
        serviceScope.launch {
            recorderMutex.withLock { runCatching { recorder?.resume() } }
            _state.update { it.copy(phase = RecordingPhase.RECORDING) }
            updateNotification(isPaused = false, elapsedMs = _state.value.elapsedMs, chunks = _state.value.savedChunkCount)
        }
    }

    private fun addMark(label: String?) {
        val current = _state.value
        val recordId = current.recordId ?: return
        if (current.phase != RecordingPhase.RECORDING && current.phase != RecordingPhase.PAUSED) return

        val mark = RecordMark(
            id = UuidV7.generate(),
            offsetMs = current.elapsedMs,
            label = label?.trim()?.takeIf { it.isNotBlank() } ?: "重点 #${current.marks.size + 1}",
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
            val (lastFile, lastIdx, lastDur, stopErr) = recorderMutex.withLock {
                val f = currentChunkFile
                val idx = currentChunkIndex
                val dur = currentChunkElapsedMs.coerceAtLeast(1000L)
                val err = releaseRecorderUnsafe()
                Quad(f, idx, dur, err)
            }

            if (lastFile != null && lastFile.exists() && lastFile.length() > 0L) {
                persistChunk(recordId, lastFile, lastIdx, lastDur)
            }
            val totalSaved = _state.value.savedChunkCount
            if (totalSaved == 0) {
                container.repository.updateRecordStatus(recordId, RecordStatus.ERROR)
                _state.update {
                    it.copy(
                        phase = RecordingPhase.IDLE,
                        amplitudeLevel = 0f,
                        errorMessage = stopErr ?: "录音时长过短或未采集到有效音频数据，请重试",
                    )
                }
            } else {
                container.repository.updateRecordStatus(recordId, RecordStatus.PENDING)
                _state.update {
                    it.copy(
                        phase = RecordingPhase.STOPPED_AWAITING_ACTION,
                        amplitudeLevel = 0f,
                        errorMessage = null,
                    )
                }
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private suspend fun persistChunk(recordId: String, file: File, index: Int, durationMs: Long) {
        val container = (application as YorozuyaApplication).container
        val item = MediaItem(
            id = UuidV7.generate(),
            kind = MediaKind.AUDIO_CHUNK,
            mimeType = "audio/mp4",
            relativePath = "records/$recordId/${file.name}",
            sizeBytes = file.length(),
            sha256 = HashUtil.sha256Hex(file),
            durationMs = durationMs,
            chunkIndex = index,
            capturedAt = TimeUtil.nowIsoUtc(),
            chunkStatus = ChunkStatus.SAVED,
            chunkTranscript = null,
        )
        container.repository.addMediaItem(recordId, item)
        _state.update { it.copy(savedChunkCount = it.savedChunkCount + 1) }
    }

    /**
     * 返回 null 表示成功，否则返回错误原因。
     */
    private fun startNewChunkRecorderUnsafe(recordId: String, index: Int): String? {
        val container = (application as YorozuyaApplication).container
        val dir = File(container.mediaRootDir, "records/$recordId").apply { mkdirs() }
        val file = File(dir, "chunk_${"%03d".format(index)}.m4a")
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
