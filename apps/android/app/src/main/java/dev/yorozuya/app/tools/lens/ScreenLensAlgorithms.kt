package dev.yorozuya.app.tools.lens

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 纯整数屏幕矩形（像素坐标系），与 Android Rect 解耦便于 JVM 单元测试。
 */
data class ScreenRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val area: Long get() = width.toLong() * height.toLong()
    val centerX: Int get() = left + width / 2
    val centerY: Int get() = top + height / 2

    fun contains(x: Int, y: Int): Boolean = x in left..right && y in top..bottom

    fun distanceToPoint(x: Int, y: Int): Double {
        val dx = when {
            x < left -> (left - x).toDouble()
            x > right -> (x - right).toDouble()
            else -> 0.0
        }
        val dy = when {
            y < top -> (top - y).toDouble()
            y > bottom -> (y - bottom).toDouble()
            else -> 0.0
        }
        return hypot(dx, dy)
    }

    fun intersectWith(bounds: ScreenRect): ScreenRect? {
        val l = max(left, bounds.left)
        val t = max(top, bounds.top)
        val r = min(right, bounds.right)
        val b = min(bottom, bounds.bottom)
        return if (r > l && b > t) ScreenRect(l, t, r, b) else null
    }
}

data class ScreenTextNode(
    val rect: ScreenRect,
    val text: String,
    val isPassword: Boolean = false,
    val isEditable: Boolean = false,
    val depth: Int = 0,
    val packageName: String = "",
)

/**
 * 端侧 OCR 文本块聚类器：
 * 将同一聊天气泡/自然段落中被 ML Kit 拆开的相邻文字行合并为紧凑段落框，
 * 同时保持不同气泡/段落之间的清晰边界，供拖出准星弹性吸附使用。
 */
object OcrParagraphClusterer {

    const val SOURCE_PACKAGE_OCR = "ocr"

    fun cluster(
        blocks: List<OcrBlockResult>,
        screenBounds: ScreenRect,
        density: Float,
    ): List<ScreenTextNode> {
        val screenArea = screenBounds.area.coerceAtLeast(1L)
        val padX = (6 * density).roundToInt().coerceAtLeast(4)
        val padY = (4 * density).roundToInt().coerceAtLeast(3)
        val maxClusterHeight = (screenBounds.height * 0.46f).roundToInt().coerceAtLeast(120)

        val cleaned = blocks.mapNotNull { block ->
            val trimmed = block.text.trim()
            if (trimmed.isEmpty()) return@mapNotNull null
            val clipped = block.rect.intersectWith(screenBounds) ?: return@mapNotNull null
            if (clipped.width < 10 || clipped.height < 10) return@mapNotNull null
            if (clipped.area.toDouble() / screenArea.toDouble() > 0.82) return@mapNotNull null
            OcrBlockResult(trimmed, clipped)
        }.sortedWith(compareBy<OcrBlockResult> { it.rect.top }.thenBy { it.rect.left })

        if (cleaned.isEmpty()) return emptyList()

        data class MutableCluster(
            var left: Int,
            var top: Int,
            var right: Int,
            var bottom: Int,
            val lines: MutableList<String>,
            var totalLineHeight: Int,
            var lineCount: Int,
        ) {
            val width: Int get() = (right - left).coerceAtLeast(1)
            val height: Int get() = (bottom - top).coerceAtLeast(1)
            val avgLineHeight: Float get() = (totalLineHeight.toFloat() / lineCount.coerceAtLeast(1)).coerceAtLeast(12f)
        }

        val clusters = mutableListOf<MutableCluster>()
        val leftAlignTol = (28 * density).roundToInt().coerceAtLeast(18)
        val baseGapFloor = (14 * density).roundToInt().coerceAtLeast(10)

        for (item in cleaned) {
            val itemLineCount = item.text.count { it == '\n' } + 1
            val itemLineH = (item.rect.height.toFloat() / itemLineCount).coerceAtLeast(12f)

            val match = clusters.lastOrNull { c ->
                val gapY = item.rect.top - c.bottom
                val refLineH = max(c.avgLineHeight, itemLineH)
                val maxGapY = max((refLineH * 0.92f).roundToInt(), baseGapFloor)
                val verticalClose = gapY in (-refLineH * 0.55f).roundToInt()..maxGapY
                if (!verticalClose) return@lastOrNull false

                val newBottom = max(c.bottom, item.rect.bottom)
                val newTop = min(c.top, item.rect.top)
                if (newBottom - newTop > maxClusterHeight) return@lastOrNull false

                val overlapX = min(c.right, item.rect.right) - max(c.left, item.rect.left)
                val minWidth = min(c.width, item.rect.width).coerceAtLeast(1)
                val horizontallyAligned = overlapX >= (minWidth * 0.28f).roundToInt() ||
                    abs(c.left - item.rect.left) <= leftAlignTol
                horizontallyAligned
            }

            if (match != null) {
                match.left = min(match.left, item.rect.left)
                match.top = min(match.top, item.rect.top)
                match.right = max(match.right, item.rect.right)
                match.bottom = max(match.bottom, item.rect.bottom)
                match.lines += item.text
                match.totalLineHeight += item.rect.height
                match.lineCount += itemLineCount
            } else {
                clusters += MutableCluster(
                    left = item.rect.left,
                    top = item.rect.top,
                    right = item.rect.right,
                    bottom = item.rect.bottom,
                    lines = mutableListOf(item.text),
                    totalLineHeight = item.rect.height,
                    lineCount = itemLineCount,
                )
            }
        }

        return clusters.map { c ->
            val padded = ScreenRect(
                left = (c.left - padX).coerceAtLeast(screenBounds.left),
                top = (c.top - padY).coerceAtLeast(screenBounds.top),
                right = (c.right + padX).coerceAtMost(screenBounds.right),
                bottom = (c.bottom + padY).coerceAtMost(screenBounds.bottom),
            )
            ScreenTextNode(
                rect = padded,
                text = c.lines.joinToString("\n"),
                depth = 2,
                packageName = SOURCE_PACKAGE_OCR,
            )
        }
    }
}

/**
 * 无障碍文本节点空间命中与全屏段落去重排序器。
 */
object NodeHitResolver {

    /**
     * 融合无障碍直读节点与端侧 OCR 聚类段落块的自适应命中解析器：
     * 1. 优先精确命中无障碍节点；
     * 2. 次选精确命中端侧 OCR 段落块（彻底覆盖截图、图片、漫画与游戏画面）；
     * 3. 若手指落在气泡边缘空白内（<= 28dp），按距离磁吸到最近段落块，消除微偏脱靶。
     */
    fun resolveAdaptiveHit(
        accessibilityNodes: List<ScreenTextNode>,
        ocrNodes: List<ScreenTextNode>,
        x: Int,
        y: Int,
        screenBounds: ScreenRect,
        density: Float,
        selfPackageName: String? = null,
    ): ScreenTextNode? {
        resolveHit(accessibilityNodes, x, y, screenBounds, selfPackageName)?.let { return it }
        resolveHit(ocrNodes, x, y, screenBounds, selfPackageName)?.let { return it }

        val magneticRadiusPx = (28f * density.coerceAtLeast(1f)).toDouble()
        val combined = buildList {
            addAll(filterValidNodes(accessibilityNodes, screenBounds, selfPackageName))
            addAll(filterValidNodes(ocrNodes, screenBounds, selfPackageName))
        }
        return combined
            .map { node -> node to node.rect.distanceToPoint(x, y) }
            .filter { (_, dist) -> dist <= magneticRadiusPx }
            .minWithOrNull(compareBy<Pair<ScreenTextNode, Double>> { it.second }.thenBy { it.first.rect.area })
            ?.first
    }

    private fun filterValidNodes(
        nodes: List<ScreenTextNode>,
        screenBounds: ScreenRect,
        selfPackageName: String?,
    ): List<ScreenTextNode> {
        val screenArea = screenBounds.area.coerceAtLeast(1L)
        return nodes.mapNotNull { node ->
            val trimmed = node.text.trim()
            if (trimmed.isEmpty() || node.isPassword) return@mapNotNull null
            if (!selfPackageName.isNullOrBlank() && node.packageName == selfPackageName) return@mapNotNull null
            val clipped = node.rect.intersectWith(screenBounds) ?: return@mapNotNull null
            if (clipped.width < 12 || clipped.height < 12) return@mapNotNull null
            if (clipped.area.toDouble() / screenArea.toDouble() > 0.82) return@mapNotNull null
            node.copy(rect = clipped, text = trimmed)
        }
    }

    /**
     * 命中屏幕坐标 (x, y) 处的最合适文本节点：
     * 1. 过滤密码框、空白文本、自身应用以及面积超过整屏 82% 的巨型容器。
     * 2. 在包含坐标的候选中优先选面积最小的节点（最精确段落/气泡）。
     * 3. 若命中文本过短（<= 2 字符）且存在合理大小的父/包裹节点，则向上合并一层。
     */
    fun resolveHit(
        nodes: List<ScreenTextNode>,
        x: Int,
        y: Int,
        screenBounds: ScreenRect,
        selfPackageName: String? = null,
    ): ScreenTextNode? = pickBestPointHit(
        candidates = nodes,
        x = x,
        y = y,
        screenBounds = screenBounds,
        selfPackageName = selfPackageName,
        tolerancePx = 0,
    )

    /**
     * 从按坐标 (x, y) 剪枝钻取出的候选节点中选出最精准的单一文本节点：
     * 1. 过滤空白、密码框、自身应用、过小噪点与占屏超过 82% 的巨型容器；
     * 2. 优先选严格包含 (x, y) 的候选，按面积从小到大、深度从深到浅排序（保持逆序遍历的上层绘制优先）；
     * 3. 若最深命中文本过短（<= 2 字符，如标点/序号/角标），且存在合理尺寸（<= 45% 屏面积）的包裹文本节点，则自动提升；
     * 4. 若无严格包含节点，则在 tolerancePx 像素容差内回退到距离最近且面积最小的紧邻节点。
     */
    fun pickBestPointHit(
        candidates: List<ScreenTextNode>,
        x: Int,
        y: Int,
        screenBounds: ScreenRect,
        selfPackageName: String? = null,
        tolerancePx: Int = 0,
    ): ScreenTextNode? {
        val screenArea = screenBounds.area.coerceAtLeast(1L)
        val valid = filterValidNodes(candidates, screenBounds, selfPackageName)
        if (valid.isEmpty()) return null

        val containing = valid.withIndex().filter { it.value.rect.contains(x, y) }
        if (containing.isNotEmpty()) {
            val sorted = containing.sortedWith(
                compareBy<IndexedValue<ScreenTextNode>> { it.value.rect.area }
                    .thenByDescending { it.value.depth }
                    .thenBy { it.index },
            )
            val best = sorted.first().value
            if (best.text.length <= 2) {
                val expanded = sorted.firstOrNull { (_, candidate) ->
                    candidate !== best &&
                        candidate.text.length > best.text.length &&
                        candidate.rect.area <= (screenArea * 0.45).toLong().coerceAtLeast(1L)
                }?.value
                if (expanded != null) return expanded
            }
            return best
        }

        if (tolerancePx <= 0) return null
        val maxDist = tolerancePx.toDouble()
        return valid.withIndex()
            .map { indexed -> indexed to indexed.value.rect.distanceToPoint(x, y) }
            .filter { (_, dist) -> dist <= maxDist }
            .minWithOrNull(
                compareBy<Pair<IndexedValue<ScreenTextNode>, Double>> { it.second }
                    .thenBy { it.first.value.rect.area }
                    .thenByDescending { it.first.value.depth }
                    .thenBy { it.first.index },
            )
            ?.first
            ?.value
    }

    /**
     * 收集当前屏幕上用于「全屏原位双语译」的去重可见文本块（最多 maxBlocks 个）。
     */
    fun collectVisibleBlocks(
        nodes: List<ScreenTextNode>,
        screenBounds: ScreenRect,
        selfPackageName: String? = null,
        maxBlocks: Int = 10,
    ): List<ScreenTextNode> {
        val screenArea = screenBounds.area.coerceAtLeast(1L)
        val candidates = nodes.mapNotNull { node ->
            val trimmed = node.text.trim()
            if (trimmed.length < 3 || node.isPassword) return@mapNotNull null
            if (!selfPackageName.isNullOrBlank() && node.packageName == selfPackageName) return@mapNotNull null
            val clipped = node.rect.intersectWith(screenBounds) ?: return@mapNotNull null
            if (clipped.width < 40 || clipped.height < 20) return@mapNotNull null
            if (clipped.area.toDouble() / screenArea.toDouble() > 0.72) return@mapNotNull null
            node.copy(rect = clipped, text = trimmed)
        }.sortedWith(
            compareBy<ScreenTextNode> { it.rect.top / 32 }
                .thenBy { it.rect.left }
                .thenByDescending { it.text.length },
        )

        val picked = mutableListOf<ScreenTextNode>()
        for (item in candidates) {
            val redundant = picked.any { existing ->
                val sameText = existing.text == item.text || existing.text.contains(item.text)
                val overlap = intersectionRatio(existing.rect, item.rect) > 0.65
                sameText && overlap
            }
            if (!redundant) {
                picked += item
                if (picked.size >= maxBlocks) break
            }
        }
        return picked
    }

    private fun intersectionRatio(a: ScreenRect, b: ScreenRect): Double {
        val inter = a.intersectWith(b) ?: return 0.0
        val minArea = min(a.area, b.area).coerceAtLeast(1L)
        return inter.area.toDouble() / minArea.toDouble()
    }
}

enum class DragDockTarget {
    NONE,
    LEFT,
    RIGHT,
}

data class FloatingCardPlacement(
    val x: Int,
    val y: Int,
    val width: Int,
    val maxHeight: Int,
    val customHeightPx: Int? = null,
    val placedOnOppositeFoldPane: Boolean = false,
)

/**
 * 译文浮卡智能定位器：
 * - [placeInPlaceCard]：原位气泡贴译（方案 A），紧贴命中/框选气泡覆盖显示，视线零跳跃。
 * - [placeResultCard]：旁侧零遮挡对照（方案 B），优先停靠在选区对侧折叠半屏（前提是不切穿选区），
 *   若选区跨中线则评估上下左右四侧真实剩余空隙，绝不拦腰遮挡原文。
 */
object FloatingPositionCalculator {

    /**
     * 判断拖出悬浮球时手指是否进入左右边缘磁吸贴边区（位于底部暂隐区之上）：
     * - 进入左边缘（pointerX <= edgeThresholdPx）-> LEFT
     * - 进入右边缘（pointerX >= screenWidthPx - edgeThresholdPx）-> RIGHT
     */
    fun resolveDragEdgeDockTarget(
        pointerX: Float,
        pointerY: Float,
        screenWidthPx: Int,
        screenHeightPx: Int,
        edgeThresholdPx: Int,
        stashZoneHeightPx: Int,
    ): DragDockTarget {
        if (screenWidthPx <= 0 || screenHeightPx <= 0) return DragDockTarget.NONE
        if (pointerY > screenHeightPx - stashZoneHeightPx) return DragDockTarget.NONE
        val threshold = edgeThresholdPx.coerceAtLeast(1)
        return when {
            pointerX <= threshold -> DragDockTarget.LEFT
            pointerX >= screenWidthPx - threshold -> DragDockTarget.RIGHT
            else -> DragDockTarget.NONE
        }
    }

    fun placeInPlaceCard(
        targetRect: ScreenRect,
        screenWidthPx: Int,
        screenHeightPx: Int,
        density: Float,
        safeTopPx: Int,
        safeBottomPx: Int,
    ): FloatingCardPlacement {
        val marginPx = (14 * density).roundToInt()
        val padX = (8 * density).roundToInt()
        val padY = (6 * density).roundToInt()
        val minW = (244 * density).roundToInt()
        val maxW = min((430 * density).roundToInt(), (screenWidthPx - marginPx * 2).coerceAtLeast(minW))
        val cardWidth = (targetRect.width + padX * 2).coerceIn(minW, maxW)

        val x = (targetRect.left - padX)
            .coerceIn(marginPx, (screenWidthPx - marginPx - cardWidth).coerceAtLeast(marginPx))

        val minVisibleH = (180 * density).roundToInt()
        val bottomBarReserve = (52 * density).roundToInt()
        val maxTop = (screenHeightPx - safeBottomPx - bottomBarReserve - minVisibleH).coerceAtLeast(safeTopPx + marginPx)
        val y = (targetRect.top - padY).coerceIn(safeTopPx + marginPx, maxTop)

        val maxHeight = (screenHeightPx - safeBottomPx - bottomBarReserve - y)
            .coerceIn(minVisibleH, (460 * density).roundToInt())

        return FloatingCardPlacement(
            x = x,
            y = y,
            width = cardWidth,
            maxHeight = maxHeight,
            placedOnOppositeFoldPane = false,
        )
    }

    fun placeResultCard(
        targetRect: ScreenRect,
        screenWidthPx: Int,
        screenHeightPx: Int,
        density: Float,
        safeTopPx: Int,
        safeBottomPx: Int,
        avoidFoldHinge: Boolean,
        hingeCenterXPx: Int? = null,
    ): FloatingCardPlacement {
        val marginPx = (14 * density).toInt()
        val gapPx = (12 * density).toInt()
        val minSideCardW = (240 * density).toInt()
        val maxSideCardW = (360 * density).toInt()
        val screenWidthDp = screenWidthPx / density.coerceAtLeast(1f)
        val isFoldExpanded = avoidFoldHinge && screenWidthDp >= 560f

        if (isFoldExpanded) {
            val splitX = hingeCenterXPx ?: (screenWidthPx / 2)
            val purelyLeftOfHinge = targetRect.right <= splitX - gapPx
            val purelyRightOfHinge = targetRect.left >= splitX + gapPx

            if (purelyLeftOfHinge || purelyRightOfHinge) {
                val paneLeft = if (purelyLeftOfHinge) splitX + marginPx else marginPx
                val paneRight = if (purelyLeftOfHinge) screenWidthPx - marginPx else splitX - marginPx
                val cardWidth = (paneRight - paneLeft).coerceIn(minSideCardW, maxSideCardW)
                val x = if (purelyLeftOfHinge) paneLeft else (paneRight - cardWidth).coerceAtLeast(marginPx)
                val availableHeight = (screenHeightPx - safeTopPx - safeBottomPx - marginPx * 2)
                    .coerceAtLeast((220 * density).toInt())
                val preferredY = (targetRect.top - (24 * density).toInt())
                    .coerceIn(
                        safeTopPx + marginPx,
                        (screenHeightPx - safeBottomPx - marginPx - (260 * density).toInt())
                            .coerceAtLeast(safeTopPx + marginPx),
                    )
                return FloatingCardPlacement(
                    x = x,
                    y = preferredY,
                    width = cardWidth,
                    maxHeight = min(availableHeight, (440 * density).toInt()),
                    placedOnOppositeFoldPane = true,
                )
            }

            // 选区跨中线（例如折叠屏居中展示竖屏聊天截图）：评估选区左右外侧是否足够容纳卡片，绝不切穿原文
            val rightSpace = screenWidthPx - marginPx - (targetRect.right + gapPx)
            val leftSpace = (targetRect.left - gapPx) - marginPx
            if (rightSpace >= minSideCardW || leftSpace >= minSideCardW) {
                val useRight = rightSpace >= leftSpace
                val availW = if (useRight) rightSpace else leftSpace
                val cardWidth = availW.coerceIn(minSideCardW, maxSideCardW)
                val x = if (useRight) {
                    (targetRect.right + gapPx).coerceAtMost((screenWidthPx - marginPx - cardWidth).coerceAtLeast(marginPx))
                } else {
                    (targetRect.left - gapPx - cardWidth).coerceAtLeast(marginPx)
                }
                val availableHeight = (screenHeightPx - safeTopPx - safeBottomPx - marginPx * 2)
                    .coerceAtLeast((220 * density).toInt())
                val preferredY = (targetRect.top - (16 * density).toInt())
                    .coerceIn(
                        safeTopPx + marginPx,
                        (screenHeightPx - safeBottomPx - marginPx - (260 * density).toInt())
                            .coerceAtLeast(safeTopPx + marginPx),
                    )
                return FloatingCardPlacement(
                    x = x,
                    y = preferredY,
                    width = cardWidth,
                    maxHeight = min(availableHeight, (440 * density).toInt()),
                    placedOnOppositeFoldPane = false,
                )
            }
        }

        val cardWidth = (screenWidthPx - marginPx * 2).coerceIn(minSideCardW, (430 * density).toInt())
        val x = (targetRect.centerX - cardWidth / 2)
            .coerceIn(marginPx, (screenWidthPx - marginPx - cardWidth).coerceAtLeast(marginPx))
        val estimatedCardH = (220 * density).toInt()
        val spaceBelow = screenHeightPx - safeBottomPx - marginPx - (targetRect.bottom + gapPx)
        val spaceAbove = targetRect.top - gapPx - (safeTopPx + marginPx)

        val y = when {
            spaceBelow >= estimatedCardH -> targetRect.bottom + gapPx
            spaceAbove >= estimatedCardH -> (targetRect.top - gapPx - estimatedCardH).coerceAtLeast(safeTopPx + marginPx)
            spaceBelow >= spaceAbove -> (targetRect.bottom + gapPx)
                .coerceAtMost((screenHeightPx - safeBottomPx - marginPx - (140 * density).toInt()).coerceAtLeast(safeTopPx + marginPx))
            else -> safeTopPx + marginPx
        }
        val maxHeight = (screenHeightPx - safeBottomPx - marginPx - y)
            .coerceIn((160 * density).toInt(), (380 * density).toInt())

        return FloatingCardPlacement(
            x = x,
            y = y,
            width = cardWidth,
            maxHeight = maxHeight,
            placedOnOppositeFoldPane = false,
        )
    }
}

data class BilingualSentencePair(
    val source: String,
    val translation: String,
)

/**
 * 学习模式逐句双语对齐器：
 * 将日文原文与中文译文按句末标点与换行拆句，并智能对齐为 1-to-1 句对，
 * 兼容本地离线翻译与 AI 流式输出（含流式未结束中间态）。
 */
object BilingualSentenceAligner {

    fun align(sourceText: String, translatedText: String): List<BilingualSentencePair> {
        val srcClean = sourceText.trim()
        val dstClean = translatedText.trim()
        if (srcClean.isEmpty() || dstClean.isEmpty()) return emptyList()

        val srcList = splitSentences(srcClean)
        val dstList = splitSentences(dstClean)
        if (srcList.size <= 1 || dstList.size <= 1) {
            return listOf(BilingualSentencePair(srcClean, dstClean))
        }
        if (srcList.size == dstList.size) {
            return srcList.indices.map { i -> BilingualSentencePair(srcList[i], dstList[i]) }
        }

        // 句数略有差异时按比例归并到较短侧，保持自然对应且不丢字
        return if (srcList.size > dstList.size) {
            groupToTargetCount(srcList, dstList.size).mapIndexed { idx, mergedSrc ->
                BilingualSentencePair(mergedSrc, dstList[idx])
            }
        } else {
            groupToTargetCount(dstList, srcList.size).mapIndexed { idx, mergedDst ->
                BilingualSentencePair(srcList[idx], mergedDst)
            }
        }
    }

    internal fun splitSentences(text: String): List<String> {
        val out = mutableListOf<String>()
        val buf = StringBuilder()

        fun flush() {
            val s = buf.toString().trim()
            if (s.isNotEmpty()) out += s
            buf.clear()
        }

        for (i in text.indices) {
            val ch = text[i]
            if (ch == '\n' || ch == '\r') {
                flush()
                continue
            }
            buf.append(ch)
            val isTerminator = ch == '。' || ch == '！' || ch == '？' || ch == '!' || ch == '?'
            val nextIsCloser = i + 1 < text.length && text[i + 1] in setOf('」', '』', '）', ')', '"', '”', '’')
            if (isTerminator && !nextIsCloser) {
                flush()
            }
        }
        flush()
        return out
    }

    private fun groupToTargetCount(items: List<String>, targetCount: Int): List<String> {
        if (targetCount <= 1) return listOf(items.joinToString(" "))
        val result = mutableListOf<String>()
        for (i in 0 until targetCount) {
            val start = (i * items.size) / targetCount
            val end = ((i + 1) * items.size) / targetCount
            result += items.subList(start, end.coerceAtLeast(start + 1)).joinToString("")
        }
        return result
    }
}

data class FuriganaEntry(
    val surface: String,
    val reading: String,
)

/**
 * 假名注音行解析器：将「读音：置き配(おきばい) · 在宅(ざいたく)」拆解为可点读词片列表。
 */
object FuriganaChipParser {

    private val ENTRY_REGEX = Regex("""([^\s()（）·・、,/]+)\s*[（(]([^()（）]+)[)）]""")

    fun parse(furiganaLine: String?): List<FuriganaEntry> {
        val cleaned = furiganaLine
            ?.trim()
            ?.removePrefix("读音：")
            ?.removePrefix("读音:")
            ?.trim()
            .orEmpty()
        if (cleaned.isEmpty()) return emptyList()

        return ENTRY_REGEX.findAll(cleaned)
            .mapNotNull { m ->
                val surface = m.groupValues[1].trim()
                val reading = m.groupValues[2].trim()
                if (surface.isEmpty() || reading.isEmpty()) null else FuriganaEntry(surface, reading)
            }
            .distinctBy { it.surface }
            .take(6)
            .toList()
    }
}

/**
 * 全屏双语对照的文本块优选器（StrictLanguageGate 2.0）：
 * 1. 严格语种门控：目标为中文时跳过中文 UI 文本与技术标识（机器名/域名/路径/版本号/代码词/纯计数），
 *    彻底杜绝中文界面与 *.local、#48、148,798行 等被误送去翻译；
 * 2. 折叠屏分栏过滤：开启 mainPaneOnly 且为展开宽屏时，自动跳过左侧窄导航栏区域；
 * 3. 容器去重与双通道融合：丢弃包裹多个已选子块的巨型父容器，无障碍直读与端侧 OCR 互补。
 */
object FullScreenBlockSelector {

    private val PURE_NOISE_REGEX = Regex("""^[\d\s:：.,/%+\-—~•·|()（）\[\]<>#5G4GLTEWiFiAMPM]+$""", RegexOption.IGNORE_CASE)
    private val TECH_TOKEN_REGEX = Regex(
        """^(?:https?://\S+|[\w.-]+\.(?:local|com|net|org|io|dev|app|jp|cn|kt|kts|ts|tsx|js|json|xml|md|py|sh|apk)|v?\d+(?:\.\d+){1,3}|#\d+|@[\w.-]+|[a-z0-9]+(?:[-_/][a-z0-9]+)+)$""",
        RegexOption.IGNORE_CASE,
    )
    private val ZH_TIME_COUNT_REGEX = Regex(
        """^(?:[\d,.\s]+(?:行|条|个|次|天|小时|分钟|秒|MB|GB|KB|%|前|内|项|页|字)|(?:刚刚|今天|昨天|最近\s*\d+\s*天|已使用\s*\d+%?|运行中|未读|全部|搜索|新对话|定时任务|每日笔记|切换侧边栏|归档会话))$""",
        RegexOption.IGNORE_CASE,
    )
    private val ENGLISH_WORD_REGEX = Regex("""[A-Za-z]{2,}""")
    private val SHORT_JA_KANJI_WHITELIST = setOf(
        "未配達", "不在票", "再配達", "置き配", "完全予約制", "営業時間", "定休日", "税込", "税抜",
        "免税", "受付終了", "満席", "禁煙", "会計", "領収書", "診察券", "処方箋", "振込", "契約書",
        "解約", "更新料", "礼金", "敷金", "管理費", "共益費", "緊急連絡先", "到着予定", "発送済",
    )

    fun selectTranslatableBlocks(
        accessibilityBlocks: List<ScreenTextNode>,
        ocrBlocks: List<ScreenTextNode>,
        screenBounds: ScreenRect,
        safeTopPx: Int,
        safeBottomPx: Int,
        targetLanguage: String,
        maxBlocks: Int = 24,
        mainPaneOnly: Boolean = false,
    ): List<ScreenTextNode> {
        val cleanA11y = filterBlocks(accessibilityBlocks, screenBounds, safeTopPx, safeBottomPx, targetLanguage, mainPaneOnly)
        val cleanOcr = filterBlocks(ocrBlocks, screenBounds, safeTopPx, safeBottomPx, targetLanguage, mainPaneOnly)

        val a11yScore = cleanA11y.sumOf { it.text.length }
        val ocrScore = cleanOcr.sumOf { it.text.length }

        val (primary, secondary) = when {
            cleanOcr.isNotEmpty() && (cleanA11y.size <= 2 || ocrScore > a11yScore * 1.35) -> cleanOcr to cleanA11y
            cleanA11y.isNotEmpty() -> cleanA11y to cleanOcr
            else -> cleanOcr to emptyList()
        }

        val fused = mutableListOf<ScreenTextNode>()
        fused.addAll(primary)
        for (candidate in secondary) {
            val overlapped = fused.any { existing ->
                val ratio = rectOverlapRatio(existing.rect, candidate.rect)
                ratio >= 0.30 || (ratio >= 0.15 && (existing.text.contains(candidate.text) || candidate.text.contains(existing.text)))
            }
            if (!overlapped) {
                fused += candidate
            }
        }

        // 去掉包裹其他小块的巨型复合容器，防止列表容器整坨盖住子项
        val nonContainer = fused.filterNot { node ->
            fused.count { other ->
                other !== node &&
                    other.rect.area < node.rect.area * 0.7 &&
                    rectOverlapRatio(node.rect, other.rect) > 0.72
            } >= 2
        }

        return nonContainer
            .sortedWith(compareBy<ScreenTextNode> { it.rect.top / 28 }.thenBy { it.rect.left })
            .take(maxBlocks)
    }

    private fun rectOverlapRatio(a: ScreenRect, b: ScreenRect): Double {
        val inter = a.intersectWith(b) ?: return 0.0
        val minArea = min(a.area, b.area).coerceAtLeast(1L)
        return inter.area.toDouble() / minArea.toDouble()
    }

    internal fun isLikelyTranslatable(text: String, targetLanguage: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 2) return false
        if (PURE_NOISE_REGEX.matches(trimmed)) return false
        if (TECH_TOKEN_REGEX.matches(trimmed)) return false
        if (ZH_TIME_COUNT_REGEX.matches(trimmed)) return false

        var kanaCount = 0
        var hangulCount = 0
        var cjkCount = 0
        var latinCount = 0
        for (ch in trimmed) {
            when (ch.code) {
                in 0x3040..0x30FF, in 0x31F0..0x31FF -> kanaCount++
                in 0xAC00..0xD7AF -> hangulCount++
                in 0x4E00..0x9FFF, in 0x3400..0x4DBF -> cjkCount++
                in 'A'.code..'Z'.code, in 'a'.code..'z'.code -> latinCount++
            }
        }
        val meaningfulTotal = kanaCount + hangulCount + cjkCount + latinCount
        if (meaningfulTotal == 0) return false

        // 屏蔽纯小写技术标识符/单英文词/域名片段（如 yorozuya / worktree / MBP-64G.local）
        if (kanaCount == 0 && hangulCount == 0 && cjkCount == 0) {
            val words = ENGLISH_WORD_REGEX.findAll(trimmed).map { it.value }.toList()
            if (words.size <= 1 && (trimmed.contains('.') || trimmed.contains('-') || trimmed.contains('_') || trimmed.length <= 12)) {
                return false
            }
            if (trimmed.contains(".local", ignoreCase = true) || trimmed.contains("://")) {
                return false
            }
        }

        if (targetLanguage == "zh-Hans" || targetLanguage == "zh-Hant") {
            // 含假名或韩文 -> 必然是外文，放行
            if (kanaCount >= 1 || hangulCount >= 1) return true
            // 常见纯汉字日语高频词（未配達 / 完全予約制 等）-> 放行
            if (SHORT_JA_KANJI_WHITELIST.any { trimmed.contains(it) }) return true

            val cjkRatio = cjkCount.toDouble() / meaningfulTotal.toDouble()
            val englishWords = ENGLISH_WORD_REGEX.findAll(trimmed).count()

            // 中文占比 >= 35% 且不含真正英文自然句（< 4 个英文词）-> 判定为中文/中英混排 UI，跳过不翻！
            if (cjkCount >= 1 && cjkRatio >= 0.35 && englishWords < 4) {
                return false
            }
            // 纯汉字且不在日语高频词表中，大概率是中文界面按钮/标题/列表项，跳过
            if (cjkCount >= 2 && latinCount == 0) {
                return false
            }
        } else if (targetLanguage == "en") {
            if (kanaCount == 0 && hangulCount == 0 && cjkCount == 0 && latinCount >= 4) {
                return false
            }
        } else if (targetLanguage == "ja") {
            if (kanaCount >= 2 && latinCount < 4) {
                return false
            }
        }

        return true
    }

    private fun filterBlocks(
        blocks: List<ScreenTextNode>,
        screenBounds: ScreenRect,
        safeTopPx: Int,
        safeBottomPx: Int,
        targetLanguage: String,
        mainPaneOnly: Boolean,
    ): List<ScreenTextNode> {
        val minY = screenBounds.top + safeTopPx
        val maxY = screenBounds.bottom - safeBottomPx
        val isWidePane = screenBounds.width >= 1500 && screenBounds.width.toFloat() / screenBounds.height.coerceAtLeast(1) >= 0.62f
        val leftSidebarCutoffX = if (mainPaneOnly && isWidePane) {
            (screenBounds.width * 0.34f).roundToInt()
        } else {
            -1
        }
        return blocks.filter { node ->
            node.rect.bottom > minY + 8 &&
                node.rect.top < maxY - 8 &&
                (leftSidebarCutoffX < 0 || node.rect.right > leftSidebarCutoffX) &&
                isLikelyTranslatable(node.text, targetLanguage)
        }
    }
}

/**
 * 线程安全轻量 LRU 翻译缓存，重复按钮/常用短语 0ms 秒出，避免重复消耗 Token。
 */
class TranslationLruCache(private val maxEntries: Int = 256) {
    private val map = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean {
            return size > maxEntries
        }
    }

    @Synchronized
    fun get(sourceText: String, targetLang: String, furigana: Boolean): String? {
        return map[cacheKey(sourceText, targetLang, furigana)]
    }

    @Synchronized
    fun put(sourceText: String, targetLang: String, furigana: Boolean, translated: String) {
        if (translated.isBlank()) return
        map[cacheKey(sourceText, targetLang, furigana)] = translated
    }

    @Synchronized
    fun clear() {
        map.clear()
    }

    @Synchronized
    fun size(): Int = map.size

    private fun cacheKey(sourceText: String, targetLang: String, furigana: Boolean): String {
        return "$targetLang|$furigana|${sourceText.trim()}"
    }
}

/**
 * 极轻量图像块差分检测器（供投影模式固定字幕区防抖监听使用）。
 */
object FrameDiffDetector {

    /**
     * 对一组灰度采样值（如 32x16 = 512 像素）计算 64 位均值哈希，耗时 < 0.2ms。
     */
    fun computeAverageHash64(lumaSamples: IntArray): Long {
        if (lumaSamples.isEmpty()) return 0L
        var sum = 0L
        val count = min(lumaSamples.size, 64)
        for (i in 0 until count) {
            sum += lumaSamples[i] and 0xFF
        }
        val avg = sum / count
        var hash = 0L
        for (i in 0 until count) {
            if ((lumaSamples[i] and 0xFF) >= avg) {
                hash = hash or (1L shl i)
            }
        }
        return hash
    }

    fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    fun hasMeaningfulChange(prevHash: Long, nextHash: Long, thresholdBits: Int = 6): Boolean {
        return hammingDistance(prevHash, nextHash) >= thresholdBits
    }

    /**
     * 像素均值绝对差（用于纯色底字幕变化判断，补足均值哈希对小字变化的敏感度）。
     */
    fun meanAbsDiff(a: IntArray, b: IntArray): Double {
        val len = min(a.size, b.size)
        if (len == 0) return 0.0
        var total = 0L
        for (i in 0 until len) {
            total += abs((a[i] and 0xFF) - (b[i] and 0xFF))
        }
        return total.toDouble() / len.toDouble()
    }
}

/**
 * 面向屏幕取字的轻量日/中/英混合分词器（按文字脚本边界拆分，零额外词典体积）。
 */
object JapaneseTokenSplitter {

    private enum class Script { KANJI, HIRAGANA, KATAKANA, LATIN_NUM, OTHER }

    fun tokenize(text: String, maxTokens: Int = 64): List<String> {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return emptyList()

        val result = mutableListOf<String>()
        val buf = StringBuilder()
        var lastScript: Script? = null

        fun flush() {
            val token = buf.toString().trim()
            if (token.isNotEmpty()) {
                result += token
            }
            buf.clear()
        }

        for (ch in cleaned) {
            if (ch.isWhitespace()) {
                flush()
                lastScript = null
                continue
            }
            val script = classify(ch)
            if (script == Script.OTHER) {
                flush()
                lastScript = null
                continue
            }
            val shouldSplit = lastScript != null &&
                lastScript != script &&
                !(lastScript == Script.KANJI && script == Script.HIRAGANA && buf.length <= 4)
            if (shouldSplit) {
                flush()
            }
            buf.append(ch)
            lastScript = script
            if (buf.length >= 12) {
                flush()
                lastScript = null
            }
        }
        flush()
        return result.take(maxTokens)
    }

    private fun classify(ch: Char): Script = when (ch.code) {
        in 0x4E00..0x9FFF, in 0x3400..0x4DBF -> Script.KANJI
        in 0x3040..0x309F -> Script.HIRAGANA
        in 0x30A0..0x30FF, 0x30FC -> Script.KATAKANA
        in '0'.code..'9'.code, in 'A'.code..'Z'.code, in 'a'.code..'z'.code,
        '¥'.code, '.'.code, ','.code, '-'.code, '%'.code, '/'.code -> Script.LATIN_NUM
        else -> Script.OTHER
    }
}
