package dev.yorozuya.app.core.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioAnalysisFallbackTest {

    @Test
    fun `detects ollama and gateway unsupported input_audio errors accurately`() {
        assertTrue(
            AnalysisOrchestrator.isUnsupportedAudioError(
                """HTTP 400: {"error":{"message":"invalid image in message: ollama: 400: invalid image: expected image mime type, got \"video/mp4\""}}""",
            ),
        )
        assertTrue(
            AnalysisOrchestrator.isUnsupportedAudioError(
                "HTTP 400: This model does not support audio input_audio blocks",
            ),
        )
        assertFalse(
            AnalysisOrchestrator.isUnsupportedAudioError("HTTP 504: Gateway Timeout"),
        )
        assertFalse(
            AnalysisOrchestrator.isUnsupportedAudioError("HTTP 401: invalid_api_key"),
        )
    }

    @Test
    fun `produces actionable plain-Chinese messages for unsupported audio models`() {
        val withSubtitles = AnalysisOrchestrator.buildAudioFailureMessage(
            modelName = "mimo-v2.6-flash",
            failedCount = 1,
            hasCachedTranscripts = true,
            firstError = """expected image mime type, got "video/mp4"""",
        )
        assertTrue(withSubtitles.contains("仅用已有字幕总结"))
        assertTrue(withSubtitles.contains("不支持直接听音频"))

        val withoutSubtitles = AnalysisOrchestrator.buildAudioFailureMessage(
            modelName = "mimo-v2.6-flash",
            failedCount = 1,
            hasCachedTranscripts = false,
            firstError = """expected image mime type, got "video/mp4"""",
        )
        assertTrue(withoutSubtitles.contains("Gemini"))
        assertTrue(withoutSubtitles.contains("Whisper"))
    }
}
