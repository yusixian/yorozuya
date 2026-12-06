package dev.yorozuya.app.tools.lens

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.roundToInt

data class OcrBlockResult(
    val text: String,
    val rect: ScreenRect,
)

data class OcrRecognitionResult(
    val fullText: String,
    val blocks: List<OcrBlockResult>,
    val latencyMs: Long,
)

/**
 * 端侧离线日语/汉字/拉丁 OCR 引擎（Google ML Kit Text Recognition v2 Japanese）。
 * - 静态打包在 APK 内，无需网络与 Play Services 动态下载即可离线识字。
 * - 自动对裁剪 ROI 按长边 <= 1280px 下采样，兼顾假名清晰度与速度。
 */
class LocalOcrEngine {

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    suspend fun recognize(bitmap: Bitmap, offsetX: Int = 0, offsetY: Int = 0): Result<OcrRecognitionResult> =
        withContext(Dispatchers.Default) {
            val startedAt = System.currentTimeMillis()
            runCatching {
                val (scaled, scaleBack) = downscaleIfNeeded(bitmap, maxEdge = 1280)
                try {
                    val image = InputImage.fromBitmap(scaled, 0)
                    val visionText = suspendCancellableCoroutine { cont ->
                        recognizer.process(image)
                            .addOnSuccessListener { text ->
                                if (cont.isActive) cont.resume(text)
                            }
                            .addOnFailureListener { err ->
                                if (cont.isActive) cont.resumeWithException(err)
                            }
                    }

                    val blocks = visionText.textBlocks.mapNotNull { block ->
                        val text = block.text.trim()
                        val box = block.boundingBox ?: return@mapNotNull null
                        if (text.isEmpty()) return@mapNotNull null
                        OcrBlockResult(
                            text = text,
                            rect = ScreenRect(
                                left = offsetX + (box.left * scaleBack).roundToInt(),
                                top = offsetY + (box.top * scaleBack).roundToInt(),
                                right = offsetX + (box.right * scaleBack).roundToInt(),
                                bottom = offsetY + (box.bottom * scaleBack).roundToInt(),
                            ),
                        )
                    }
                    OcrRecognitionResult(
                        fullText = visionText.text.trim(),
                        blocks = blocks,
                        latencyMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L),
                    )
                } finally {
                    if (scaled !== bitmap && !scaled.isRecycled) {
                        scaled.recycle()
                    }
                }
            }
        }

    fun close() {
        runCatching { recognizer.close() }
    }

    private fun downscaleIfNeeded(src: Bitmap, maxEdge: Int): Pair<Bitmap, Float> {
        val longest = max(src.width, src.height)
        if (longest <= maxEdge) return src to 1f
        val ratio = maxEdge.toFloat() / longest.toFloat()
        val dstW = (src.width * ratio).roundToInt().coerceAtLeast(1)
        val dstH = (src.height * ratio).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, dstW, dstH, true)
        return scaled to (1f / ratio)
    }
}
