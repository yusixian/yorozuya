package dev.yorozuya.app.core.speech

import com.google.mlkit.nl.translate.TranslateLanguage
import dev.yorozuya.app.core.ai.AiClient
import dev.yorozuya.app.core.ai.AiConnectionTestResult
import dev.yorozuya.app.core.ai.AiRequest
import dev.yorozuya.app.core.ai.AiStreamEvent
import dev.yorozuya.app.core.data.prefs.LiveTranslateMode
import dev.yorozuya.app.core.model.ProviderCapabilities
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ProviderProtocol
import dev.yorozuya.app.core.translate.LocalTranslateEngine
import dev.yorozuya.app.core.translate.OfflinePackStatus
import dev.yorozuya.app.core.translate.OfflineTextTranslator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSubtitleTranslatorTest {

    private val dummyProvider = ProviderProfile(
        id = "prov-test",
        name = "Demo Provider",
        protocol = ProviderProtocol.OPENAI_COMPATIBLE,
        baseUrl = "https://example.invalid/v1",
        defaultModel = "demo-fast",
        secretRef = "secret-demo",
        capabilities = ProviderCapabilities(vision = false, audio = false, streaming = true),
        isDefault = true,
        createdAt = "2026-01-01T00:00:00Z",
        updatedAt = "2026-01-01T00:00:00Z",
    )

    private class FakeOfflineTranslator(
        private val handler: (String, String) -> Result<String>,
    ) : OfflineTextTranslator {
        var calls = 0
        override val packStatus: StateFlow<OfflinePackStatus> = MutableStateFlow(
            OfflinePackStatus(
                downloadedLanguages = setOf(TranslateLanguage.JAPANESE, TranslateLanguage.CHINESE),
            ),
        )

        override suspend fun refreshDownloadedModels(): Set<String> = packStatus.value.downloadedLanguages

        override suspend fun translateOffline(
            sourceText: String,
            sourceLangHint: String,
            targetLanguage: String,
            autoDownloadIfMissing: Boolean,
        ): Result<String> {
            calls += 1
            return handler(sourceText, sourceLangHint)
        }
    }

    private class FakeAiClient(
        private val events: List<AiStreamEvent>,
    ) : AiClient {
        var streamCalls = 0

        override fun streamAnalyze(request: AiRequest, apiKey: String): Flow<AiStreamEvent> {
            streamCalls += 1
            return flow {
                for (event in events) emit(event)
            }
        }

        override suspend fun fetchModels(profile: ProviderProfile, apiKey: String): Result<List<String>> =
            Result.success(emptyList())

        override suspend fun testConnection(profile: ProviderProfile, apiKey: String): AiConnectionTestResult =
            AiConnectionTestResult(ok = true, latencyMs = 10L, message = "ok")
    }

    @Test
    fun `offline only translates locally without invoking AI client`() = runTest {
        val offline = FakeOfflineTranslator { _, _ -> Result.success("请在3号窗口领取号码牌") }
        val ai = FakeAiClient(listOf(AiStreamEvent.Delta("不应被调用"), AiStreamEvent.Completed()))
        val translator = LiveSubtitleTranslator(
            aiClient = ai,
            localTranslateEngine = offline,
            resolveCredentials = { dummyProvider to "fake-key" },
        )

        val updates = mutableListOf<LiveTranslationUpdate>()
        val res = translator.translateSentence(
            sourceText = "3番窓口で番号札をお受け取りください",
            recentContext = emptyList(),
            mode = LiveTranslateMode.OFFLINE_ONLY,
            sourceLangHint = "ja",
            onUpdate = { updates += it },
        )

        assertTrue(res.isSuccess)
        assertEquals(LiveTranslationStage.OFFLINE_READY, res.getOrThrow().stage)
        assertEquals("请在3号窗口领取号码牌", res.getOrThrow().text)
        assertEquals(1, offline.calls)
        assertEquals(0, ai.streamCalls)
        assertEquals(1, updates.size)
    }

    @Test
    fun `offline first emits instant local translation then refines with AI stream`() = runTest {
        val offline = FakeOfflineTranslator { _, _ -> Result.success("明天的10点请来复诊") }
        val ai = FakeAiClient(
            listOf(
                AiStreamEvent.Delta("请于明天上午"),
                AiStreamEvent.Delta("10点前来复诊。"),
                AiStreamEvent.Completed(),
            ),
        )
        val translator = LiveSubtitleTranslator(
            aiClient = ai,
            localTranslateEngine = offline,
            resolveCredentials = { dummyProvider to "fake-key" },
        )

        val updates = mutableListOf<LiveTranslationUpdate>()
        val res = translator.translateSentence(
            sourceText = "明日の10時に再診へお越しください",
            recentContext = emptyList(),
            mode = LiveTranslateMode.OFFLINE_FIRST_THEN_AI,
            sourceLangHint = "ja",
            onUpdate = { updates += it },
        )

        assertTrue(res.isSuccess)
        assertEquals(LiveTranslationStage.AI_DONE, res.getOrThrow().stage)
        assertEquals("请于明天上午10点前来复诊。", res.getOrThrow().text)
        assertEquals(LiveTranslationStage.OFFLINE_READY, updates.first().stage)
        assertEquals("明天的10点请来复诊", updates.first().text)
        assertTrue(updates.any { it.stage == LiveTranslationStage.AI_STREAMING })
        assertEquals(LiveTranslationStage.AI_DONE, updates.last().stage)
    }

    @Test
    fun `offline first preserves offline translation when AI fails or credentials missing`() = runTest {
        val offline = FakeOfflineTranslator { _, _ -> Result.success("药每天早晚饭后服用") }
        val ai = FakeAiClient(listOf(AiStreamEvent.Error("网络不可用")))
        val translator = LiveSubtitleTranslator(
            aiClient = ai,
            localTranslateEngine = offline,
            resolveCredentials = { null },
        )

        val updates = mutableListOf<LiveTranslationUpdate>()
        val res = translator.translateSentence(
            sourceText = "お薬は朝晩の食後に服用してください",
            recentContext = emptyList(),
            mode = LiveTranslateMode.OFFLINE_FIRST_THEN_AI,
            sourceLangHint = "ja",
            onUpdate = { updates += it },
        )

        assertTrue(res.isSuccess)
        assertEquals(LiveTranslationStage.OFFLINE_READY, res.getOrThrow().stage)
        assertEquals("药每天早晚饭后服用", res.getOrThrow().text)
        assertEquals(0, ai.streamCalls)
    }

    @Test
    fun `offline first restores complete offline translation when AI errors mid-stream`() = runTest {
        val offline = FakeOfflineTranslator { _, _ -> Result.success("请在收银台出示这张小票") }
        val ai = FakeAiClient(
            listOf(
                AiStreamEvent.Delta("请在"),
                AiStreamEvent.Error("连接中断"),
            ),
        )
        val translator = LiveSubtitleTranslator(
            aiClient = ai,
            localTranslateEngine = offline,
            resolveCredentials = { dummyProvider to "fake-key" },
        )

        val updates = mutableListOf<LiveTranslationUpdate>()
        val res = translator.translateSentence(
            sourceText = "レジでこのレシートをご提示ください",
            recentContext = emptyList(),
            mode = LiveTranslateMode.OFFLINE_FIRST_THEN_AI,
            sourceLangHint = "ja",
            onUpdate = { updates += it },
        )

        assertTrue(res.isSuccess)
        assertEquals(LiveTranslationStage.OFFLINE_READY, res.getOrThrow().stage)
        assertEquals("请在收银台出示这张小票", res.getOrThrow().text)
        assertEquals(LiveTranslationStage.OFFLINE_READY, updates.last().stage)
        assertEquals("请在收银台出示这张小票", updates.last().text)
    }

    @Test
    fun `offline first falls back cleanly to AI when offline pack is missing`() = runTest {
        val offline = FakeOfflineTranslator { _, _ -> Result.failure(IllegalStateException("缺少语言包")) }
        val ai = FakeAiClient(listOf(AiStreamEvent.Delta("请出示在留卡。"), AiStreamEvent.Completed()))
        val translator = LiveSubtitleTranslator(
            aiClient = ai,
            localTranslateEngine = offline,
            resolveCredentials = { dummyProvider to "fake-key" },
        )

        val res = translator.translateSentence(
            sourceText = "在留カードをご提示ください",
            recentContext = emptyList(),
            mode = LiveTranslateMode.OFFLINE_FIRST_THEN_AI,
            sourceLangHint = "ja",
            onUpdate = {},
        )

        assertTrue(res.isSuccess)
        assertEquals(LiveTranslationStage.AI_DONE, res.getOrThrow().stage)
        assertEquals("请出示在留卡。", res.getOrThrow().text)
    }

    @Test
    fun `skips Chinese sentences in offline modes to avoid duplicating or mangling text`() = runTest {
        val offline = FakeOfflineTranslator { _, _ -> Result.success("不应触发") }
        val ai = FakeAiClient(emptyList())
        val translator = LiveSubtitleTranslator(
            aiClient = ai,
            localTranslateEngine = offline,
            resolveCredentials = { dummyProvider to "fake-key" },
        )

        val res = translator.translateSentence(
            sourceText = "请问今天下午可以挂号吗",
            recentContext = emptyList(),
            mode = LiveTranslateMode.OFFLINE_FIRST_THEN_AI,
            sourceLangHint = null,
            onUpdate = {},
        )

        assertTrue(res.isSuccess)
        assertEquals(LiveTranslationStage.SKIPPED_SAME_LANGUAGE, res.getOrThrow().stage)
        assertEquals("", res.getOrThrow().text)
        assertEquals(0, offline.calls)
        assertEquals(0, ai.streamCalls)
    }

    @Test
    fun `partial offline preview ignores short strings and Chinese text while translating Japanese`() = runTest {
        val offline = FakeOfflineTranslator { src, _ -> Result.success("预览:$src") }
        val ai = FakeAiClient(emptyList())
        val translator = LiveSubtitleTranslator(
            aiClient = ai,
            localTranslateEngine = offline,
            resolveCredentials = { null },
        )

        assertNull(translator.translatePartialOffline("あした", "ja"))
        assertNull(translator.translatePartialOffline("请问这个怎么办理", "zh"))
        assertEquals(
            "预览:明日の予約を確認します",
            translator.translatePartialOffline("明日の予約を確認します", "ja"),
        )
        assertEquals(1, offline.calls)
    }

    @Test
    fun `source language detector distinguishes Chinese speech from Japanese pure kanji terms`() {
        assertEquals(
            TranslateLanguage.CHINESE,
            LocalTranslateEngine.resolveMlKitSourceLanguage("请问这个表格怎么填写", "auto"),
        )
        assertEquals(
            TranslateLanguage.CHINESE,
            LocalTranslateEngine.resolveMlKitSourceLanguage("好的，我知道了", "auto"),
        )
        assertEquals(
            TranslateLanguage.CHINESE,
            LocalTranslateEngine.resolveMlKitSourceLanguage("任意文本", "zh"),
        )
        assertEquals(
            TranslateLanguage.JAPANESE,
            LocalTranslateEngine.resolveMlKitSourceLanguage("完全予約制", "auto"),
        )
        assertEquals(
            TranslateLanguage.JAPANESE,
            LocalTranslateEngine.resolveMlKitSourceLanguage("受付終了", "auto"),
        )
    }
}
