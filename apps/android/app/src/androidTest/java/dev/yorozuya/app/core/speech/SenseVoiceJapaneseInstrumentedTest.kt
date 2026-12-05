package dev.yorozuya.app.core.speech

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(AndroidJUnit4::class)
class SenseVoiceJapaneseInstrumentedTest {

    @Test
    fun senseVoiceTranscribesRealJapaneseWavEndToEnd() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val modelDir = File(context.filesDir, "speech_models/${SpeechModelCatalog.SENSE_VOICE_ID}")
        val vadPath = File(context.filesDir, "speech_models/${SpeechModelCatalog.SILERO_VAD_ID}/silero_vad.int8.onnx").absolutePath
        val jaWav = File(context.filesDir, "test_ja.wav")

        assertTrue("SenseVoice modelDir missing: $modelDir", modelDir.exists())
        assertTrue("Silero VAD missing: $vadPath", File(vadPath).exists())
        assertTrue("test_ja.wav missing: $jaWav", jaWav.exists())

        val samples = readWav16kMonoFloats(jaWav)
        assertTrue("WAV should have samples", samples.size > 16000)

        val partials = mutableListOf<String>()
        val finals = mutableListOf<String>()

        val spec = SpeechModelCatalog.findById(SpeechModelCatalog.SENSE_VOICE_ID)!!
        val session = LocalSpeechRecognizerFactory.createSession(
            spec = spec,
            modelDir = modelDir,
            vadModelPath = vadPath,
            callbacks = object : LiveAsrCallbacks {
                override fun onPartial(text: String) {
                    if (text.isNotBlank()) partials.add(text)
                }

                override fun onFinal(text: String, offsetMs: Long) {
                    if (text.isNotBlank()) finals.add(text)
                }
            },
        )

        try {
            // 模拟 100ms (1600 samples) 实时流式喂入 + 尾部 1s 静音触发 VAD 断句
            val chunk = 1600
            var idx = 0
            while (idx < samples.size) {
                val end = minOf(idx + chunk, samples.size)
                val slice = samples.copyOfRange(idx, end)
                session.feedSamples(slice, (idx * 1000L) / 16000L)
                idx = end
            }
            val silence = FloatArray(1600)
            repeat(10) { step ->
                session.feedSamples(silence, ((samples.size + step * 1600) * 1000L) / 16000L)
            }
            session.flush((samples.size * 1000L) / 16000L)
        } finally {
            session.release()
        }

        val combined = finals.joinToString(" ")
        android.util.Log.i("SenseVoiceJaTest", "PARTIALS=$partials")
        android.util.Log.i("SenseVoiceJaTest", "FINALS=$combined")
        assertTrue("Expected non-empty Japanese transcript, got: '$combined'", combined.isNotBlank())
    }

    @Test
    fun moonshineJaTranscribesRealJapaneseWavEndToEnd() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val modelDir = File(context.filesDir, "speech_models/${SpeechModelCatalog.MOONSHINE_JA_TINY_ID}")
        val vadPath = File(context.filesDir, "speech_models/${SpeechModelCatalog.SILERO_VAD_ID}/silero_vad.int8.onnx").absolutePath
        val jaWav = File(context.filesDir, "test_ja.wav")
        if (!modelDir.exists() || !File(vadPath).exists() || !jaWav.exists()) return

        val samples = readWav16kMonoFloats(jaWav)
        val finals = mutableListOf<String>()
        val spec = SpeechModelCatalog.findById(SpeechModelCatalog.MOONSHINE_JA_TINY_ID)!!
        val session = LocalSpeechRecognizerFactory.createSession(
            spec = spec,
            modelDir = modelDir,
            vadModelPath = vadPath,
            callbacks = object : LiveAsrCallbacks {
                override fun onPartial(text: String) = Unit
                override fun onFinal(text: String, offsetMs: Long) {
                    if (text.isNotBlank()) finals.add(text)
                }
            },
        )
        try {
            val chunk = 1600
            var idx = 0
            while (idx < samples.size) {
                val end = minOf(idx + chunk, samples.size)
                session.feedSamples(samples.copyOfRange(idx, end), (idx * 1000L) / 16000L)
                idx = end
            }
            val silence = FloatArray(1600)
            repeat(10) { step -> session.feedSamples(silence, ((samples.size + step * 1600) * 1000L) / 16000L) }
            session.flush((samples.size * 1000L) / 16000L)
        } finally {
            session.release()
        }

        val combined = finals.joinToString(" ")
        android.util.Log.i("SenseVoiceJaTest", "MOONSHINE_FINALS=$combined")
        assertTrue("Expected non-empty Moonshine Japanese transcript, got: '$combined'", combined.isNotBlank())
    }

    private fun readWav16kMonoFloats(file: File): FloatArray {
        val bytes = file.readBytes()
        // 找到 "data" chunk
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = ByteBuffer.wrap(bytes, offset + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            offset += 8
            if (id == "data") {
                val dataLen = minOf(size, bytes.size - offset)
                val count = dataLen / 2
                val out = FloatArray(count)
                val bb = ByteBuffer.wrap(bytes, offset, count * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until count) {
                    out[i] = bb.short / 32768.0f
                }
                return out
            }
            offset += size
        }
        error("No data chunk in WAV")
    }
}
