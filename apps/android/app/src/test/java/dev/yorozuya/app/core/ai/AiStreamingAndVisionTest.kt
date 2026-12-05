package dev.yorozuya.app.core.ai

import dev.yorozuya.app.core.model.FollowUpMessage
import dev.yorozuya.app.core.model.FollowUpRole
import dev.yorozuya.app.core.model.PromptCategory
import dev.yorozuya.app.core.model.PromptOutputContract
import dev.yorozuya.app.core.model.PromptPreset
import dev.yorozuya.app.core.model.ProviderAudioMode
import dev.yorozuya.app.core.model.ProviderCapabilities
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ProviderProtocol
import dev.yorozuya.app.core.model.RecordMark
import dev.yorozuya.app.core.model.ToolKind
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AiStreamingAndVisionTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `openai SSE streams deltas with multi-image payload and follow-up history`() = runTest {
        val sseBody = buildString {
            appendLine("""data: {"choices":[{"delta":{"content":"## 核心结论与行动项\n"}}]}""")
            appendLine()
            appendLine("""data: {"choices":[{"delta":{"content":"- 截止日 2026-06-30"}}],"usage":{"prompt_tokens":320,"completion_tokens":45}}""")
            appendLine()
            appendLine("data: [DONE]")
            appendLine()
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sseBody),
        )

        val client = OpenAiCompatibleClient()
        val profile = mockProfile(ProviderProtocol.OPENAI_COMPATIBLE)
        val req = AiRequest(
            profile = profile,
            systemPrompt = "system-prompt",
            userPrompt = "帮我看这两张账单",
            attachments = listOf(
                AiMediaAttachment("image/jpeg", byteArrayOf(1, 2, 3), "img_001.jpg"),
                AiMediaAttachment("image/jpeg", byteArrayOf(4, 5, 6), "img_002.jpg"),
            ),
            history = listOf(
                FollowUpMessage(
                    id = UuidV7.generate(),
                    analysisId = UuidV7.generate(),
                    role = FollowUpRole.USER,
                    content = "上一轮问题",
                    createdAt = "2026-06-12T00:00:00Z",
                ),
            ),
        )

        val events = client.streamAnalyze(req, "sk-mock").toList()
        val recorded = server.takeRequest()
        val body = recorded.body.readUtf8()

        assertEquals("/v1/chat/completions", recorded.path)
        assertTrue(body.contains("\"image_url\""))
        assertTrue(body.contains("data:image/jpeg;base64,"))
        assertTrue(body.contains("上一轮问题"))

        val text = events.filterIsInstance<AiStreamEvent.Delta>().joinToString("") { it.text }
        assertEquals("## 核心结论与行动项\n- 截止日 2026-06-30", text)
        val completed = events.filterIsInstance<AiStreamEvent.Completed>().single()
        assertEquals(320, completed.usage?.inputTokens)
        assertEquals(45, completed.usage?.outputTokens)
    }

    @Test
    fun `openai streamAnalyze emits Error on HTTP 502 without throwing`() = runTest {
        server.enqueue(MockResponse().setResponseCode(502).setBody("Upstream timeout"))

        val client = OpenAiCompatibleClient()
        val events = client.streamAnalyze(
            AiRequest(mockProfile(ProviderProtocol.OPENAI_COMPATIBLE), "sys", "user"),
            "sk-mock",
        ).toList()

        val err = events.filterIsInstance<AiStreamEvent.Error>().single()
        assertTrue(err.message.contains("502"))
    }

    @Test
    fun `openai transcribeAudio uploads multipart m4a and parses text`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"text":"毎食後に1錠ずつ飲んでください"}"""),
        )

        val client = OpenAiCompatibleClient()
        val profile = mockProfile(ProviderProtocol.OPENAI_COMPATIBLE).copy(
            audioMode = ProviderAudioMode.OPENAI_STT_TWO_STAGE,
            sttModel = "whisper-1",
        )
        val res = client.transcribeAudio(
            profile = profile,
            apiKey = "sk-mock",
            audio = AiMediaAttachment("audio/mp4", byteArrayOf(9, 8, 7), "chunk_000.m4a"),
            languageHint = "ja",
        )
        val recorded = server.takeRequest()

        assertTrue(res.isSuccess)
        assertEquals("毎食後に1錠ずつ飲んでください", res.getOrThrow())
        assertEquals("/v1/audio/transcriptions", recorded.path)
        assertTrue(recorded.body.readUtf8().contains("chunk_000.m4a"))
    }

    @Test
    fun `gemini SSE parses candidate parts and usageMetadata`() = runTest {
        val sse = buildString {
            appendLine("""data: {"candidates":[{"content":{"parts":[{"text":"## 核心结论与行动项\n"}]}}]}""")
            appendLine()
            appendLine("""data: {"candidates":[{"content":{"parts":[{"text":"- 饭后服用"}]}}],"usageMetadata":{"promptTokenCount":512,"candidatesTokenCount":64}}""")
            appendLine()
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse),
        )

        val client = GeminiNativeClient()
        val req = AiRequest(
            profile = mockProfile(ProviderProtocol.GEMINI_NATIVE),
            systemPrompt = "sys",
            userPrompt = "解读药袋",
            attachments = listOf(AiMediaAttachment("image/jpeg", byteArrayOf(1, 2), "rx.jpg")),
        )

        val events = client.streamAnalyze(req, "mock-gemini-key").toList()
        val recorded = server.takeRequest()
        assertTrue(recorded.path!!.contains(":streamGenerateContent?alt=sse&key=mock-gemini-key"))
        assertTrue(recorded.body.readUtf8().contains("inlineData"))

        val text = events.filterIsInstance<AiStreamEvent.Delta>().joinToString("") { it.text }
        assertEquals("## 核心结论与行动项\n- 饭后服用", text)
        val completed = events.filterIsInstance<AiStreamEvent.Completed>().single()
        assertEquals(512, completed.usage?.inputTokens)
        assertEquals(64, completed.usage?.outputTokens)
    }

    @Test
    fun `buildUserPrompt injects userNote and sorted recording marks`() {
        val preset = PromptPreset(
            id = "medical-rx-guide",
            title = "医嘱/药品说明",
            subtitle = "药袋",
            category = PromptCategory.MEDICAL,
            supportedTools = listOf(ToolKind.AUDIO, ToolKind.VISION),
            iconKey = "medication",
            systemPrompt = "sys",
            userPromptTemplate = "请帮我整理医嘱。{{userNote}}",
            outputContract = PromptOutputContract("markdown", "## 核心结论与行动项"),
            sortOrder = 20,
            isBuiltin = true,
            version = 1,
        )
        val marks = listOf(
            RecordMark(UuidV7.generate(), 185_000L, "复诊时间", "2026-06-15T06:23:05Z"),
            RecordMark(UuidV7.generate(), 62_000L, "退热药间隔", "2026-06-15T06:21:02Z"),
        )
        val prompt = AnalysisOrchestrator.buildUserPrompt(preset, "我对青霉素过敏", marks)
        assertTrue(prompt.contains("我对青霉素过敏"))
        assertTrue(prompt.indexOf("[01:02] 退热药间隔") < prompt.indexOf("[03:05] 复诊时间"))
    }

    private fun mockProfile(protocol: ProviderProtocol): ProviderProfile = ProviderProfile(
        id = UuidV7.generate(),
        name = "Mock Provider",
        protocol = protocol,
        baseUrl = server.url("/").toString().trimEnd('/'),
        defaultModel = if (protocol == ProviderProtocol.OPENAI_COMPATIBLE) "gpt-4o-mini" else "gemini-2.5-flash",
        secretRef = "ks:mock",
        capabilities = ProviderCapabilities(vision = true, audio = true, streaming = true, stt = true),
        audioMode = if (protocol == ProviderProtocol.OPENAI_COMPATIBLE) {
            ProviderAudioMode.OPENAI_INPUT_AUDIO
        } else {
            ProviderAudioMode.NATIVE_INLINE
        },
        isDefault = true,
        createdAt = "2026-06-12T00:00:00Z",
        updatedAt = "2026-06-12T00:00:00Z",
    )
}
