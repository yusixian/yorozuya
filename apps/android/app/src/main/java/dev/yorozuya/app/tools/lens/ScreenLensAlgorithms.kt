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
 * 全屏双语对照的文本块优选器：
 * 1. 自动剔除顶部状态栏、底部手势栏、纯数字/时间/电量/信号噪声与已为目标语言的文本；
 * 2. 融合无障碍节点与端侧 OCR 聚类段落：当页面主要是图片/截图/游戏（无障碍内容稀疏）时自动以 OCR 段落为主，
 *    确保「全屏双语」在微信/飞书看图、漫画、游戏与原生网页全场景都真正可用。
 */
object FullScreenBlockSelector {

    private val PURE_NOISE_REGEX = Regex("""^[\d\s:：.,/%+\-—~•·|()（）\[\]<>5G4GLTEWiFiAMPM]+$""", RegexOption.IGNORE_CASE)

    fun selectTranslatableBlocks(
        accessibilityBlocks: List<ScreenTextNode>,
        ocrBlocks: List<ScreenTextNode>,
        screenBounds: ScreenRect,
        safeTopPx: Int,
        safeBottomPx: Int,
        targetLanguage: String,
        maxBlocks: Int = 28,
    ): List<ScreenTextNode> {
        val cleanA11y = filterBlocks(accessibilityBlocks, screenBounds, safeTopPx, safeBottomPx, targetLanguage)
        val cleanOcr = filterBlocks(ocrBlocks, screenBounds, safeTopPx, safeBottomPx, targetLanguage)

        val a11yScore = cleanA11y.sumOf { it.text.length }
        val ocrScore = cleanOcr.sumOf { it.text.length }

        // 空间融合：无障碍控件直读与 OCR 段落不再互斥二选一，而是以信息更全的一侧为主、用另一侧补齐未覆盖区域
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
                ratio >= 0.35 || (ratio >= 0.18 && (existing.text.contains(candidate.text) || candidate.text.contains(existing.text)))
            }
            if (!overlapped) {
                fused += candidate
            }
        }

        return fused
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
        val hasLetterOrCjk = trimmed.any { ch ->
            ch.isLetter() || ch.code in 0x3040..0x30FF || ch.code in 0x4E00..0x9FFF || ch.code in 0xAC00..0xD7AF
        }
        if (!hasLetterOrCjk) return false

        // 目标是简体中文时，如果整段不含任何假名/英文/韩文且只有常见中文标点与简体字，则跳过免浪费翻译
        if (targetLanguage == "zh-Hans") {
            val hasKana = trimmed.any { it.code in 0x3040..0x30FF }
            val hasLatinWord = Regex("[A-Za-z]{2,}").containsMatchIn(trimmed)
            val hasHangul = trimmed.any { it.code in 0xAC00..0xD7AF }
            val hasKanji = trimmed.any { it.code in 0x4E00..0x9FFF }
            // 纯汉字短词（如「未配達」「完全予約制」）仍可能是日文，保留；仅对超长纯中文且无假名时跳过
            if (!hasKana && !hasLatinWord && !hasHangul && hasKanji && trimmed.length >= 18) {
                // 日文长句几乎必然带平/片假名，无假名超长纯汉字段大概率是中文界面/中文说明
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
    ): List<ScreenTextNode> {
        val minY = screenBounds.top + safeTopPx
        val maxY = screenBounds.bottom - safeBottomPx
        return blocks.filter { node ->
            node.rect.bottom > minY + 8 &&
                node.rect.top < maxY - 8 &&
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
