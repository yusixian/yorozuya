package dev.yorozuya.app.tools.lens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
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
import kotlin.math.min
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
 * 精度优化策略：
 * 1. 全屏扫描默认保留至 1920px 长边，避免折叠屏高分画面下小号假名浊点/半浊点（゛/゜）糊化；
 * 2. 局部选区识别（[recognizeRegion]）自动追加四周留白防止边缘首尾字被吞，
 *    对小尺寸截图适度上采样并做轻微对比度增强；
 * 3. 按视觉行序重建文本并折叠 CJK 字符间的误插空格，同时保留英文单词与数字间距。
 */
class LocalOcrEngine {

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    suspend fun recognize(
        bitmap: Bitmap,
        offsetX: Int = 0,
        offsetY: Int = 0,
        maxEdge: Int = 1920,
    ): Result<OcrRecognitionResult> = withContext(Dispatchers.Default) {
        val startedAt = System.currentTimeMillis()
        runCatching {
            val (scaled, scaleBack) = downscaleIfNeeded(bitmap, maxEdge = maxEdge)
            try {
                runRecognizer(scaled, offsetX = offsetX, offsetY = offsetY, scaleBack = scaleBack, padPx = 0, startedAt = startedAt)
            } finally {
                if (scaled !== bitmap && !scaled.isRecycled) {
                    scaled.recycle()
                }
            }
        }
    }

    /**
     * 面向单气泡/局部选区的高精度 OCR：
     * - 小图自动上采样至清晰字号（<= 1600px）；
     * - 四周追加安全底色留白（默认 18px），解决 ML Kit 紧贴边缘漏识首尾字符的问题；
     * - 轻度对比度增强，提升深色灰底气泡白字的识别准确率。
     */
    suspend fun recognizeRegion(
        bitmap: Bitmap,
        offsetX: Int = 0,
        offsetY: Int = 0,
    ): Result<OcrRecognitionResult> = withContext(Dispatchers.Default) {
        val startedAt = System.currentTimeMillis()
        runCatching {
            val padPx = 18
            val (prepared, scaleBack) = prepareRegionBitmap(bitmap, padPx = padPx)
            try {
                runRecognizer(
                    inputBitmap = prepared,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    scaleBack = scaleBack,
                    padPx = padPx,
                    startedAt = startedAt,
                )
            } finally {
                if (prepared !== bitmap && !prepared.isRecycled) {
                    prepared.recycle()
                }
            }
        }
    }

    private suspend fun runRecognizer(
        inputBitmap: Bitmap,
        offsetX: Int,
        offsetY: Int,
        scaleBack: Float,
        padPx: Int,
        startedAt: Long,
    ): OcrRecognitionResult {
        val image = InputImage.fromBitmap(inputBitmap, 0)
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
            val box = block.boundingBox ?: return@mapNotNull null
            val reconstructed = block.lines
                .sortedWith(compareBy<com.google.mlkit.vision.text.Text.Line> { it.boundingBox?.top ?: 0 }.thenBy { it.boundingBox?.left ?: 0 })
                .mapNotNull { line -> normalizeOcrLine(line.text).takeIf { it.isNotEmpty() } }
                .joinToString("\n")
                .ifBlank { normalizeOcrLine(block.text) }
            if (reconstructed.isEmpty()) return@mapNotNull null
            val rawLeft = ((box.left - padPx) * scaleBack).roundToInt().coerceAtLeast(0)
            val rawTop = ((box.top - padPx) * scaleBack).roundToInt().coerceAtLeast(0)
            val rawRight = ((box.right - padPx) * scaleBack).roundToInt().coerceAtLeast(rawLeft + 1)
            val rawBottom = ((box.bottom - padPx) * scaleBack).roundToInt().coerceAtLeast(rawTop + 1)
            OcrBlockResult(
                text = reconstructed,
                rect = ScreenRect(
                    left = offsetX + rawLeft,
                    top = offsetY + rawTop,
                    right = offsetX + rawRight,
                    bottom = offsetY + rawBottom,
                ),
            )
        }
        val fullText = if (blocks.isNotEmpty()) {
            blocks.sortedWith(compareBy<OcrBlockResult> { it.rect.top / 24 }.thenBy { it.rect.left })
                .joinToString("\n") { it.text }
        } else {
            normalizeOcrLine(visionText.text)
        }
        return OcrRecognitionResult(
            fullText = fullText,
            blocks = blocks,
            latencyMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L),
        )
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

    private fun prepareRegionBitmap(src: Bitmap, padPx: Int): Pair<Bitmap, Float> {
        val longest = max(src.width, src.height).coerceAtLeast(1)
        val shortest = min(src.width, src.height).coerceAtLeast(1)
        val ratio = when {
            longest > 1600 -> 1600f / longest.toFloat()
            shortest < 180 -> min(1.85f, 1600f / longest.toFloat())
            longest < 720 -> min(1.45f, 1600f / longest.toFloat())
            else -> 1f
        }
        val scaledW = (src.width * ratio).roundToInt().coerceAtLeast(1)
        val scaledH = (src.height * ratio).roundToInt().coerceAtLeast(1)
        val scaled = if (ratio != 1f) {
            Bitmap.createScaledBitmap(src, scaledW, scaledH, true)
        } else {
            src
        }

        // 采样四角均值作为留白底色，避免黑底白字外圈出现刺眼白边干扰边缘检测
        val edgeColor = sampleCornerBackgroundColor(scaled)
        val out = Bitmap.createBitmap(scaledW + padPx * 2, scaledH + padPx * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(edgeColor)

        // 轻微提升对比度（1.12x），让灰底白字与浅灰日文字体更锐利
        val contrast = 1.12f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        val cm = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(scaled, padPx.toFloat(), padPx.toFloat(), paint)
        if (scaled !== src && !scaled.isRecycled) {
            scaled.recycle()
        }
        return out to (1f / ratio)
    }

    private fun sampleCornerBackgroundColor(bmp: Bitmap): Int {
        if (bmp.width <= 0 || bmp.height <= 0) return Color.BLACK
        val maxX = bmp.width - 1
        val maxY = bmp.height - 1
        val pixels = intArrayOf(
            bmp.getPixel(0, 0),
            bmp.getPixel(maxX, 0),
            bmp.getPixel(0, maxY),
            bmp.getPixel(maxX, maxY),
        )
        var r = 0
        var g = 0
        var b = 0
        for (p in pixels) {
            r += Color.red(p)
            g += Color.green(p)
            b += Color.blue(p)
        }
        return Color.rgb(r / 4, g / 4, b / 4)
    }

    companion object {
        private val CJK_SPACE_REGEX = Regex(
            """([\u3040-\u30FF\u3400-\u4DBF\u4E00-\u9FFF\u3000-\u303F\uFF01-\uFF60])[ \t]+([\u3040-\u30FF\u3400-\u4DBF\u4E00-\u9FFF\u3000-\u303F\uFF01-\uFF60])""",
        )

        /**
         * 清理 OCR 在日/中文字符间误插的空白，保留英文与数字间的正常空格。
         */
        fun normalizeOcrLine(raw: String): String {
            var text = raw.replace('\u3000', ' ').replace(Regex("[ \\t]+"), " ").trim()
            if (text.isEmpty()) return ""
            // 连续两轮折叠相邻 CJK 字符间的误插空格（覆盖单字连排场景）
            repeat(2) {
                text = CJK_SPACE_REGEX.replace(text, "$1$2")
            }
            return text
        }
    }
}
