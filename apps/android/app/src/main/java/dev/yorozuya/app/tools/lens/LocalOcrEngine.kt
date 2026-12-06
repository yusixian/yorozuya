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
    val usedEngine: LensOcrEngineType = LensOcrEngineType.MLKIT_LIGHT,
    val fallbackFromPaddle: Boolean = false,
)

/**
 * 端侧统一离线 OCR 引擎路由器：
 * - 优先支持按需下载的 PP-OCRv5 ONNX 高精度引擎（日/中/英混排、UI 按钮、暗底小字强召回）；
 * - 模型未下载或用户选择内置轻量引擎时，无感使用 Google ML Kit v2 Japanese；
 * - 方案 B 管线优化（两款引擎同步受益）：
 *   1. 全屏扫描支持高分辨率与长屏重叠双块分片（救回小号机器字）；
 *   2. 局部识别第一路采用干净原图放大 + 四边中位数留白（去除对屏幕抗锯齿字体的盲目锐化）；
 *   3. 召回优先择优 + 大选区稀疏漏字强触发高对比反色二路精校。
 */
class LocalOcrEngine(
    private val paddleOcrEngine: PaddleOcrEngine? = null,
) {

    private val mlkitRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    suspend fun recognize(
        bitmap: Bitmap,
        offsetX: Int = 0,
        offsetY: Int = 0,
        maxEdge: Int = 2048,
        engineType: LensOcrEngineType = LensOcrEngineType.PADDLE_PP_OCR_V5,
        enableTiling: Boolean = true,
    ): Result<OcrRecognitionResult> = withContext(Dispatchers.Default) {
        val startedAt = System.currentTimeMillis()
        runCatching {
            val shouldTile = enableTiling &&
                bitmap.height >= TILING_MIN_HEIGHT &&
                bitmap.height.toFloat() / bitmap.width.coerceAtLeast(1).toFloat() >= 1.15f

            if (shouldTile) {
                return@runCatching recognizeWithVerticalTiles(
                    bitmap = bitmap,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    maxEdge = maxEdge,
                    engineType = engineType,
                    startedAt = startedAt,
                )
            }

            val (scaled, scaleBack) = downscaleIfNeeded(bitmap, maxEdge = maxEdge)
            try {
                dispatchRecognize(
                    inputBitmap = scaled,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    scaleBack = scaleBack,
                    padPx = 0,
                    engineType = engineType,
                    paddleLimitSideLen = 960,
                    allowWholeImageRecFallback = false,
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
     * - [LensOcrQualityMode.FAST]：轻量快速单次识别；
     * - [LensOcrQualityMode.ENHANCED]（含 VISUAL 离线回退）：第一路干净放大留白，低信心或稀疏漏字时追加高对比反色二路择优。
     */
    suspend fun recognizeRegion(
        bitmap: Bitmap,
        offsetX: Int = 0,
        offsetY: Int = 0,
        qualityMode: LensOcrQualityMode = LensOcrQualityMode.ENHANCED,
        engineType: LensOcrEngineType = LensOcrEngineType.PADDLE_PP_OCR_V5,
    ): Result<OcrRecognitionResult> = withContext(Dispatchers.Default) {
        val startedAt = System.currentTimeMillis()
        runCatching {
            if (qualityMode == LensOcrQualityMode.FAST) {
                val padPx = 12
                val (prepared, scaleBack) = prepareRegionBitmap(bitmap, padPx = padPx, enhanced = false)
                try {
                    return@runCatching dispatchRecognize(
                        inputBitmap = prepared,
                        offsetX = offsetX,
                        offsetY = offsetY,
                        scaleBack = scaleBack,
                        padPx = padPx,
                        engineType = engineType,
                        paddleLimitSideLen = 768,
                        allowWholeImageRecFallback = true,
                        startedAt = startedAt,
                    )
                } finally {
                    if (prepared !== bitmap && !prepared.isRecycled) prepared.recycle()
                }
            }

            // 第一路：干净原图等比放大 + 中位数安全留白（不盲目锐化，保留机器字完整笔画）
            val padPx = 22
            val (primaryBmp, primaryScale) = prepareRegionBitmap(bitmap, padPx = padPx, enhanced = true)
            val primaryResult = try {
                dispatchRecognize(
                    inputBitmap = primaryBmp,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    scaleBack = primaryScale,
                    padPx = padPx,
                    engineType = engineType,
                    paddleLimitSideLen = 960,
                    allowWholeImageRecFallback = true,
                    startedAt = startedAt,
                )
            } finally {
                if (primaryBmp !== bitmap && !primaryBmp.isRecycled) primaryBmp.recycle()
            }

            if (!shouldRunSecondPass(primaryResult, bitmap.width, bitmap.height)) {
                return@runCatching primaryResult
            }

            // 第二路：高对比灰度增强 + 暗底自动反色（专治暗底白字、半透明描边、彩色低反差按钮）
            val (secondaryBmp, secondaryScale) = prepareHighContrastPassBitmap(bitmap, padPx = padPx)
            val secondaryResult = try {
                dispatchRecognize(
                    inputBitmap = secondaryBmp,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    scaleBack = secondaryScale,
                    padPx = padPx,
                    engineType = engineType,
                    paddleLimitSideLen = 960,
                    allowWholeImageRecFallback = true,
                    startedAt = startedAt,
                )
            } finally {
                if (secondaryBmp !== bitmap && !secondaryBmp.isRecycled) secondaryBmp.recycle()
            }

            pickBetterOcrResult(primaryResult, secondaryResult)
        }
    }

    private suspend fun recognizeWithVerticalTiles(
        bitmap: Bitmap,
        offsetX: Int,
        offsetY: Int,
        maxEdge: Int,
        engineType: LensOcrEngineType,
        startedAt: Long,
    ): OcrRecognitionResult {
        val h = bitmap.height
        val w = bitmap.width
        val overlap = (h * 0.10f).roundToInt().coerceIn(48, 220)
        val mid = h / 2
        val topH = (mid + overlap / 2).coerceAtMost(h)
        val bottomStart = (mid - overlap / 2).coerceAtLeast(0)
        val bottomH = (h - bottomStart).coerceAtLeast(1)

        val tileResults = mutableListOf<OcrRecognitionResult>()
        val tileRanges = listOf(0 to topH, bottomStart to bottomH)
        for ((tileY, tileH) in tileRanges) {
            val tileBmp = Bitmap.createBitmap(bitmap, 0, tileY, w, tileH)
            val (scaled, scaleBack) = downscaleIfNeeded(tileBmp, maxEdge = maxEdge)
            try {
                tileResults += dispatchRecognize(
                    inputBitmap = scaled,
                    offsetX = offsetX,
                    offsetY = offsetY + tileY,
                    scaleBack = scaleBack,
                    padPx = 0,
                    engineType = engineType,
                    paddleLimitSideLen = 960,
                    allowWholeImageRecFallback = false,
                    startedAt = startedAt,
                )
            } finally {
                if (scaled !== tileBmp && !scaled.isRecycled) scaled.recycle()
                if (!tileBmp.isRecycled) tileBmp.recycle()
            }
        }

        val mergedBlocks = mergeTiledBlocks(tileResults.flatMap { it.blocks })
        val isVerticalLayout = mergedBlocks.isNotEmpty() && mergedBlocks.count { it.isVertical } * 2 >= mergedBlocks.size
        val orderedBlocks = orderBlocksForReading(mergedBlocks, isVerticalLayout = isVerticalLayout)
        val fullText = orderedBlocks.joinToString("\n") { it.text }
        val confSummary = assessConfidence(
            fullText = fullText,
            tokenConfidences = emptyList(),
            blockConfidences = orderedBlocks.mapNotNull { it.confidence },
        )
        val usedEngine = tileResults.firstOrNull()?.usedEngine ?: LensOcrEngineType.MLKIT_LIGHT
        val fallback = tileResults.any { it.fallbackFromPaddle }

        return OcrRecognitionResult(
            fullText = fullText,
            blocks = orderedBlocks,
            latencyMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L),
            averageConfidence = confSummary.averageConfidence,
            lowConfidenceTokens = confSummary.lowConfidenceTokens,
            isVerticalLayout = isVerticalLayout,
            hasLowConfidence = confSummary.isLowConfidence,
            usedEngine = usedEngine,
            fallbackFromPaddle = fallback,
        )
    }

    private suspend fun dispatchRecognize(
        inputBitmap: Bitmap,
        offsetX: Int,
        offsetY: Int,
        scaleBack: Float,
        padPx: Int,
        engineType: LensOcrEngineType,
        paddleLimitSideLen: Int,
        allowWholeImageRecFallback: Boolean,
        startedAt: Long,
    ): OcrRecognitionResult {
        val wantPaddle = engineType == LensOcrEngineType.PADDLE_PP_OCR_V5
        val paddle = paddleOcrEngine
        if (wantPaddle && paddle != null && paddle.isAvailable()) {
            val paddleRes = runCatching {
                paddle.recognize(
                    inputBitmap = inputBitmap,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    scaleBack = scaleBack,
                    padPx = padPx,
                    limitSideLen = paddleLimitSideLen,
                    allowWholeImageRecFallback = allowWholeImageRecFallback,
                    startedAt = startedAt,
                )
            }
            if (paddleRes.isSuccess) {
                return paddleRes.getOrThrow()
            }
        }

        return runMlKitRecognizer(
            inputBitmap = inputBitmap,
            offsetX = offsetX,
            offsetY = offsetY,
            scaleBack = scaleBack,
            padPx = padPx,
            startedAt = startedAt,
            fallbackFromPaddle = wantPaddle,
        )
    }

    private suspend fun runMlKitRecognizer(
        inputBitmap: Bitmap,
        offsetX: Int,
        offsetY: Int,
        scaleBack: Float,
        padPx: Int,
        startedAt: Long,
        fallbackFromPaddle: Boolean,
    ): OcrRecognitionResult {
        val image = InputImage.fromBitmap(inputBitmap, 0)
        val visionText = suspendCancellableCoroutine { cont ->
            mlkitRecognizer.process(image)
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
            usedEngine = LensOcrEngineType.MLKIT_LIGHT,
            fallbackFromPaddle = fallbackFromPaddle,
        )
    }

    fun close() {
        runCatching { mlkitRecognizer.close() }
        runCatching { paddleOcrEngine?.close() }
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

    /**
     * 第一路局部图准备：干净原图等比缩放 + 四边中位数安全留白。
     * 不对清晰的屏幕抗锯齿机器字施加对比度拉伸或锐化，避免产生边缘伪影和笔画粘连。
     */
    private fun prepareRegionBitmap(src: Bitmap, padPx: Int, enhanced: Boolean): Pair<Bitmap, Float> {
        val longest = max(src.width, src.height).coerceAtLeast(1)
        val shortest = min(src.width, src.height).coerceAtLeast(1)
        val maxEdge = if (enhanced) 1920f else 1536f
        val ratio = when {
            longest > maxEdge -> maxEdge / longest.toFloat()
            enhanced && shortest < 220 -> min(2.0f, maxEdge / longest.toFloat())
            shortest < 160 -> min(1.65f, maxEdge / longest.toFloat())
            longest < 720 -> min(1.35f, maxEdge / longest.toFloat())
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

        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(scaled, padPx.toFloat(), padPx.toFloat(), paint)
        if (scaled !== src && !scaled.isRecycled) {
            scaled.recycle()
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
            longest > 1920 -> 1920f / longest.toFloat()
            shortest < 240 -> min(2.2f, 1920f / longest.toFloat())
            else -> 1.15f.coerceAtMost(1920f / longest.toFloat())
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
        val invertDarkBg = borderLuma < 120.0

        val out = Bitmap.createBitmap(scaledW + padPx * 2, scaledH + padPx * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(if (invertDarkBg) Color.WHITE else Color.rgb(245, 245, 245))

        val gray = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.38f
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

    companion object {
        const val LOW_CONFIDENCE_THRESHOLD = 0.78f
        const val AUTO_VISUAL_THRESHOLD = 0.70f
        private const val SECOND_PASS_TRIGGER_CONF = 0.80f
        private const val LOW_TOKEN_THRESHOLD = 0.65f
        private const val TILING_MIN_HEIGHT = 1600
        private const val SPARSE_REGION_AREA_PX = 90_000L
        private const val SPARSE_REGION_MAX_CHARS = 6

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

        /**
         * 合并纵向重叠分块扫描出的文本块：对重叠带内同一位置的重复识别块保留字数更全、置信度更高的版本。
         */
        fun mergeTiledBlocks(blocks: List<OcrBlockResult>): List<OcrBlockResult> {
            if (blocks.size <= 1) return blocks
            val sorted = blocks.sortedWith(
                compareByDescending<OcrBlockResult> { effectiveCharCount(it.text) }
                    .thenByDescending { it.confidence ?: 0.75f },
            )
            val kept = mutableListOf<OcrBlockResult>()
            for (cand in sorted) {
                val dup = kept.any { existing ->
                    val inter = existing.rect.intersectWith(cand.rect) ?: return@any false
                    val minArea = min(existing.rect.area, cand.rect.area).coerceAtLeast(1L)
                    val overlapRatio = inter.area.toDouble() / minArea.toDouble()
                    overlapRatio >= 0.55 || (overlapRatio >= 0.30 && existing.text == cand.text)
                }
                if (!dup) kept += cand
            }
            return kept
        }

        /**
         * 判断局部第一路识别结果是否需要触发第二路高对比/反色校验：
         * - 文本为空 / 低信心 / 平均置信度不足；
         * - 选区面积较大但只识出极少字符（专治“只认出 1 个高置信度标题却漏掉下方多行正文”）。
         */
        fun shouldRunSecondPass(
            primary: OcrRecognitionResult,
            regionWidthPx: Int,
            regionHeightPx: Int,
        ): Boolean {
            val cleaned = primary.fullText.trim()
            if (cleaned.isEmpty()) return true
            if (primary.hasLowConfidence) return true
            if ((primary.averageConfidence ?: 1f) < SECOND_PASS_TRIGGER_CONF) return true
            val area = regionWidthPx.toLong() * regionHeightPx.toLong()
            if (area >= SPARSE_REGION_AREA_PX && effectiveCharCount(cleaned) <= SPARSE_REGION_MAX_CHARS) {
                return true
            }
            return false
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

        /**
         * 召回优先择优：综合有效字符数与置信度，避免第一路漏字（高置信度短文本）挤掉完整识别的第二路。
         */
        fun pickBetterOcrResult(
            primary: OcrRecognitionResult,
            secondary: OcrRecognitionResult,
        ): OcrRecognitionResult {
            if (primary.fullText.isBlank()) return secondary
            if (secondary.fullText.isBlank()) return primary

            val pLen = effectiveCharCount(primary.fullText)
            val sLen = effectiveCharCount(secondary.fullText)
            val pConf = primary.averageConfidence ?: 0.72f
            val sConf = secondary.averageConfidence ?: 0.72f

            // 若第二路显著救回更多有效文字（至少多 30% 且多 >= 3 字），且本身置信度健康，则果断切第二路
            if (sLen >= (pLen * 1.30f).roundToInt().coerceAtLeast(pLen + 3) && sConf >= 0.58f) {
                return secondary
            }
            // 字数接近时，若第二路置信度高出 >= 0.04 且没有大幅丢字，则切第二路
            val lengthPreserved = sLen >= (pLen * 0.78f).roundToInt()
            return if (sConf >= pConf + 0.04f && lengthPreserved) {
                secondary
            } else {
                primary
            }
        }

        internal fun effectiveCharCount(text: String): Int =
            text.count { !it.isWhitespace() && it != '\uFFFD' }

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
