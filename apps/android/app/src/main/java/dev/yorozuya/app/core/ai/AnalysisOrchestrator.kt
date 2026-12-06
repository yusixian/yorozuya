package dev.yorozuya.app.core.ai

import dev.yorozuya.app.core.data.prefs.UserPreferencesRepository
import dev.yorozuya.app.core.data.repository.YorozuyaRepository
import dev.yorozuya.app.core.model.AnalysisResult
import dev.yorozuya.app.core.model.AnalysisStatus
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.ChunkStatus
import dev.yorozuya.app.core.model.FollowUpMessage
import dev.yorozuya.app.core.model.FollowUpRole
import dev.yorozuya.app.core.model.MediaItem
import dev.yorozuya.app.core.model.MediaKind
import dev.yorozuya.app.core.model.PromptPreset
import dev.yorozuya.app.core.model.ProviderAudioMode
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ProviderProtocol
import dev.yorozuya.app.core.model.RecordMark
import dev.yorozuya.app.core.model.RecordStatus
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 统一 AI 解读编排器：
 * - 支持多图打包单次流式解读；
 * - 支持音频单切片直出 / 多切片逐片缓存 + 全局汇总流式输出（失败单片独立重试）；
 * - 支持将录音 Mark 标重点时间戳自动注入 Prompt；
 * - 支持多轮追问与一键切源/换预设重跑。
 */
class AnalysisOrchestrator(
    private val repository: YorozuyaRepository,
    private val aiClient: AiClient,
    private val mediaRootDir: File,
    private val userPreferences: UserPreferencesRepository? = null,
) {
    suspend fun analyzeRecord(
        recordId: String,
        preset: PromptPreset,
        userNote: String = "",
        providerOverride: ProviderProfile? = null,
        skipUnreadyAudioChunks: Boolean = false,
    ): Result<AnalysisResult> = withContext(Dispatchers.IO) {
        val record = repository.getRecord(recordId)
            ?: return@withContext Result.failure(IllegalArgumentException("记录不存在：$recordId"))
        val provider = providerOverride ?: repository.getDefaultProvider()
        if (provider == null) {
            val msg = "尚未配置模型接口，请先前往「设置」添加"
            recordFailure(record.id, null, "-", preset, msg)
            return@withContext Result.failure(IllegalStateException(msg))
        }
        val apiKey = repository.getProviderApiKey(provider)
        if (apiKey.isNullOrBlank()) {
            val msg = "未找到 ${provider.name} 的 API Key，请在「设置」重新填写"
            recordFailure(record.id, provider.id, provider.defaultModel, preset, msg)
            return@withContext Result.failure(IllegalStateException(msg))
        }

        repository.updateRecordStatus(record.id, RecordStatus.PROCESSING)

        val audioChunks = record.mediaItems.filter { it.kind == MediaKind.AUDIO_CHUNK }
        val images = record.mediaItems.filter { it.kind == MediaKind.IMAGE }
        if (audioChunks.isEmpty() && images.isEmpty()) {
            val msg = "该记录没有可用的本地图片或录音文件"
            recordFailure(record.id, provider.id, provider.defaultModel, preset, msg)
            return@withContext Result.failure(IllegalStateException(msg))
        }

        // 多切片音频、已有端侧实时字幕缓存、或 OpenAI 两段式 STT：直接复用缓存转写或逐片转写，再全局流式汇总
        val hasCachedLiveTranscript = audioChunks.any {
            it.chunkStatus == ChunkStatus.DONE && !it.chunkTranscript.isNullOrBlank()
        }
        if (audioChunks.isNotEmpty() &&
            (audioChunks.size > 1 ||
                hasCachedLiveTranscript ||
                skipUnreadyAudioChunks ||
                (provider.protocol == ProviderProtocol.OPENAI_COMPATIBLE &&
                    provider.audioMode == ProviderAudioMode.OPENAI_STT_TWO_STAGE))
        ) {
            return@withContext analyzeAudioChunksWithCache(
                record = record,
                provider = provider,
                apiKey = apiKey,
                preset = preset,
                userNote = userNote,
                skipUnreadyAudioChunks = skipUnreadyAudioChunks,
            )
        }

        // 单次多模态请求（多图数组 或 单切片音频直传）
        val attachments = loadMediaAttachments(mediaRootDir, images + audioChunks)

        val promptText = buildUserPrompt(preset, userNote, record.marks)
        runStreamingAnalysis(
            record = record,
            provider = provider,
            apiKey = apiKey,
            preset = preset,
            userPrompt = promptText,
            attachments = attachments,
        )
    }

    private suspend fun analyzeAudioChunksWithCache(
        record: CaptureRecord,
        provider: ProviderProfile,
        apiKey: String,
        preset: PromptPreset,
        userNote: String,
        skipUnreadyAudioChunks: Boolean = false,
    ): Result<AnalysisResult> {
        val chunks = record.mediaItems.filter { it.kind == MediaKind.AUDIO_CHUNK }
        val hasAnyTranscript = chunks.any { !it.chunkTranscript.isNullOrBlank() }
        var failedCount = 0
        var skippedUnsupportedCount = 0
        var audioUnsupportedByModel = false
        var firstErrorMessage: String? = null
        val transcripts = mutableListOf<String>()

        chunks.forEachIndexed { idx, chunk ->
            // 已有缓存转写/实时字幕：直接复用
            if (!chunk.chunkTranscript.isNullOrBlank()) {
                transcripts.add("【片段 ${idx + 1}】\n${chunk.chunkTranscript}")
                return@forEachIndexed
            }
            // 实时字幕已标记完成的静音尾段：直接跳过，不再无谓上传音频
            if (chunk.chunkStatus == ChunkStatus.DONE) {
                return@forEachIndexed
            }
            // 用户主动选择「仅用已有字幕总结」且确实存在其他段字幕：跳过未转写音频段
            if (skipUnreadyAudioChunks && hasAnyTranscript) {
                skippedUnsupportedCount++
                return@forEachIndexed
            }
            // 已知当前模型拒绝音频直传：不再重复发送无意义的 400 请求
            if (audioUnsupportedByModel) {
                skippedUnsupportedCount++
                failedCount++
                return@forEachIndexed
            }

            val file = File(mediaRootDir, chunk.relativePath)
            if (!file.exists()) {
                repository.updateChunkResult(chunk.id, ChunkStatus.FAILED, null)
                failedCount++
                return@forEachIndexed
            }

            repository.updateChunkResult(chunk.id, ChunkStatus.PROCESSING, chunk.chunkTranscript)
            val attachment = AiMediaAttachment(chunk.mimeType, file.readBytes(), file.name)

            val chunkResult: Result<String> =
                if (provider.protocol == ProviderProtocol.OPENAI_COMPATIBLE &&
                    provider.audioMode == ProviderAudioMode.OPENAI_STT_TWO_STAGE
                ) {
                    aiClient.transcribeAudio(provider, apiKey, attachment, languageHint = "ja")
                } else {
                    collectSingleChunkSummary(provider, apiKey, attachment, idx + 1)
                }

            chunkResult.fold(
                onSuccess = { text ->
                    repository.updateChunkResult(chunk.id, ChunkStatus.DONE, text)
                    transcripts.add("【片段 ${idx + 1}】\n$text")
                },
                onFailure = { err ->
                    val errText = err.message.orEmpty()
                    if (firstErrorMessage == null && errText.isNotBlank()) {
                        firstErrorMessage = errText
                    }
                    if (isUnsupportedAudioError(errText)) {
                        audioUnsupportedByModel = true
                        skippedUnsupportedCount++
                        // 若整条录音已经有其他段的实时字幕，将此空/尾段静默回退而不卡死整篇总结
                        repository.updateChunkResult(
                            chunk.id,
                            if (hasAnyTranscript) ChunkStatus.DONE else ChunkStatus.FAILED,
                            null,
                        )
                    } else {
                        repository.updateChunkResult(chunk.id, ChunkStatus.FAILED, null)
                    }
                    failedCount++
                },
            )
        }

        // 兜底核心：已有实时字幕且唯一失败原因是当前模型不支持音频上传 -> 自动基于已有字幕完成整篇总结！
        val canAutoFallbackToSubtitles = transcripts.isNotEmpty() &&
            failedCount > 0 &&
            audioUnsupportedByModel &&
            skippedUnsupportedCount == failedCount

        if (failedCount > 0 && !canAutoFallbackToSubtitles) {
            val status = if (transcripts.isNotEmpty()) RecordStatus.PARTIAL_ERROR else RecordStatus.ERROR
            val msg = buildAudioFailureMessage(
                modelName = provider.defaultModel,
                failedCount = failedCount,
                hasCachedTranscripts = transcripts.isNotEmpty(),
                firstError = firstErrorMessage,
            )
            recordFailure(record.id, provider.id, provider.defaultModel, preset, msg, status)
            return Result.failure(IllegalStateException(msg))
        }

        if (transcripts.isEmpty()) {
            val msg = "录音未识别到可用人声内容，请重试或更换支持音频的模型接口。"
            recordFailure(record.id, provider.id, provider.defaultModel, preset, msg, RecordStatus.ERROR)
            return Result.failure(IllegalStateException(msg))
        }

        val combinedNote = buildString {
            if (userNote.isNotBlank()) {
                append(userNote.trim())
                append("\n\n")
            }
            append("以下是按时间顺序整理的分段录音转写与要点：\n\n")
            append(transcripts.joinToString("\n\n"))
            if (skippedUnsupportedCount > 0) {
                append("\n\n（注：另有 $skippedUnsupportedCount 段录音无本地字幕，已基于已有实时字幕完成整理）")
            }
        }

        return runStreamingAnalysis(
            record = record,
            provider = provider,
            apiKey = apiKey,
            preset = preset,
            userPrompt = buildUserPrompt(preset, combinedNote, record.marks),
            attachments = emptyList(),
        )
    }

    private suspend fun collectSingleChunkSummary(
        provider: ProviderProfile,
        apiKey: String,
        attachment: AiMediaAttachment,
        chunkNumber: Int,
    ): Result<String> {
        val sb = StringBuilder()
        var errorMsg: String? = null
        val req = AiRequest(
            profile = provider,
            systemPrompt = "请忠实转写并提炼这段日语（或中日混合）录音片段的关键信息，保留关键数字、日期与日语专有名词。",
            userPrompt = "这是第 $chunkNumber 段录音，请输出清晰的分段转写与核心要点。",
            attachments = listOf(attachment),
        )
        aiClient.streamAnalyze(req, apiKey).collect { event ->
            when (event) {
                is AiStreamEvent.Delta -> sb.append(event.text)
                is AiStreamEvent.Error -> errorMsg = event.message
                is AiStreamEvent.Completed -> Unit
            }
        }
        return if (errorMsg != null) {
            Result.failure(IllegalStateException(errorMsg))
        } else {
            Result.success(sb.toString().trim())
        }
    }

    private suspend fun runStreamingAnalysis(
        record: CaptureRecord,
        provider: ProviderProfile,
        apiKey: String,
        preset: PromptPreset,
        userPrompt: String,
        attachments: List<AiMediaAttachment>,
    ): Result<AnalysisResult> {
        val now = TimeUtil.nowIsoUtc()
        val analysisId = UuidV7.generate()
        var current = AnalysisResult(
            id = analysisId,
            providerProfileId = provider.id,
            model = provider.defaultModel,
            promptPresetId = preset.id,
            promptSnapshot = userPrompt,
            status = AnalysisStatus.STREAMING,
            markdown = "",
            errorMessage = null,
            usage = null,
            createdAt = now,
            updatedAt = now,
        )
        repository.upsertAnalysis(record.id, current)

        val buffer = StringBuilder()
        var lastFlushMs = 0L
        var failureMessage: String? = null

        val aiRequest = AiRequest(
            profile = provider,
            systemPrompt = preset.systemPrompt,
            userPrompt = userPrompt,
            attachments = attachments,
        )

        aiClient.streamAnalyze(aiRequest, apiKey).collect { event ->
            when (event) {
                is AiStreamEvent.Delta -> {
                    buffer.append(event.text)
                    val nowMs = System.currentTimeMillis()
                    if (nowMs - lastFlushMs >= 120L) {
                        lastFlushMs = nowMs
                        current = current.copy(
                            markdown = buffer.toString(),
                            updatedAt = TimeUtil.nowIsoUtc(),
                        )
                        repository.upsertAnalysis(record.id, current)
                    }
                }
                is AiStreamEvent.Completed -> {
                    current = current.copy(
                        status = AnalysisStatus.COMPLETED,
                        markdown = buffer.toString(),
                        usage = event.usage,
                        updatedAt = TimeUtil.nowIsoUtc(),
                    )
                    repository.upsertAnalysis(record.id, current)
                }
                is AiStreamEvent.Error -> {
                    val hasAudioAttachment = attachments.any { it.mimeType.startsWith("audio/") }
                    val friendlyErr = if (hasAudioAttachment && isUnsupportedAudioError(event.message)) {
                        buildAudioFailureMessage(
                            modelName = provider.defaultModel,
                            failedCount = 1,
                            hasCachedTranscripts = false,
                            firstError = event.message,
                        )
                    } else {
                        event.message
                    }
                    failureMessage = friendlyErr
                    current = current.copy(
                        status = AnalysisStatus.FAILED,
                        markdown = buffer.toString(),
                        errorMessage = friendlyErr,
                        updatedAt = TimeUtil.nowIsoUtc(),
                    )
                    repository.upsertAnalysis(record.id, current)
                }
            }
        }

        return if (failureMessage != null) {
            repository.updateRecordStatus(record.id, RecordStatus.ERROR)
            Result.failure(IllegalStateException(failureMessage))
        } else {
            repository.updateRecordStatus(record.id, RecordStatus.READY)
            // 若开启自动重命名且当前仍为默认占位标题，静默按内容生成简洁中文标题
            val prefs = runCatching { userPreferences?.preferencesFlow?.first() }.getOrNull()
            if (prefs?.autoRenameEnabled == true && isLikelyDefaultTitle(record.title)) {
                runCatching { generateRecordTitle(record.id) }
            }
            Result.success(current)
        }
    }

    /**
     * 根据记录内容（解读结果 / 实时字幕 / 重点标记）调用轻量模型生成简洁中文标题并更新到数据库。
     */
    suspend fun generateRecordTitle(recordId: String): Result<String> = withContext(Dispatchers.IO) {
        val record = repository.getRecord(recordId)
            ?: return@withContext Result.failure(IllegalArgumentException("记录不存在"))

        val prefs = runCatching { userPreferences?.preferencesFlow?.first() }.getOrNull()
        val providers = repository.getProviders()
        val baseProvider = prefs?.renameProviderId?.takeIf { it.isNotBlank() }
            ?.let { id -> providers.firstOrNull { it.id == id } }
            ?: repository.getDefaultProvider()
            ?: return@withContext Result.failure(IllegalStateException("请先配置模型接口"))

        val apiKey = repository.getProviderApiKey(baseProvider)
            ?: return@withContext Result.failure(IllegalStateException("缺少 ${baseProvider.name} 的 API Key"))

        val modelOverride = prefs?.renameModelOverride?.trim().orEmpty()
        val effectiveProvider = if (modelOverride.isNotBlank()) {
            baseProvider.copy(defaultModel = modelOverride)
        } else {
            baseProvider
        }

        val sourceContent = buildString {
            val completedMarkdown = record.analyses
                .filter { it.status == AnalysisStatus.COMPLETED && it.markdown.isNotBlank() }
                .maxByOrNull { it.createdAt }
                ?.markdown
            if (!completedMarkdown.isNullOrBlank()) {
                append(completedMarkdown.take(900))
            } else {
                val transcripts = record.mediaItems
                    .mapNotNull { it.chunkTranscript?.takeIf { t -> t.isNotBlank() } }
                    .joinToString("\n")
                if (transcripts.isNotBlank()) {
                    append(transcripts.take(900))
                } else if (record.marks.isNotEmpty()) {
                    append(record.marks.mapNotNull { it.label }.joinToString("；"))
                }
            }
        }.trim()

        if (sourceContent.isBlank()) {
            return@withContext Result.failure(IllegalStateException("当前记录尚无解读或字幕内容，无法生成标题"))
        }

        val req = AiRequest(
            profile = effectiveProvider,
            systemPrompt = "你是记录标题生成助手。请根据内容提炼一个 6 到 14 字的简洁中文标题，直接概括核心主题。严禁输出引号、书名号、句号、序号、前缀或任何解释，只输出标题本身。",
            userPrompt = "请为以下内容生成简洁中文标题：\n\n$sourceContent",
            attachments = emptyList(),
        )

        val sb = StringBuilder()
        var errorMsg: String? = null
        aiClient.streamAnalyze(req, apiKey).collect { event ->
            when (event) {
                is AiStreamEvent.Delta -> sb.append(event.text)
                is AiStreamEvent.Error -> errorMsg = event.message
                is AiStreamEvent.Completed -> Unit
            }
        }

        if (errorMsg != null && sb.isEmpty()) {
            return@withContext Result.failure(IllegalStateException(errorMsg))
        }

        val cleanTitle = sanitizeGeneratedTitle(sb.toString())
        if (cleanTitle.isBlank()) {
            return@withContext Result.failure(IllegalStateException("模型未返回有效标题"))
        }

        repository.updateRecordTitle(record.id, cleanTitle)
        Result.success(cleanTitle)
    }

    private suspend fun recordFailure(
        recordId: String,
        providerId: String?,
        model: String,
        preset: PromptPreset,
        errorMessage: String,
        recordStatus: RecordStatus = RecordStatus.ERROR,
    ) {
        val now = TimeUtil.nowIsoUtc()
        repository.upsertAnalysis(
            recordId,
            AnalysisResult(
                id = UuidV7.generate(),
                providerProfileId = providerId ?: UuidV7.generate(),
                model = model,
                promptPresetId = preset.id,
                promptSnapshot = preset.title,
                status = AnalysisStatus.FAILED,
                markdown = "",
                errorMessage = errorMessage,
                usage = null,
                createdAt = now,
                updatedAt = now,
            ),
        )
        repository.updateRecordStatus(recordId, recordStatus)
    }

    suspend fun sendFollowUp(
        recordId: String,
        analysisId: String,
        question: String,
        providerOverride: ProviderProfile? = null,
    ): Result<FollowUpMessage> = withContext(Dispatchers.IO) {
        val record = repository.getRecord(recordId)
            ?: return@withContext Result.failure(IllegalArgumentException("记录不存在"))
        val analysis = record.analyses.firstOrNull { it.id == analysisId }
            ?: return@withContext Result.failure(IllegalArgumentException("解读记录不存在"))
        val provider = providerOverride
            ?: repository.getProviders().firstOrNull { it.id == analysis.providerProfileId }
            ?: repository.getDefaultProvider()
            ?: return@withContext Result.failure(IllegalStateException("请先在设置里配置 AI 接口"))
        val apiKey = repository.getProviderApiKey(provider)
            ?: return@withContext Result.failure(IllegalStateException("缺少 API Key"))

        val userMsg = FollowUpMessage(
            id = UuidV7.generate(),
            analysisId = analysisId,
            role = FollowUpRole.USER,
            content = question.trim(),
            createdAt = TimeUtil.nowIsoUtc(),
        )
        repository.addFollowUp(recordId, userMsg)

        val assistantId = UuidV7.generate()
        var assistantMsg = FollowUpMessage(
            id = assistantId,
            analysisId = analysisId,
            role = FollowUpRole.ASSISTANT,
            content = "思考中...",
            createdAt = TimeUtil.nowIsoUtc(),
        )
        repository.addFollowUp(recordId, assistantMsg)

        // 构造多轮上下文：将初始原图挂回首轮 user 消息，并串联初始解读结果与历史追问
        val imageAttachments = loadMediaAttachments(
            mediaRootDir = mediaRootDir,
            items = record.mediaItems.filter { it.kind == MediaKind.IMAGE },
        )

        val sb = StringBuilder()
        var errorMsg: String? = null
        val req = buildFollowUpRequest(
            provider = provider,
            analysis = analysis,
            previousFollowUps = record.followUps.filter { it.analysisId == analysisId },
            question = question,
            imageAttachments = imageAttachments,
        )

        aiClient.streamAnalyze(req, apiKey).collect { event ->
            when (event) {
                is AiStreamEvent.Delta -> {
                    sb.append(event.text)
                    assistantMsg = assistantMsg.copy(content = sb.toString())
                    repository.addFollowUp(recordId, assistantMsg)
                }
                is AiStreamEvent.Completed -> {
                    assistantMsg = assistantMsg.copy(content = sb.toString().ifBlank { "（无返回内容）" })
                    repository.addFollowUp(recordId, assistantMsg)
                }
                is AiStreamEvent.Error -> {
                    errorMsg = event.message
                    assistantMsg = assistantMsg.copy(content = "追问失败：${event.message}")
                    repository.addFollowUp(recordId, assistantMsg)
                }
            }
        }

        if (errorMsg != null) {
            Result.failure(IllegalStateException(errorMsg))
        } else {
            Result.success(assistantMsg)
        }
    }

    companion object {
        fun isLikelyDefaultTitle(title: String): Boolean {
            val t = title.trim()
            if (t.isEmpty() || t == "新记录") return true
            if (t.startsWith("长录音 ")) return true
            if (Regex("（\\d+\\s*张）$").containsMatchIn(t) || Regex("\\(\\d+\\s*张\\)$").containsMatchIn(t)) return true
            return false
        }

        fun sanitizeGeneratedTitle(raw: String): String {
            return raw.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()
                .removePrefix("标题：")
                .removePrefix("标题:")
                .trim('"', '\'', '“', '”', '「', '」', '《', '》', '#', '*', ' ', '。', '.', '：', ':')
                .take(24)
                .trim()
        }

        fun buildUserPrompt(
            preset: PromptPreset,
            userNote: String,
            marks: List<RecordMark>,
        ): String {
            val noteBlock = if (userNote.isBlank()) "" else "\n\n用户补充说明：${userNote.trim()}"
            val base = preset.userPromptTemplate.replace("{{userNote}}", noteBlock).trim()
            if (marks.isEmpty()) return base

            val marksText = marks.sortedBy { it.offsetMs }.joinToString("\n") { mark ->
                val ts = TimeUtil.formatDurationMs(mark.offsetMs)
                val label = mark.label?.takeIf { it.isNotBlank() } ?: "重点标记"
                "- [$ts] $label"
            }
            return "$base\n\n用户在录音过程中手动标记了以下重点时间点，请在核心结论中优先展开核对：\n$marksText"
        }

        /**
         * 判断服务端返回是否属于「当前模型/后端不支持直接上传音频（input_audio）」。
         */
        fun isUnsupportedAudioError(rawError: String?): Boolean {
            val lower = rawError?.lowercase().orEmpty()
            if (lower.isBlank()) return false
            return lower.contains("expected image mime type") ||
                lower.contains("video/mp4") ||
                lower.contains("invalid image") ||
                lower.contains("input_audio") ||
                lower.contains("does not support audio") ||
                lower.contains("audio is not supported") ||
                lower.contains("unsupported media") ||
                lower.contains("unsupported content type") ||
                (lower.contains("audio") && (lower.contains("not support") || lower.contains("invalid") || lower.contains("unsupported")))
        }

        fun buildAudioFailureMessage(
            modelName: String,
            failedCount: Int,
            hasCachedTranscripts: Boolean,
            firstError: String?,
        ): String {
            if (isUnsupportedAudioError(firstError)) {
                val modelLabel = modelName.ifBlank { "当前模型" }
                return if (hasCachedTranscripts) {
                    "当前模型（$modelLabel）不支持直接听音频，可点「仅用已有字幕总结」直接生成，或切换支持音频的模型。"
                } else {
                    "当前模型（$modelLabel）不支持直接听音频。请切换支持音频的模型（如 Gemini Flash），或在「设置 → 接口」改为 Whisper 两段式，也可在录音页开启离线实时字幕。"
                }
            }
            val detail = firstError?.trim()?.takeIf { it.isNotBlank() }?.take(120)
            return if (hasCachedTranscripts) {
                if (detail != null) {
                    "有 $failedCount 段录音处理失败（$detail），可点「仅用已有字幕总结」跳过失败段，或点击重试。"
                } else {
                    "有 $failedCount 段录音处理失败，可点「仅用已有字幕总结」跳过失败段，或点击重试。"
                }
            } else {
                if (detail != null) {
                    "有 $failedCount 段录音处理失败：$detail"
                } else {
                    "有 $failedCount 段录音处理失败，请检查接口配置后重试。"
                }
            }
        }

        fun loadMediaAttachments(
            mediaRootDir: File,
            items: List<MediaItem>,
        ): List<AiMediaAttachment> = items.mapNotNull { item ->
            val file = File(mediaRootDir, item.relativePath)
            if (file.exists()) {
                AiMediaAttachment(
                    mimeType = item.mimeType,
                    bytes = file.readBytes(),
                    fileName = file.name,
                )
            } else {
                null
            }
        }

        fun buildFollowUpRequest(
            provider: ProviderProfile,
            analysis: AnalysisResult,
            previousFollowUps: List<FollowUpMessage>,
            question: String,
            imageAttachments: List<AiMediaAttachment>,
        ): AiRequest {
            val history = buildList {
                add(
                    FollowUpMessage(
                        id = analysis.id,
                        analysisId = analysis.id,
                        role = FollowUpRole.USER,
                        content = analysis.promptSnapshot,
                        createdAt = analysis.createdAt,
                    ),
                )
                add(
                    FollowUpMessage(
                        id = "${analysis.id}-ans",
                        analysisId = analysis.id,
                        role = FollowUpRole.ASSISTANT,
                        content = analysis.markdown,
                        createdAt = analysis.updatedAt,
                    ),
                )
                addAll(previousFollowUps)
            }
            val systemPrompt = if (imageAttachments.isNotEmpty()) {
                "你是 Yorozuya 万事屋的在日生活助手。首轮对话中已附带用户最初上传的全部 ${imageAttachments.size} 张原图（按顺序对应第 1 至第 ${imageAttachments.size} 张）。请结合原图内容与先前的解读结论，直接、简明地回答用户的追问；仅当原图中确实模糊或缺失信息时再提醒核对原件。"
            } else {
                "你是 Yorozuya 万事屋的在日生活助手。请结合先前的解读结论，直接、简明地回答用户的追问；如有不确定的细节请提醒核对原件。"
            }
            return AiRequest(
                profile = provider,
                systemPrompt = systemPrompt,
                userPrompt = question.trim(),
                history = history,
                historyAttachments = if (imageAttachments.isNotEmpty()) {
                    mapOf(0 to imageAttachments)
                } else {
                    emptyMap()
                },
            )
        }
    }
}
