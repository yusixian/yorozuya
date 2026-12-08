package dev.yorozuya.app.tools.lens

import android.graphics.Bitmap
import dev.yorozuya.app.core.ai.AiClient
import dev.yorozuya.app.core.ai.AiMediaAttachment
import dev.yorozuya.app.core.ai.AiRequest
import dev.yorozuya.app.core.ai.AiStreamEvent
import dev.yorozuya.app.core.data.repository.YorozuyaRepository
import dev.yorozuya.app.core.model.AnalysisResult
import dev.yorozuya.app.core.model.AnalysisStatus
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.MediaItem
import dev.yorozuya.app.core.model.MediaKind
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.RecordStatus
import dev.yorozuya.app.core.model.RecordToolType
import dev.yorozuya.app.core.quickentry.QuickEntry
import dev.yorozuya.app.core.quickentry.QuickEntryAmount
import dev.yorozuya.app.core.quickentry.QuickEntryKind
import dev.yorozuya.app.core.quickentry.QuickEntryRepository
import dev.yorozuya.app.core.quickentry.QuickEntrySourceRef
import dev.yorozuya.app.core.quickentry.QuickEntrySourceType
import dev.yorozuya.app.core.translate.LocalTranslateEngine
import dev.yorozuya.app.core.util.HashUtil
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

data class ScreenTranslationOutcome(
    val translation: String,
    val furiganaLine: String? = null,
    val fromCache: Boolean = false,
    val engineTag: String = "AI 译文",
    val backTranslation: String? = null,
)

/**
 * 屏幕翻译执行引擎（端云双轨）：
 * - 支持「本地优先 + AI 润色 / 仅本地离线 / 仅 AI 流式 / 仅提取原文」四档策略；
 * - 支持独立指定 BYOK 接口（providerIdOverride）与快速模型（fastModelOverride）；
 * - 内置 256 条 LRU 缓存，支持查看条数与一键清空；
 * - 支持裁剪图 VLM 多模态深度精读与一键归档存入万事屋记录本。
 */
class ScreenTranslationEngine(
    private val repository: YorozuyaRepository,
    private val aiClient: AiClient,
    private val mediaRootDir: File,
    private val localTranslateEngine: LocalTranslateEngine = LocalTranslateEngine(),
    private val cache: TranslationLruCache = TranslationLruCache(),
    private val quickEntryRepository: QuickEntryRepository? = null,
) {

    fun cacheSize(): Int = cache.size()

    fun clearCache() {
        cache.clear()
    }

    /**
     * 按配置执行统一翻译流水线：
     * - LOCAL_OCR_ONLY：直接原样返回；
     * - LOCAL_ONLY：仅走 ML Kit 离线翻译（缺失语言包时自动触发下载或给出清晰指引）；
     * - LOCAL_FIRST_THEN_AI：若离线包已就绪先 ~90ms 秒出离线大意，随后由 AI 流式平滑升级为地道译文（断网或未配接口时优雅保留离线译文！）；
     * - AI_STREAM：直接走所选 BYOK 接口的流式模型。
     */
    suspend fun translateWithConfig(
        sourceText: String,
        config: ScreenLensConfig,
        isFromOcr: Boolean = false,
        onProgress: (translation: String, furiganaLine: String?, engineTag: String) -> Unit,
    ): Result<ScreenTranslationOutcome> = withContext(Dispatchers.IO) {
        val cleaned = sourceText.trim()
        if (cleaned.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("未识别到可翻译文本"))
        }

        if (config.translationMode == LensTranslationMode.LOCAL_OCR_ONLY) {
            onProgress(cleaned, null, "原文提取")
            return@withContext Result.success(
                ScreenTranslationOutcome(translation = cleaned, engineTag = "原文提取"),
            )
        }

        if (config.translationMode == LensTranslationMode.LOCAL_ONLY) {
            val localRes = localTranslateEngine.translateOffline(
                sourceText = cleaned,
                sourceLangHint = config.sourceLanguage,
                targetLanguage = config.targetLanguage,
                autoDownloadIfMissing = false,
            )
            return@withContext localRes.map { out ->
                onProgress(out, null, "离线译文")
                ScreenTranslationOutcome(translation = out, engineTag = "离线译文")
            }
        }

        // 先查本地缓存（含 AI 精修过的译文，0ms 秒出）
        val cached = cache.get(cleaned, config.targetLanguage, config.showFuriganaHint)
        if (cached != null) {
            val (main, furi) = parseTranslationOutput(cached)
            onProgress(main, furi, "缓存秒出")
            return@withContext Result.success(
                ScreenTranslationOutcome(translation = main, furiganaLine = furi, fromCache = true, engineTag = "缓存秒出"),
            )
        }

        // 本地优先模式：若离线语言包已下载，立刻先出离线首屏大意
        var localFallback: String? = null
        if (config.translationMode == LensTranslationMode.LOCAL_FIRST_THEN_AI) {
            val localTry = localTranslateEngine.translateOffline(
                sourceText = cleaned,
                sourceLangHint = config.sourceLanguage,
                targetLanguage = config.targetLanguage,
                autoDownloadIfMissing = false,
            )
            localTry.getOrNull()?.takeIf { it.isNotBlank() }?.let { instant ->
                localFallback = instant
                onProgress(instant, null, "离线先出 · AI 润色中")
            }
        }

        val aiRes = translateTextStream(
            sourceText = cleaned,
            targetLanguage = config.targetLanguage,
            showFuriganaHint = config.showFuriganaHint,
            providerIdOverride = config.providerIdOverride,
            modelOverride = config.fastModelOverride,
            isFromOcr = isFromOcr,
            onDelta = { delta, furi ->
                onProgress(delta, furi, "AI 译文")
            },
        )

        if (aiRes.isSuccess) {
            aiRes
        } else if (!localFallback.isNullOrBlank()) {
            // 断网或未配 AI 接口时，无缝保留已经秒出的离线译文
            onProgress(localFallback!!, null, "离线译文（AI 未连）")
            Result.success(
                ScreenTranslationOutcome(
                    translation = localFallback!!,
                    engineTag = "离线译文",
                ),
            )
        } else {
            aiRes
        }
    }

    suspend fun translateTextStream(
        sourceText: String,
        targetLanguage: String = "zh-Hans",
        showFuriganaHint: Boolean = true,
        providerIdOverride: String? = null,
        modelOverride: String? = null,
        isFromOcr: Boolean = false,
        onDelta: (translation: String, furiganaLine: String?) -> Unit,
    ): Result<ScreenTranslationOutcome> = withContext(Dispatchers.IO) {
        val cleaned = sourceText.trim()
        if (cleaned.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("未识别到可翻译文本"))
        }

        val cached = cache.get(cleaned, targetLanguage, showFuriganaHint)
        if (cached != null) {
            val (main, furi) = parseTranslationOutput(cached)
            onDelta(main, furi)
            return@withContext Result.success(
                ScreenTranslationOutcome(translation = main, furiganaLine = furi, fromCache = true, engineTag = "缓存秒出"),
            )
        }

        val provider = resolveTargetProvider(providerIdOverride)
            ?: return@withContext Result.failure(IllegalStateException("请先在「设置 → 接口」配置 AI 接口，或切换为「仅本地离线」模式"))
        val apiKey = repository.getProviderApiKey(provider)
            ?: return@withContext Result.failure(IllegalStateException("接口「${provider.name}」缺少 API Key"))

        val targetLabel = resolveTargetLanguageLabel(targetLanguage)

        val ocrToleranceRule = if (isFromOcr) {
            "\n注意：以下文字来自屏幕截图识字，可能含少量日文浊点、形近字或断行误差（如 は/ば/ぱ、シ/ツ、ソ/ン、ー/一），请先结合上下文默默纠偏再输出准确译文。"
        } else {
            ""
        }

        val systemPrompt = if (showFuriganaHint && targetLanguage == "zh-Hans") {
            """
            你是专业屏幕即时翻译助手。$ocrToleranceRule
            1. 先直接输出准确、自然的$targetLabel，保留原文数字、日期、金额、专有名词与重点条款。
            2. 如果原文含日文难读汉字，空一行后加一行以「读音：」开头的简短假名注音（例如「读音：完全予約制(かんぜんよやくせい) · 頂戴(ちょうだい)」），最多列 4 个重点词；如不含日文汉字则不要输出读音行。
            3. 严禁输出任何开场白、额外解释或 Markdown 标题。
            """.trimIndent()
        } else {
            "你是专业屏幕即时翻译助手。$ocrToleranceRule 只输出准确、自然的$targetLabel，保留关键数字、日期、金额与专有名词。严禁输出任何解释、前缀或引号。"
        }

        val effectiveModel = modelOverride?.trim()?.takeIf { it.isNotEmpty() }
        val req = AiRequest(
            profile = provider,
            systemPrompt = systemPrompt,
            userPrompt = cleaned,
            attachments = emptyList(),
            modelOverride = effectiveModel,
            scene = "lens",
        )

        val sb = StringBuilder()
        var errMsg: String? = null
        runCatching {
            aiClient.streamAnalyze(req, apiKey).collect { event ->
                when (event) {
                    is AiStreamEvent.Delta -> {
                        sb.append(event.text)
                        val (main, furi) = parseTranslationOutput(sb.toString())
                        onDelta(main, furi)
                    }
                    is AiStreamEvent.Error -> errMsg = event.message
                    is AiStreamEvent.Completed -> Unit
                }
            }
        }.onFailure { err ->
            errMsg = err.message ?: "翻译请求失败"
        }

        val raw = sb.toString().trim()
        if (raw.isEmpty()) {
            return@withContext Result.failure(IllegalStateException(errMsg ?: "未收到译文"))
        }

        cache.put(cleaned, targetLanguage, showFuriganaHint, raw)
        val (main, furi) = parseTranslationOutput(raw)
        Result.success(ScreenTranslationOutcome(translation = main, furiganaLine = furi, fromCache = false, engineTag = "AI 译文"))
    }

    /**
     * 面向「全屏双语对照」的单次批量流式翻译：
     * 用一次请求按编号 `[1] ... [2] ...` 翻译整屏所有段落，相比并发 N 个独立请求速度提升数倍、
     * 上下文连贯且不触发 API 并发限流；本地优先模式下先用离线包瞬出全部初稿再由 AI 逐条润色！
     */
    suspend fun translateBatchWithConfig(
        sources: List<String>,
        config: ScreenLensConfig,
        onItemProgress: (index: Int, translated: String, done: Boolean) -> Unit,
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        if (sources.isEmpty()) return@withContext Result.success(emptyList())
        val cleanedList = sources.map { it.trim() }
        val results = MutableList(cleanedList.size) { "" }

        if (config.translationMode == LensTranslationMode.LOCAL_OCR_ONLY) {
            cleanedList.forEachIndexed { i, src ->
                results[i] = src
                onItemProgress(i, src, true)
            }
            return@withContext Result.success(results)
        }

        // 先尝试命中每条缓存
        val uncachedIndices = mutableListOf<Int>()
        cleanedList.forEachIndexed { idx, src ->
            val cached = cache.get(src, config.targetLanguage, false)
            if (cached != null && config.translationMode != LensTranslationMode.LOCAL_ONLY) {
                val (main, _) = parseTranslationOutput(cached)
                results[idx] = main
                onItemProgress(idx, main, true)
            } else {
                uncachedIndices += idx
            }
        }
        if (uncachedIndices.isEmpty()) {
            return@withContext Result.success(results)
        }

        // 本地离线模式或本地优先模式：先秒出离线译文
        if (config.translationMode == LensTranslationMode.LOCAL_ONLY ||
            config.translationMode == LensTranslationMode.LOCAL_FIRST_THEN_AI
        ) {
            var localFailedErr: Throwable? = null
            for (idx in uncachedIndices) {
                val localRes = localTranslateEngine.translateOffline(
                    sourceText = cleanedList[idx],
                    sourceLangHint = config.sourceLanguage,
                    targetLanguage = config.targetLanguage,
                    autoDownloadIfMissing = false,
                )
                val translated = localRes.getOrNull()?.trim().orEmpty()
                if (translated.isNotEmpty()) {
                    results[idx] = translated
                    onItemProgress(idx, translated, config.translationMode == LensTranslationMode.LOCAL_ONLY)
                } else if (localFailedErr == null) {
                    localFailedErr = localRes.exceptionOrNull()
                }
            }
            if (config.translationMode == LensTranslationMode.LOCAL_ONLY) {
                return@withContext if (results.any { it.isNotBlank() }) {
                    Result.success(results)
                } else {
                    Result.failure(localFailedErr ?: IllegalStateException("离线翻译未就绪，请先下载语言包"))
                }
            }
        }

        // AI 单次批量流式润色
        val provider = resolveTargetProvider(config.providerIdOverride)
        val apiKey = provider?.let { repository.getProviderApiKey(it) }
        if (provider == null || apiKey == null) {
            // 若已有离线译文则优雅兜底
            if (results.any { it.isNotBlank() }) {
                uncachedIndices.forEach { idx -> onItemProgress(idx, results[idx].ifBlank { cleanedList[idx] }, true) }
                return@withContext Result.success(results)
            }
            return@withContext Result.failure(IllegalStateException("请先配置 AI 接口或下载离线语言包"))
        }

        val targetLabel = resolveTargetLanguageLabel(config.targetLanguage)
        val batchPrompt = buildString {
            appendLine("请将以下编号段落逐条翻译为$targetLabel。")
            appendLine("严格按 [1] 译文、[2] 译文... 的格式逐行输出，每条保留原编号且不要合并或漏条，严禁额外开场白。")
        }.trim()
        val userPayload = uncachedIndices.mapIndexed { pos, idx ->
            "[${pos + 1}] ${cleanedList[idx].replace('\n', ' ')}"
        }.joinToString("\n")

        val req = AiRequest(
            profile = provider,
            systemPrompt = batchPrompt,
            userPrompt = userPayload,
            attachments = emptyList(),
            modelOverride = config.fastModelOverride.trim().takeIf { it.isNotEmpty() },
        )

        val sb = StringBuilder()
        var errMsg: String? = null
        runCatching {
            aiClient.streamAnalyze(req, apiKey).collect { event ->
                when (event) {
                    is AiStreamEvent.Delta -> {
                        sb.append(event.text)
                        val parsed = parseBatchNumberedOutput(sb.toString(), uncachedIndices.size)
                        parsed.forEach { (localPos, translated) ->
                            val targetIdx = uncachedIndices[localPos]
                            results[targetIdx] = translated
                            onItemProgress(targetIdx, translated, false)
                        }
                    }
                    is AiStreamEvent.Error -> errMsg = event.message
                    is AiStreamEvent.Completed -> Unit
                }
            }
        }.onFailure { err -> errMsg = err.message }

        val finalParsed = parseBatchNumberedOutput(sb.toString(), uncachedIndices.size)
        uncachedIndices.forEachIndexed { localPos, targetIdx ->
            val polished = finalParsed[localPos]?.takeIf { it.isNotBlank() }
            if (polished != null) {
                results[targetIdx] = polished
                cache.put(cleanedList[targetIdx], config.targetLanguage, false, polished)
                onItemProgress(targetIdx, polished, true)
            } else {
                onItemProgress(targetIdx, results[targetIdx].ifBlank { errMsg ?: "翻译失败" }, true)
            }
        }
        if (finalParsed.isEmpty() && results.all { it.isBlank() }) {
            Result.failure(IllegalStateException(errMsg ?: "批量翻译失败"))
        } else {
            Result.success(results)
        }
    }

    suspend fun deepReadImageStream(
        bitmap: Bitmap,
        ocrHint: String?,
        providerIdOverride: String? = null,
        customSystemPrompt: String = "",
        onDelta: (String) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        val provider = resolveTargetProvider(providerIdOverride)
            ?: return@withContext Result.failure(IllegalStateException("请先在「设置 → 接口」配置支持视觉的模型接口"))
        val apiKey = repository.getProviderApiKey(provider)
            ?: return@withContext Result.failure(IllegalStateException("接口「${provider.name}」缺少 API Key"))

        val jpegBytes = encodeJpeg(bitmap, quality = 86)
        val hintText = ocrHint?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { "\n\n【离线参考文字（可能有误，请以图片为准）】\n$it" }
            .orEmpty()

        val effectiveSystemPrompt = customSystemPrompt.trim().ifBlank { DEFAULT_DEEP_READ_SYSTEM_PROMPT }

        val req = AiRequest(
            profile = provider,
            systemPrompt = effectiveSystemPrompt,
            userPrompt = "请直接看图翻译并按要求输出。$hintText",
            attachments = listOf(
                AiMediaAttachment(
                    mimeType = "image/jpeg",
                    bytes = jpegBytes,
                    fileName = "screen_crop.jpg",
                ),
            ),
        )

        val sb = StringBuilder()
        var errMsg: String? = null
        runCatching {
            aiClient.streamAnalyze(req, apiKey).collect { event ->
                when (event) {
                    is AiStreamEvent.Delta -> {
                        sb.append(event.text)
                        onDelta(sb.toString().trim())
                    }
                    is AiStreamEvent.Error -> errMsg = event.message
                    is AiStreamEvent.Completed -> Unit
                }
            }
        }.onFailure { err ->
            errMsg = err.message ?: "精读请求失败"
        }

        val finalText = sb.toString().trim()
        if (finalText.isEmpty()) {
            Result.failure(IllegalStateException(errMsg ?: "精读未返回内容"))
        } else {
            Result.success(finalText)
        }
    }

    suspend fun saveToRecords(
        sourceText: String,
        translatedText: String,
        croppedBitmap: Bitmap?,
    ): Result<CaptureRecord> = withContext(Dispatchers.IO) {
        runCatching {
            val now = TimeUtil.nowIsoUtc()
            val recordId = UuidV7.generate()
            val mediaItems = mutableListOf<MediaItem>()

            if (croppedBitmap != null && !croppedBitmap.isRecycled) {
                val jpegBytes = encodeJpeg(croppedBitmap, quality = 88)
                val recordDir = File(mediaRootDir, recordId).apply { mkdirs() }
                val fileName = "screen_lens_${System.currentTimeMillis()}.jpg"
                val file = File(recordDir, fileName)
                file.writeBytes(jpegBytes)
                mediaItems += MediaItem(
                    id = UuidV7.generate(),
                    kind = MediaKind.IMAGE,
                    relativePath = "$recordId/$fileName",
                    mimeType = "image/jpeg",
                    sizeBytes = jpegBytes.size.toLong(),
                    sha256 = HashUtil.sha256Hex(jpegBytes),
                    width = croppedBitmap.width,
                    height = croppedBitmap.height,
                    capturedAt = now,
                )
            }

            val firstLine = translatedText.lineSequence()
                .map { it.trim().removePrefix("#").removePrefix("-").removePrefix("*").trim() }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()
            val title = if (firstLine.isNotEmpty()) {
                "屏幕翻译 · ${firstLine.take(18)}"
            } else {
                "屏幕翻译记录"
            }

            val markdown = buildString {
                appendLine("## 核心结论与行动项")
                appendLine(translatedText.trim())
                if (sourceText.isNotBlank()) {
                    appendLine()
                    appendLine("## 原始屏幕内容")
                    appendLine(sourceText.trim())
                }
            }.trim()

            val provider = repository.getDefaultProvider()
            val record = CaptureRecord(
                id = recordId,
                toolType = RecordToolType.VISION,
                title = title,
                tags = listOf("屏幕翻译"),
                status = RecordStatus.READY,
                mediaItems = mediaItems,
                analyses = listOf(
                    AnalysisResult(
                        id = UuidV7.generate(),
                        providerProfileId = provider?.id ?: "screen_lens",
                        model = provider?.defaultModel ?: "screen_lens",
                        promptPresetId = "screen_lens_quick",
                        promptSnapshot = "屏幕翻译自动归档",
                        status = AnalysisStatus.COMPLETED,
                        markdown = markdown,
                        createdAt = now,
                        updatedAt = now,
                    ),
                ),
                createdAt = now,
                updatedAt = now,
            )
            repository.saveRecord(record)
            record
        }
    }

    /**
     * 面向「悬浮快译输入窗」的交互式双向翻译：
     * - 支持任意语种互译（中/日/英/韩/繁中/法/德/西）；
     * - 支持语气改写（自然 / 敬语 / 口语 / 极简）；
     * - 本地优先模式下先 ~60ms 出离线初译，再用 AI 流式润色并附带中文回译校对（翻外文时）与日语假名注音。
     */
    suspend fun translateForComposer(
        sourceText: String,
        targetLanguage: String,
        tone: ComposerTone,
        config: ScreenLensConfig,
        onProgress: (translation: String, furiganaLine: String?, backTranslation: String?, engineTag: String) -> Unit,
    ): Result<ScreenTranslationOutcome> = withContext(Dispatchers.IO) {
        val cleaned = sourceText.trim()
        if (cleaned.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("请输入要翻译的内容"))
        }

        if (config.translationMode == LensTranslationMode.LOCAL_ONLY) {
            val localRes = localTranslateEngine.translateOffline(
                sourceText = cleaned,
                sourceLangHint = "auto",
                targetLanguage = targetLanguage,
                autoDownloadIfMissing = false,
            )
            return@withContext localRes.map { out ->
                onProgress(out, null, null, "离线译文")
                ScreenTranslationOutcome(translation = out, engineTag = "离线译文")
            }
        }

        var localFallback: String? = null
        if (config.translationMode == LensTranslationMode.LOCAL_FIRST_THEN_AI) {
            val localTry = localTranslateEngine.translateOffline(
                sourceText = cleaned,
                sourceLangHint = "auto",
                targetLanguage = targetLanguage,
                autoDownloadIfMissing = false,
            )
            localTry.getOrNull()?.takeIf { it.isNotBlank() }?.let { instant ->
                localFallback = instant
                onProgress(instant, null, null, "离线先出 · AI 润色中")
            }
        }

        val provider = resolveTargetProvider(config.providerIdOverride)
        val apiKey = provider?.let { repository.getProviderApiKey(it) }
        if (provider == null || apiKey.isNullOrBlank()) {
            return@withContext if (!localFallback.isNullOrBlank()) {
                onProgress(localFallback!!, null, null, "离线译文（AI 未连）")
                Result.success(ScreenTranslationOutcome(translation = localFallback!!, engineTag = "离线译文"))
            } else {
                Result.failure(IllegalStateException("请先在「设置 → 接口」配置 AI 接口或下载离线语言包"))
            }
        }

        val targetLabel = resolveTargetLanguageLabel(targetLanguage)
        val writingForeign = !targetLanguage.startsWith("zh")
        val systemPrompt = buildString {
            appendLine("你是专业随身双向翻译与沟通助手。")
            appendLine("1. 请将用户输入翻译为$targetLabel，语气风格要求：${tone.promptHint}。")
            appendLine("2. 直接输出译文正文，不要加任何开场白、编号或引号。")
            if (targetLanguage == "ja") {
                appendLine("3. 如果译文包含日文难读汉字，空一行后追加一行以「读音：」开头的重点假名注音（最多 4 词，格式如「读音：予約(よやく) · 変更(へんこう)」）。")
            }
            if (writingForeign) {
                appendLine("4. 在最末另起一行以「回译：」开头，用一句简短简体中文回译你的译文含义，便于用户确认没有跑偏。")
            }
        }.trim()

        val req = AiRequest(
            profile = provider,
            systemPrompt = systemPrompt,
            userPrompt = cleaned,
            attachments = emptyList(),
            modelOverride = config.fastModelOverride.trim().takeIf { it.isNotEmpty() },
            scene = "lens",
        )

        val sb = StringBuilder()
        var errMsg: String? = null
        val engineLabel = if (tone == ComposerTone.NATURAL) "AI 精译" else "AI ${tone.label}润色"
        runCatching {
            aiClient.streamAnalyze(req, apiKey).collect { event ->
                when (event) {
                    is AiStreamEvent.Delta -> {
                        sb.append(event.text)
                        val parsed = parseComposerOutput(sb.toString())
                        onProgress(parsed.translation, parsed.furiganaLine, parsed.backTranslation, engineLabel)
                    }
                    is AiStreamEvent.Error -> errMsg = event.message
                    is AiStreamEvent.Completed -> Unit
                }
            }
        }.onFailure { err ->
            errMsg = err.message ?: "翻译请求失败"
        }

        val raw = sb.toString().trim()
        if (raw.isEmpty()) {
            return@withContext if (!localFallback.isNullOrBlank()) {
                onProgress(localFallback!!, null, null, "离线译文")
                Result.success(ScreenTranslationOutcome(translation = localFallback!!, engineTag = "离线译文"))
            } else {
                Result.failure(IllegalStateException(errMsg ?: "未收到译文"))
            }
        }

        val parsed = parseComposerOutput(raw)
        onProgress(parsed.translation, parsed.furiganaLine, parsed.backTranslation, engineLabel)
        Result.success(parsed.copy(engineTag = engineLabel))
    }

    /**
     * 面向「智能读屏抽屉」的一句话本屏摘要。
     */
    suspend fun summarizeFullScreenBlocks(
        blocks: List<String>,
        config: ScreenLensConfig,
        onDelta: (String) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleaned = blocks.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("当前屏无可摘要的外文内容"))
        }
        val provider = resolveTargetProvider(config.providerIdOverride)
            ?: return@withContext Result.failure(IllegalStateException("配置 AI 接口后即可生成本屏一句话摘要"))
        val apiKey = repository.getProviderApiKey(provider)
            ?: return@withContext Result.failure(IllegalStateException("接口「${provider.name}」缺少 API Key"))

        val payload = cleaned.take(14).mapIndexed { i, text -> "${i + 1}. $text" }.joinToString("\n")
        val req = AiRequest(
            profile = provider,
            systemPrompt = "用 1~2 句极其精炼的简体中文总结以下屏幕内容的核心意思，保留金额、时间、截止点或必须采取的行动，不要写开场白或列表标题。",
            userPrompt = payload,
            attachments = emptyList(),
            modelOverride = config.fastModelOverride.trim().takeIf { it.isNotEmpty() },
            scene = "lens",
        )

        val sb = StringBuilder()
        var errMsg: String? = null
        runCatching {
            aiClient.streamAnalyze(req, apiKey).collect { event ->
                when (event) {
                    is AiStreamEvent.Delta -> {
                        sb.append(event.text)
                        onDelta(sb.toString().trim())
                    }
                    is AiStreamEvent.Error -> errMsg = event.message
                    is AiStreamEvent.Completed -> Unit
                }
            }
        }.onFailure { err ->
            errMsg = err.message ?: "摘要生成失败"
        }

        val finalSummary = sb.toString().trim()
        if (finalSummary.isEmpty()) {
            Result.failure(IllegalStateException(errMsg ?: "未生成摘要"))
        } else {
            Result.success(finalSummary)
        }
    }

    /**
     * 面向悬浮「速记 & 待办」浮卡：直接写入全量 AI 万事记（Room `quick_entries`），
     * 让悬浮窗记录的待办、花销与笔记原生出现在万事记对应筛选与月度账本中，并可被 `@手账待办` 检索。
     */
    suspend fun saveQuickNoteEntry(
        title: String,
        isTodo: Boolean,
        timeHint: String,
        amountHint: String,
        noteBody: String,
        tags: List<String>,
        jpyToCnyRate: Double = 0.048,
    ): Result<QuickEntry> = withContext(Dispatchers.IO) {
        val repo = quickEntryRepository
            ?: return@withContext Result.failure(IllegalStateException("万事记仓储未初始化"))
        runCatching {
            val now = TimeUtil.nowIsoUtc()
            val cleanTitle = title.trim().ifBlank { if (isTodo) "悬浮速记待办" else "悬浮速记" }
            val cleanTags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val parsedAmount = parseQuickNoteAmount(amountHint, cleanTags, jpyToCnyRate)
            val kind = when {
                isTodo -> QuickEntryKind.TODO
                parsedAmount != null -> QuickEntryKind.EXPENSE
                else -> QuickEntryKind.NOTE
            }
            val domain = cleanTags.firstOrNull()
                ?: when (kind) {
                    QuickEntryKind.TODO -> "待办"
                    QuickEntryKind.EXPENSE -> parsedAmount?.category ?: "餐饮"
                    else -> "悬浮速记"
                }
            val attrs = linkedMapOf<String, String>()
            if (cleanTags.size > 1) {
                attrs["标签"] = cleanTags.drop(1).take(2).joinToString(" · ")
            }
            if (isTodo && amountHint.isNotBlank()) {
                attrs["金额"] = amountHint.trim().take(20)
            }
            val entry = QuickEntry(
                id = UuidV7.generate(),
                kind = kind,
                domain = domain,
                title = cleanTitle.take(60),
                body = noteBody.trim(),
                attributes = attrs,
                amount = parsedAmount,
                dueAt = timeHint.trim().takeIf { it.isNotEmpty() },
                sourceRef = QuickEntrySourceRef(sourceType = QuickEntrySourceType.LENS),
                createdAt = now,
                updatedAt = now,
            )
            repo.saveEntry(entry)
        }
    }

    /**
     * 面向悬浮「速记 & 待办」浮卡：将结构化笔记/待办直接写入万事屋记录本（兼容旧调用）。
     */
    suspend fun saveQuickNoteRecord(
        title: String,
        isTodo: Boolean,
        timeHint: String,
        amountHint: String,
        noteBody: String,
        tags: List<String>,
    ): Result<CaptureRecord> = withContext(Dispatchers.IO) {
        runCatching {
            val now = TimeUtil.nowIsoUtc()
            val recordId = UuidV7.generate()
            val cleanTitle = title.trim().ifBlank { if (isTodo) "悬浮速记待办" else "悬浮速记" }
            val markdown = buildString {
                appendLine(if (isTodo) "## 待办事项" else "## 速记要点")
                appendLine("- **内容**：$cleanTitle")
                if (timeHint.isNotBlank()) appendLine("- **时间**：${timeHint.trim()}")
                if (amountHint.isNotBlank()) appendLine("- **金额**：${amountHint.trim()}")
                if (noteBody.isNotBlank()) {
                    appendLine()
                    appendLine("## 备注与原句")
                    appendLine(noteBody.trim())
                }
            }.trim()

            val provider = repository.getDefaultProvider()
            val mergedTags = buildList {
                add(if (isTodo) "待办" else "速记")
                addAll(tags.map { it.trim() }.filter { it.isNotEmpty() })
            }.distinct()

            val record = CaptureRecord(
                id = recordId,
                toolType = RecordToolType.VISION,
                title = cleanTitle.take(28),
                tags = mergedTags,
                status = if (isTodo) RecordStatus.PENDING else RecordStatus.READY,
                mediaItems = emptyList(),
                analyses = listOf(
                    AnalysisResult(
                        id = UuidV7.generate(),
                        providerProfileId = provider?.id ?: "floating_quick_note",
                        model = provider?.defaultModel ?: "floating_quick_note",
                        promptPresetId = "floating_quick_note",
                        promptSnapshot = "悬浮速记写入",
                        status = AnalysisStatus.COMPLETED,
                        markdown = markdown,
                        createdAt = now,
                        updatedAt = now,
                    ),
                ),
                createdAt = now,
                updatedAt = now,
            )
            repository.saveRecord(record)
            record
        }
    }

    suspend fun hasConfiguredAiProvider(providerIdOverride: String?): Boolean = withContext(Dispatchers.IO) {
        val provider = resolveTargetProvider(providerIdOverride) ?: return@withContext false
        !repository.getProviderApiKey(provider).isNullOrBlank()
    }

    private suspend fun resolveTargetProvider(providerIdOverride: String?): ProviderProfile? {
        val overrideId = providerIdOverride?.trim().orEmpty()
        if (overrideId.isNotEmpty()) {
            val all = repository.getProviders()
            all.firstOrNull { it.id == overrideId }?.let { return it }
        }
        return repository.getDefaultProvider()
    }

    private fun encodeJpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        return baos.toByteArray()
    }

    companion object {
        val DEFAULT_DEEP_READ_SYSTEM_PROMPT: String = """
            直接看图给出准确、自然的简体中文翻译，严禁写开场白或套话。
            - 纯对话、小说或普通正文：直接输出译文即可，不要硬凑无关要点。
            - 仅当画面确实含金额、日期、截止时间、过敏原/注意事项、菜单或条款时，另起简短列表补充关键信息。
        """.trimIndent()

        val DEEP_READ_PROMPT_PRESETS: List<Pair<String, String>> = listOf(
            "通用直译" to DEFAULT_DEEP_READ_SYSTEM_PROMPT,
            "小说 / 漫画" to """
                直接看图将日文对白、旁白或小说段落译为自然传神的简体中文，保留语气与人物称呼。
                如有梗、双关或文化背景，末尾用一句话简短备注；不要输出金额、日期等无关条目。
            """.trimIndent(),
            "账单 / 菜单条款" to """
                直接看图提炼中文结论与准确翻译，用简短列表标清金额、日期、截止时间、过敏原与必做事项，省略客套废话。
            """.trimIndent(),
        )

        private val BATCH_ITEM_REGEX = Regex("""(?m)^\s*\[(\d+)]\s*(.+?)(?=(?:\r?\n\s*\[\d+])|\z)""", setOf(RegexOption.DOT_MATCHES_ALL))

        internal fun parseBatchNumberedOutput(raw: String, expectedCount: Int): Map<Int, String> {
            if (raw.isBlank() || expectedCount <= 0) return emptyMap()
            val out = linkedMapOf<Int, String>()
            BATCH_ITEM_REGEX.findAll(raw).forEach { m ->
                val oneBased = m.groupValues[1].toIntOrNull() ?: return@forEach
                val idx = oneBased - 1
                if (idx in 0 until expectedCount) {
                    val value = m.groupValues[2].trim()
                    if (value.isNotEmpty()) out[idx] = value
                }
            }
            return out
        }

        internal fun resolveTargetLanguageLabel(targetLanguage: String): String = when (targetLanguage) {
            "ja" -> "自然地道的日语"
            "en" -> "自然简洁的英文"
            "ko" -> "自然地道的韩语"
            "zh-Hant" -> "自然簡潔的繁體中文"
            "fr" -> "自然地道的法语"
            "de" -> "自然地道的德语"
            "es" -> "自然地道的西班牙语"
            else -> "自然简洁的简体中文"
        }

        internal fun parseComposerOutput(raw: String): ScreenTranslationOutcome {
            val lines = raw.trim().lines()
            var furigana: String? = null
            var backTranslation: String? = null
            val bodyLines = mutableListOf<String>()

            for (line in lines) {
                val t = line.trim()
                when {
                    t.startsWith("读音：") || t.startsWith("读音:") -> {
                        furigana = t
                    }
                    t.startsWith("回译：") || t.startsWith("回译:") -> {
                        backTranslation = t.removePrefix("回译：").removePrefix("回译:").trim().ifEmpty { null }
                    }
                    else -> bodyLines += line
                }
            }
            val main = bodyLines.joinToString("\n").trim()
            return ScreenTranslationOutcome(
                translation = main,
                furiganaLine = furigana,
                backTranslation = backTranslation,
                engineTag = "AI 精译",
            )
        }

        internal fun parseQuickNoteAmount(
            rawAmountHint: String,
            tags: List<String>,
            jpyToCnyRate: Double,
        ): QuickEntryAmount? {
            val cleaned = rawAmountHint.trim()
            if (cleaned.isEmpty()) return null
            val numMatch = Regex("([0-9,]+(?:\\.\\d{1,2})?)").find(cleaned) ?: return null
            val value = numMatch.groupValues[1].replace(",", "").toDoubleOrNull()?.takeIf { it > 0.0 } ?: return null
            val isCny = listOf("CNY", "RMB", "人民币", "元", "块").any { cleaned.contains(it, ignoreCase = true) }
            val currency = if (isCny) "CNY" else "JPY"
            val safeRate = jpyToCnyRate.coerceIn(0.005, 1.0)
            val jpyEq = if (isCny) value / safeRate else value
            val knownCats = setOf("餐饮", "日用", "交通", "宠物", "医疗", "居住", "购物")
            val category = tags.firstOrNull { it in knownCats } ?: "其他"
            return QuickEntryAmount(
                value = value,
                currency = currency,
                category = category,
                jpyEquivalent = jpyEq,
            )
        }

        internal fun parseTranslationOutput(raw: String): Pair<String, String?> {
            val trimmed = raw.trim()
            val markerIdx = trimmed.indexOf("\n读音：")
            return if (markerIdx >= 0) {
                val main = trimmed.substring(0, markerIdx).trim()
                val furi = trimmed.substring(markerIdx + 1).trim()
                main to furi.ifEmpty { null }
            } else {
                trimmed to null
            }
        }
    }
}
