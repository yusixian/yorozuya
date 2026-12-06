package dev.yorozuya.app.tools.lens

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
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

    override fun snapshotTextNodes(selfPackageName: String): List<ScreenTextNode> {
        val collected = ArrayList<ScreenTextNode>(64)
        val visitedRoots = ArrayList<AccessibilityNodeInfo>()

        runCatching {
            val allWindows = windows
            if (!allWindows.isNullOrEmpty()) {
                for (win in allWindows) {
                    val root = win.root ?: continue
                    val pkg = root.packageName?.toString().orEmpty()
                    if (pkg == selfPackageName || ScreenLensPreferencesRepository.isSensitivePackage(pkg)) {
                        continue
                    }
                    visitedRoots += root
                }
            }
        }

        if (visitedRoots.isEmpty()) {
            rootInActiveWindow?.let { root ->
                val pkg = root.packageName?.toString().orEmpty()
                if (pkg != selfPackageName && !ScreenLensPreferencesRepository.isSensitivePackage(pkg)) {
                    visitedRoots += root
                }
            }
        }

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
        private const val MAX_TRAVERSAL_DEPTH = 20
        private const val MAX_VISITED_NODES = 320
        private const val MAX_COLLECTED_NODES = 140
        private const val MAX_TRAVERSAL_MS = 100L
    }
}
