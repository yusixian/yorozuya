package dev.yorozuya.app.core.speech

import dev.yorozuya.app.core.ai.AiClient
import dev.yorozuya.app.core.ai.AiConnectionTestResult
import dev.yorozuya.app.core.ai.AiRequest
import dev.yorozuya.app.core.ai.AiStreamEvent
import dev.yorozuya.app.core.model.ProviderCapabilities
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ProviderProtocol
import dev.yorozuya.app.core.translate.OfflinePackStatus
import dev.yorozuya.app.core.translate.OfflineTextTranslator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FaceToFaceInterpreterTest {

    private val dummyProvider = ProviderProfile(
        id = "p1",
        name = "TestProvider",
        protocol = ProviderProtocol.OPENAI_COMPATIBLE,
        baseUrl = "https://example.invalid/v1",
        defaultModel = "test-model",
        secretRef = "ref",
        capabilities = ProviderCapabilities(vision = false, audio = false, streaming = true),
        createdAt = "2026-12-08T00:00:00Z",
        updatedAt = "2026-12-08T00:00:00Z",
    )

    private class FakeOfflineTranslator(
        private val mapping: (String, String) -> Result<String>,
    ) : OfflineTextTranslator {
        override val packStatus: StateFlow<OfflinePackStatus> = MutableStateFlow(OfflinePackStatus())
        override suspend fun refreshDownloadedModels(): Set<String> = emptySet()
        override suspend fun translateOffline(
            sourceText: String,
            sourceLangHint: String,
            targetLanguage: String,
            autoDownloadIfMissing: Boolean,
        ): Result<String> = mapping(sourceText, targetLanguage)
    }

    @Test
    fun bidirectionalDetection_routesChineseToJaAndJapaneseToZh() {
        assertEquals(
            "zh" to LiveSubtitleTranslator.TARGET_LANGUAGE_JA,
            LiveSubtitleTranslator.resolveBidirectionalTarget("请问洗手间在哪里？"),
        )
        assertEquals(
            "ja" to LiveSubtitleTranslator.TARGET_LANGUAGE_ZH,
            LiveSubtitleTranslator.resolveBidirectionalTarget("お手洗いはどちらですか？"),
        )
    }

    @Test
    fun aiEnabled_waitsForAiDoneBeforeSpeakingNaturalTranslation() = runBlocking {
        val fakeOffline = FakeOfflineTranslator { _, target ->
            if (target == "ja") Result.success("トイレどこ") else Result.success("洗手间在这边")
        }
        val fakeAi = object : AiClient {
            override fun streamAnalyze(request: AiRequest, apiKey: String): Flow<AiStreamEvent> = flow {
                emit(AiStreamEvent.Delta("すみません、"))
                emit(AiStreamEvent.Delta("お手洗いはどちらですか？"))
                emit(AiStreamEvent.Completed())
            }

            override suspend fun fetchModels(profile: ProviderProfile, apiKey: String): Result<List<String>> =
                Result.success(emptyList())

            override suspend fun testConnection(profile: ProviderProfile, apiKey: String): AiConnectionTestResult =
                AiConnectionTestResult(ok = true, message = "ok", latencyMs = 1L)
        }

        val translator = LiveSubtitleTranslator(
            aiClient = fakeAi,
            localTranslateEngine = fakeOffline,
            resolveCredentials = { dummyProvider to "sk-test-1234567890" },
        )

        val spoken = mutableListOf<Pair<String, TtsLang>>()
        val controller = FaceToFaceInterpreterController(
            context = RuntimeEnvironment.getApplication(),
            translator = translator,
            speakAction = { text, lang -> spoken += text to lang },
            isTtsSpeakingProvider = { false },
        )

        controller.processUtteranceSuspend("请问洗手间在哪里？", sideHint = F2fSpeakerSide.AUTO)

        assertEquals(1, controller.state.value.turns.size)
        val turn = controller.state.value.turns.first()
        assertEquals(F2fSpeakerSide.SELF, turn.speakerSide)
        assertEquals(F2fTurnStatus.AI_DONE, turn.status)
        assertEquals("トイレどこ", turn.offlineDraft)
        assertEquals("すみません、お手洗いはどちらですか？", turn.translatedText)
        assertTrue(turn.spoken)

        // 核心验收：开启 AI 时听觉仅在 AI_DONE 后播报一次自然译文，绝不播报生硬机翻初稿
        assertEquals(1, spoken.size)
        assertEquals("すみません、お手洗いはどちらですか？" to TtsLang.JA, spoken.first())
        controller.dispose()
    }

    @Test
    fun aiFailure_fallsBackSeamlesslyToSpeakingOfflineDraft() = runBlocking {
        val fakeOffline = FakeOfflineTranslator { _, _ ->
            Result.success("请在这边结账")
        }
        val failingAi = object : AiClient {
            override fun streamAnalyze(request: AiRequest, apiKey: String): Flow<AiStreamEvent> = flow {
                emit(AiStreamEvent.Error("network offline"))
            }

            override suspend fun fetchModels(profile: ProviderProfile, apiKey: String): Result<List<String>> =
                Result.success(emptyList())

            override suspend fun testConnection(profile: ProviderProfile, apiKey: String): AiConnectionTestResult =
                AiConnectionTestResult(ok = true, message = "ok", latencyMs = 1L)
        }

        val translator = LiveSubtitleTranslator(
            aiClient = failingAi,
            localTranslateEngine = fakeOffline,
            resolveCredentials = { dummyProvider to "sk-test-1234567890" },
        )

        val spoken = mutableListOf<Pair<String, TtsLang>>()
        val controller = FaceToFaceInterpreterController(
            context = RuntimeEnvironment.getApplication(),
            translator = translator,
            speakAction = { text, lang -> spoken += text to lang },
            isTtsSpeakingProvider = { false },
        )

        controller.processUtteranceSuspend("お会計はこちらでお願いします", sideHint = F2fSpeakerSide.AUTO)

        val turn = controller.state.value.turns.first()
        assertEquals(F2fSpeakerSide.PARTNER, turn.speakerSide)
        assertEquals(F2fTurnStatus.OFFLINE_FALLBACK, turn.status)
        assertEquals("请在这边结账", turn.displayTranslation)
        assertEquals(1, spoken.size)
        assertEquals("请在这边结账" to TtsLang.ZH, spoken.first())
        controller.dispose()
    }
}
