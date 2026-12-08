package dev.yorozuya.app.ui.omnibook

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import dev.yorozuya.app.core.speech.LiveAsrCallbacks
import dev.yorozuya.app.core.speech.LiveAsrSession
import dev.yorozuya.app.core.speech.LocalSpeechRecognizerFactory
import dev.yorozuya.app.core.speech.SpeechModelCatalog
import dev.yorozuya.app.core.speech.SpeechModelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 万事记底部一句话速记用的轻量语音听写会话（复用端侧 sherpa-onnx SenseVoice）。
 */
class QuickVoiceCaptureHelper(
    private val speechModelManager: SpeechModelManager,
    private val activeAsrModelIdProvider: () -> String,
) {
    @Volatile
    private var job: Job? = null

    val isRunning: Boolean get() = job?.isActive == true

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        onTranscriptUpdate: (String) -> Unit,
        onError: (String) -> Unit,
        onStopped: () -> Unit,
    ) {
        stop()
        val preferred = SpeechModelCatalog.findById(activeAsrModelIdProvider())
        val installed = if (preferred != null && speechModelManager.isInstalled(preferred.id)) {
            preferred
        } else {
            SpeechModelCatalog.selectableAsrModels.firstOrNull { speechModelManager.isInstalled(it.id) }
        }
        if (installed == null) {
            onError("请先在「设置 → 语音模型」下载 SenseVoice 离线模型")
            onStopped()
            return
        }

        job = scope.launch(Dispatchers.IO) {
            var session: LiveAsrSession? = null
            var recorder: AudioRecord? = null
            val committed = StringBuilder()
            val startedAt = System.currentTimeMillis()
            try {
                val callbacks = object : LiveAsrCallbacks {
                    override fun onPartial(text: String, detectedLang: String?) {
                        val merged = buildString {
                            if (committed.isNotEmpty()) append(committed)
                            if (text.isNotBlank()) {
                                if (isNotEmpty()) append(' ')
                                append(text)
                            }
                        }
                        if (merged.isNotBlank()) onTranscriptUpdate(merged)
                    }

                    override fun onFinal(text: String, offsetMs: Long, detectedLang: String?) {
                        if (text.isNotBlank()) {
                            if (committed.isNotEmpty()) committed.append('，')
                            committed.append(text.trim())
                            onTranscriptUpdate(committed.toString())
                        }
                    }
                }

                session = LocalSpeechRecognizerFactory.createSession(
                    spec = installed,
                    modelDir = speechModelManager.modelDir(installed.id),
                    vadModelPath = speechModelManager.resolveVadModelPath(),
                    callbacks = callbacks,
                    languageHint = "auto",
                )

                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(SAMPLE_RATE / 5)
                val audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2,
                )
                if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                    audioRecord.release()
                    throw IllegalStateException("麦克风初始化失败")
                }
                recorder = audioRecord
                audioRecord.startRecording()

                val shortBuf = ShortArray(1600)
                val floatBuf = FloatArray(1600)
                while (isActive) {
                    val read = audioRecord.read(shortBuf, 0, shortBuf.size)
                    if (read <= 0) continue
                    for (i in 0 until read) {
                        floatBuf[i] = shortBuf[i] / 32768.0f
                    }
                    val slice = if (read == floatBuf.size) floatBuf else floatBuf.copyOf(read)
                    session.feedSamples(slice, System.currentTimeMillis() - startedAt)
                }
                session.flush(System.currentTimeMillis() - startedAt)
            } catch (e: Exception) {
                if (isActive) onError(e.message ?: "语音速记异常")
            } finally {
                runCatching { recorder?.stop() }
                runCatching { recorder?.release() }
                runCatching { session?.release() }
                onStopped()
            }
        }
    }

    fun stop() {
        val current = job
        job = null
        current?.cancel()
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
    }
}
