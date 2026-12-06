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
import dev.yorozuya.app.core.model.RecordStatus
import dev.yorozuya.app.core.model.RecordToolType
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
)

/**
 * 屏幕翻译执行引擎：
 * - 复用万事屋已配置的 BYOK 模型接口与 Keystore 密文管理
 * - 支持独立「快速翻译模型」覆盖与本地 256 条 LRU 缓存
 * - 支持对裁剪画面发起 VLM 多模态深度精读，并一键保存进万事屋记录本
 */
class ScreenTranslationEngine(
    private val repository: YorozuyaRepository,
    private val aiClient: AiClient,
    private val mediaRootDir: File,
    private val cache: TranslationLruCache = TranslationLruCache(),
) {

    suspend fun translateTextStream(
        sourceText: String,
        targetLanguage: String = "zh-Hans",
        showFuriganaHint: Boolean = true,
        modelOverride: String? = null,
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
                ScreenTranslationOutcome(translation = main, furiganaLine = furi, fromCache = true),
            )
        }

        val provider = repository.getDefaultProvider()
            ?: return@withContext Result.failure(IllegalStateException("请先在「设置 → 接口」配置 AI 模型接口"))
        val apiKey = repository.getProviderApiKey(provider)
            ?: return@withContext Result.failure(IllegalStateException("默认接口缺少 API Key"))

        val targetLabel = when (targetLanguage) {
            "ja" -> "自然地道的日语"
            "en" -> "自然简洁的英文"
            else -> "自然简洁的简体中文"
        }

        val systemPrompt = if (showFuriganaHint && targetLanguage == "zh-Hans") {
            """
            你是专业屏幕即时翻译助手。
            1. 先直接输出准确、自然的$targetLabel，保留原文数字、日期、金额、专有名词与重点条款。
            2. 如果原文含日文难读汉字，空一行后加一行以「读音：」开头的简短假名注音（例如「读音：完全予約制(かんぜんよやくせい) · 頂戴(ちょうだい)」），最多列 4 个重点词；如不含日文汉字则不要输出读音行。
            3. 严禁输出任何开场白、额外解释或 Markdown 标题。
            """.trimIndent()
        } else {
            "你是专业屏幕即时翻译助手。只输出准确、自然的$targetLabel，保留关键数字、日期、金额与专有名词。严禁输出任何解释、前缀或引号。"
        }

        val effectiveModel = modelOverride?.trim()?.takeIf { it.isNotEmpty() }
        val req = AiRequest(
            profile = provider,
            systemPrompt = systemPrompt,
            userPrompt = cleaned,
            attachments = emptyList(),
            modelOverride = effectiveModel,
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
        Result.success(ScreenTranslationOutcome(translation = main, furiganaLine = furi, fromCache = false))
    }

    /**
     * 对裁剪出的图片选区直接发起多模态精读（适合菜单、手写体、药袋、账单表格）。
     */
    suspend fun deepReadImageStream(
        bitmap: Bitmap,
        ocrHint: String?,
        onDelta: (String) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        val provider = repository.getDefaultProvider()
            ?: return@withContext Result.failure(IllegalStateException("请先在「设置 → 接口」配置支持视觉的模型接口"))
        val apiKey = repository.getProviderApiKey(provider)
            ?: return@withContext Result.failure(IllegalStateException("默认接口缺少 API Key"))

        val jpegBytes = encodeJpeg(bitmap, quality = 86)
        val hintText = ocrHint?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { "\n\n【离线参考文字】\n$it" }
            .orEmpty()

        val req = AiRequest(
            profile = provider,
            systemPrompt = """
                你是万事屋日本生活助手，请用简洁清晰的简体中文解读这张屏幕截图。
                输出结构：
                1. 直接给出准确翻译与关键信息（金额、日期、过敏原/注意事项、截止时间）。
                2. 如有菜单/表格/条款，用简短条目列出，不写废话。
            """.trimIndent(),
            userPrompt = "请帮我精读这张屏幕选区截图并提炼重点。$hintText",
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

    /**
     * 将屏幕翻译或框选精读结果一键存入万事屋记录本（严格遵守 UUIDv7 + SHA-256 规范）。
     */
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

    private fun encodeJpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        return baos.toByteArray()
    }

    companion object {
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
