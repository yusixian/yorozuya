package dev.yorozuya.app.tools.lens

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/**
 * 屏幕翻译主力无障碍服务：
 * 1. 仅在用户主动拖出悬浮球或触发功能时按需扫描可见窗口节点树（平时零轮询耗电）。
 * 2. Android 11+ 免弹窗单帧 takeScreenshot()，内置 380ms 限频节流与 HardwareBuffer 安全释放。
 * 3. 监听滚动与切页事件，通知全屏双语译自动收起防鬼影，并在敏感金融/密码应用自动暂隐耳标。
 */
class ScreenLensAccessibilityService : AccessibilityService(), AccessibilityCaptureBridge {

    private val screenshotMutex = Mutex()
    private val screenshotExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "yorozuya-a11y-shot").apply { isDaemon = true }
    }
    private var lastScreenshotAtMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        ScreenLensRuntime.accessibilityBridge = this
        ScreenLensRuntime.setAccessibilityConnected(true)
        ScreenLensRuntime.refreshPermissions(this)
        // 版本升级或系统重连无障碍服务时，自动恢复此前已开启的悬浮球，无需用户手动重开
        FloatingLensController.restoreIfNeeded(this, allowForegroundService = false)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val pkg = event.packageName?.toString()
                if (!pkg.isNullOrBlank() && pkg != packageName) {
                    ScreenLensRuntime.onScrollOrWindowChanged?.invoke()
                }
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val pkg = event.packageName?.toString()
                if (!pkg.isNullOrBlank() && pkg != packageName) {
                    ScreenLensRuntime.updateActivePackage(pkg)
                    val isSensitive = ScreenLensPreferencesRepository.isSensitivePackage(pkg)
                    ScreenLensRuntime.onSensitivePackageStateChanged?.invoke(isSensitive)
                    ScreenLensRuntime.onScrollOrWindowChanged?.invoke()
                }
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (ScreenLensRuntime.accessibilityBridge === this) {
            ScreenLensRuntime.accessibilityBridge = null
        }
        ScreenLensRuntime.setAccessibilityConnected(false)
        runCatching { screenshotExecutor.shutdownNow() }
        super.onDestroy()
    }

    override fun getOverlayHostContext(): Context = this

    private fun resolveViewportBounds(): Rect {
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        return if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Rect(wm.maximumWindowMetrics.bounds)
        } else {
            val dm = resources.displayMetrics
            Rect(0, 0, dm.widthPixels.coerceAtLeast(360), dm.heightPixels.coerceAtLeast(640))
        }
    }

    private fun rectContainsWithMargin(rect: Rect, x: Int, y: Int, marginPx: Int): Boolean {
        return x >= rect.left - marginPx &&
            x <= rect.right + marginPx &&
            y >= rect.top - marginPx &&
            y <= rect.bottom + marginPx
    }

    /**
     * 按屏幕 Z 轴层级（layer 从高到低）收集目标窗口根节点：
     * - 过滤输入法、无障碍浮层、分屏分隔条、自身应用与敏感隐私应用；
     * - 指定坐标 (pointX, pointY) 时优先剔除不含该点的窗口，避免底层或状态栏误抢命中；
     * - 全屏扫描（preferApplicationFirst = true）时把应用窗口排在系统栏之前，避免状态栏吃掉遍历预算。
     */
    private fun collectOrderedWindowRoots(
        selfPackageName: String,
        pointX: Int? = null,
        pointY: Int? = null,
        tolerancePx: Int = 0,
        preferApplicationFirst: Boolean = false,
    ): List<AccessibilityNodeInfo> {
        val candidates = ArrayList<Triple<Int, Int, AccessibilityNodeInfo>>()
        val winBounds = Rect()

        runCatching {
            val allWindows = windows
            if (!allWindows.isNullOrEmpty()) {
                for (win in allWindows) {
                    val type = win.type
                    if (type != AccessibilityWindowInfo.TYPE_APPLICATION &&
                        type != AccessibilityWindowInfo.TYPE_SYSTEM
                    ) {
                        continue
                    }
                    if (pointX != null && pointY != null) {
                        win.getBoundsInScreen(winBounds)
                        if (!winBounds.isEmpty && !rectContainsWithMargin(winBounds, pointX, pointY, tolerancePx)) {
                            continue
                        }
                    }
                    val root = win.root ?: continue
                    val pkg = root.packageName?.toString().orEmpty()
                    if (pkg == selfPackageName || ScreenLensPreferencesRepository.isSensitivePackage(pkg)) {
                        continue
                    }
                    val typePriority = if (preferApplicationFirst) {
                        if (type == AccessibilityWindowInfo.TYPE_APPLICATION) 0 else 1
                    } else {
                        0
                    }
                    candidates += Triple(typePriority, win.layer, root)
                }
            }
        }

        if (candidates.isNotEmpty()) {
            return candidates
                .sortedWith(
                    compareBy<Triple<Int, Int, AccessibilityNodeInfo>> { it.first }
                        .thenByDescending { it.second },
                )
                .map { it.third }
        }

        val fallback = rootInActiveWindow ?: return emptyList()
        val pkg = fallback.packageName?.toString().orEmpty()
        if (pkg == selfPackageName || ScreenLensPreferencesRepository.isSensitivePackage(pkg)) {
            return emptyList()
        }
        return listOf(fallback)
    }

    override fun snapshotTextNodes(selfPackageName: String): List<ScreenTextNode> {
        val collected = ArrayList<ScreenTextNode>(64)
        val visitedRoots = collectOrderedWindowRoots(
            selfPackageName = selfPackageName,
            preferApplicationFirst = true,
        )

        val viewport = resolveViewportBounds()
        val rect = Rect()
        val budget = TraversalBudget(
            deadlineUptimeMs = SystemClock.uptimeMillis() + MAX_TRAVERSAL_MS,
            maxVisited = MAX_VISITED_NODES,
            maxCollected = MAX_COLLECTED_NODES,
        )
        for (root in visitedRoots) {
            if (budget.exhausted(collected.size)) break
            traverseNode(
                node = root,
                depth = 0,
                selfPackageName = selfPackageName,
                viewport = viewport,
                tempRect = rect,
                budget = budget,
                out = collected,
            )
        }
        return collected
    }

    override fun hitTestTextNodeAt(
        x: Int,
        y: Int,
        selfPackageName: String,
        tolerancePx: Int,
    ): ScreenTextNode? {
        val viewport = resolveViewportBounds()
        val screenBounds = ScreenRect(viewport.left, viewport.top, viewport.right, viewport.bottom)
        val clampedTolerance = tolerancePx.coerceAtLeast(0)
        // 子树剪枝留略宽于命中容差的边界，防止自定义容器（如聊天气泡）微偏移裁掉子节点
        val pruningMargin = clampedTolerance.coerceAtLeast(18)

        val orderedRoots = collectOrderedWindowRoots(
            selfPackageName = selfPackageName,
            pointX = x,
            pointY = y,
            tolerancePx = pruningMargin,
            preferApplicationFirst = false,
        )
        if (orderedRoots.isEmpty()) return null

        val rect = Rect()
        val deadlineUptimeMs = SystemClock.uptimeMillis() + MAX_HIT_TEST_MS
        for (root in orderedRoots) {
            if (SystemClock.uptimeMillis() >= deadlineUptimeMs) break
            val candidates = ArrayList<ScreenTextNode>(16)
            val budget = TraversalBudget(
                deadlineUptimeMs = deadlineUptimeMs,
                maxVisited = MAX_HIT_TEST_VISITED,
                maxCollected = MAX_HIT_TEST_COLLECTED,
            )
            traversePointNode(
                node = root,
                depth = 0,
                x = x,
                y = y,
                pruningMargin = pruningMargin,
                hitMargin = clampedTolerance,
                selfPackageName = selfPackageName,
                viewport = viewport,
                tempRect = rect,
                budget = budget,
                out = candidates,
            )
            val hit = NodeHitResolver.pickBestPointHit(
                candidates = candidates,
                x = x,
                y = y,
                screenBounds = screenBounds,
                selfPackageName = selfPackageName,
                tolerancePx = clampedTolerance,
            )
            // 最上层命中窗口一旦找到目标节点即返回，避免穿透弹窗/悬浮窗误读底层页面
            if (hit != null) return hit
        }
        return null
    }

    override fun fillFocusedInputText(selfPackageName: String, text: String): Boolean {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return false
        return runCatching {
            val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (focused != null && canWriteToEditableNode(focused, selfPackageName)) {
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, cleaned)
                }
                if (focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    return@runCatching true
                }
            }
            val orderedRoots = collectOrderedWindowRoots(
                selfPackageName = selfPackageName,
                preferApplicationFirst = true,
            )
            for (root in orderedRoots) {
                val candidate = findFirstEditableNode(root, selfPackageName, depth = 0)
                if (candidate != null) {
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, cleaned)
                    }
                    if (candidate.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                        return@runCatching true
                    }
                }
            }
            false
        }.getOrDefault(false)
    }

    private fun canWriteToEditableNode(node: AccessibilityNodeInfo, selfPackageName: String): Boolean {
        val pkg = node.packageName?.toString().orEmpty()
        if (pkg == selfPackageName || ScreenLensPreferencesRepository.isSensitivePackage(pkg)) return false
        return node.isEditable && !node.isPassword && node.isVisibleToUser && node.isEnabled
    }

    private fun findFirstEditableNode(
        node: AccessibilityNodeInfo,
        selfPackageName: String,
        depth: Int,
    ): AccessibilityNodeInfo? {
        if (depth > 14) return null
        if (canWriteToEditableNode(node, selfPackageName)) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val hit = findFirstEditableNode(child, selfPackageName, depth + 1)
            if (hit != null) return hit
        }
        return null
    }

    private class TraversalBudget(
        val deadlineUptimeMs: Long,
        val maxVisited: Int,
        val maxCollected: Int,
        var visited: Int = 0,
    ) {
        fun exhausted(collectedSize: Int): Boolean {
            if (visited >= maxVisited || collectedSize >= maxCollected) return true
            // 每 16 个节点检查一次时间预算，避免高频调用系统时钟
            if ((visited and 0xF) == 0 && SystemClock.uptimeMillis() >= deadlineUptimeMs) return true
            return false
        }
    }

    /**
     * 按坐标 (x, y) 剪枝的垂直钻取遍历：
     * - 任何边界框不包含 (x, y) 的容器直接整枝跳过，大幅减少遍历节点数；
     * - 子节点逆序遍历（childCount - 1 downTo 0），确保后绘制的上层兄弟优先进入候选；
     * - 因此可将最大深度放宽至 48 层，直达微信聊天气泡与深层 WebView 文本节点。
     */
    private fun traversePointNode(
        node: AccessibilityNodeInfo,
        depth: Int,
        x: Int,
        y: Int,
        pruningMargin: Int,
        hitMargin: Int,
        selfPackageName: String,
        viewport: Rect,
        tempRect: Rect,
        budget: TraversalBudget,
        out: MutableList<ScreenTextNode>,
    ) {
        if (depth > MAX_HIT_TEST_DEPTH || budget.exhausted(out.size)) return
        budget.visited++

        if (!node.isVisibleToUser) return

        val pkg = node.packageName?.toString().orEmpty()
        if (pkg == selfPackageName || ScreenLensPreferencesRepository.isSensitivePackage(pkg)) return

        node.getBoundsInScreen(tempRect)
        val hasBounds = !tempRect.isEmpty
        if (hasBounds) {
            if (!Rect.intersects(tempRect, viewport)) return
            if (!rectContainsWithMargin(tempRect, x, y, pruningMargin)) return
        } else if (depth >= 2 && node.childCount == 0) {
            return
        }

        if (hasBounds && !node.isPassword && rectContainsWithMargin(tempRect, x, y, hitMargin)) {
            val rawText = node.text?.toString()?.trim().orEmpty()
                .ifEmpty { node.contentDescription?.toString()?.trim().orEmpty() }
            if (rawText.isNotEmpty()) {
                val left = tempRect.left.coerceIn(viewport.left, viewport.right)
                val top = tempRect.top.coerceIn(viewport.top, viewport.bottom)
                val right = tempRect.right.coerceIn(viewport.left, viewport.right)
                val bottom = tempRect.bottom.coerceIn(viewport.top, viewport.bottom)
                if (right > left && bottom > top) {
                    out += ScreenTextNode(
                        rect = ScreenRect(
                            left = left,
                            top = top,
                            right = right,
                            bottom = bottom,
                        ),
                        text = rawText,
                        isPassword = false,
                        isEditable = node.isEditable,
                        depth = depth,
                        packageName = pkg,
                    )
                }
            }
        }

        val childCount = node.childCount
        for (i in childCount - 1 downTo 0) {
            if (budget.exhausted(out.size)) break
            val child = node.getChild(i) ?: continue
            traversePointNode(
                node = child,
                depth = depth + 1,
                x = x,
                y = y,
                pruningMargin = pruningMargin,
                hitMargin = hitMargin,
                selfPackageName = selfPackageName,
                viewport = viewport,
                tempRect = tempRect,
                budget = budget,
                out = out,
            )
        }
    }

    private fun traverseNode(
        node: AccessibilityNodeInfo,
        depth: Int,
        selfPackageName: String,
        viewport: Rect,
        tempRect: Rect,
        budget: TraversalBudget,
        out: MutableList<ScreenTextNode>,
    ) {
        if (depth > MAX_TRAVERSAL_DEPTH || budget.exhausted(out.size)) return
        budget.visited++

        if (!node.isVisibleToUser) return

        // 视窗剪枝：节点矩形完全落在屏幕视窗外时直接跳过整棵子树（大幅规避 Chrome 多屏 DOM 遍历卡顿）
        node.getBoundsInScreen(tempRect)
        if (tempRect.isEmpty || !Rect.intersects(tempRect, viewport)) return

        val pkg = node.packageName?.toString().orEmpty()
        if (pkg == selfPackageName) return

        val isPassword = node.isPassword
        if (!isPassword) {
            val rawText = node.text?.toString()?.trim().orEmpty()
                .ifEmpty { node.contentDescription?.toString()?.trim().orEmpty() }
            if (rawText.isNotEmpty()) {
                val left = tempRect.left.coerceIn(viewport.left, viewport.right)
                val top = tempRect.top.coerceIn(viewport.top, viewport.bottom)
                val right = tempRect.right.coerceIn(viewport.left, viewport.right)
                val bottom = tempRect.bottom.coerceIn(viewport.top, viewport.bottom)
                if (right > left && bottom > top) {
                    out += ScreenTextNode(
                        rect = ScreenRect(
                            left = left,
                            top = top,
                            right = right,
                            bottom = bottom,
                        ),
                        text = rawText,
                        isPassword = false,
                        isEditable = node.isEditable,
                        depth = depth,
                        packageName = pkg,
                    )
                }
            }
        }

        val childCount = node.childCount
        for (i in 0 until childCount) {
            if (budget.exhausted(out.size)) break
            val child = node.getChild(i) ?: continue
            traverseNode(child, depth + 1, selfPackageName, viewport, tempRect, budget, out)
        }
    }

    override suspend fun takeScreenshotSafe(): Result<Bitmap> = screenshotMutex.withLock {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return@withLock Result.failure(
                UnsupportedOperationException("Android 10 及以下请开启「屏幕共享」模式进行截图识别"),
            )
        }

        val elapsed = System.currentTimeMillis() - lastScreenshotAtMs
        if (elapsed in 0 until MIN_SCREENSHOT_INTERVAL_MS) {
            delay(MIN_SCREENSHOT_INTERVAL_MS - elapsed)
        }
        lastScreenshotAtMs = System.currentTimeMillis()

        suspendCancellableCoroutine { cont ->
            try {
                // 使用后台单线程 Executor 执行硬件帧拷贝，绝不在 UI 主线程同步拷贝 20MB+ 显存
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    screenshotExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val buffer = screenshot.hardwareBuffer
                            try {
                                val hwBitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                                if (hwBitmap == null) {
                                    if (cont.isActive) {
                                        cont.resume(Result.failure(IllegalStateException("无法解析屏幕帧缓存")))
                                    }
                                    return
                                }
                                val swBitmap = try {
                                    hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                } finally {
                                    hwBitmap.recycle()
                                }
                                if (cont.isActive) {
                                    if (swBitmap != null) {
                                        cont.resume(Result.success(swBitmap))
                                    } else {
                                        cont.resume(Result.failure(IllegalStateException("屏幕帧拷贝失败")))
                                    }
                                }
                            } catch (e: Throwable) {
                                if (cont.isActive) {
                                    cont.resume(Result.failure(e))
                                }
                            } finally {
                                runCatching { buffer.close() }
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            val msg = when (errorCode) {
                                ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "截屏过于频繁，请稍后再试"
                                ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY -> "当前显示屏幕不可截取"
                                ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "无障碍截屏权限未就绪，请重开无障碍服务"
                                else -> "当前页面可能禁止截屏（错误码 $errorCode）"
                            }
                            if (cont.isActive) {
                                cont.resume(Result.failure(IllegalStateException(msg)))
                            }
                        }
                    },
                )
            } catch (e: Throwable) {
                if (cont.isActive) {
                    cont.resume(Result.failure(e))
                }
            }
        }
    }

    companion object {
        // Android 系统限制约 333ms，留安全余量 380ms
        private const val MIN_SCREENSHOT_INTERVAL_MS = 380L
        private const val MAX_TRAVERSAL_DEPTH = 30
        private const val MAX_VISITED_NODES = 420
        private const val MAX_COLLECTED_NODES = 160
        private const val MAX_TRAVERSAL_MS = 100L

        // 单点坐标钻取：按 (x, y) 剪枝后通常只访问 30~80 个节点，可安全下探到 48 层（覆盖微信气泡与深层 WebView）
        private const val MAX_HIT_TEST_DEPTH = 48
        private const val MAX_HIT_TEST_VISITED = 280
        private const val MAX_HIT_TEST_COLLECTED = 48
        private const val MAX_HIT_TEST_MS = 45L
    }
}
