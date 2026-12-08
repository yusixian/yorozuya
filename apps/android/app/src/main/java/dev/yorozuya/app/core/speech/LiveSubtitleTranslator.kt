package dev.yorozuya.app.core.speech

import com.google.mlkit.nl.translate.TranslateLanguage
import dev.yorozuya.app.core.ai.AiClient
import dev.yorozuya.app.core.ai.AiRequest
import dev.yorozuya.app.core.ai.AiStreamEvent
import dev.yorozuya.app.core.data.prefs.LiveTranslateMode
import dev.yorozuya.app.core.data.repository.YorozuyaRepository
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.translate.LocalTranslateEngine
import dev.yorozuya.app.core.translate.OfflineTextTranslator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class TranslationTone(val label: String) {
    POLITE("敬语"),
    CASUAL("口语"),
}

enum class LiveTranslationStage {
    OFFLINE_READY,
    AI_STREAMING,
    AI_DONE,
    SKIPPED_SAME_LANGUAGE,
}

data class LiveTranslationUpdate(
    val text: String,
    val stage: LiveTranslationStage,
)

/**
 * 句级与半句实时字幕翻译器（端云双轨：ML Kit 端侧离线 + BYOK AI 润色）：
 * - OFFLINE_FIRST_THEN_AI：若离线包已就绪先 ~100ms 秒出中文粗译，再由默认接口带最近 3 句上下文流式润色；断网或未配接口时无缝保留离线译文
 * - OFFLINE_ONLY：全程端侧离线直译，零流量零额度
 * - AI_ONLY：直接走默认模型接口流式翻译
 * - 源文本已为中文时自动跳过离线翻译，避免重复输出或误翻
 */
class LiveSubtitleTranslator(
    private val aiClient: AiClient,
    private val localTranslateEngine: OfflineTextTranslator? = null,
    private val resolveCredentials: suspend () -> Pair<ProviderProfile, String>?,
) {
    constructor(
        repository: YorozuyaRepository,
        aiClient: AiClient,
        localTranslateEngine: OfflineTextTranslator? = null,
    ) : this(
        aiClient = aiClient,
        localTranslateEngine = localTranslateEngine,
        resolveCredentials = {
            val provider = repository.getDefaultProvider()
            val apiKey = provider?.let { repository.getProviderApiKey(it) }
            if (provider != null && apiKey != null) provider to apiKey else null
        },
    )

    suspend fun translatePartialOffline(
        partialText: String,
        sourceLangHint: String? = null,
        targetLanguage: String = TARGET_LANGUAGE_ZH,
    ): String? = withContext(Dispatchers.Default) {
        val cleaned = partialText.trim()
        if (cleaned.length < MIN_PARTIAL_TRANSLATE_CHARS) return@withContext null
        val engine = localTranslateEngine ?: return@withContext null

        val hint = sourceLangHint?.takeIf { it.isNotBlank() } ?: "auto"
        val resolvedLang = LocalTranslateEngine.resolveMlKitSourceLanguage(cleaned, hint)
        val targetMlKit = LocalTranslateEngine.mapTargetLanguage(targetLanguage)
        if (resolvedLang == targetMlKit) return@withContext null

        val out = engine.translateOffline(
            sourceText = cleaned,
            sourceLangHint = hint,
            targetLanguage = targetLanguage,
            autoDownloadIfMissing = false,
        ).getOrNull()?.trim().orEmpty()

        out.takeIf { it.isNotEmpty() && !isSameText(it, cleaned) }
    }

    suspend fun translateSentence(
        sourceText: String,
        recentContext: List<Pair<String, String>>,
        mode: LiveTranslateMode = LiveTranslateMode.OFFLINE_FIRST_THEN_AI,
        sourceLangHint: String? = null,
        targetLanguage: String = TARGET_LANGUAGE_ZH,
        tone: TranslationTone = TranslationTone.POLITE,
        onUpdate: (LiveTranslationUpdate) -> Unit,
    ): Result<LiveTranslationUpdate> = withContext(Dispatchers.IO) {
        val cleaned = sourceText.trim()
        if (cleaned.isEmpty()) {
            return@withContext Result.success(
                LiveTranslationUpdate(text = "", stage = LiveTranslationStage.SKIPPED_SAME_LANGUAGE),
            )
        }

        val hint = sourceLangHint?.takeIf { it.isNotBlank() } ?: "auto"
        val resolvedLang = LocalTranslateEngine.resolveMlKitSourceLanguage(cleaned, hint)
        val targetMlKit = LocalTranslateEngine.mapTargetLanguage(targetLanguage)

        // 源语种与目标语种一致时，离线与端云双轨直接跳过翻译，避免重复输出或误翻
        if (resolvedLang == targetMlKit && mode != LiveTranslateMode.AI_ONLY) {
            return@withContext Result.success(
                LiveTranslationUpdate(text = "", stage = LiveTranslationStage.SKIPPED_SAME_LANGUAGE),
            )
        }

        // 1. 仅离线模式
        if (mode == LiveTranslateMode.OFFLINE_ONLY) {
            val engine = localTranslateEngine
                ?: return@withContext Result.failure(IllegalStateException("离线翻译引擎未初始化"))
            val localRes = engine.translateOffline(
                sourceText = cleaned,
                sourceLangHint = hint,
                targetLanguage = targetLanguage,
                autoDownloadIfMissing = false,
            )
            return@withContext localRes.map { rawOut ->
                val out = rawOut.trim()
                if (out.isEmpty() || isSameText(out, cleaned)) {
                    LiveTranslationUpdate(text = "", stage = LiveTranslationStage.SKIPPED_SAME_LANGUAGE)
                } else {
                    val update = LiveTranslationUpdate(text = out, stage = LiveTranslationStage.OFFLINE_READY)
                    onUpdate(update)
                    update
                }
            }
        }

        // 2. 离线优先 + AI 润色：先尝试端侧秒出大意
        var localFallback: String? = null
        if (mode == LiveTranslateMode.OFFLINE_FIRST_THEN_AI && localTranslateEngine != null) {
            val localTry = localTranslateEngine.translateOffline(
                sourceText = cleaned,
                sourceLangHint = hint,
                targetLanguage = targetLanguage,
                autoDownloadIfMissing = false,
            )
            localTry.getOrNull()?.trim()
                ?.takeIf { it.isNotEmpty() && !isSameText(it, cleaned) }
                ?.let { instant ->
                    localFallback = instant
                    onUpdate(LiveTranslationUpdate(text = instant, stage = LiveTranslationStage.OFFLINE_READY))
                }
        }

        // 3. 联网 AI 润色 / 仅 AI 翻译
        val aiRes = translateWithAiStream(
            cleaned = cleaned,
            recentContext = recentContext,
            targetLanguage = targetLanguage,
            tone = tone,
            failOnMidStreamError = !localFallback.isNullOrBlank(),
            onDelta = { partial ->
                if (partial.isNotBlank()) {
                    onUpdate(LiveTranslationUpdate(text = partial, stage = LiveTranslationStage.AI_STREAMING))
                }
            },
        )

        aiRes.fold(
            onSuccess = { finalText ->
                if (finalText.isNotBlank()) {
                    val done = LiveTranslationUpdate(text = finalText, stage = LiveTranslationStage.AI_DONE)
                    onUpdate(done)
                    Result.success(done)
                } else if (!localFallback.isNullOrBlank()) {
                    Result.success(LiveTranslationUpdate(text = localFallback!!, stage = LiveTranslationStage.OFFLINE_READY))
                } else {
                    Result.failure(IllegalStateException("未收到有效译文"))
                }
            },
            onFailure = { err ->
                if (!localFallback.isNullOrBlank()) {
                    // 断网、未配接口或接口异常时，无缝保留已经秒出的离线译文
                    val keepOffline = LiveTranslationUpdate(
                        text = localFallback!!,
                        stage = LiveTranslationStage.OFFLINE_READY,
                    )
                    onUpdate(keepOffline)
                    Result.success(keepOffline)
                } else {
                    Result.failure(err)
                }
            },
        )
    }

    private suspend fun translateWithAiStream(
        cleaned: String,
        recentContext: List<Pair<String, String>>,
        targetLanguage: String,
        tone: TranslationTone,
        failOnMidStreamError: Boolean,
        onDelta: (String) -> Unit,
    ): Result<String> {
        val creds = resolveCredentials()
            ?: return Result.failure(IllegalStateException("未配置可用模型接口或缺少 API Key"))
        val (provider, apiKey) = creds

        val contextBlock = if (recentContext.isEmpty()) {
            ""
        } else {
            val lines = recentContext.takeLast(3).joinToString("\n") { (src, dst) ->
                if (dst.isNotBlank()) "原文：$src\n译文：$dst" else "原文：$src"
            }
            "【前文参考（仅用于保持语义连贯，不要重复翻译前文）】\n$lines\n\n"
        }

        val isToJa = targetLanguage.equals(TARGET_LANGUAGE_JA, ignoreCase = true)
        val systemPrompt = when {
            isToJa && tone == TranslationTone.POLITE -> SYSTEM_PROMPT_TO_JA_POLITE
            isToJa && tone == TranslationTone.CASUAL -> SYSTEM_PROMPT_TO_JA_CASUAL
            else -> SYSTEM_PROMPT
        }
        val userPrompt = if (isToJa) {
            val toneDesc = if (tone == TranslationTone.POLITE) "自然礼貌的日语（です・ます体）" else "自然亲切的日常口语日语"
            "${contextBlock}请将下面这句话翻译为${toneDesc}：\n$cleaned"
        } else {
            "${contextBlock}请将下面这句话翻译为自然简洁的简体中文：\n$cleaned"
        }

        val req = AiRequest(
            profile = provider,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            attachments = emptyList(),
            scene = if (isToJa) "f2f_zh_ja" else "subtitle",
        )

        val sb = StringBuilder()
        var errorMsg: String? = null
        runCatching {
            aiClient.streamAnalyze(req, apiKey).collect { event ->
                when (event) {
                    is AiStreamEvent.Delta -> {
                        sb.append(event.text)
                        onDelta(sb.toString().trim())
                    }
                    is AiStreamEvent.Error -> errorMsg = event.message
                    is AiStreamEvent.Completed -> Unit
                }
            }
        }.onFailure { err ->
            errorMsg = err.message ?: "翻译请求失败"
        }

        val out = sb.toString().trim()
        return if (errorMsg != null && (out.isEmpty() || failOnMidStreamError)) {
            Result.failure(IllegalStateException(errorMsg))
        } else {
            Result.success(out)
        }
    }

    private fun isSameText(a: String, b: String): Boolean {
        val normA = a.replace(WHITESPACE_REGEX, "")
        val normB = b.replace(WHITESPACE_REGEX, "")
        return normA.equals(normB, ignoreCase = true)
    }

    companion object {
        const val MIN_PARTIAL_TRANSLATE_CHARS = 4
        const val TARGET_LANGUAGE_ZH = "zh-Hans"
        const val TARGET_LANGUAGE_JA = "ja"
        private val WHITESPACE_REGEX = Regex("\\s+")
        private const val SYSTEM_PROMPT =
            "你是专业日语→简体中文同声传译字幕助手。只输出当前句子的简体中文译文，保留关键数字、日期、金额与专有名词；如果输入本身已是简体中文，则仅做轻度顺句整理。严禁输出任何解释、括号备注、前缀或引号。"
        private const val SYSTEM_PROMPT_TO_JA_POLITE =
            "你是专业中文→日语面对面同传译员。将中文翻译为自然地道的礼貌日语（です・ます体），适合在日本店铺、医院、窗口等日常沟通直接外放朗读。只输出日文译文，严禁任何解释、假名注音括号、前缀或引号。"
        private const val SYSTEM_PROMPT_TO_JA_CASUAL =
            "你是专业中文→日语面对面同传译员。将中文翻译为自然亲切的日常口语日语，适合和朋友、熟人面对面沟通直接外放朗读。只输出日文译文，严禁任何解释、假名注音括号、前缀或引号。"

        /**
         * 面对面双语自动判定翻译方向：
         * - 中文输入 → 译为日语 ("zh" to "ja")
         * - 日语/其他输入 → 译为简体中文 ("ja" to "zh-Hans")
         */
        fun resolveBidirectionalTarget(
            sourceText: String,
            detectedLangHint: String? = null,
        ): Pair<String, String> {
            val hint = detectedLangHint?.trim()?.takeIf { it.isNotEmpty() } ?: "auto"
            val resolved = LocalTranslateEngine.resolveMlKitSourceLanguage(sourceText, hint)
            return if (resolved == TranslateLanguage.CHINESE) {
                "zh" to TARGET_LANGUAGE_JA
            } else {
                "ja" to TARGET_LANGUAGE_ZH
            }
        }
    }
}
