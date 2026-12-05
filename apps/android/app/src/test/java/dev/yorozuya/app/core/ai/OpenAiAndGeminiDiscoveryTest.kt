package dev.yorozuya.app.core.ai

import dev.yorozuya.app.core.model.ProviderAudioMode
import dev.yorozuya.app.core.model.ProviderCapabilities
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ProviderProtocol
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OpenAiAndGeminiDiscoveryTest {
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
    fun `openai fetchModels sends bearer token, extra headers and parses model ids`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"object":"list","data":[{"id":"gpt-4o-mini"},{"id":"gemini-2.5-flash"}]}"""),
        )

        val client = OpenAiCompatibleClient()
        val profile = ProviderProfile(
            id = UuidV7.generate(),
            name = "Test OpenAI Gateway",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            baseUrl = server.url("/").toString().trimEnd('/'),
            defaultModel = "gpt-4o-mini",
            secretRef = "ks:test_openai",
            capabilities = ProviderCapabilities(vision = true, audio = true, streaming = true, stt = true),
            audioMode = ProviderAudioMode.OPENAI_INPUT_AUDIO,
            extraHeaders = mapOf("X-Custom-Header" to "yorozuya-test"),
            isDefault = true,
            createdAt = "2026-06-12T00:00:00Z",
            updatedAt = "2026-06-12T00:00:00Z",
        )

        val result = client.testConnection(profile, "sk-mock-token")
        val recorded = server.takeRequest()

        assertTrue(result.ok)
        assertEquals(listOf("gemini-2.5-flash", "gpt-4o-mini"), result.discoveredModels)
        assertEquals("/v1/models", recorded.path)
        assertEquals("Bearer sk-mock-token", recorded.getHeader("Authorization"))
        assertEquals("yorozuya-test", recorded.getHeader("X-Custom-Header"))
    }

    @Test
    fun `openai testConnection reports failure gracefully on 502`() = runTest {
        server.enqueue(MockResponse().setResponseCode(502).setBody("Bad Gateway"))

        val client = OpenAiCompatibleClient()
        val profile = ProviderProfile(
            id = UuidV7.generate(),
            name = "Unstable Gateway",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            baseUrl = server.url("/v1").toString().trimEnd('/'),
            defaultModel = "gpt-4o-mini",
            secretRef = "ks:test_unstable",
            capabilities = ProviderCapabilities(vision = true, audio = false, streaming = true, stt = false),
            createdAt = "2026-06-12T00:00:00Z",
            updatedAt = "2026-06-12T00:00:00Z",
        )

        val result = client.testConnection(profile, "sk-mock")
        assertFalse(result.ok)
        assertTrue(result.message.contains("502"))
    }

    @Test
    fun `gemini fetchModels strips models prefix`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"models":[{"name":"models/gemini-2.5-flash"},{"name":"models/gemini-2.5-pro"}]}"""),
        )

        val client = GeminiNativeClient()
        val profile = ProviderProfile(
            id = UuidV7.generate(),
            name = "Test Gemini",
            protocol = ProviderProtocol.GEMINI_NATIVE,
            baseUrl = server.url("/").toString().trimEnd('/'),
            defaultModel = "gemini-2.5-flash",
            secretRef = "ks:test_gemini",
            capabilities = ProviderCapabilities(vision = true, audio = true, streaming = true, stt = false),
            audioMode = ProviderAudioMode.NATIVE_INLINE,
            createdAt = "2026-06-12T00:00:00Z",
            updatedAt = "2026-06-12T00:00:00Z",
        )

        val res = client.fetchModels(profile, "mock-gemini-key")
        assertTrue(res.isSuccess)
        assertEquals(listOf("gemini-2.5-flash", "gemini-2.5-pro"), res.getOrThrow())
    }
}
