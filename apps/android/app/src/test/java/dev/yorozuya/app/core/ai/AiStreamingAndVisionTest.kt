package dev.yorozuya.app.core.ai

import dev.yorozuya.app.core.model.AnalysisResult
import dev.yorozuya.app.core.model.AnalysisStatus
import dev.yorozuya.app.core.model.FollowUpMessage
import dev.yorozuya.app.core.model.FollowUpRole
import dev.yorozuya.app.core.model.MediaItem
import dev.yorozuya.app.core.model.MediaKind
import dev.yorozuya.app.core.model.PromptCategory
import dev.yorozuya.app.core.model.PromptOutputContract
import dev.yorozuya.app.core.model.PromptPreset
import dev.yorozuya.app.core.model.ProviderAudioMode
import dev.yorozuya.app.core.model.ProviderCapabilities
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ProviderProtocol
import dev.yorozuya.app.core.model.RecordMark
import dev.yorozuya.app.core.model.ToolKind
import dev.yorozuya.app.core.util.HashUtil
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64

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

    @Test
    fun `openai follow-up preserves all 4 original images in first history user message`() = runTest {
        val mediaRoot = Files.createTempDirectory("yorozuya-test-media").toFile()
        try {
            val (mediaItems, rawImageBytes) = createTempFourImages(mediaRoot)
            val loadedAttachments = AnalysisOrchestrator.loadMediaAttachments(mediaRoot, mediaItems)
            assertEquals(4, loadedAttachments.size)

            val analysisId = UuidV7.generate()
            val analysis = AnalysisResult(
                id = analysisId,
                providerProfileId = UuidV7.generate(),
                model = "gpt-4o-mini",
                promptPresetId = "official-document",
                promptSnapshot = "请合并解读这 4 页日文公文。",
                status = AnalysisStatus.COMPLETED,
                markdown = "## 核心结论与行动项\n- 已完成初版解读",
                createdAt = "2026-06-15T06:00:00Z",
                updatedAt = "2026-06-15T06:00:10Z",
            )
            val priorFollowUps = listOf(
                FollowUpMessage(
                    id = UuidV7.generate(),
                    analysisId = analysisId,
                    role = FollowUpRole.USER,
                    content = "第 1 张图上的金额是多少？",
                    createdAt = "2026-06-15T06:01:00Z",
                ),
                FollowUpMessage(
                    id = UuidV7.generate(),
                    analysisId = analysisId,
                    role = FollowUpRole.ASSISTANT,
                    content = "第 1 张图金额是 12,800 日元。",
                    createdAt = "2026-06-15T06:01:05Z",
                ),
            )
            val req = AnalysisOrchestrator.buildFollowUpRequest(
                provider = mockProfile(ProviderProtocol.OPENAI_COMPATIBLE),
                analysis = analysis,
                previousFollowUps = priorFollowUps,
                question = "那第 4 张图右下角的截止日期是什么？",
                imageAttachments = loadedAttachments,
            )

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/event-stream")
                    .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"2026年7月15日\"}}]}\n\ndata: [DONE]\n\n"),
            )

            val events = OpenAiCompatibleClient().streamAnalyze(req, "sk-mock").toList()
            val text = events.filterIsInstance<AiStreamEvent.Delta>().joinToString("") { it.text }
            assertEquals("2026年7月15日", text)

            val payload = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            val messages = payload["messages"]!!.jsonArray
            assertEquals(6, messages.size)
            assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
            assertTrue(messages[0].jsonObject["content"]!!.jsonPrimitive.content.contains("4 张原图"))

            val firstUserMsg = messages[1].jsonObject
            assertEquals("user", firstUserMsg["role"]!!.jsonPrimitive.content)
            val firstUserParts = firstUserMsg["content"]!!.jsonArray
            assertEquals(5, firstUserParts.size)
            assertEquals("text", firstUserParts[0].jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals("请合并解读这 4 页日文公文。", firstUserParts[0].jsonObject["text"]!!.jsonPrimitive.content)
            rawImageBytes.forEachIndexed { idx, bytes ->
                val part = firstUserParts[idx + 1].jsonObject
                assertEquals("image_url", part["type"]!!.jsonPrimitive.content)
                val expectedUrl = "data:image/jpeg;base64,${Base64.getEncoder().encodeToString(bytes)}"
                assertEquals(expectedUrl, part["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content)
            }

            assertEquals("assistant", messages[2].jsonObject["role"]!!.jsonPrimitive.content)
            assertEquals("user", messages[3].jsonObject["role"]!!.jsonPrimitive.content)
            assertEquals("assistant", messages[4].jsonObject["role"]!!.jsonPrimitive.content)
            assertEquals("user", messages[5].jsonObject["role"]!!.jsonPrimitive.content)
            assertEquals("那第 4 张图右下角的截止日期是什么？", messages[5].jsonObject["content"]!!.jsonPrimitive.content)
        } finally {
            mediaRoot.deleteRecursively()
        }
    }

    @Test
    fun `gemini follow-up preserves all 4 original images as inlineData in first history user turn`() = runTest {
        val mediaRoot = Files.createTempDirectory("yorozuya-test-gemini-media").toFile()
        try {
            val (mediaItems, rawImageBytes) = createTempFourImages(mediaRoot)
            val loadedAttachments = AnalysisOrchestrator.loadMediaAttachments(mediaRoot, mediaItems)
            assertEquals(4, loadedAttachments.size)

            val analysisId = UuidV7.generate()
            val analysis = AnalysisResult(
                id = analysisId,
                providerProfileId = UuidV7.generate(),
                model = "gemini-2.5-flash",
                promptPresetId = "menu-guide",
                promptSnapshot = "请翻译这 4 页菜单。",
                status = AnalysisStatus.COMPLETED,
                markdown = "## 核心结论与行动项\n- 已翻译主要菜品",
                createdAt = "2026-06-15T06:00:00Z",
                updatedAt = "2026-06-15T06:00:10Z",
            )
            val req = AnalysisOrchestrator.buildFollowUpRequest(
                provider = mockProfile(ProviderProtocol.GEMINI_NATIVE),
                analysis = analysis,
                previousFollowUps = emptyList(),
                question = "第 3 张图里哪道菜不含花生？",
                imageAttachments = loadedAttachments,
            )

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/event-stream")
                    .setBody("data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"盐味拉面不含花生\"}]}}]}\n\n"),
            )

            val events = GeminiNativeClient().streamAnalyze(req, "mock-gemini-key").toList()
            val text = events.filterIsInstance<AiStreamEvent.Delta>().joinToString("") { it.text }
            assertEquals("盐味拉面不含花生", text)

            val payload = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            val contents = payload["contents"]!!.jsonArray
            assertEquals(3, contents.size)

            val firstTurn = contents[0].jsonObject
            assertEquals("user", firstTurn["role"]!!.jsonPrimitive.content)
            val firstTurnParts = firstTurn["parts"]!!.jsonArray
            assertEquals(5, firstTurnParts.size)
            assertEquals("请翻译这 4 页菜单。", firstTurnParts[0].jsonObject["text"]!!.jsonPrimitive.content)
            rawImageBytes.forEachIndexed { idx, bytes ->
                val inlineData = firstTurnParts[idx + 1].jsonObject["inlineData"]!!.jsonObject
                assertEquals("image/jpeg", inlineData["mimeType"]!!.jsonPrimitive.content)
                assertEquals(Base64.getEncoder().encodeToString(bytes), inlineData["data"]!!.jsonPrimitive.content)
            }

            assertEquals("model", contents[1].jsonObject["role"]!!.jsonPrimitive.content)
            assertEquals("user", contents[2].jsonObject["role"]!!.jsonPrimitive.content)
            assertEquals(
                "第 3 张图里哪道菜不含花生？",
                contents[2].jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content,
            )
        } finally {
            mediaRoot.deleteRecursively()
        }
    }

    private fun createTempFourImages(mediaRoot: File): Pair<List<MediaItem>, List<ByteArray>> {
        val recordId = UuidV7.generate()
        val recordDir = File(mediaRoot, "records/$recordId").apply { mkdirs() }
        val payloads = listOf(
            "img-page-1".toByteArray(),
            "img-page-2".toByteArray(),
            "img-page-3".toByteArray(),
            "img-page-4".toByteArray(),
        )
        val items = payloads.mapIndexed { idx, bytes ->
            val name = "img_${"%03d".format(idx + 1)}.jpg"
            File(recordDir, name).writeBytes(bytes)
            MediaItem(
                id = UuidV7.generate(),
                kind = MediaKind.IMAGE,
                mimeType = "image/jpeg",
                relativePath = "records/$recordId/$name",
                sizeBytes = bytes.size.toLong(),
                sha256 = HashUtil.sha256Hex(bytes),
                chunkIndex = idx,
                width = 1200,
                height = 1600,
                capturedAt = "2026-06-15T06:00:0${idx}Z",
            )
        }
        return items to payloads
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
