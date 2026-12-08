package dev.yorozuya.app.core.speech

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.compose.runtime.Immutable
import dev.yorozuya.app.core.data.prefs.LiveTranslateMode
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.sqrt

/**
 * 对应 packages/spec/schemas/f2f-session.schema.json 的面对面双语同传状态与模型。
 */
enum class F2fSpeakerSide(val label: String) {
    AUTO("自动"),
    SELF("我说中文"),
    PARTNER("对方日语"),
}

enum class F2fViewMode(val label: String) {
    STREAM("同屏"),
    SPLIT_180("分屏"),
}

enum class F2fTurnStatus {
    LISTENING,
    OFFLINE_DRAFT,
    AI_REFINING,
    AI_DONE,
    OFFLINE_FALLBACK,
    ERROR,
}

@Immutable
data class F2fTurn(
    val id: String,
    val speakerSide: F2fSpeakerSide,
    val sourceLang: String,
    val targetLang: String,
    val sourceText: String,
    val offlineDraft: String = "",
    val translatedText: String = "",
    val status: F2fTurnStatus = F2fTurnStatus.OFFLINE_DRAFT,
    val tone: TranslationTone = TranslationTone.POLITE,
    val createdAt: String = TimeUtil.nowIsoUtc(),
    val spoken: Boolean = false,
) {
    val displayTranslation: String
        get() = translatedText.ifBlank { offlineDraft }

    val targetTtsLang: TtsLang
        get() = if (targetLang.equals(LiveSubtitleTranslator.TARGET_LANGUAGE_JA, ignoreCase = true)) {
            TtsLang.JA
        } else {
            TtsLang.ZH
        }
}

@Immutable
data class F2fUiState(
    val isListening: Boolean = false,
    val isMutedForTts: Boolean = false,
    val activeSide: F2fSpeakerSide = F2fSpeakerSide.AUTO,
    val viewMode: F2fViewMode = F2fViewMode.STREAM,
    val tone: TranslationTone = TranslationTone.POLITE,
    val useAiRefinement: Boolean = true,
    val autoSpeak: Boolean = true,
    val partialSource: String = "",
    val partialTranslation: String = "",
    val micLevel: Float = 0f,
    val turns: List<F2fTurn> = emptyList(),
    val errorMessage: String? = null,
)

/**
 * 面对面双语同传协调器（中 ⇄ 日自动识别 + 多轮历史流 + AI 丝滑播报 + TTS 防自听回环）：
 * - 视觉：ML Kit 离线初稿 (~100ms) 秒出占位，随后 BYOK AI 结合最近 3 轮上下文流式精校替换；
 * - 听觉：开启 AI 时等待 `AI_DONE` 直接播报自然句；若 AI 超时/断网则无感降级播报离线初稿；
 * - 防自听：监听 `JapaneseTtsPlayer.playbackState`，播报期间及结束后 350ms 尾音窗口静音麦克风不喂给 ASR。
 */
class FaceToFaceInterpreterController(
    private val context: Context,
    private val translator: LiveSubtitleTranslator,
    private val speechModelManager: SpeechModelManager? = null,
    private val activeAsrModelIdProvider: () -> String = { SpeechModelCatalog.SENSE_VOICE_ID },
    private val speakAction: (text: String, lang: TtsLang) -> Unit = { text, lang ->
        JapaneseTtsPlayer.speak(context, text, slow = false, lang = lang)
    },
    private val isTtsSpeakingProvider: () -> Boolean = { JapaneseTtsPlayer.playbackState.value.isSpeaking },
    private val aiSpeakTimeoutMs: Long = DEFAULT_AI_SPEAK_TIMEOUT_MS,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(F2fUiState())
    val state: StateFlow<F2fUiState> = _state.asStateFlow()

    @Volatile
    private var captureJob: Job? = null

    @Volatile
    private var lastTtsSpeakingEndAtMs: Long = 0L

    @Volatile
    private var wasTtsSpeaking: Boolean = false

    fun setViewMode(mode: F2fViewMode) {
        _state.update { it.copy(viewMode = mode) }
    }

    fun setTone(tone: TranslationTone) {
        _state.update { it.copy(tone = tone) }
    }

    fun toggleAiRefinement() {
        _state.update { it.copy(useAiRefinement = !it.useAiRefinement) }
    }

    fun toggleAutoSpeak() {
        _state.update { it.copy(autoSpeak = !it.autoSpeak) }
    }

    fun clearHistory() {
        JapaneseTtsPlayer.stop()
        _state.update { it.copy(turns = emptyList(), partialSource = "", partialTranslation = "", errorMessage = null) }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun replayTurn(turn: F2fTurn, slow: Boolean = false) {
        val text = turn.displayTranslation.trim()
        if (text.isEmpty()) return
        JapaneseTtsPlayer.toggleSpeak(context, text, slow = slow, lang = turn.targetTtsLang)
    }

    /**
     * 提交一句文本或语音最终识别结果，执行「离线秒出 → AI 流式精校 → 丝滑播报」闭环。
     */
    fun submitUtterance(
        rawText: String,
        sideHint: F2fSpeakerSide = _state.value.activeSide,
        detectedLangHint: String? = null,
    ): Job = scope.launch {
        processUtteranceSuspend(rawText, sideHint, detectedLangHint)
    }

    internal suspend fun processUtteranceSuspend(
        rawText: String,
        sideHint: F2fSpeakerSide = _state.value.activeSide,
        detectedLangHint: String? = null,
    ) {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return

        val (sourceLang, targetLang) = when (sideHint) {
            F2fSpeakerSide.SELF -> "zh" to LiveSubtitleTranslator.TARGET_LANGUAGE_JA
            F2fSpeakerSide.PARTNER -> "ja" to LiveSubtitleTranslator.TARGET_LANGUAGE_ZH
            F2fSpeakerSide.AUTO -> LiveSubtitleTranslator.resolveBidirectionalTarget(cleaned, detectedLangHint)
        }
        val resolvedSide = if (sourceLang == "zh") F2fSpeakerSide.SELF else F2fSpeakerSide.PARTNER
        val currentSnapshot = _state.value
        val tone = currentSnapshot.tone
        val useAi = currentSnapshot.useAiRefinement
        val autoSpeak = currentSnapshot.autoSpeak
        val recentContext = currentSnapshot.turns.takeLast(3).map { it.sourceText to it.displayTranslation }

        val turnId = UuidV7.generate()
        val initialTurn = F2fTurn(
            id = turnId,
            speakerSide = resolvedSide,
            sourceLang = sourceLang,
            targetLang = targetLang,
            sourceText = cleaned,
            status = F2fTurnStatus.LISTENING,
            tone = tone,
        )
        _state.update {
            it.copy(
                turns = it.turns + initialTurn,
                partialSource = "",
                partialTranslation = "",
                errorMessage = null,
            )
        }

        val mode = if (useAi) LiveTranslateMode.OFFLINE_FIRST_THEN_AI else LiveTranslateMode.OFFLINE_ONLY
        var latestOfflineDraft = ""
        var latestFinalText = ""
        var latestStage: LiveTranslationStage? = null

        val result = withTimeoutOrNull(if (useAi) aiSpeakTimeoutMs else OFFLINE_TIMEOUT_MS) {
            translator.translateSentence(
                sourceText = cleaned,
                recentContext = recentContext,
                mode = mode,
                sourceLangHint = sourceLang,
                targetLanguage = targetLang,
                tone = tone,
                onUpdate = { update ->
                    latestStage = update.stage
                    when (update.stage) {
                        LiveTranslationStage.OFFLINE_READY -> {
                            latestOfflineDraft = update.text
                            updateTurn(turnId) { t ->
                                t.copy(
                                    offlineDraft = update.text,
                                    translatedText = t.translatedText.ifBlank { update.text },
                                    status = if (useAi) F2fTurnStatus.AI_REFINING else F2fTurnStatus.OFFLINE_DRAFT,
                                )
                            }
                        }
                        LiveTranslationStage.AI_STREAMING -> {
                            updateTurn(turnId) { t ->
                                t.copy(
                                    translatedText = update.text,
                                    status = F2fTurnStatus.AI_REFINING,
                                )
                            }
                        }
                        LiveTranslationStage.AI_DONE -> {
                            latestFinalText = update.text
                            updateTurn(turnId) { t ->
                                t.copy(
                                    translatedText = update.text,
                                    status = F2fTurnStatus.AI_DONE,
                                )
                            }
                        }
                        LiveTranslationStage.SKIPPED_SAME_LANGUAGE -> Unit
                    }
                },
            )
        }

        // 听觉丝滑播报决策：
        // - 开启 AI 且收到 AI_DONE → 直接播报 AI 精校自然句；
        // - AI 超时 / 断网 / 异常，但离线初稿已就绪 → 无感降级播报离线初稿；
        // - 仅离线模式 → 直接播报离线初稿。
        val speakText: String? = when {
            latestStage == LiveTranslationStage.AI_DONE && latestFinalText.isNotBlank() -> latestFinalText
            result == null && latestOfflineDraft.isNotBlank() -> {
                updateTurn(turnId) { it.copy(translatedText = latestOfflineDraft, status = F2fTurnStatus.OFFLINE_FALLBACK) }
                latestOfflineDraft
            }
            result?.isSuccess == true -> {
                val out = result.getOrNull()?.text.orEmpty().ifBlank { latestOfflineDraft }
                val finalStatus = when (result.getOrNull()?.stage) {
                    LiveTranslationStage.AI_DONE -> F2fTurnStatus.AI_DONE
                    LiveTranslationStage.OFFLINE_READY -> if (useAi) F2fTurnStatus.OFFLINE_FALLBACK else F2fTurnStatus.OFFLINE_DRAFT
                    else -> F2fTurnStatus.OFFLINE_FALLBACK
                }
                if (out.isNotBlank()) {
                    updateTurn(turnId) { it.copy(translatedText = out, status = finalStatus) }
                }
                out.takeIf { it.isNotBlank() }
            }
            latestOfflineDraft.isNotBlank() -> {
                updateTurn(turnId) { it.copy(translatedText = latestOfflineDraft, status = F2fTurnStatus.OFFLINE_FALLBACK) }
                latestOfflineDraft
            }
            else -> {
                val errMsg = result?.exceptionOrNull()?.message ?: "翻译超时，请检查离线语言包或网络"
                updateTurn(turnId) { it.copy(status = F2fTurnStatus.ERROR) }
                _state.update { it.copy(errorMessage = errMsg) }
                null
            }
        }

        if (autoSpeak && !speakText.isNullOrBlank()) {
            val ttsLang = if (targetLang == LiveSubtitleTranslator.TARGET_LANGUAGE_JA) TtsLang.JA else TtsLang.ZH
            updateTurn(turnId) { it.copy(spoken = true) }
            speakAction(speakText, ttsLang)
        }
    }

    /**
     * 启动麦克风实时监听（复用端侧 sherpa-onnx SenseVoice / Zipformer）。
     */
    @SuppressLint("MissingPermission")
    fun startListening(side: F2fSpeakerSide) {
        if (_state.value.isListening && _state.value.activeSide == side) {
            stopListening()
            return
        }
        stopListening()

        val manager = speechModelManager
        if (manager == null) {
            _state.update { it.copy(errorMessage = "语音识别引擎未就绪，可使用底部输入直接翻译") }
            return
        }
        val preferredSpec = SpeechModelCatalog.findById(activeAsrModelIdProvider())
        val installedSpec = if (preferredSpec != null && manager.isInstalled(preferredSpec.id)) {
            preferredSpec
        } else {
            SpeechModelCatalog.selectableAsrModels.firstOrNull { manager.isInstalled(it.id) }
        }
        if (installedSpec == null) {
            _state.update { it.copy(errorMessage = "请先在「设置 → 语音模型」下载 SenseVoice 离线模型") }
            return
        }

        val langHint = when (side) {
            F2fSpeakerSide.SELF -> "zh"
            F2fSpeakerSide.PARTNER -> "ja"
            F2fSpeakerSide.AUTO -> "auto"
        }

        _state.update {
            it.copy(
                isListening = true,
                activeSide = side,
                partialSource = "",
                partialTranslation = "",
                errorMessage = null,
            )
        }

        captureJob = scope.launch {
            var session: LiveAsrSession? = null
            var recorder: AudioRecord? = null
            val startedAt = System.currentTimeMillis()
            var partialTranslateJob: Job? = null

            try {
                val callbacks = object : LiveAsrCallbacks {
                    override fun onPartial(text: String, detectedLang: String?) {
                        _state.update { it.copy(partialSource = text) }
                        if (text.length >= LiveSubtitleTranslator.MIN_PARTIAL_TRANSLATE_CHARS) {
                            partialTranslateJob?.cancel()
                            partialTranslateJob = scope.launch {
                                val (_, dstLang) = when (side) {
                                    F2fSpeakerSide.SELF -> "zh" to LiveSubtitleTranslator.TARGET_LANGUAGE_JA
                                    F2fSpeakerSide.PARTNER -> "ja" to LiveSubtitleTranslator.TARGET_LANGUAGE_ZH
                                    F2fSpeakerSide.AUTO -> LiveSubtitleTranslator.resolveBidirectionalTarget(text, detectedLang)
                                }
                                val preview = translator.translatePartialOffline(text, detectedLang, dstLang)
                                if (!preview.isNullOrBlank()) {
                                    _state.update { it.copy(partialTranslation = preview) }
                                }
                            }
                        } else if (text.isBlank()) {
                            _state.update { it.copy(partialTranslation = "") }
                        }
                    }

                    override fun onFinal(text: String, offsetMs: Long, detectedLang: String?) {
                        if (text.isNotBlank()) {
                            submitUtterance(text, sideHint = side, detectedLangHint = detectedLang)
                        }
                    }
                }

                session = LocalSpeechRecognizerFactory.createSession(
                    spec = installedSpec,
                    modelDir = manager.modelDir(installedSpec.id),
                    vadModelPath = manager.resolveVadModelPath(),
                    callbacks = callbacks,
                    languageHint = langHint,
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

                    // TTS 防自听回环：播报期间及 350ms 尾音窗口自动静音麦克风输入
                    val now = System.currentTimeMillis()
                    val speakingNow = isTtsSpeakingProvider()
                    if (speakingNow) {
                        wasTtsSpeaking = true
                        lastTtsSpeakingEndAtMs = now
                    } else if (wasTtsSpeaking) {
                        wasTtsSpeaking = false
                        lastTtsSpeakingEndAtMs = now
                    }
                    val muted = speakingNow || (now - lastTtsSpeakingEndAtMs < TTS_ECHO_TAIL_GUARD_MS)
                    if (_state.value.isMutedForTts != muted) {
                        _state.update { it.copy(isMutedForTts = muted, micLevel = if (muted) 0f else it.micLevel) }
                    }
                    if (muted) continue

                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val f = shortBuf[i] / 32768.0f
                        floatBuf[i] = f
                        sumSq += f * f
                    }
                    val rms = sqrt(sumSq / read).toFloat().coerceIn(0f, 1f)
                    _state.update { it.copy(micLevel = (rms * 4.5f).coerceIn(0f, 1f)) }

                    val slice = if (read == floatBuf.size) floatBuf else floatBuf.copyOf(read)
                    session.feedSamples(slice, now - startedAt)
                }
                session.flush(System.currentTimeMillis() - startedAt)
            } catch (e: Exception) {
                if (isActive) {
                    _state.update { it.copy(errorMessage = e.message ?: "语音监听异常") }
                }
            } finally {
                partialTranslateJob?.cancel()
                runCatching { recorder?.stop() }
                runCatching { recorder?.release() }
                runCatching { session?.release() }
                _state.update {
                    it.copy(
                        isListening = false,
                        isMutedForTts = false,
                        micLevel = 0f,
                        partialSource = "",
                        partialTranslation = "",
                    )
                }
            }
        }
    }

    fun stopListening() {
        val job = captureJob
        captureJob = null
        job?.cancel()
        _state.update {
            it.copy(
                isListening = false,
                isMutedForTts = false,
                micLevel = 0f,
            )
        }
    }

    fun dispose() {
        stopListening()
        JapaneseTtsPlayer.stop()
        scope.cancel()
    }

    private fun updateTurn(turnId: String, transform: (F2fTurn) -> F2fTurn) {
        _state.update { cur ->
            cur.copy(
                turns = cur.turns.map { t -> if (t.id == turnId) transform(t) else t },
            )
        }
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val TTS_ECHO_TAIL_GUARD_MS = 350L
        private const val DEFAULT_AI_SPEAK_TIMEOUT_MS = 5500L
        private const val OFFLINE_TIMEOUT_MS = 2500L
    }
}
