package dev.yorozuya.app.core.ai

import dev.yorozuya.app.core.data.db.RequestLogEntity
import dev.yorozuya.app.core.model.FollowUpMessage
import dev.yorozuya.app.core.model.FollowUpRole
import dev.yorozuya.app.core.model.ProviderCapabilities
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ProviderProtocol
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LoggingAiClientTest {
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
    fun `records successful stream and redacts secret keys from logs`() = runTest {
        val sse = buildString {
            appendLine("""data: {"choices":[{"delta":{"content":"## 核心结论与行动项\n- 已缴清"}}],"usage":{"prompt_tokens":100,"completion_tokens":20}}""")
            appendLine()
            appendLine("data: [DONE]")
            appendLine()
        }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse),
        )

        val logs = mutableListOf<RequestLogEntity>()
        val client = LoggingAiClient(
            delegate = AiClientRouter(OpenAiCompatibleClient(), GeminiNativeClient()),
            onLogRecorded = { logs.add(it) },
        )
        val secretKey = "sk-super-secret-value-12345"
        val profile = ProviderProfile(
            id = UuidV7.generate(),
            name = "My Gateway",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            baseUrl = server.url("/").toString().trimEnd('/'),
            defaultModel = "gpt-4o-mini",
            secretRef = "ks:my_gw",
            capabilities = ProviderCapabilities(vision = true, audio = true, streaming = true, stt = true),
            createdAt = "2026-06-12T00:00:00Z",
            updatedAt = "2026-06-12T00:00:00Z",
        )

        client.streamAnalyze(
            AiRequest(
                profile = profile,
                systemPrompt = "sys",
                userPrompt = "解读账单",
                attachments = listOf(AiMediaAttachment("image/jpeg", byteArrayOf(1, 2, 3), "bill.jpg")),
            ),
            secretKey,
        ).toList()

        assertEquals(1, logs.size)
        val log = logs.single()
        assertTrue(log.success)
        assertEquals(200, log.httpStatus)
        assertEquals(100, log.inputTokens)
        assertEquals(20, log.outputTokens)
        assertFalse(log.endpoint.contains(secretKey))
        assertFalse(log.requestSummary.contains(secretKey))
        assertTrue(log.requestSummary.contains("attachments=1"))
    }

    @Test
    fun `records 502 failure status code and sanitizes key query param`() = runTest {
        server.enqueue(MockResponse().setResponseCode(502).setBody("Bad Gateway"))

        val logs = mutableListOf<RequestLogEntity>()
        val client = LoggingAiClient(
            delegate = AiClientRouter(OpenAiCompatibleClient(), GeminiNativeClient()),
            onLogRecorded = { logs.add(it) },
        )
        val profile = ProviderProfile(
            id = UuidV7.generate(),
            name = "Gemini Direct",
            protocol = ProviderProtocol.GEMINI_NATIVE,
            baseUrl = server.url("/").toString().trimEnd('/'),
            defaultModel = "gemini-2.5-flash",
            secretRef = "ks:gemini",
            capabilities = ProviderCapabilities(vision = true, audio = true, streaming = true, stt = false),
            createdAt = "2026-06-12T00:00:00Z",
            updatedAt = "2026-06-12T00:00:00Z",
        )

        val secret = "AIzaSyMockSecretKey999"
        client.fetchModels(profile, secret)

        assertEquals(1, logs.size)
        val log = logs.single()
        assertFalse(log.success)
        assertEquals(502, log.httpStatus)
        assertFalse(log.endpoint.contains(secret))
        assertFalse(log.responseSummary.contains(secret))

        val sanitized = LoggingAiClient.sanitizeText("https://example.invalid/v1beta/models?key=$secret&alt=sse", secret)
        assertEquals("https://example.invalid/v1beta/models?key=***&alt=sse", sanitized)
    }

    @Test
    fun `records follow-up history attachments summary without leaking base64`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"图 4 金额为 3000 日元\"}}]}\n\ndata: [DONE]\n\n"),
        )

        val logs = mutableListOf<RequestLogEntity>()
        val client = LoggingAiClient(
            delegate = AiClientRouter(OpenAiCompatibleClient(), GeminiNativeClient()),
            onLogRecorded = { logs.add(it) },
        )
        val profile = ProviderProfile(
            id = UuidV7.generate(),
            name = "My Gateway",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            baseUrl = server.url("/").toString().trimEnd('/'),
            defaultModel = "gpt-4o-mini",
            secretRef = "ks:my_gw",
            capabilities = ProviderCapabilities(vision = true, audio = true, streaming = true, stt = true),
            createdAt = "2026-06-12T00:00:00Z",
            updatedAt = "2026-06-12T00:00:00Z",
        )
        val analysisId = UuidV7.generate()
        val images = (1..4).map { idx ->
            AiMediaAttachment("image/jpeg", "raw-image-$idx".toByteArray(), "img_00$idx.jpg")
        }
        client.streamAnalyze(
            AiRequest(
                profile = profile,
                systemPrompt = "sys",
                userPrompt = "图 4 金额是多少",
                history = listOf(
                    FollowUpMessage(UuidV7.generate(), analysisId, FollowUpRole.USER, "解读 4 张图", "2026-06-12T00:00:00Z"),
                    FollowUpMessage(UuidV7.generate(), analysisId, FollowUpRole.ASSISTANT, "已解读", "2026-06-12T00:00:05Z"),
                ),
                historyAttachments = mapOf(0 to images),
            ),
            "sk-secret-key",
        ).toList()

        val log = logs.single()
        assertTrue(log.success)
        assertEquals("follow_up", log.operation)
        assertTrue(log.requestSummary.contains("historyAttachments=4({image=4})"))
        assertFalse(log.requestSummary.contains("base64"))
    }
}
