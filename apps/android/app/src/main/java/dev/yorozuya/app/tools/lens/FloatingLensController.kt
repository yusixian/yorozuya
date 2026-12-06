package dev.yorozuya.app.tools.lens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import com.google.mlkit.nl.translate.TranslateLanguage
import dev.yorozuya.app.MainActivity
import dev.yorozuya.app.YorozuyaApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class OverlayMode {
    NONE,
    DRAGGING,
    RADIAL_MENU,
    RESULT_CARD,
    FROZEN_CROP,
    FULL_SCREEN_OVERLAY,
    WORD_PICKER,
    QUICK_SETTINGS,
}

/**
 * 双宿主屏幕翻译悬浮控制器（自迭代打磨版）：
 * - 修复轮盘双耳标鬼影：打开轮盘/框选/快捷设置时自动隐藏原耳标，轮盘中心精确对齐耳标实时像素中心。
 * - 修复钉住锁死底层 App：钉住译卡时实时将浮层窗口收窄为 WRAP_CONTENT + FLAG_NOT_TOUCH_MODAL，底层完全可滑可打字。
 * - 修复全屏双语拦截滑动：全屏双语层设为 FLAG_NOT_TOUCHABLE 触摸穿透，点边缘高亮「×」耳标或一滑即收起。
 * - 支持左右贴边切换、半隐时长/透明度/字号/触感开关、离线翻译包原地下载与本地优先秒译。
 */
@SuppressLint("StaticFieldLeak")
object FloatingLensController {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var hostContext: Context? = null
    private var windowManager: WindowManager? = null
    private var overlayWindowType: Int = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    private var dockView: ComposeView? = null
    private var dockLifecycle: OverlayLifecycleOwner? = null
    private var dockParams: WindowManager.LayoutParams? = null

    private var stageView: View? = null
    private var stageLifecycle: OverlayLifecycleOwner? = null
    private var stageParams: WindowManager.LayoutParams? = null

    private var latestConfig: ScreenLensConfig = ScreenLensConfig()
    private var configCollectJob: Job? = null
    private var idleHideJob: Job? = null
    private var activeTranslationJob: Job? = null

    private var tts: TextToSpeech? = null
    private var activeFrozenBitmap: Bitmap? = null
    private var activeCroppedBitmap: Bitmap? = null
    private var cachedNodesSnapshot: List<ScreenTextNode> = emptyList()

    // Compose 响应式状态
    private val configState = mutableStateOf(ScreenLensConfig())
    private val offlinePackState = mutableStateOf(OfflinePackStatus())
    private val cacheCountState = mutableIntStateOf(0)

    private val semiHiddenState = mutableStateOf(false)
    private val projectionActiveState = mutableStateOf(false)
    private val overlayModeState = mutableStateOf(OverlayMode.NONE)
    private val radialAnchorCenterYPx = mutableFloatStateOf(400f)

    private val dragPointerX = mutableFloatStateOf(0f)
    private val dragPointerY = mutableFloatStateOf(0f)
    private val dragSnappedNode = mutableStateOf<ScreenTextNode?>(null)
    private val dragInStashZone = mutableStateOf(false)

    private val resultUiState = mutableStateOf<FloatingResultUiState?>(null)
    private val fullScreenBlocks = mutableStateListOf<FullScreenTranslatedBlock>()
    private val wordPickerText = mutableStateOf("")

    fun show(context: Context) {
        val appCtx = context.applicationContext
        ScreenLensRuntime.refreshPermissions(appCtx)
        val runtime = ScreenLensRuntime.state.value
        if (!runtime.canShowFloating) {
            Toast.makeText(appCtx, "请先开启「无障碍服务」或「悬浮窗」权限", Toast.LENGTH_SHORT).show()
            return
        }

        val a11yHost = ScreenLensRuntime.accessibilityBridge?.getOverlayHostContext()
        if (a11yHost != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
            attachInternal(a11yHost, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
        } else if (Settings.canDrawOverlays(appCtx)) {
            ScreenLensOverlayService.startShow(appCtx)
        } else {
            Toast.makeText(appCtx, "请先授予「悬浮窗」权限", Toast.LENGTH_SHORT).show()
        }
    }

    internal fun attachFromService(serviceContext: Context) {
        if (!Settings.canDrawOverlays(serviceContext)) return
        attachInternal(serviceContext, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
    }

    internal fun detachIfHostedBy(serviceContext: Context) {
        if (hostContext === serviceContext) {
            detachAllWindows()
            ScreenLensRuntime.setFloatingVisibility(visible = false, stashed = false)
        }
    }

    fun stashToNotification(context: Context) {
        mainHandler.post {
            dismissStage()
            removeDockWindow()
            ScreenLensRuntime.setFloatingVisibility(visible = false, stashed = true)
        }
    }

    fun hide(context: Context, keepNotification: Boolean = false) {
        mainHandler.post {
            detachAllWindows()
            ScreenLensRuntime.setFloatingVisibility(visible = false, stashed = keepNotification)
            if (!keepNotification) {
                runCatching { ScreenLensOverlayService.stop(context.applicationContext) }
            }
        }
    }

    private fun attachInternal(context: Context, windowType: Int) {
        mainHandler.post {
            if (dockView != null && hostContext === context && overlayWindowType == windowType) {
                dockView?.visibility = View.VISIBLE
                ScreenLensRuntime.setFloatingVisibility(visible = true, stashed = false)
                scheduleIdleSemiHide()
                return@post
            }

            detachAllWindows()
            hostContext = context
            overlayWindowType = windowType
            windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

            val container = (context.applicationContext as YorozuyaApplication).container
            configCollectJob?.cancel()
            configCollectJob = scope.launch {
                latestConfig = container.screenLensPreferences.configFlow.first()
                configState.value = latestConfig
                cacheCountState.intValue = container.screenTranslationEngine.cacheSize()
                createDockWindow(context)
                ScreenLensRuntime.setFloatingVisibility(visible = true, stashed = false)
                scheduleIdleSemiHide()

                launch { container.localTranslateEngine.refreshDownloadedModels() }
                launch {
                    container.localTranslateEngine.packStatus.collect { status ->
                        offlinePackState.value = status
                    }
                }
                launch {
                    container.screenLensPreferences.configFlow.collect { cfg ->
                        val sideChanged = cfg.dockOnRight != latestConfig.dockOnRight
                        latestConfig = cfg
                        configState.value = cfg
                        if (!cfg.edgeAutoHide) semiHiddenState.value = false
                        if (sideChanged) applyDockSideToWindow(cfg.dockOnRight)
                    }
                }
                launch {
                    ScreenLensRuntime.state.collect { rt ->
                        projectionActiveState.value = rt.projectionActive
                    }
                }
            }

            ScreenLensRuntime.onScrollOrWindowChanged = {
                mainHandler.post {
                    if (overlayModeState.value == OverlayMode.FULL_SCREEN_OVERLAY) {
                        dismissStage()
                    }
                }
            }
            ScreenLensRuntime.onSensitivePackageStateChanged = { isSensitive ->
                mainHandler.post {
                    if (latestConfig.hideOnSensitiveApps) {
                        dockView?.visibility = if (isSensitive) View.GONE else View.VISIBLE
                        if (isSensitive) dismissStage()
                    }
                }
            }
        }
    }

    private fun applyDockSideToWindow(dockOnRight: Boolean) {
        val wm = windowManager ?: return
        val view = dockView ?: return
        val params = dockParams ?: return
        params.gravity = Gravity.TOP or if (dockOnRight) Gravity.END else Gravity.START
        params.x = 0
        runCatching { wm.updateViewLayout(view, params) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createDockWindow(context: Context) {
        val wm = windowManager ?: return
        val (screenW, screenH) = getScreenSizePx(context)
        val isExpanded = isFoldExpanded(context, screenW)
        val yFraction = if (isExpanded) latestConfig.dockYFractionInner else latestConfig.dockYFractionOuter

        val lifecycle = OverlayLifecycleOwner().apply { onCreateAndResume() }
        val view = ComposeView(context).apply {
            lifecycle.attachTo(this)
            applyEdgeGestureExclusion()
            setContent {
                val cfg = configState.value
                EdgeDockHandleView(
                    dockOnRight = cfg.dockOnRight,
                    semiHidden = semiHiddenState.value,
                    projectionActive = projectionActiveState.value,
                    fullOverlayActive = overlayModeState.value == OverlayMode.FULL_SCREEN_OVERLAY,
                    opacityAlpha = cfg.dockOpacity.alpha,
                )
            }
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or if (latestConfig.dockOnRight) Gravity.END else Gravity.START
            x = 0
            y = (screenH * yFraction).toInt().coerceIn(dpToPx(context, 72), screenH - dpToPx(context, 120))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        val pullOutThresholdPx = dpToPx(context, 36)
        var downRawX = 0f
        var downRawY = 0f
        var startWinY = 0
        var isDraggingLens = false
        var isAdjustingDockY = false
        var longPressFired = false
        var lastTapAtMs = 0L
        var pendingSingleTapRunnable: Runnable? = null
        var longPressRunnable: Runnable? = null
        var lastSnappedText: String? = null

        view.setOnTouchListener { v, event ->
            val (curW, curH) = getScreenSizePx(context)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelIdleSemiHide()
                    semiHiddenState.value = false
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startWinY = params.y
                    isDraggingLens = false
                    isAdjustingDockY = false
                    longPressFired = false
                    lastSnappedText = null

                    if (overlayModeState.value == OverlayMode.FULL_SCREEN_OVERLAY) {
                        // 全屏双语态下点击耳标直接收起
                        return@setOnTouchListener true
                    }

                    longPressRunnable?.let { mainHandler.removeCallbacks(it) }
                    longPressRunnable = Runnable {
                        if (!isDraggingLens && !isAdjustingDockY) {
                            longPressFired = true
                            if (latestConfig.hapticFeedback) LensHaptics.confirm(v)
                            dispatchQuickAction(latestConfig.longPressAction)
                        }
                    }
                    mainHandler.postDelayed(longPressRunnable!!, 320L)
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (overlayModeState.value == OverlayMode.FULL_SCREEN_OVERLAY) return@setOnTouchListener true
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (longPressFired) return@setOnTouchListener true

                    if (!isDraggingLens && !isAdjustingDockY) {
                        val pulledInward = if (latestConfig.dockOnRight) -dx else dx
                        if (pulledInward > pullOutThresholdPx) {
                            longPressRunnable?.let { mainHandler.removeCallbacks(it) }
                            isDraggingLens = true
                            cachedNodesSnapshot = ScreenLensRuntime.snapshotAccessibilityNodes(context.packageName)
                            if (latestConfig.hapticFeedback) LensHaptics.tickSnap(v)
                            enterDragMode(event.rawX, event.rawY, curW, curH)
                        } else if (abs(dy) > touchSlop * 1.4f && abs(dy) > abs(dx)) {
                            longPressRunnable?.let { mainHandler.removeCallbacks(it) }
                            isAdjustingDockY = true
                        }
                    }

                    if (isAdjustingDockY) {
                        params.y = (startWinY + dy.toInt()).coerceIn(dpToPx(context, 60), curH - dpToPx(context, 120))
                        runCatching { wm.updateViewLayout(v, params) }
                    } else if (isDraggingLens) {
                        dragPointerX.floatValue = event.rawX
                        dragPointerY.floatValue = event.rawY
                        val stash = event.rawY > curH - dpToPx(context, 118)
                        dragInStashZone.value = stash
                        if (!stash) {
                            val hit = NodeHitResolver.resolveHit(
                                nodes = cachedNodesSnapshot,
                                x = event.rawX.toInt(),
                                y = event.rawY.toInt(),
                                screenBounds = ScreenRect(0, 0, curW, curH),
                                selfPackageName = context.packageName,
                            )
                            dragSnappedNode.value = hit
                            if (hit?.text != lastSnappedText) {
                                lastSnappedText = hit?.text
                                if (hit != null && latestConfig.hapticFeedback) LensHaptics.tickSnap(v)
                            }
                        } else {
                            dragSnappedNode.value = null
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    longPressRunnable?.let { mainHandler.removeCallbacks(it) }

                    if (overlayModeState.value == OverlayMode.FULL_SCREEN_OVERLAY) {
                        dismissStage()
                        scheduleIdleSemiHide()
                        return@setOnTouchListener true
                    }

                    if (longPressFired) {
                        scheduleIdleSemiHide()
                        return@setOnTouchListener true
                    }

                    when {
                        isAdjustingDockY -> {
                            val newFraction = (params.y.toFloat() / curH.coerceAtLeast(1)).coerceIn(0.10f, 0.88f)
                            val expandedNow = isFoldExpanded(context, curW)
                            val container = (context.applicationContext as YorozuyaApplication).container
                            scope.launch {
                                container.screenLensPreferences.update { cfg ->
                                    if (expandedNow) cfg.copy(dockYFractionInner = newFraction)
                                    else cfg.copy(dockYFractionOuter = newFraction)
                                }
                            }
                            scheduleIdleSemiHide()
                        }

                        isDraggingLens -> {
                            val stash = dragInStashZone.value
                            val hit = dragSnappedNode.value
                            val dropX = event.rawX.toInt()
                            val dropY = event.rawY.toInt()
                            dismissStage()
                            if (stash) {
                                ScreenLensOverlayService.startStash(context.applicationContext)
                            } else if (hit != null) {
                                translateNodeHit(hit)
                            } else {
                                captureRegionAndTranslate(dropX, dropY)
                            }
                            scheduleIdleSemiHide()
                        }

                        else -> {
                            val now = System.currentTimeMillis()
                            if (now - lastTapAtMs < 240L) {
                                pendingSingleTapRunnable?.let { mainHandler.removeCallbacks(it) }
                                lastTapAtMs = 0L
                                if (latestConfig.hapticFeedback) LensHaptics.confirm(v)
                                dispatchQuickAction(latestConfig.doubleTapAction)
                            } else {
                                lastTapAtMs = now
                                pendingSingleTapRunnable = Runnable {
                                    if (latestConfig.hapticFeedback) LensHaptics.tickSnap(v)
                                    dispatchQuickAction(latestConfig.tapAction)
                                }
                                mainHandler.postDelayed(pendingSingleTapRunnable!!, 240L)
                            }
                            scheduleIdleSemiHide()
                        }
                    }
                    true
                }

                else -> false
            }
        }

        dockView = view
        dockLifecycle = lifecycle
        dockParams = params
        runCatching { wm.addView(view, params) }
    }

    private fun enterDragMode(x: Float, y: Float, screenW: Int, screenH: Int) {
        dragPointerX.floatValue = x
        dragPointerY.floatValue = y
        dragInStashZone.value = false
        dragSnappedNode.value = NodeHitResolver.resolveHit(
            nodes = cachedNodesSnapshot,
            x = x.toInt(),
            y = y.toInt(),
            screenBounds = ScreenRect(0, 0, screenW, screenH),
            selfPackageName = hostContext?.packageName,
        )
        mountStageWindow(
            mode = OverlayMode.DRAGGING,
            touchable = false,
            hideDockWhileStageOpen = false,
        )
    }

    private fun dispatchQuickAction(action: LensQuickAction) {
        when (action) {
            LensQuickAction.RADIAL_MENU -> openRadialMenu()
            LensQuickAction.FULL_SCREEN_TRANSLATE -> startFullScreenBilingual()
            LensQuickAction.FREEZE_CROP -> startFrozenCropMode()
            LensQuickAction.WORD_PICKER -> startScreenWordPicker()
            LensQuickAction.QUICK_SETTINGS -> openQuickSettings()
        }
    }

    private fun openRadialMenu() {
        val ctx = hostContext ?: return
        val dockH = dockView?.height?.takeIf { it > 0 } ?: dpToPx(ctx, 46)
        val curY = dockParams?.y ?: dpToPx(ctx, 320)
        // 精确同步原耳标像素中心，避免轮盘展开时错位
        radialAnchorCenterYPx.floatValue = (curY + dockH / 2f)
        mountStageWindow(
            mode = OverlayMode.RADIAL_MENU,
            touchable = true,
            hideDockWhileStageOpen = true,
        )
    }

    private fun openQuickSettings() {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        cacheCountState.intValue = container.screenTranslationEngine.cacheSize()
        scope.launch { container.localTranslateEngine.refreshDownloadedModels() }
        mountStageWindow(
            mode = OverlayMode.QUICK_SETTINGS,
            touchable = true,
            hideDockWhileStageOpen = true,
        )
    }

    private fun translateNodeHit(hit: ScreenTextNode) {
        val ctx = hostContext ?: return
        val placement = computeCardPlacement(ctx, hit.rect)
        recycleCroppedBitmap()
        showResultCardAndTranslate(
            sourcePrefix = "文本直读",
            sourceText = hit.text,
            placement = placement,
            croppedBitmap = null,
        )
    }

    private fun captureRegionAndTranslate(dropX: Int, dropY: Int) {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        val (screenW, screenH) = getScreenSizePx(ctx)
        val halfW = dpToPx(ctx, 130)
        val halfH = dpToPx(ctx, 84)
        val roi = ScreenRect(
            left = (dropX - halfW).coerceIn(0, screenW - 40),
            top = (dropY - halfH).coerceIn(0, screenH - 40),
            right = (dropX + halfW).coerceIn(40, screenW),
            bottom = (dropY + halfH).coerceIn(40, screenH),
        )

        activeTranslationJob?.cancel()
        activeTranslationJob = scope.launch {
            val frameRes = captureFrameCleanly()
            if (frameRes.isFailure) {
                Toast.makeText(ctx, frameRes.exceptionOrNull()?.message ?: "截屏失败", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val fullBmp = frameRes.getOrThrow().bitmap
            val cropped = cropBitmapSafely(fullBmp, roi, screenW, screenH)
            if (!fullBmp.isRecycled) fullBmp.recycle()

            val placement = computeCardPlacement(ctx, roi)
            val ocr = container.localOcrEngine.recognize(cropped).getOrNull()
            val recognized = ocr?.fullText.orEmpty()
            if (recognized.isNotBlank()) {
                showResultCardAndTranslate(
                    sourcePrefix = "图片识字",
                    sourceText = recognized,
                    placement = placement,
                    croppedBitmap = cropped,
                )
            } else if (latestConfig.translationMode == LensTranslationMode.LOCAL_ONLY ||
                latestConfig.translationMode == LensTranslationMode.LOCAL_OCR_ONLY
            ) {
                setCroppedBitmap(cropped)
                resultUiState.value = buildResultState(
                    sourceLabel = "离线识别",
                    sourceText = "",
                    translatedText = "选区内未识别到可提取文字（可切换多模态「精读」尝试）",
                    loading = false,
                    canDeepReadImage = true,
                    placement = placement,
                )
                mountStageWindow(OverlayMode.RESULT_CARD, touchable = true, hideDockWhileStageOpen = false)
            } else {
                startDeepReadCard(cropped, ocrHint = null, placement = placement)
            }
        }
    }

    private fun startFrozenCropMode() {
        val ctx = hostContext ?: return
        scope.launch {
            val frameRes = captureFrameCleanly()
            if (frameRes.isFailure) {
                Toast.makeText(ctx, frameRes.exceptionOrNull()?.message ?: "无法截取当前屏幕", Toast.LENGTH_SHORT).show()
                return@launch
            }
            recycleFrozenBitmap()
            activeFrozenBitmap = frameRes.getOrThrow().bitmap
            mountStageWindow(
                mode = OverlayMode.FROZEN_CROP,
                touchable = true,
                hideDockWhileStageOpen = true,
            )
        }
    }

    private fun startFullScreenBilingual() {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        val (screenW, screenH) = getScreenSizePx(ctx)
        val nodes = ScreenLensRuntime.snapshotAccessibilityNodes(ctx.packageName)
        val blocks = NodeHitResolver.collectVisibleBlocks(
            nodes = nodes,
            screenBounds = ScreenRect(0, 0, screenW, screenH),
            selfPackageName = ctx.packageName,
            maxBlocks = 8,
        )

        if (blocks.isEmpty()) {
            startFrozenCropMode()
            return
        }

        fullScreenBlocks.clear()
        blocks.forEach { fullScreenBlocks += FullScreenTranslatedBlock(node = it, translated = "", loading = true) }
        // 全屏双语层完全穿透触摸，让底层 App 可正常滚动并在滚动时自动收起！
        mountStageWindow(
            mode = OverlayMode.FULL_SCREEN_OVERLAY,
            touchable = false,
            hideDockWhileStageOpen = false,
        )

        activeTranslationJob?.cancel()
        val cfgNoFurigana = latestConfig.copy(showFuriganaHint = false)
        activeTranslationJob = scope.launch {
            blocks.mapIndexed { idx, node ->
                async {
                    val res = container.screenTranslationEngine.translateWithConfig(
                        sourceText = node.text,
                        config = cfgNoFurigana,
                    ) { delta, _, _ ->
                        mainHandler.post {
                            if (idx < fullScreenBlocks.size) {
                                fullScreenBlocks[idx] = fullScreenBlocks[idx].copy(translated = delta)
                            }
                        }
                    }
                    mainHandler.post {
                        if (idx < fullScreenBlocks.size) {
                            val finalText = res.getOrNull()?.translation
                                ?: res.exceptionOrNull()?.message
                                ?: "翻译失败"
                            fullScreenBlocks[idx] = fullScreenBlocks[idx].copy(
                                translated = finalText,
                                loading = false,
                            )
                        }
                    }
                }
            }.awaitAll()
            cacheCountState.intValue = container.screenTranslationEngine.cacheSize()
        }
    }

    private fun startScreenWordPicker() {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        val (screenW, screenH) = getScreenSizePx(ctx)
        val nodes = ScreenLensRuntime.snapshotAccessibilityNodes(ctx.packageName)
        val blocks = NodeHitResolver.collectVisibleBlocks(
            nodes = nodes,
            screenBounds = ScreenRect(0, 0, screenW, screenH),
            selfPackageName = ctx.packageName,
            maxBlocks = 12,
        )
        if (blocks.isNotEmpty()) {
            wordPickerText.value = blocks.joinToString(" ") { it.text }
            mountStageWindow(OverlayMode.WORD_PICKER, touchable = true, hideDockWhileStageOpen = true)
            return
        }

        scope.launch {
            val frameRes = captureFrameCleanly()
            if (frameRes.isFailure) {
                Toast.makeText(ctx, frameRes.exceptionOrNull()?.message ?: "无法提取画面文字", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val bmp = frameRes.getOrThrow().bitmap
            val ocr = container.localOcrEngine.recognize(bmp).getOrNull()
            if (!bmp.isRecycled) bmp.recycle()
            val text = ocr?.fullText.orEmpty()
            if (text.isBlank()) {
                Toast.makeText(ctx, "当前画面未识别到文字", Toast.LENGTH_SHORT).show()
            } else {
                wordPickerText.value = text
                mountStageWindow(OverlayMode.WORD_PICKER, touchable = true, hideDockWhileStageOpen = true)
            }
        }
    }

    private fun showResultCardAndTranslate(
        sourcePrefix: String,
        sourceText: String,
        placement: FloatingCardPlacement,
        croppedBitmap: Bitmap?,
    ) {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        setCroppedBitmap(croppedBitmap)

        resultUiState.value = buildResultState(
            sourceLabel = "$sourcePrefix · ${latestConfig.translationMode.shortLabel}",
            sourceText = sourceText,
            translatedText = "",
            loading = true,
            canDeepReadImage = croppedBitmap != null,
            placement = placement,
        )
        mountStageWindow(OverlayMode.RESULT_CARD, touchable = true, hideDockWhileStageOpen = false)

        activeTranslationJob?.cancel()
        activeTranslationJob = scope.launch {
            val res = container.screenTranslationEngine.translateWithConfig(
                sourceText = sourceText,
                config = latestConfig,
            ) { delta, furigana, engineTag ->
                mainHandler.post {
                    resultUiState.value = resultUiState.value?.copy(
                        sourceLabel = "$sourcePrefix · $engineTag",
                        translatedText = delta,
                        furiganaLine = furigana,
                    )
                }
            }
            cacheCountState.intValue = container.screenTranslationEngine.cacheSize()
            resultUiState.value = resultUiState.value?.copy(
                sourceLabel = res.getOrNull()?.let { "$sourcePrefix · ${it.engineTag}" }
                    ?: resultUiState.value?.sourceLabel.orEmpty(),
                translatedText = res.getOrNull()?.translation ?: resultUiState.value?.translatedText.orEmpty(),
                furiganaLine = res.getOrNull()?.furiganaLine ?: resultUiState.value?.furiganaLine,
                loading = false,
                error = res.exceptionOrNull()?.message,
            )
        }
    }

    private fun startDeepReadCard(
        croppedBitmap: Bitmap,
        ocrHint: String?,
        placement: FloatingCardPlacement,
    ) {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        setCroppedBitmap(croppedBitmap)

        resultUiState.value = buildResultState(
            sourceLabel = "选区精读 · 多模态",
            sourceText = ocrHint.orEmpty(),
            translatedText = "",
            loading = true,
            canDeepReadImage = false,
            placement = placement,
        )
        mountStageWindow(OverlayMode.RESULT_CARD, touchable = true, hideDockWhileStageOpen = false)

        activeTranslationJob?.cancel()
        activeTranslationJob = scope.launch {
            val res = container.screenTranslationEngine.deepReadImageStream(
                bitmap = croppedBitmap,
                ocrHint = ocrHint,
                providerIdOverride = latestConfig.providerIdOverride,
            ) { delta ->
                mainHandler.post {
                    resultUiState.value = resultUiState.value?.copy(translatedText = delta)
                }
            }
            resultUiState.value = resultUiState.value?.copy(
                translatedText = res.getOrNull() ?: resultUiState.value?.translatedText.orEmpty(),
                loading = false,
                error = res.exceptionOrNull()?.message,
            )
        }
    }

    private fun buildResultState(
        sourceLabel: String,
        sourceText: String,
        translatedText: String,
        loading: Boolean,
        canDeepReadImage: Boolean,
        placement: FloatingCardPlacement,
    ): FloatingResultUiState = FloatingResultUiState(
        sourceLabel = sourceLabel,
        sourceText = sourceText,
        translatedText = translatedText,
        loading = loading,
        canDeepReadImage = canDeepReadImage,
        placement = placement,
        fontSizeSp = latestConfig.resultFontSize.sp,
        cardBgAlpha = latestConfig.cardOpacity.alpha,
        defaultExpandOriginal = latestConfig.expandOriginalByDefault,
    )

    private suspend fun captureFrameCleanly(): Result<CapturedFrame> {
        return ScreenLensRuntime.captureScreenFrame(
            preference = latestConfig.capturePreference,
            beforeCaptureHideOverlay = {
                withContext(Dispatchers.Main.immediate) {
                    dockView?.alpha = 0f
                    stageView?.alpha = 0f
                }
                awaitNextFrame()
                delay(16L)
            },
            afterCaptureRestoreOverlay = {
                withContext(Dispatchers.Main.immediate) {
                    dockView?.alpha = 1f
                    stageView?.alpha = 1f
                }
            },
        )
    }

    /**
     * 切换译文浮卡「真钉住」窗口形态：
     * - pinned = true：窗口缩到仅包住译卡（WRAP_CONTENT + FLAG_NOT_TOUCH_MODAL），底层 App 完全可正常点滑；
     * - pinned = false：恢复全屏外框，点卡片外空白一键收起。
     */
    private fun applyPinnedWindowMode(pinned: Boolean, placement: FloatingCardPlacement) {
        val wm = windowManager ?: return
        val view = stageView ?: return
        val params = stageParams ?: return

        if (pinned) {
            params.width = placement.width
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
            params.x = placement.x
            params.y = placement.y
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        } else {
            params.width = WindowManager.LayoutParams.MATCH_PARENT
            params.height = WindowManager.LayoutParams.MATCH_PARENT
            params.x = 0
            params.y = 0
            params.flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        }
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun movePinnedWindowBy(dx: Float, dy: Float) {
        val ctx = hostContext ?: return
        val wm = windowManager ?: return
        val view = stageView ?: return
        val params = stageParams ?: return
        val (sw, sh) = getScreenSizePx(ctx)
        params.x = (params.x + dx.roundToInt()).coerceIn(0, (sw - params.width).coerceAtLeast(0))
        params.y = (params.y + dy.roundToInt()).coerceIn(dpToPx(ctx, 28), (sh - dpToPx(ctx, 140)).coerceAtLeast(60))
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun mountStageWindow(
        mode: OverlayMode,
        touchable: Boolean,
        hideDockWhileStageOpen: Boolean,
    ) {
        val ctx = hostContext ?: return
        val wm = windowManager ?: return
        overlayModeState.value = mode

        // 彻底根治双耳标重叠 Bug：进入轮盘/框选/取字/快捷设置时隐藏原耳标
        dockView?.visibility = if (hideDockWhileStageOpen) View.GONE else View.VISIBLE

        // 模态浮层（轮盘/框选/取字/快捷设置/未钉住译卡）允许接管系统返回手势以收起自身，避免误退底层 App；
        // 拖拽高亮与全屏穿透双语层保持 FLAG_NOT_FOCUSABLE。
        val focusable = mode in setOf(
            OverlayMode.RADIAL_MENU,
            OverlayMode.FROZEN_CROP,
            OverlayMode.WORD_PICKER,
            OverlayMode.QUICK_SETTINGS,
            OverlayMode.RESULT_CARD,
        )
        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!focusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE

        val existing = stageView
        val existingParams = stageParams
        if (existing != null && existingParams != null) {
            existingParams.width = WindowManager.LayoutParams.MATCH_PARENT
            existingParams.height = WindowManager.LayoutParams.MATCH_PARENT
            existingParams.x = 0
            existingParams.y = 0
            existingParams.flags = flags
            runCatching { wm.updateViewLayout(existing, existingParams) }
            return
        }

        val lifecycle = OverlayLifecycleOwner().apply { onCreateAndResume() }
        val composeView = ComposeView(ctx).apply {
            setContent {
                when (overlayModeState.value) {
                    OverlayMode.NONE -> Unit

                    OverlayMode.DRAGGING -> DragHighlightOverlay(
                        pointerX = dragPointerX.floatValue,
                        pointerY = dragPointerY.floatValue,
                        snappedNode = dragSnappedNode.value,
                        inStashZone = dragInStashZone.value,
                    )

                    OverlayMode.RADIAL_MENU -> RadialArcMenuOverlay(
                        dockOnRight = configState.value.dockOnRight,
                        anchorCenterYPx = radialAnchorCenterYPx.floatValue,
                        projectionActive = projectionActiveState.value,
                        modeShortLabel = configState.value.translationMode.shortLabel,
                        onSelectCrop = {
                            dismissStage()
                            startFrozenCropMode()
                        },
                        onSelectFullScreen = {
                            dismissStage()
                            startFullScreenBilingual()
                        },
                        onSelectWordPicker = {
                            dismissStage()
                            startScreenWordPicker()
                        },
                        onToggleProjection = {
                            dismissStage()
                            if (projectionActiveState.value) {
                                ScreenProjectionService.stop(ctx.applicationContext)
                            } else {
                                ScreenCaptureProxyActivity.launch(ctx.applicationContext)
                            }
                        },
                        onOpenQuickSettings = {
                            openQuickSettings()
                        },
                        onDismiss = { dismissStage() },
                    )

                    OverlayMode.QUICK_SETTINGS -> {
                        val container = (ctx.applicationContext as YorozuyaApplication).container
                        QuickSettingsOverlay(
                            config = configState.value,
                            packStatus = offlinePackState.value,
                            cacheCount = cacheCountState.intValue,
                            onUpdateConfig = { transform ->
                                scope.launch { container.screenLensPreferences.update(transform) }
                            },
                            onDownloadOfflinePacks = {
                                scope.launch {
                                    Toast.makeText(ctx, "开始后台下载日/中离线翻译包...", Toast.LENGTH_SHORT).show()
                                    val r1 = container.localTranslateEngine.ensureLanguagePack(TranslateLanguage.JAPANESE)
                                    val r2 = container.localTranslateEngine.ensureLanguagePack(TranslateLanguage.CHINESE)
                                    val msg = if (r1.isSuccess && r2.isSuccess) {
                                        "日/中离线翻译包已下载完成"
                                    } else {
                                        "离线包下载失败：${r1.exceptionOrNull()?.message ?: r2.exceptionOrNull()?.message}"
                                    }
                                    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            onClearCache = {
                                container.screenTranslationEngine.clearCache()
                                cacheCountState.intValue = 0
                                Toast.makeText(ctx, "已清空本地翻译缓存", Toast.LENGTH_SHORT).show()
                            },
                            onOpenFullHub = {
                                dismissStage()
                                val intent = Intent(ctx, MainActivity::class.java).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                    putExtra(ScreenLensTileService.EXTRA_OPEN_SCREEN_LENS, true)
                                }
                                runCatching { ctx.startActivity(intent) }
                            },
                            onDismiss = { dismissStage() },
                        )
                    }

                    OverlayMode.RESULT_CARD -> {
                        val ui = resultUiState.value
                        if (ui != null) {
                            FloatingResultCardOverlay(
                                state = ui,
                                onCopy = {
                                    copyToClipboard(ctx, ui.translatedText.ifBlank { ui.sourceText })
                                    Toast.makeText(ctx, "已复制译文", Toast.LENGTH_SHORT).show()
                                },
                                onWordPick = {
                                    val text = ui.sourceText.ifBlank { ui.translatedText }
                                    if (text.isNotBlank()) {
                                        wordPickerText.value = text
                                        mountStageWindow(OverlayMode.WORD_PICKER, touchable = true, hideDockWhileStageOpen = true)
                                    }
                                },
                                onTogglePin = {
                                    val nextPinned = !ui.pinned
                                    resultUiState.value = ui.copy(pinned = nextPinned)
                                    applyPinnedWindowMode(nextPinned, ui.placement)
                                },
                                onPinnedWindowDrag = { dx, dy ->
                                    movePinnedWindowBy(dx, dy)
                                },
                                onDeepRead = {
                                    val bmp = activeCroppedBitmap
                                    if (bmp != null && !bmp.isRecycled) {
                                        if (ui.pinned) applyPinnedWindowMode(false, ui.placement)
                                        startDeepReadCard(bmp, ui.sourceText, ui.placement)
                                    }
                                },
                                onSaveRecord = {
                                    val container = (ctx.applicationContext as YorozuyaApplication).container
                                    scope.launch {
                                        val saved = container.screenTranslationEngine.saveToRecords(
                                            sourceText = ui.sourceText,
                                            translatedText = ui.translatedText,
                                            croppedBitmap = activeCroppedBitmap,
                                        )
                                        if (saved.isSuccess) {
                                            resultUiState.value = resultUiState.value?.copy(savedSuccess = true)
                                            Toast.makeText(ctx, "已存入万事屋记录本", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(ctx, "保存失败：${saved.exceptionOrNull()?.message}", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                onDismiss = { dismissStage() },
                            )
                        }
                    }

                    OverlayMode.FROZEN_CROP -> {
                        val frozen = activeFrozenBitmap
                        if (frozen != null && !frozen.isRecycled) {
                            val container = (ctx.applicationContext as YorozuyaApplication).container
                            FrozenCropOverlay(
                                frozenBitmap = frozen,
                                onTranslateRect = { rect ->
                                    val cropped = cropBitmapDirect(frozen, rect)
                                    val placement = computeCardPlacement(ctx, rect)
                                    scope.launch {
                                        val ocr = container.localOcrEngine.recognize(cropped).getOrNull()
                                        val text = ocr?.fullText.orEmpty()
                                        if (text.isNotBlank()) {
                                            showResultCardAndTranslate(
                                                sourcePrefix = "选区译文",
                                                sourceText = text,
                                                placement = placement,
                                                croppedBitmap = cropped,
                                            )
                                        } else if (latestConfig.translationMode == LensTranslationMode.LOCAL_ONLY) {
                                            setCroppedBitmap(cropped)
                                            resultUiState.value = buildResultState(
                                                sourceLabel = "选区离线识字",
                                                sourceText = "",
                                                translatedText = "未识别到文字，可点「精读」让多模态模型看图解读",
                                                loading = false,
                                                canDeepReadImage = true,
                                                placement = placement,
                                            )
                                            mountStageWindow(OverlayMode.RESULT_CARD, touchable = true, hideDockWhileStageOpen = false)
                                        } else {
                                            startDeepReadCard(cropped, null, placement)
                                        }
                                    }
                                },
                                onPickWordsRect = { rect ->
                                    val cropped = cropBitmapDirect(frozen, rect)
                                    scope.launch {
                                        val ocr = container.localOcrEngine.recognize(cropped).getOrNull()
                                        if (!cropped.isRecycled) cropped.recycle()
                                        val text = ocr?.fullText.orEmpty()
                                        if (text.isBlank()) {
                                            Toast.makeText(ctx, "选区内未识别到文字", Toast.LENGTH_SHORT).show()
                                        } else {
                                            wordPickerText.value = text
                                            overlayModeState.value = OverlayMode.WORD_PICKER
                                        }
                                    }
                                },
                                onDeepReadRect = { rect ->
                                    val cropped = cropBitmapDirect(frozen, rect)
                                    val placement = computeCardPlacement(ctx, rect)
                                    scope.launch {
                                        val ocr = container.localOcrEngine.recognize(cropped).getOrNull()
                                        startDeepReadCard(cropped, ocr?.fullText, placement)
                                    }
                                },
                                onDismiss = { dismissStage() },
                            )
                        }
                    }

                    OverlayMode.FULL_SCREEN_OVERLAY -> FullScreenBilingualOverlay(
                        blocks = fullScreenBlocks,
                        fontSizeSp = configState.value.resultFontSize.sp,
                    )

                    OverlayMode.WORD_PICKER -> WordPickerOverlay(
                        rawText = wordPickerText.value,
                        onCopySelected = { text ->
                            copyToClipboard(ctx, text)
                            Toast.makeText(ctx, "已复制选中内容", Toast.LENGTH_SHORT).show()
                            dismissStage()
                        },
                        onTranslateSelected = { text ->
                            val (sw, sh) = getScreenSizePx(ctx)
                            val centerRect = ScreenRect(sw / 4, sh / 3, sw * 3 / 4, sh / 2)
                            showResultCardAndTranslate(
                                sourcePrefix = "取字查译",
                                sourceText = text,
                                placement = computeCardPlacement(ctx, centerRect),
                                croppedBitmap = null,
                            )
                        },
                        onSpeakSelected = { text -> speakJapanese(ctx, text) },
                        onDismiss = { dismissStage() },
                    )
                }
            }
        }

        val hostView = StageOverlayHostLayout(ctx) {
            // 仅在非钉住态响应返回收起，避免误关钉住译卡
            if (overlayModeState.value != OverlayMode.NONE &&
                !(overlayModeState.value == OverlayMode.RESULT_CARD && resultUiState.value?.pinned == true)
            ) {
                dismissStage()
            }
        }.apply {
            lifecycle.attachTo(this)
            addView(
                composeView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        stageView = hostView
        stageLifecycle = lifecycle
        stageParams = params
        runCatching { wm.addView(hostView, params) }
    }

    private fun dismissStage() {
        activeTranslationJob?.cancel()
        overlayModeState.value = OverlayMode.NONE
        resultUiState.value = null
        fullScreenBlocks.clear()
        recycleFrozenBitmap()
        stageLifecycle?.onDestroy()
        stageLifecycle = null
        stageView?.let { v -> runCatching { windowManager?.removeView(v) } }
        stageView = null
        stageParams = null
        // 恢复原耳标并启动闲置半隐计时
        dockView?.visibility = View.VISIBLE
        scheduleIdleSemiHide()
    }

    private fun removeDockWindow() {
        cancelIdleSemiHide()
        dockLifecycle?.onDestroy()
        dockLifecycle = null
        dockView?.let { v -> runCatching { windowManager?.removeView(v) } }
        dockView = null
        dockParams = null
    }

    private fun detachAllWindows() {
        configCollectJob?.cancel()
        configCollectJob = null
        dismissStage()
        removeDockWindow()
        recycleCroppedBitmap()
        runCatching { tts?.shutdown() }
        tts = null
        hostContext = null
        windowManager = null
    }

    private fun scheduleIdleSemiHide() {
        cancelIdleSemiHide()
        if (!latestConfig.edgeAutoHide) return
        val delayMs = (latestConfig.autoHideDelaySeconds.coerceIn(1, 5) * 1000L)
        idleHideJob = scope.launch {
            delay(delayMs)
            if (overlayModeState.value == OverlayMode.NONE) {
                semiHiddenState.value = true
            }
        }
    }

    private fun cancelIdleSemiHide() {
        idleHideJob?.cancel()
        idleHideJob = null
    }

    private fun computeCardPlacement(context: Context, targetRect: ScreenRect): FloatingCardPlacement {
        val (sw, sh) = getScreenSizePx(context)
        val density = context.resources.displayMetrics.density
        return FloatingPositionCalculator.placeResultCard(
            targetRect = targetRect,
            screenWidthPx = sw,
            screenHeightPx = sh,
            density = density,
            safeTopPx = dpToPx(context, 42),
            safeBottomPx = dpToPx(context, 42),
            avoidFoldHinge = latestConfig.avoidFoldHinge,
        )
    }

    private fun cropBitmapSafely(src: Bitmap, roi: ScreenRect, screenW: Int, screenH: Int): Bitmap {
        val sx = src.width.toFloat() / screenW.coerceAtLeast(1)
        val sy = src.height.toFloat() / screenH.coerceAtLeast(1)
        val mapped = ScreenRect(
            left = (roi.left * sx).toInt().coerceIn(0, src.width - 1),
            top = (roi.top * sy).toInt().coerceIn(0, src.height - 1),
            right = (roi.right * sx).toInt().coerceIn(1, src.width),
            bottom = (roi.bottom * sy).toInt().coerceIn(1, src.height),
        )
        return cropBitmapDirect(src, mapped)
    }

    private fun cropBitmapDirect(src: Bitmap, rect: ScreenRect): Bitmap {
        val l = rect.left.coerceIn(0, src.width - 1)
        val t = rect.top.coerceIn(0, src.height - 1)
        val w = (rect.right - l).coerceIn(1, src.width - l)
        val h = (rect.bottom - t).coerceIn(1, src.height - t)
        return Bitmap.createBitmap(src, l, t, w, h)
    }

    private fun setCroppedBitmap(bmp: Bitmap?) {
        if (activeCroppedBitmap === bmp) return
        recycleCroppedBitmap()
        activeCroppedBitmap = bmp
    }

    private fun recycleCroppedBitmap() {
        activeCroppedBitmap?.let { if (!it.isRecycled) it.recycle() }
        activeCroppedBitmap = null
    }

    private fun recycleFrozenBitmap() {
        activeFrozenBitmap?.let { if (!it.isRecycled) it.recycle() }
        activeFrozenBitmap = null
    }

    private fun copyToClipboard(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("yorozuya_screen_lens", text))
    }

    private fun speakJapanese(context: Context, text: String) {
        if (text.isBlank()) return
        val existing = tts
        if (existing != null) {
            existing.speak(text, TextToSpeech.QUEUE_FLUSH, null, "lens_word")
            return
        }
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.JAPANESE
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "lens_word")
            }
        }
    }

    private fun getScreenSizePx(context: Context): Pair<Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            b.width().coerceAtLeast(360) to b.height().coerceAtLeast(640)
        } else {
            val dm = context.resources.displayMetrics
            dm.widthPixels.coerceAtLeast(360) to dm.heightPixels.coerceAtLeast(640)
        }
    }

    private fun isFoldExpanded(context: Context, screenWPx: Int): Boolean {
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        return (screenWPx / density) >= 560f
    }

    private fun dpToPx(context: Context, dp: Int): Int {
        return (dp * context.resources.displayMetrics.density).toInt()
    }
}

/**
 * 浮层模态舞台宿主容器：
 * 同时接管传统 KEYCODE_BACK 与 Android 13+ 预测性返回手势（OnBackInvokedCallback），
 * 让轮盘、框选、取字、快捷设置等模态浮层在右滑返回时仅收起自身，绝不误退底层 App。
 */
private class StageOverlayHostLayout(
    context: Context,
    private val onBackPress: () -> Unit,
) : FrameLayout(context) {

    private var backCallback: OnBackInvokedCallback? = null

    init {
        isFocusableInTouchMode = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val cb = OnBackInvokedCallback { onBackPress() }
            backCallback = cb
            runCatching {
                findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    cb,
                )
            }
        }
    }

    override fun onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backCallback?.let { cb ->
                runCatching { findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(cb) }
            }
            backCallback = null
        }
        super.onDetachedFromWindow()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
            onBackPress()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
