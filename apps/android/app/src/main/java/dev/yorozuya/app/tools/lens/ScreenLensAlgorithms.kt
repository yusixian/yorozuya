package dev.yorozuya.app.tools.lens

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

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
 * 无障碍文本节点空间命中与全屏段落去重排序器。
 */
object NodeHitResolver {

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
    ): ScreenTextNode? {
        val screenArea = screenBounds.area.coerceAtLeast(1L)
        val valid = nodes.mapNotNull { node ->
            val trimmed = node.text.trim()
            if (trimmed.isEmpty() || node.isPassword) return@mapNotNull null
            if (!selfPackageName.isNullOrBlank() && node.packageName == selfPackageName) return@mapNotNull null
            val clipped = node.rect.intersectWith(screenBounds) ?: return@mapNotNull null
            if (clipped.width < 12 || clipped.height < 12) return@mapNotNull null
            if (clipped.area.toDouble() / screenArea.toDouble() > 0.82) return@mapNotNull null
            node.copy(rect = clipped, text = trimmed)
        }

        val containing = valid.filter { it.rect.contains(x, y) }
        if (containing.isEmpty()) return null

        val sorted = containing.sortedWith(
            compareBy<ScreenTextNode> { it.rect.area }
                .thenByDescending { it.depth },
        )
        val best = sorted.first()
        if (best.text.length <= 2) {
            val expanded = sorted.firstOrNull { candidate ->
                candidate !== best &&
                    candidate.text.length > best.text.length &&
                    candidate.rect.area <= screenArea / 2
            }
            if (expanded != null) return expanded
        }
        return best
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

data class FloatingCardPlacement(
    val x: Int,
    val y: Int,
    val width: Int,
    val maxHeight: Int,
    val placedOnOppositeFoldPane: Boolean = false,
)

/**
 * 译文浮卡智能定位器：
 * - 折叠屏展开宽屏（widthDp >= 560）且开启避中缝时，自动停靠在命中目标的对侧半屏，零遮挡对照。
 * - 外屏/竖屏时，目标在上半屏则置底，下半屏则置顶，并严格钳位在安全区内。
 */
object FloatingPositionCalculator {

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
        val screenWidthDp = screenWidthPx / density.coerceAtLeast(1f)
        val isFoldExpanded = avoidFoldHinge && screenWidthDp >= 560f

        if (isFoldExpanded) {
            val splitX = hingeCenterXPx ?: (screenWidthPx / 2)
            val targetOnLeft = targetRect.centerX < splitX
            val paneLeft = if (targetOnLeft) splitX + marginPx else marginPx
            val paneRight = if (targetOnLeft) screenWidthPx - marginPx else splitX - marginPx
            val cardWidth = (paneRight - paneLeft).coerceIn((240 * density).toInt(), (360 * density).toInt())
            val x = if (targetOnLeft) paneLeft else (paneRight - cardWidth).coerceAtLeast(marginPx)
            val availableHeight = (screenHeightPx - safeTopPx - safeBottomPx - marginPx * 2).coerceAtLeast((220 * density).toInt())
            val preferredY = (targetRect.top - (24 * density).toInt())
                .coerceIn(safeTopPx + marginPx, (screenHeightPx - safeBottomPx - marginPx - (260 * density).toInt()).coerceAtLeast(safeTopPx + marginPx))
            return FloatingCardPlacement(
                x = x,
                y = preferredY,
                width = cardWidth,
                maxHeight = min(availableHeight, (440 * density).toInt()),
                placedOnOppositeFoldPane = true,
            )
        }

        val cardWidth = (screenWidthPx - marginPx * 2).coerceIn((240 * density).toInt(), (420 * density).toInt())
        val x = ((screenWidthPx - cardWidth) / 2).coerceAtLeast(marginPx)
        val estimatedCardH = (220 * density).toInt()
        val spaceBelow = screenHeightPx - safeBottomPx - marginPx - (targetRect.bottom + gapPx)
        val spaceAbove = targetRect.top - gapPx - (safeTopPx + marginPx)

        val y = when {
            spaceBelow >= estimatedCardH -> targetRect.bottom + gapPx
            spaceAbove >= estimatedCardH -> (targetRect.top - gapPx - estimatedCardH).coerceAtLeast(safeTopPx + marginPx)
            spaceBelow >= spaceAbove -> (targetRect.bottom + gapPx).coerceAtMost((screenHeightPx - safeBottomPx - marginPx - (140 * density).toInt()).coerceAtLeast(safeTopPx + marginPx))
            else -> safeTopPx + marginPx
        }
        val maxHeight = (screenHeightPx - safeBottomPx - marginPx - y)
            .coerceIn((160 * density).toInt(), (360 * density).toInt())

        return FloatingCardPlacement(
            x = x,
            y = y,
            width = cardWidth,
            maxHeight = maxHeight,
            placedOnOppositeFoldPane = false,
        )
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
