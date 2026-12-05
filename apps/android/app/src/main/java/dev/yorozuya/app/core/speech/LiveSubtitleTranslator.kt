package dev.yorozuya.app.core.speech

import dev.yorozuya.app.core.ai.AiClient
import dev.yorozuya.app.core.ai.AiRequest
import dev.yorozuya.app.core.ai.AiStreamEvent
import dev.yorozuya.app.core.data.repository.YorozuyaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 句级实时字幕翻译器（日语 / 混合语种 → 简体中文）：
 * - 复用用户已配置的 BYOK 默认模型接口
 * - 携带最近 3 句上下文，保证代词、数字、医院/役所专有名词连贯
 * - 流式回调中文译文；无接口或断网时安静降级，不中断录音与日文字幕
 */
class LiveSubtitleTranslator(
    private val repository: YorozuyaRepository,
    private val aiClient: AiClient,
) {
    suspend fun translateSentence(
        sourceText: String,
        recentContext: List<Pair<String, String>>,
        onDelta: (String) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleaned = sourceText.trim()
        if (cleaned.isEmpty()) return@withContext Result.success("")

        val provider = repository.getDefaultProvider()
            ?: return@withContext Result.failure(IllegalStateException("未配置模型接口"))
        val apiKey = repository.getProviderApiKey(provider)
            ?: return@withContext Result.failure(IllegalStateException("缺少 API Key"))

        val contextBlock = if (recentContext.isEmpty()) {
            ""
        } else {
            val lines = recentContext.takeLast(3).joinToString("\n") { (src, zh) ->
                if (zh.isNotBlank()) "原文：$src\n译文：$zh" else "原文：$src"
            }
            "【前文参考（仅用于保持语义连贯，不要重复翻译前文）】\n$lines\n\n"
        }

        val req = AiRequest(
            profile = provider,
            systemPrompt = SYSTEM_PROMPT,
            userPrompt = "${contextBlock}请将下面这句话翻译为自然简洁的简体中文：\n$cleaned",
            attachments = emptyList(),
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

        if (errorMsg != null && sb.isEmpty()) {
            Result.failure(IllegalStateException(errorMsg))
        } else {
            Result.success(sb.toString().trim())
        }
    }

    private companion object {
        const val SYSTEM_PROMPT =
            "你是专业日语→简体中文同声传译字幕助手。只输出当前句子的简体中文译文，保留关键数字、日期、金额与专有名词；如果输入本身已是简体中文，则仅做轻度顺句整理。严禁输出任何解释、括号备注、前缀或引号。"
    }
}
