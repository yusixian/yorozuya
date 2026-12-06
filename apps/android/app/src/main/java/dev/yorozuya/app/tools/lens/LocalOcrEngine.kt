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
    val confidence: Float? = null,
    val isVertical: Boolean = false,
)

data class OcrConfidenceSummary(
    val averageConfidence: Float?,
    val lowConfidenceTokens: List<String>,
    val isLowConfidence: Boolean,
)

data class OcrRecognitionResult(
    val fullText: String,
    val blocks: List<OcrBlockResult>,
    val latencyMs: Long,
    val averageConfidence: Float? = null,
    val lowConfidenceTokens: List<String> = emptyList(),
    val isVerticalLayout: Boolean = false,
    val hasLowConfidence: Boolean = false,
)

/**
 * 端侧离线日语/汉字/拉丁 OCR 引擎（Google ML Kit Text Recognition v2 Japanese）。
 * - 支持「快速 / 增强」两档离线质量策略；
 * - 读取词/行级置信度评估把握度，识别潜在误识；
 * - 自动检测竖排日文（纵书）并按右→左、上→下重组文本；
 * - 增强模式下对小字号做 2.2x 上采样 + 四边中位数留白 + 轻量 3x3 锐化，低信心时追加高对比灰度二路校验择优。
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
                runRecognizer(
                    inputBitmap = scaled,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    scaleBack = scaleBack,
                    padPx = 0,
                    startedAt = startedAt,
                )
            } finally {
                if (scaled !== bitmap && !scaled.isRecycled) {
                    scaled.recycle()
                }
            }
        }
    }

    /**
     * 面向单气泡/局部选区的离线 OCR：
     * - [LensOcrQualityMode.FAST]：轻量快速单次识别（约 60-90ms）；
     * - [LensOcrQualityMode.ENHANCED]（含 VISUAL 离线回退）：超分 + 锐化 + 中位数留白 + 低信心高对比二路择优。
     */
    suspend fun recognizeRegion(
        bitmap: Bitmap,
        offsetX: Int = 0,
        offsetY: Int = 0,
        qualityMode: LensOcrQualityMode = LensOcrQualityMode.ENHANCED,
    ): Result<OcrRecognitionResult> = withContext(Dispatchers.Default) {
        val startedAt = System.currentTimeMillis()
        runCatching {
            if (qualityMode == LensOcrQualityMode.FAST) {
                val padPx = 12
                val (prepared, scaleBack) = prepareRegionBitmap(bitmap, padPx = padPx, enhanced = false)
                try {
                    return@runCatching runRecognizer(
                        inputBitmap = prepared,
                        offsetX = offsetX,
                        offsetY = offsetY,
                        scaleBack = scaleBack,
                        padPx = padPx,
                        startedAt = startedAt,
                    )
                } finally {
                    if (prepared !== bitmap && !prepared.isRecycled) prepared.recycle()
                }
            }

            // 增强模式：第一路超分锐化 + 中位数安全留白
            val padPx = 22
            val (primaryBmp, primaryScale) = prepareRegionBitmap(bitmap, padPx = padPx, enhanced = true)
            val primaryResult = try {
                runRecognizer(
                    inputBitmap = primaryBmp,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    scaleBack = primaryScale,
                    padPx = padPx,
                    startedAt = startedAt,
                )
            } finally {
                if (primaryBmp !== bitmap && !primaryBmp.isRecycled) primaryBmp.recycle()
            }

            // 把握高且非空时直接返回，兼顾速度与精度
            if (primaryResult.fullText.isNotBlank() &&
                !primaryResult.hasLowConfidence &&
                (primaryResult.averageConfidence ?: 1f) >= SECOND_PASS_TRIGGER_CONF
            ) {
                return@runCatching primaryResult
            }

            // 第二路高对比灰度增强校验（专治暗底白字、半透明描边字幕、低反差招牌）
            val (secondaryBmp, secondaryScale) = prepareHighContrastPassBitmap(bitmap, padPx = padPx)
            val secondaryResult = try {
                runRecognizer(
                    inputBitmap = secondaryBmp,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    scaleBack = secondaryScale,
                    padPx = padPx,
                    startedAt = startedAt,
                )
            } finally {
                if (secondaryBmp !== bitmap && !secondaryBmp.isRecycled) secondaryBmp.recycle()
            }

            pickBetterOcrResult(primaryResult, secondaryResult)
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

        val allTokenConfs = mutableListOf<Pair<String, Float>>()
        val rawBlocks = visionText.textBlocks.mapNotNull { block ->
            val box = block.boundingBox ?: return@mapNotNull null
            val lineConfs = mutableListOf<Float>()
            val linePairs = block.lines.mapNotNull { line ->
                val lBox = line.boundingBox
                val lText = normalizeOcrLine(line.text)
                if (lText.isEmpty()) return@mapNotNull null
                val lConf = runCatching { line.confidence }.getOrNull()?.takeIf { it in 0f..1f }
                if (lConf != null) lineConfs += lConf
                line.elements.forEach { el ->
                    val elText = el.text.trim()
                    val elConf = runCatching { el.confidence }.getOrNull()?.takeIf { it in 0f..1f }
                    if (elText.isNotEmpty() && elConf != null) {
                        allTokenConfs += (elText to elConf)
                    }
                }
                Triple(lText, lBox, isVerticalBox(lBox?.width() ?: 0, lBox?.height() ?: 0, lText.length))
            }
            val blockIsVertical = if (linePairs.isNotEmpty()) {
                linePairs.count { it.third } * 2 >= linePairs.size
            } else {
                isVerticalBox(box.width(), box.height(), block.text.trim().length)
            }
            val sortedLines = if (blockIsVertical) {
                // 竖排日文（纵书）：从右向左列序，同列从上到下
                linePairs.sortedWith(
                    compareByDescending<Triple<String, android.graphics.Rect?, Boolean>> { it.second?.centerX() ?: 0 }
                        .thenBy { it.second?.top ?: 0 },
                )
            } else {
                linePairs.sortedWith(
                    compareBy<Triple<String, android.graphics.Rect?, Boolean>> { it.second?.top ?: 0 }
                        .thenBy { it.second?.left ?: 0 },
                )
            }
            val reconstructed = sortedLines
                .joinToString("\n") { it.first }
                .ifBlank { normalizeOcrLine(block.text) }
            if (reconstructed.isEmpty()) return@mapNotNull null

            val rawLeft = ((box.left - padPx) * scaleBack).roundToInt().coerceAtLeast(0)
            val rawTop = ((box.top - padPx) * scaleBack).roundToInt().coerceAtLeast(0)
            val rawRight = ((box.right - padPx) * scaleBack).roundToInt().coerceAtLeast(rawLeft + 1)
            val rawBottom = ((box.bottom - padPx) * scaleBack).roundToInt().coerceAtLeast(rawTop + 1)
            val blockConf = if (lineConfs.isNotEmpty()) lineConfs.average().toFloat() else null
            OcrBlockResult(
                text = reconstructed,
                rect = ScreenRect(
                    left = offsetX + rawLeft,
                    top = offsetY + rawTop,
                    right = offsetX + rawRight,
                    bottom = offsetY + rawBottom,
                ),
                confidence = blockConf,
                isVertical = blockIsVertical,
            )
        }

        val isVerticalLayout = rawBlocks.isNotEmpty() && rawBlocks.count { it.isVertical } * 2 >= rawBlocks.size
        val orderedBlocks = orderBlocksForReading(rawBlocks, isVerticalLayout = isVerticalLayout)
        val fullText = if (orderedBlocks.isNotEmpty()) {
            orderedBlocks.joinToString("\n") { it.text }
        } else {
            normalizeOcrLine(visionText.text)
        }

        val confSummary = assessConfidence(
            fullText = fullText,
            tokenConfidences = allTokenConfs,
            blockConfidences = orderedBlocks.mapNotNull { it.confidence },
        )

        return OcrRecognitionResult(
            fullText = fullText,
            blocks = orderedBlocks,
            latencyMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L),
            averageConfidence = confSummary.averageConfidence,
            lowConfidenceTokens = confSummary.lowConfidenceTokens,
            isVerticalLayout = isVerticalLayout,
            hasLowConfidence = confSummary.isLowConfidence,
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

    private fun prepareRegionBitmap(src: Bitmap, padPx: Int, enhanced: Boolean): Pair<Bitmap, Float> {
        val longest = max(src.width, src.height).coerceAtLeast(1)
        val shortest = min(src.width, src.height).coerceAtLeast(1)
        val maxEdge = if (enhanced) 1800f else 1440f
        val ratio = when {
            longest > maxEdge -> maxEdge / longest.toFloat()
            enhanced && shortest < 220 -> min(2.2f, maxEdge / longest.toFloat())
            shortest < 180 -> min(1.75f, maxEdge / longest.toFloat())
            longest < 720 -> min(1.45f, maxEdge / longest.toFloat())
            else -> 1f
        }
        val scaledW = (src.width * ratio).roundToInt().coerceAtLeast(1)
        val scaledH = (src.height * ratio).roundToInt().coerceAtLeast(1)
        val scaled = if (ratio != 1f) {
            Bitmap.createScaledBitmap(src, scaledW, scaledH, true)
        } else {
            src
        }

        val edgeColor = sampleBorderMedianColor(scaled)
        val out = Bitmap.createBitmap(scaledW + padPx * 2, scaledH + padPx * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(edgeColor)

        val contrast = if (enhanced) 1.18f else 1.08f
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

        // 增强模式对中小型选区做轻量 3x3 Unsharp 锐化，救回小号平假名浊点/半浊点
        if (enhanced && out.width * out.height <= MAX_SHARPEN_PIXELS) {
            val sharpened = applyLightUnsharpMask(out, strength = 0.42f)
            out.recycle()
            return sharpened to (1f / ratio)
        }
        return out to (1f / ratio)
    }

    /**
     * 第二路高对比灰度增强图：去除花哨底纹颜色干扰，暗底白字自动反色成白底黑字以贴合 OCR 最佳分布。
     */
    private fun prepareHighContrastPassBitmap(src: Bitmap, padPx: Int): Pair<Bitmap, Float> {
        val longest = max(src.width, src.height).coerceAtLeast(1)
        val shortest = min(src.width, src.height).coerceAtLeast(1)
        val ratio = when {
            longest > 1800 -> 1800f / longest.toFloat()
            shortest < 240 -> min(2.3f, 1800f / longest.toFloat())
            else -> 1.15f.coerceAtMost(1800f / longest.toFloat())
        }
        val scaledW = (src.width * ratio).roundToInt().coerceAtLeast(1)
        val scaledH = (src.height * ratio).roundToInt().coerceAtLeast(1)
        val scaled = if (ratio != 1f) {
            Bitmap.createScaledBitmap(src, scaledW, scaledH, true)
        } else {
            src
        }

        val edgeColor = sampleBorderMedianColor(scaled)
        val borderLuma = (0.299 * Color.red(edgeColor) + 0.587 * Color.green(edgeColor) + 0.114 * Color.blue(edgeColor))
        val invertDarkBg = borderLuma < 115.0

        val out = Bitmap.createBitmap(scaledW + padPx * 2, scaledH + padPx * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(if (invertDarkBg) Color.WHITE else Color.rgb(245, 245, 245))

        val gray = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.42f
        val cScale = if (invertDarkBg) -contrast else contrast
        val cTrans = if (invertDarkBg) (0.5f * contrast + 0.5f) * 255f else (-0.5f * contrast + 0.5f) * 255f
        val tone = ColorMatrix(
            floatArrayOf(
                cScale, 0f, 0f, 0f, cTrans,
                0f, cScale, 0f, 0f, cTrans,
                0f, 0f, cScale, 0f, cTrans,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        gray.postConcat(tone)

        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(gray)
        }
        canvas.drawBitmap(scaled, padPx.toFloat(), padPx.toFloat(), paint)
        if (scaled !== src && !scaled.isRecycled) {
            scaled.recycle()
        }
        return out to (1f / ratio)
    }

    /**
     * 沿四边采样 16 个点取通道中位数作为安全留白底色，避免四角恰好压在头像/装饰线条上。
     */
    private fun sampleBorderMedianColor(bmp: Bitmap): Int {
        if (bmp.width <= 0 || bmp.height <= 0) return Color.BLACK
        val maxX = bmp.width - 1
        val maxY = bmp.height - 1
        val rs = IntArray(16)
        val gs = IntArray(16)
        val bs = IntArray(16)
        var idx = 0
        for (i in 0 until 4) {
            val frac = (i + 0.5f) / 4f
            val x = (maxX * frac).roundToInt().coerceIn(0, maxX)
            val y = (maxY * frac).roundToInt().coerceIn(0, maxY)
            val samples = intArrayOf(
                bmp.getPixel(x, 0),
                bmp.getPixel(x, maxY),
                bmp.getPixel(0, y),
                bmp.getPixel(maxX, y),
            )
            for (p in samples) {
                if (idx < 16) {
                    rs[idx] = Color.red(p)
                    gs[idx] = Color.green(p)
                    bs[idx] = Color.blue(p)
                    idx++
                }
            }
        }
        rs.sort()
        gs.sort()
        bs.sort()
        return Color.rgb(rs[idx / 2], gs[idx / 2], bs[idx / 2])
    }

    private fun applyLightUnsharpMask(src: Bitmap, strength: Float): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        val outPixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        pixels.copyInto(outPixels)
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val c = pixels[idx]
                val u = pixels[idx - w]
                val d = pixels[idx + w]
                val l = pixels[idx - 1]
                val r = pixels[idx + 1]

                val cr = (c shr 16) and 0xFF
                val cg = (c shr 8) and 0xFF
                val cb = c and 0xFF

                val avgR = (((u shr 16) and 0xFF) + ((d shr 16) and 0xFF) + ((l shr 16) and 0xFF) + ((r shr 16) and 0xFF)) / 4
                val avgG = (((u shr 8) and 0xFF) + ((d shr 8) and 0xFF) + ((l shr 8) and 0xFF) + ((r shr 8) and 0xFF)) / 4
                val avgB = ((u and 0xFF) + (d and 0xFF) + (l and 0xFF) + (r and 0xFF)) / 4

                val nr = (cr + ((cr - avgR) * strength)).roundToInt().coerceIn(0, 255)
                val ng = (cg + ((cg - avgG) * strength)).roundToInt().coerceIn(0, 255)
                val nb = (cb + ((cb - avgB) * strength)).roundToInt().coerceIn(0, 255)
                outPixels[idx] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
        return Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888)
    }

    companion object {
        const val LOW_CONFIDENCE_THRESHOLD = 0.78f
        const val AUTO_VISUAL_THRESHOLD = 0.70f
        private const val SECOND_PASS_TRIGGER_CONF = 0.80f
        private const val LOW_TOKEN_THRESHOLD = 0.65f
        private const val MAX_SHARPEN_PIXELS = 720_000

        private val CJK_SPACE_REGEX = Regex(
            """([\u3040-\u30FF\u3400-\u4DBF\u4E00-\u9FFF\u3000-\u303F\uFF01-\uFF60])[ \t]+([\u3040-\u30FF\u3400-\u4DBF\u4E00-\u9FFF\u3000-\u303F\uFF01-\uFF60])""",
        )

        fun isVerticalBox(width: Int, height: Int, charCount: Int): Boolean {
            if (width <= 0 || height <= 0 || charCount < 2) return false
            return height.toFloat() / width.toFloat() >= 1.35f
        }

        fun orderBlocksForReading(
            blocks: List<OcrBlockResult>,
            isVerticalLayout: Boolean,
        ): List<OcrBlockResult> {
            if (blocks.size <= 1) return blocks
            return if (isVerticalLayout) {
                blocks.sortedWith(
                    compareByDescending<OcrBlockResult> { (it.rect.left + it.rect.right) / 48 }
                        .thenBy { it.rect.top },
                )
            } else {
                blocks.sortedWith(
                    compareBy<OcrBlockResult> { it.rect.top / 24 }
                        .thenBy { it.rect.left },
                )
            }
        }

        fun assessConfidence(
            fullText: String,
            tokenConfidences: List<Pair<String, Float>>,
            blockConfidences: List<Float>,
        ): OcrConfidenceSummary {
            val cleaned = fullText.trim()
            if (cleaned.isEmpty()) {
                return OcrConfidenceSummary(null, emptyList(), isLowConfidence = true)
            }
            val avg = when {
                tokenConfidences.isNotEmpty() -> tokenConfidences.map { it.second }.average().toFloat()
                blockConfidences.isNotEmpty() -> blockConfidences.average().toFloat()
                else -> null
            }
            val lowTokens = tokenConfidences
                .filter { it.second < LOW_TOKEN_THRESHOLD }
                .map { it.first }
                .distinct()
                .take(4)

            val lowRatio = if (tokenConfidences.isNotEmpty()) {
                tokenConfidences.count { it.second < LOW_TOKEN_THRESHOLD }.toFloat() / tokenConfidences.size.toFloat()
            } else {
                0f
            }
            val noisyChars = cleaned.count { ch ->
                ch == '\uFFFD' || ch == '|' || ch == '_' || ch == '~' || ch == '^'
            }
            val noiseRatio = noisyChars.toFloat() / cleaned.length.coerceAtLeast(1).toFloat()

            val isLow = (avg != null && avg < LOW_CONFIDENCE_THRESHOLD) ||
                lowRatio >= 0.25f ||
                noiseRatio >= 0.18f

            return OcrConfidenceSummary(
                averageConfidence = avg,
                lowConfidenceTokens = lowTokens,
                isLowConfidence = isLow,
            )
        }

        fun pickBetterOcrResult(
            primary: OcrRecognitionResult,
            secondary: OcrRecognitionResult,
        ): OcrRecognitionResult {
            if (primary.fullText.isBlank()) return secondary
            if (secondary.fullText.isBlank()) return primary
            val pConf = primary.averageConfidence ?: 0.72f
            val sConf = secondary.averageConfidence ?: 0.72f
            // 仅当第二路显著更清晰（高出 >= 0.04 且字数没有大幅丢字）时切换
            val lengthPreserved = secondary.fullText.length >= (primary.fullText.length * 0.75f).roundToInt()
            return if (sConf >= pConf + 0.04f && lengthPreserved) {
                secondary
            } else {
                primary
            }
        }

        /**
         * 清理 OCR 在日/中文字符间误插的空白，保留英文与数字间的正常空格。
         */
        fun normalizeOcrLine(raw: String): String {
            var text = raw.replace('\u3000', ' ').replace(Regex("[ \\t]+"), " ").trim()
            if (text.isEmpty()) return ""
            repeat(2) {
                text = CJK_SPACE_REGEX.replace(text, "$1$2")
            }
            return text
        }
    }
}
