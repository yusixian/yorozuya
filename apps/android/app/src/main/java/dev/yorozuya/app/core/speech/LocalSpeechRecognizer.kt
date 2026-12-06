package dev.yorozuya.app.core.speech

import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File

/**
 * 统一的端侧实时语音识别会话接口（输入 16kHz Mono Float PCM [-1, 1]）。
 */
interface LiveAsrSession {
    fun feedSamples(samples: FloatArray, elapsedMs: Long)
    fun flush(elapsedMs: Long)
    fun release()
}

interface LiveAsrCallbacks {
    fun onPartial(text: String) = Unit
    fun onFinal(text: String, offsetMs: Long) = Unit

    fun onPartial(text: String, detectedLang: String?) {
        onPartial(text)
    }

    fun onFinal(text: String, offsetMs: Long, detectedLang: String?) {
        onFinal(text, offsetMs)
    }
}

object LocalSpeechRecognizerFactory {
    private const val SAMPLE_RATE = 16_000
    private val SENSE_VOICE_TAG_REGEX = Regex("<\\|[^|>]+\\|>")
    private val SENSE_VOICE_LANG_REGEX = Regex("<\\|(ja|zh|en|ko|yue)\\|>", RegexOption.IGNORE_CASE)
    private val CJK_INNER_SPACE_REGEX = Regex("(?<=[\\u3040-\\u30FF\\u4E00-\\u9FFF0-9])\\s+(?=[\\u3040-\\u30FF\\u4E00-\\u9FFF0-9])")

    fun extractLanguageTag(raw: String): String? {
        val rawTag = SENSE_VOICE_LANG_REGEX.find(raw)?.groupValues?.getOrNull(1)?.lowercase() ?: return null
        return if (rawTag == "yue") "zh" else rawTag
    }

    fun cleanTranscript(raw: String): String {
        return raw.replace(SENSE_VOICE_TAG_REGEX, "")
            .replace(Regex("\\s+"), " ")
            .replace(CJK_INNER_SPACE_REGEX, "")
            .trim()
    }

    fun parseTranscriptAndLang(raw: String, fallbackLang: String? = null): Pair<String, String?> {
        val detected = extractLanguageTag(raw) ?: fallbackLang
        return cleanTranscript(raw) to detected
    }

    fun createSession(
        spec: SpeechModelSpec,
        modelDir: File,
        vadModelPath: String?,
        callbacks: LiveAsrCallbacks,
        languageHint: String = "ja",
    ): LiveAsrSession {
        return when (spec.kind) {
            SpeechModelKind.ASR_STREAMING_ZIPFORMER -> createStreamingZipformerSession(modelDir, callbacks)
            SpeechModelKind.ASR_SENSE_VOICE -> createVadOfflineSession(spec, modelDir, vadModelPath, callbacks, languageHint)
            SpeechModelKind.ASR_MOONSHINE -> createVadOfflineSession(spec, modelDir, vadModelPath, callbacks, languageHint)
            SpeechModelKind.VAD -> throw IllegalArgumentException("VAD 不能单独作为 ASR 会话")
        }
    }

    private fun createStreamingZipformerSession(
        modelDir: File,
        callbacks: LiveAsrCallbacks,
    ): LiveAsrSession {
        val files = modelDir.walkTopDown().filter { it.isFile }.toList()
        val tokens = files.firstOrNull { it.name == "tokens.txt" }?.absolutePath
            ?: throw IllegalStateException("模型缺少 tokens.txt")
        val encoder = findOnnx(files, "encoder")
            ?: throw IllegalStateException("模型缺少 encoder onnx")
        val decoder = findOnnx(files, "decoder")
            ?: throw IllegalStateException("模型缺少 decoder onnx")
        val joiner = findOnnx(files, "joiner")
            ?: throw IllegalStateException("模型缺少 joiner onnx")

        val config = OnlineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = encoder,
                    decoder = decoder,
                    joiner = joiner,
                ),
                tokens = tokens,
                numThreads = 4,
                provider = "cpu",
                debug = false,
            ),
            enableEndpoint = true,
            endpointConfig = EndpointConfig(
                rule1 = EndpointRule(mustContainNonSilence = false, minTrailingSilence = 2.0f, minUtteranceLength = 0.0f),
                rule2 = EndpointRule(mustContainNonSilence = true, minTrailingSilence = 0.9f, minUtteranceLength = 0.0f),
                rule3 = EndpointRule(mustContainNonSilence = false, minTrailingSilence = 0.0f, minUtteranceLength = 14.0f),
            ),
            decodingMethod = "greedy_search",
        )
        val recognizer = OnlineRecognizer(assetManager = null, config = config)
        val stream = recognizer.createStream()
        return StreamingZipformerSession(recognizer, stream, callbacks)
    }

    private fun createVadOfflineSession(
        spec: SpeechModelSpec,
        modelDir: File,
        vadModelPath: String?,
        callbacks: LiveAsrCallbacks,
        languageHint: String,
    ): LiveAsrSession {
        val vadPath = vadModelPath ?: throw IllegalStateException("缺少 Silero VAD 模型，请重新下载该语音包")
        val vadFile = File(vadPath)
        if (!vadFile.exists() || vadFile.length() < 50_000L) {
            throw IllegalStateException("Silero VAD 文件不完整，请删除并重新下载语音模型")
        }
        val files = modelDir.walkTopDown().filter { it.isFile }.toList()
        val tokensFile = files.firstOrNull { it.name == "tokens.txt" }
            ?: throw IllegalStateException("模型缺少 tokens.txt")
        if (tokensFile.length() < 100L) {
            throw IllegalStateException("tokens.txt 文件损坏，请重新下载语音模型")
        }
        val tokens = tokensFile.absolutePath

        val modelConfig = when (spec.kind) {
            SpeechModelKind.ASR_SENSE_VOICE -> {
                val model = findPreferredOnnx(files, listOf("model.int8.onnx", "model.onnx"))
                    ?: throw IllegalStateException("SenseVoice 模型文件缺失")
                if (File(model).length() < 1_000_000L) {
                    throw IllegalStateException("SenseVoice 模型文件不完整，请删除后重新下载")
                }
                OfflineModelConfig(
                    senseVoice = OfflineSenseVoiceModelConfig(
                        model = model,
                        language = languageHint,
                        useInverseTextNormalization = true,
                    ),
                    tokens = tokens,
                    numThreads = 4,
                    provider = "cpu",
                    debug = false,
                )
            }
            SpeechModelKind.ASR_MOONSHINE -> {
                val preprocessor = findModelFile(files, "preprocess")
                val encoder = findModelFile(files, "encode")
                    ?: throw IllegalStateException("Moonshine 缺少 encoder")
                val uncached = findModelFile(files, "uncached_decode")
                val cached = findModelFile(files, "cached_decode")
                val merged = findModelFile(files, "decoder_model_merged") ?: findModelFile(files, "merged")
                OfflineModelConfig(
                    moonshine = OfflineMoonshineModelConfig(
                        preprocessor = preprocessor.orEmpty(),
                        encoder = encoder,
                        uncachedDecoder = uncached.orEmpty(),
                        cachedDecoder = cached.orEmpty(),
                        mergedDecoder = merged.orEmpty(),
                    ),
                    tokens = tokens,
                    numThreads = 4,
                    provider = "cpu",
                    debug = false,
                )
            }
            else -> throw IllegalArgumentException("不支持的离线模型类型：${spec.kind}")
        }

        val recognizer = OfflineRecognizer(
            assetManager = null,
            config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = modelConfig,
                decodingMethod = "greedy_search",
            ),
        )
        val vad = Vad(
            assetManager = null,
            config = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = vadPath,
                    threshold = 0.45f,
                    minSilenceDuration = 0.45f,
                    minSpeechDuration = 0.25f,
                    windowSize = 512,
                    maxSpeechDuration = 10.0f,
                ),
                sampleRate = SAMPLE_RATE,
                numThreads = 2,
                provider = "cpu",
                debug = false,
            ),
        )
        val fallbackLang = if (spec.kind == SpeechModelKind.ASR_MOONSHINE) "ja" else null
        return VadOfflineAsrSession(recognizer, vad, callbacks, fallbackLang)
    }

    private fun findPreferredOnnx(files: List<File>, names: List<String>): String? {
        for (name in names) {
            files.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { return it.absolutePath }
        }
        return files.firstOrNull { it.name.endsWith(".onnx", ignoreCase = true) }?.absolutePath
    }

    private fun findModelFile(files: List<File>, keyword: String): String? {
        val candidates = files.filter {
            (it.name.endsWith(".onnx", ignoreCase = true) || it.name.endsWith(".ort", ignoreCase = true)) &&
                it.name.contains(keyword, ignoreCase = true)
        }
        return (candidates.firstOrNull { it.name.contains("int8", ignoreCase = true) }
            ?: candidates.firstOrNull())?.absolutePath
    }

    private fun findOnnx(files: List<File>, keyword: String): String? = findModelFile(files, keyword)

    private class StreamingZipformerSession(
        private val recognizer: OnlineRecognizer,
        private val stream: OnlineStream,
        private val callbacks: LiveAsrCallbacks,
    ) : LiveAsrSession {
        private var lastPartial: String = ""

        override fun feedSamples(samples: FloatArray, elapsedMs: Long) {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            while (recognizer.isReady(stream)) {
                recognizer.decode(stream)
            }
            val (text, lang) = parseTranscriptAndLang(recognizer.getResult(stream).text)
            if (text.isNotEmpty() && text != lastPartial) {
                lastPartial = text
                callbacks.onPartial(text, lang)
            }
            if (recognizer.isEndpoint(stream)) {
                if (text.isNotEmpty()) {
                    callbacks.onFinal(text, elapsedMs, lang)
                }
                lastPartial = ""
                callbacks.onPartial("", null)
                recognizer.reset(stream)
            }
        }

        override fun flush(elapsedMs: Long) {
            stream.inputFinished()
            while (recognizer.isReady(stream)) {
                recognizer.decode(stream)
            }
            val (text, lang) = parseTranscriptAndLang(recognizer.getResult(stream).text)
            if (text.isNotEmpty()) {
                callbacks.onFinal(text, elapsedMs, lang)
            }
            lastPartial = ""
            callbacks.onPartial("", null)
        }

        override fun release() {
            runCatching { stream.release() }
            runCatching { recognizer.release() }
        }
    }

    /**
     * VAD 断句 + 离线高精模型（SenseVoice / Moonshine）：
     * - 说话期间每 ~900ms 做一次轻量预览识别，推送实时字幕
     * - 检测到停顿后输出稳定整句并触发翻译
     */
    private class VadOfflineAsrSession(
        private val recognizer: OfflineRecognizer,
        private val vad: Vad,
        private val callbacks: LiveAsrCallbacks,
        private val fallbackLang: String? = null,
    ) : LiveAsrSession {
        private val pendingSpeech = ArrayList<Float>(SAMPLE_RATE * 6)
        private var lastPartialDecodeAtMs: Long = 0L
        private var lastPartialText: String = ""

        override fun feedSamples(samples: FloatArray, elapsedMs: Long) {
            vad.acceptWaveform(samples)

            if (vad.isSpeechDetected()) {
                if (pendingSpeech.size < SAMPLE_RATE * 10) {
                    for (s in samples) pendingSpeech.add(s)
                }
                val now = System.currentTimeMillis()
                if (pendingSpeech.size >= SAMPLE_RATE / 2 && now - lastPartialDecodeAtMs >= 900L) {
                    lastPartialDecodeAtMs = now
                    val (preview, lang) = decodeFloatBuffer(pendingSpeech.toFloatArray())
                    if (preview.isNotEmpty() && preview != lastPartialText) {
                        lastPartialText = preview
                        callbacks.onPartial(preview, lang)
                    }
                }
            }

            drainCompletedSegments(elapsedMs)
        }

        override fun flush(elapsedMs: Long) {
            vad.flush()
            drainCompletedSegments(elapsedMs)
            if (pendingSpeech.size >= SAMPLE_RATE / 3) {
                val (tail, lang) = decodeFloatBuffer(pendingSpeech.toFloatArray())
                if (tail.isNotEmpty()) {
                    callbacks.onFinal(tail, elapsedMs, lang)
                }
            }
            pendingSpeech.clear()
            lastPartialText = ""
            callbacks.onPartial("", null)
        }

        private fun drainCompletedSegments(elapsedMs: Long) {
            while (!vad.empty()) {
                val segment = vad.front()
                vad.pop()
                pendingSpeech.clear()
                lastPartialText = ""
                callbacks.onPartial("", null)
                if (segment.samples.size >= SAMPLE_RATE / 5) {
                    val (text, lang) = decodeFloatBuffer(segment.samples)
                    if (text.isNotEmpty()) {
                        callbacks.onFinal(text, elapsedMs, lang)
                    }
                }
            }
        }

        private fun decodeFloatBuffer(samples: FloatArray): Pair<String, String?> {
            val stream = recognizer.createStream()
            return try {
                stream.acceptWaveform(samples, SAMPLE_RATE)
                recognizer.decode(stream)
                parseTranscriptAndLang(recognizer.getResult(stream).text, fallbackLang)
            } finally {
                stream.release()
            }
        }

        override fun release() {
            runCatching { vad.release() }
            runCatching { recognizer.release() }
        }
    }
}
