package dev.yorozuya.app.core.ai

import dev.yorozuya.app.core.data.repository.YorozuyaRepository
import dev.yorozuya.app.core.model.AnalysisResult
import dev.yorozuya.app.core.model.AnalysisStatus
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.ChunkStatus
import dev.yorozuya.app.core.model.FollowUpMessage
import dev.yorozuya.app.core.model.FollowUpRole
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
) {
    suspend fun analyzeRecord(
        recordId: String,
        preset: PromptPreset,
        userNote: String = "",
        providerOverride: ProviderProfile? = null,
    ): Result<AnalysisResult> = withContext(Dispatchers.IO) {
        val record = repository.getRecord(recordId)
            ?: return@withContext Result.failure(IllegalArgumentException("记录不存在：$recordId"))
        val provider = providerOverride ?: repository.getDefaultProvider()
            ?: return@withContext Result.failure(IllegalStateException("尚未配置 BYOK 提供商，请先前往设置页添加"))
        val apiKey = repository.getProviderApiKey(provider)
            ?: return@withContext Result.failure(IllegalStateException("Keystore 中未找到 ${provider.name} 的 API Key，请重新录入"))

        repository.updateRecordStatus(record.id, RecordStatus.PROCESSING)

        val audioChunks = record.mediaItems.filter { it.kind == MediaKind.AUDIO_CHUNK }
        val images = record.mediaItems.filter { it.kind == MediaKind.IMAGE }

        // 多切片音频或 OpenAI 两段式 STT：先逐片转写并缓存 chunkTranscript，再全局流式汇总
        if (audioChunks.isNotEmpty() &&
            (audioChunks.size > 1 ||
                (provider.protocol == ProviderProtocol.OPENAI_COMPATIBLE &&
                    provider.audioMode == ProviderAudioMode.OPENAI_STT_TWO_STAGE))
        ) {
            return@withContext analyzeAudioChunksWithCache(record, provider, apiKey, preset, userNote)
        }

        // 单次多模态请求（多图数组 或 单切片音频直传）
        val attachments = (images + audioChunks).mapNotNull { item ->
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
    ): Result<AnalysisResult> {
        val chunks = record.mediaItems.filter { it.kind == MediaKind.AUDIO_CHUNK }
        var failedCount = 0
        val transcripts = mutableListOf<String>()

        chunks.forEachIndexed { idx, chunk ->
            if (chunk.chunkStatus == ChunkStatus.DONE && !chunk.chunkTranscript.isNullOrBlank()) {
                transcripts.add("【片段 ${idx + 1}】\n${chunk.chunkTranscript}")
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
                onFailure = {
                    repository.updateChunkResult(chunk.id, ChunkStatus.FAILED, null)
                    failedCount++
                },
            )
        }

        if (failedCount > 0) {
            val status = if (transcripts.isNotEmpty()) RecordStatus.PARTIAL_ERROR else RecordStatus.ERROR
            repository.updateRecordStatus(record.id, status)
            return Result.failure(
                IllegalStateException("有 $failedCount 个录音切片处理失败（已成功片段已缓存，可随时点击重试补跑）"),
            )
        }

        val combinedNote = buildString {
            if (userNote.isNotBlank()) {
                append(userNote.trim())
                append("\n\n")
            }
            append("以下是按时间顺序整理的分段录音转写与要点：\n\n")
            append(transcripts.joinToString("\n\n"))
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
            userPrompt = "这是第 $chunkNumber 段录音切片，请输出清晰的分段转写与核心要点。",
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
                    failureMessage = event.message
                    current = current.copy(
                        status = AnalysisStatus.FAILED,
                        markdown = buffer.toString(),
                        errorMessage = event.message,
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
            Result.success(current)
        }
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
            ?: return@withContext Result.failure(IllegalStateException("请先配置 BYOK 提供商"))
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

        // 构造多轮上下文：将初始解读摘要作为第一条 assistant 消息 + 历史追问
        val history = buildList {
            add(
                FollowUpMessage(
                    id = analysis.id,
                    analysisId = analysisId,
                    role = FollowUpRole.USER,
                    content = analysis.promptSnapshot,
                    createdAt = analysis.createdAt,
                ),
            )
            add(
                FollowUpMessage(
                    id = "${analysis.id}-ans",
                    analysisId = analysisId,
                    role = FollowUpRole.ASSISTANT,
                    content = analysis.markdown,
                    createdAt = analysis.updatedAt,
                ),
            )
            addAll(record.followUps.filter { it.analysisId == analysisId })
        }

        val sb = StringBuilder()
        var errorMsg: String? = null
        val req = AiRequest(
            profile = provider,
            systemPrompt = "你是 Yorozuya 万事屋的在日生活助手。请结合先前的解读结论，直接、简明地回答用户的追问；如有不确定的细节请提醒核对原件。",
            userPrompt = question.trim(),
            history = history,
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
    }
}
