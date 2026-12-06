package dev.yorozuya.app.tools.lens

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 基于 ONNX Runtime 的端侧 PP-OCRv5 推理引擎（DBNet 检测 + PP-OCRv5 多语种识别）：
 * - 零 OpenCV 依赖，纯 Kotlin 高速 4-邻域连通域 + DBNet Unclip 外扩 + CTC 贪心解码；
 * - 单模型覆盖日文（假名/汉字）、简体中文、繁体中文、英文与数字；
 * - 自动处理竖排日文（纵书）旋转识别；
 * - 极窄/孤立短标签若检测器未出框，自动整图回退单行识别。
 */
class PaddleOcrEngine(
    private val modelManager: OcrModelManager,
) {
    private val lock = Mutex()

    private var env: OrtEnvironment? = null
    private var detSession: OrtSession? = null
    private var recSession: OrtSession? = null
    private var detInputName: String = "x"
    private var recInputName: String = "x"
    private var dictionary: List<String> = emptyList()
    private var loadedDetPath: String? = null
    private var loadedRecPath: String? = null

    fun isAvailable(): Boolean = modelManager.isInstalled()

    suspend fun recognize(
        inputBitmap: Bitmap,
        offsetX: Int = 0,
        offsetY: Int = 0,
        scaleBack: Float = 1f,
        padPx: Int = 0,
        limitSideLen: Int = 960,
        allowWholeImageRecFallback: Boolean = false,
        startedAt: Long = System.currentTimeMillis(),
    ): OcrRecognitionResult = withContext(Dispatchers.Default) {
        lock.withLock {
            ensureSessionsLocked()
            val det = detSession ?: error("PP-OCRv5 检测模型未就绪")
            val rec = recSession ?: error("PP-OCRv5 识别模型未就绪")
            val ortEnv = env ?: error("ONNX Runtime 环境未初始化")
            val dict = dictionary

            val detBoxes = runDetection(
                env = ortEnv,
                session = det,
                inputName = detInputName,
                bitmap = inputBitmap,
                limitSideLen = limitSideLen,
            )

            val candidateBoxes = if (detBoxes.isNotEmpty()) {
                detBoxes
            } else if (allowWholeImageRecFallback && inputBitmap.width >= 12 && inputBitmap.height >= 10) {
                listOf(ScreenRect(0, 0, inputBitmap.width, inputBitmap.height))
            } else {
                emptyList()
            }

            val rawBlocks = mutableListOf<OcrBlockResult>()
            val tokenConfs = mutableListOf<Pair<String, Float>>()

            for (box in candidateBoxes) {
                val cropW = (box.right - box.left).coerceAtLeast(1)
                val cropH = (box.bottom - box.top).coerceAtLeast(1)
                if (cropW < 4 || cropH < 4) continue

                val isVerticalBox = cropH > cropW * 1.55f && cropH >= 42
                val cropped = Bitmap.createBitmap(
                    inputBitmap,
                    box.left.coerceIn(0, inputBitmap.width - 1),
                    box.top.coerceIn(0, inputBitmap.height - 1),
                    cropW.coerceAtMost(inputBitmap.width - box.left.coerceIn(0, inputBitmap.width - 1)),
                    cropH.coerceAtMost(inputBitmap.height - box.top.coerceIn(0, inputBitmap.height - 1)),
                )
                val recInput = if (isVerticalBox) {
                    rotateBitmap90Ccw(cropped).also { cropped.recycle() }
                } else {
                    cropped
                }

                val (rawText, conf) = try {
                    runRecognition(
                        env = ortEnv,
                        session = rec,
                        inputName = recInputName,
                        lineBitmap = recInput,
                        dict = dict,
                    )
                } finally {
                    if (!recInput.isRecycled) recInput.recycle()
                }

                val normalized = LocalOcrEngine.normalizeOcrLine(rawText)
                if (normalized.isEmpty()) continue
                if (conf < MIN_LINE_CONFIDENCE && normalized.length <= 1) continue

                val rawLeft = ((box.left - padPx) * scaleBack).roundToInt().coerceAtLeast(0)
                val rawTop = ((box.top - padPx) * scaleBack).roundToInt().coerceAtLeast(0)
                val rawRight = ((box.right - padPx) * scaleBack).roundToInt().coerceAtLeast(rawLeft + 1)
                val rawBottom = ((box.bottom - padPx) * scaleBack).roundToInt().coerceAtLeast(rawTop + 1)

                tokenConfs += (normalized to conf)
                rawBlocks += OcrBlockResult(
                    text = normalized,
                    rect = ScreenRect(
                        left = offsetX + rawLeft,
                        top = offsetY + rawTop,
                        right = offsetX + rawRight,
                        bottom = offsetY + rawBottom,
                    ),
                    confidence = conf,
                    isVertical = isVerticalBox || LocalOcrEngine.isVerticalBox(cropW, cropH, normalized.length),
                )
            }

            val isVerticalLayout = rawBlocks.isNotEmpty() && rawBlocks.count { it.isVertical } * 2 >= rawBlocks.size
            val orderedBlocks = LocalOcrEngine.orderBlocksForReading(rawBlocks, isVerticalLayout = isVerticalLayout)
            val fullText = orderedBlocks.joinToString("\n") { it.text }
            val confSummary = LocalOcrEngine.assessConfidence(
                fullText = fullText,
                tokenConfidences = tokenConfs,
                blockConfidences = orderedBlocks.mapNotNull { it.confidence },
            )

            OcrRecognitionResult(
                fullText = fullText,
                blocks = orderedBlocks,
                latencyMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L),
                averageConfidence = confSummary.averageConfidence,
                lowConfidenceTokens = confSummary.lowConfidenceTokens,
                isVerticalLayout = isVerticalLayout,
                hasLowConfidence = confSummary.isLowConfidence,
                usedEngine = LensOcrEngineType.PADDLE_PP_OCR_V5,
                fallbackFromPaddle = false,
            )
        }
    }

    suspend fun reset() {
        lock.withLock {
            closeSessionsLocked()
        }
    }

    fun close() {
        runCatching { closeSessionsLocked() }
    }

    private fun ensureSessionsLocked() {
        val paths = modelManager.resolveInstalledPaths()
            ?: error("PP-OCRv5 模型包尚未下载")
        if (detSession != null &&
            recSession != null &&
            loadedDetPath == paths.detModelFile.absolutePath &&
            loadedRecPath == paths.recModelFile.absolutePath &&
            dictionary.isNotEmpty()
        ) {
            return
        }
        closeSessionsLocked()

        val ortEnv = OrtEnvironment.getEnvironment()
        val threads = min(4, Runtime.getRuntime().availableProcessors().coerceAtLeast(2))
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
        }
        try {
            val det = ortEnv.createSession(paths.detModelFile.absolutePath, opts)
            val rec = ortEnv.createSession(paths.recModelFile.absolutePath, opts)
            val embeddedChars = runCatching {
                rec.metadata.customMetadata["character"]
                    ?.lineSequence()
                    ?.filter { it.isNotEmpty() }
                    ?.toList()
            }.getOrNull()?.takeIf { it.size > 100 }

            val rawDict = embeddedChars ?: loadDictionaryFile(paths.dictFile)
            dictionary = buildCtcCharacterList(rawDict)
            env = ortEnv
            detSession = det
            recSession = rec
            detInputName = det.inputNames.firstOrNull() ?: "x"
            recInputName = rec.inputNames.firstOrNull() ?: "x"
            loadedDetPath = paths.detModelFile.absolutePath
            loadedRecPath = paths.recModelFile.absolutePath
        } finally {
            runCatching { opts.close() }
        }
    }

    private fun closeSessionsLocked() {
        runCatching { detSession?.close() }
        runCatching { recSession?.close() }
        detSession = null
        recSession = null
        loadedDetPath = null
        loadedRecPath = null
        dictionary = emptyList()
    }

    private fun runDetection(
        env: OrtEnvironment,
        session: OrtSession,
        inputName: String,
        bitmap: Bitmap,
        limitSideLen: Int,
    ): List<ScreenRect> {
        val srcW = bitmap.width
        val srcH = bitmap.height
        val longest = max(srcW, srcH).coerceAtLeast(1)
        val ratio = if (longest > limitSideLen) limitSideLen.toFloat() / longest.toFloat() else 1f
        val resizeW = alignTo32((srcW * ratio).roundToInt().coerceAtLeast(32))
        val resizeH = alignTo32((srcH * ratio).roundToInt().coerceAtLeast(32))

        val resized = if (resizeW != srcW || resizeH != srcH) {
            Bitmap.createScaledBitmap(bitmap, resizeW, resizeH, true)
        } else {
            bitmap
        }

        val pixels = IntArray(resizeW * resizeH)
        resized.getPixels(pixels, 0, resizeW, 0, 0, resizeW, resizeH)
        if (resized !== bitmap && !resized.isRecycled) resized.recycle()

        val planeSize = resizeW * resizeH
        val floatData = FloatArray(3 * planeSize)
        val invHalf = 1f / 127.5f
        for (i in 0 until planeSize) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            // RapidOCR / PaddleOCR 标准 BGR 通道顺序，mean=0.5, std=0.5
            floatData[i] = b * invHalf - 1f
            floatData[planeSize + i] = g * invHalf - 1f
            floatData[2 * planeSize + i] = r * invHalf - 1f
        }

        val shape = longArrayOf(1L, 3L, resizeH.toLong(), resizeW.toLong())
        val probMap: FloatArray
        val outH: Int
        val outW: Int
        OnnxTensor.createTensor(env, FloatBuffer.wrap(floatData), shape).use { inputTensor ->
            session.run(mapOf(inputName to inputTensor)).use { result ->
                val outTensor = result[0] as OnnxTensor
                val outShape = outTensor.info.shape
                outH = if (outShape.size >= 4) outShape[2].toInt() else resizeH
                outW = if (outShape.size >= 4) outShape[3].toInt() else resizeW
                val fb = outTensor.floatBuffer
                probMap = FloatArray(fb.remaining())
                fb.get(probMap)
            }
        }

        return extractDetBoxes(
            probMap = probMap,
            mapW = outW,
            mapH = outH,
            srcW = srcW,
            srcH = srcH,
        )
    }

    private fun runRecognition(
        env: OrtEnvironment,
        session: OrtSession,
        inputName: String,
        lineBitmap: Bitmap,
        dict: List<String>,
    ): Pair<String, Float> {
        val targetH = REC_IMG_HEIGHT
        val whRatio = lineBitmap.width.toFloat() / lineBitmap.height.coerceAtLeast(1).toFloat()
        val targetW = ceil(targetH * whRatio).toInt().coerceIn(16, MAX_REC_WIDTH)

        val resized = if (lineBitmap.width != targetW || lineBitmap.height != targetH) {
            Bitmap.createScaledBitmap(lineBitmap, targetW, targetH, true)
        } else {
            lineBitmap
        }
        val pixels = IntArray(targetW * targetH)
        resized.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
        if (resized !== lineBitmap && !resized.isRecycled) resized.recycle()

        val planeSize = targetW * targetH
        val floatData = FloatArray(3 * planeSize)
        val invHalf = 1f / 127.5f
        for (i in 0 until planeSize) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            floatData[i] = b * invHalf - 1f
            floatData[planeSize + i] = g * invHalf - 1f
            floatData[2 * planeSize + i] = r * invHalf - 1f
        }

        val shape = longArrayOf(1L, 3L, targetH.toLong(), targetW.toLong())
        OnnxTensor.createTensor(env, FloatBuffer.wrap(floatData), shape).use { inputTensor ->
            session.run(mapOf(inputName to inputTensor)).use { result ->
                val outTensor = result[0] as OnnxTensor
                val outShape = outTensor.info.shape
                if (outShape.size < 3) return "" to 0f
                val timeSteps = outShape[1].toInt()
                val numClasses = outShape[2].toInt()
                val fb = outTensor.floatBuffer
                val logits = FloatArray(fb.remaining())
                fb.get(logits)
                return decodeCtcLogits(
                    logits = logits,
                    timeSteps = timeSteps,
                    numClasses = numClasses,
                    characterList = dict,
                )
            }
        }
    }

    private fun rotateBitmap90Ccw(src: Bitmap): Bitmap {
        val matrix = Matrix().apply { postRotate(-90f) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    companion object {
        private const val REC_IMG_HEIGHT = 48
        private const val MAX_REC_WIDTH = 1280
        private const val MIN_LINE_CONFIDENCE = 0.45f

        internal fun alignTo32(v: Int): Int {
            val rounded = ((v + 16) / 32) * 32
            return rounded.coerceAtLeast(32)
        }

        internal fun loadDictionaryFile(file: File): List<String> {
            return file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.map { it.trimEnd('\r', '\n') }.toList()
            }
        }

        /**
         * RapidOCR / PaddleOCR CTC 字典标准构造：
         * index 0 = blank，index 1..N = 字典逐行字符，index N+1 = 空格 " "。
         */
        internal fun buildCtcCharacterList(rawChars: List<String>): List<String> {
            val out = ArrayList<String>(rawChars.size + 2)
            out += "" // index 0: CTC blank
            out.addAll(rawChars)
            out += " " // trailing space token
            return out
        }

        /**
         * 从 DBNet 概率图中提取文本行边界框（纯 Kotlin 4-邻域 BFS + DBNet Unclip 外扩）：
         * - 避免引入庞大的 OpenCV 原生库，保持零额外包体积与高吞吐；
         * - 面向屏幕机器字（水平/垂直对齐），轴对齐外接框 + 适当外扩即可精准包住完整字符笔画。
         */
        internal fun extractDetBoxes(
            probMap: FloatArray,
            mapW: Int,
            mapH: Int,
            srcW: Int,
            srcH: Int,
            thresh: Float = 0.30f,
            boxThresh: Float = 0.50f,
            unclipRatio: Float = 1.60f,
            minSidePx: Int = 3,
        ): List<ScreenRect> {
            if (mapW <= 0 || mapH <= 0 || probMap.size < mapW * mapH) return emptyList()
            val total = mapW * mapH
            val visited = BooleanArray(total)
            val queue = IntArray(total)
            val boxes = mutableListOf<ScreenRect>()

            val scaleX = srcW.toFloat() / mapW.toFloat()
            val scaleY = srcH.toFloat() / mapH.toFloat()

            for (idx in 0 until total) {
                if (visited[idx] || probMap[idx] < thresh) continue
                var head = 0
                var tail = 0
                queue[tail++] = idx
                visited[idx] = true

                var minX = idx % mapW
                var maxX = minX
                var minY = idx / mapW
                var maxY = minY
                var probSum = 0f
                var pixelCount = 0

                while (head < tail) {
                    val cur = queue[head++]
                    val cx = cur % mapW
                    val cy = cur / mapW
                    val p = probMap[cur]
                    probSum += p
                    pixelCount++
                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxY) maxY = cy

                    if (cx > 0) {
                        val n = cur - 1
                        if (!visited[n] && probMap[n] >= thresh) {
                            visited[n] = true
                            queue[tail++] = n
                        }
                    }
                    if (cx + 1 < mapW) {
                        val n = cur + 1
                        if (!visited[n] && probMap[n] >= thresh) {
                            visited[n] = true
                            queue[tail++] = n
                        }
                    }
                    if (cy > 0) {
                        val n = cur - mapW
                        if (!visited[n] && probMap[n] >= thresh) {
                            visited[n] = true
                            queue[tail++] = n
                        }
                    }
                    if (cy + 1 < mapH) {
                        val n = cur + mapW
                        if (!visited[n] && probMap[n] >= thresh) {
                            visited[n] = true
                            queue[tail++] = n
                        }
                    }
                }

                val bw = maxX - minX + 1
                val bh = maxY - minY + 1
                if (bw < minSidePx || bh < minSidePx) continue
                val meanProb = probSum / pixelCount.coerceAtLeast(1)
                if (meanProb < boxThresh) continue

                // DBNet Vatti Unclip 近似外扩：d = area * unclipRatio / perimeter
                val area = (bw * bh).toFloat()
                val perimeter = (2f * (bw + bh)).coerceAtLeast(1f)
                val dist = (area * unclipRatio) / perimeter
                val expandX = dist * 0.95f
                val expandY = dist * 1.12f

                val left = ((minX - expandX) * scaleX).roundToInt().coerceIn(0, (srcW - 2).coerceAtLeast(0))
                val top = ((minY - expandY) * scaleY).roundToInt().coerceIn(0, (srcH - 2).coerceAtLeast(0))
                val right = ((maxX + 1 + expandX) * scaleX).roundToInt().coerceIn(left + 1, srcW)
                val bottom = ((maxY + 1 + expandY) * scaleY).roundToInt().coerceIn(top + 1, srcH)

                if (right - left >= 6 && bottom - top >= 6) {
                    boxes += ScreenRect(left, top, right, bottom)
                }
            }

            return boxes.sortedWith(compareBy<ScreenRect> { it.top / 16 }.thenBy { it.left })
        }

        /**
         * CTC 贪心解码（去重 + 跳过 index 0 blank），返回 (解码文本, 平均 token 置信度)。
         */
        internal fun decodeCtcLogits(
            logits: FloatArray,
            timeSteps: Int,
            numClasses: Int,
            characterList: List<String>,
        ): Pair<String, Float> {
            if (timeSteps <= 0 || numClasses <= 0 || logits.size < timeSteps * numClasses) {
                return "" to 0f
            }
            val sb = StringBuilder()
            var prevIdx = 0
            var confSum = 0f
            var tokenCount = 0

            for (t in 0 until timeSteps) {
                val base = t * numClasses
                var bestIdx = 0
                var bestVal = logits[base]
                for (c in 1 until numClasses) {
                    val v = logits[base + c]
                    if (v > bestVal) {
                        bestVal = v
                        bestIdx = c
                    }
                }
                if (bestIdx != 0 && bestIdx != prevIdx) {
                    if (bestIdx < characterList.size) {
                        sb.append(characterList[bestIdx])
                        confSum += bestVal.coerceIn(0f, 1f)
                        tokenCount++
                    }
                }
                prevIdx = bestIdx
            }

            val avgConf = if (tokenCount > 0) confSum / tokenCount.toFloat() else 0f
            return sb.toString() to avgConf
        }
    }
}
