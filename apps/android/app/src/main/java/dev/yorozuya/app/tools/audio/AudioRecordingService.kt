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
import java.io.File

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
    val marks: List<RecordMark> = emptyList(),
    val errorMessage: String? = null,
)

/**
 * 后台长时稳录前台服务：
 * - M4A (AAC, 16kHz, Mono, 32kbps)
 * - 每 4 分钟（240s）自动无缝切片落盘并计算 SHA-256 写入 Room，防止息屏/断电/强杀丢失
 * - 支持暂停/继续、实时标重点 Mark、通知栏快捷控制
 */
class AudioRecordingService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
        releaseRecorderSafely()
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
        val title = rawTitle.trim().ifBlank { "长录音 ${now.substring(11, 16)}" }

        val container = (application as YorozuyaApplication).container
        val record = CaptureRecord(
            id = recordId,
            toolType = RecordToolType.AUDIO,
            title = title,
            status = RecordStatus.RECORDING,
            promptPresetId = presetId,
            tags = listOf("长录音"),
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
            val started = startNewChunkRecorder(recordId, currentChunkIndex)
            if (!started) {
                _state.update {
                    it.copy(
                        phase = RecordingPhase.IDLE,
                        errorMessage = "无法启动麦克风录制，请检查录音权限或设备麦克风占用",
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
            while (isActive) {
                delay(1000L)
                val current = _state.value
                if (current.phase == RecordingPhase.RECORDING) {
                    val nextElapsed = current.elapsedMs + 1000L
                    currentChunkElapsedMs += 1000L
                    _state.update { it.copy(elapsedMs = nextElapsed) }
                    updateNotification(isPaused = false, elapsedMs = nextElapsed, chunks = current.savedChunkCount)

                    if (currentChunkElapsedMs >= CHUNK_ROTATE_INTERVAL_MS) {
                        rotateChunk(current.recordId ?: continue)
                    }
                }
            }
        }
    }

    private suspend fun rotateChunk(recordId: String) {
        val finishedFile = currentChunkFile
        val finishedIdx = currentChunkIndex
        val finishedDuration = currentChunkElapsedMs
        releaseRecorderSafely()

        if (finishedFile != null && finishedFile.exists() && finishedFile.length() > 0L) {
            persistChunk(recordId, finishedFile, finishedIdx, finishedDuration)
        }

        currentChunkIndex += 1
        currentChunkElapsedMs = 0L
        startNewChunkRecorder(recordId, currentChunkIndex)
    }

    private fun pauseRecording() {
        if (_state.value.phase != RecordingPhase.RECORDING) return
        runCatching { recorder?.pause() }
        _state.update { it.copy(phase = RecordingPhase.PAUSED) }
        updateNotification(isPaused = true, elapsedMs = _state.value.elapsedMs, chunks = _state.value.savedChunkCount)
    }

    private fun resumeRecording() {
        if (_state.value.phase != RecordingPhase.PAUSED) return
        runCatching { recorder?.resume() }
        _state.update { it.copy(phase = RecordingPhase.RECORDING) }
        updateNotification(isPaused = false, elapsedMs = _state.value.elapsedMs, chunks = _state.value.savedChunkCount)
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

        val lastFile = currentChunkFile
        val lastIdx = currentChunkIndex
        val lastDur = currentChunkElapsedMs.coerceAtLeast(1000L)
        releaseRecorderSafely()

        val container = (application as YorozuyaApplication).container
        serviceScope.launch {
            if (lastFile != null && lastFile.exists() && lastFile.length() > 0L) {
                persistChunk(recordId, lastFile, lastIdx, lastDur)
            }
            container.repository.updateRecordStatus(recordId, RecordStatus.PENDING)
            _state.update { it.copy(phase = RecordingPhase.STOPPED_AWAITING_ACTION) }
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

    private fun startNewChunkRecorder(recordId: String, index: Int): Boolean {
        val container = (application as YorozuyaApplication).container
        val dir = File(container.mediaRootDir, "records/$recordId").apply { mkdirs() }
        val file = File(dir, "chunk_${"%03d".format(index)}.m4a")
        currentChunkFile = file

        return runCatching {
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioSamplingRate(AUDIO_SAMPLE_RATE_HZ)
            mr.setAudioChannels(1)
            mr.setAudioEncodingBitRate(AUDIO_BIT_RATE_BPS)
            mr.setOutputFile(file.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            true
        }.getOrElse {
            releaseRecorderSafely()
            false
        }
    }

    private fun releaseRecorderSafely() {
        val mr = recorder ?: return
        recorder = null
        runCatching { mr.stop() }
        runCatching { mr.reset() }
        runCatching { mr.release() }
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "万事屋后台稳录",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "后台长时分段录音常驻通知与快捷控制"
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

        val statusTitle = if (isPaused) "录音已暂停" else "万事屋稳录中"
        val contentText = "${TimeUtil.formatDurationMs(elapsedMs)} · 已落盘 $chunks 片（32kbps M4A 防丢）"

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

    companion object {
        private const val CHANNEL_ID = "yorozuya_audio_recording"
        private const val NOTIFICATION_ID = 3001
        private const val AUDIO_SAMPLE_RATE_HZ = 16_000
        private const val AUDIO_BIT_RATE_BPS = 32_000
        const val CHUNK_ROTATE_INTERVAL_MS = 240_000L // 每 4 分钟自动切片落盘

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
