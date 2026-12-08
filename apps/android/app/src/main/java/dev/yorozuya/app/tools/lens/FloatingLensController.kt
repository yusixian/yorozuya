package dev.yorozuya.app.tools.lens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import com.google.mlkit.nl.translate.TranslateLanguage
import dev.yorozuya.app.MainActivity
import dev.yorozuya.app.YorozuyaApplication
import dev.yorozuya.app.core.places.AskStreamEvent
import dev.yorozuya.app.core.places.LocalContextKind
import dev.yorozuya.app.core.speech.JapaneseTtsPlayer
import dev.yorozuya.app.core.translate.OfflinePackStatus
import dev.yorozuya.app.tools.pocket.BuiltinPhraseCatalog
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
import kotlinx.coroutines.withTimeoutOrNull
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
    QUICK_COMPOSER,
    PARAGRAPH_PICKER,
    ASK_TOOL,
    FX_CARD_TOOL,
    QUICK_NOTE_TOOL,
    FOLDABLE_WORKBENCH,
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
    private var composerJob: Job? = null
    private var askJob: Job? = null
    private var summaryJob: Job? = null
    private var dragOcrJob: Job? = null
    private var dragPointHitJob: Job? = null
    private var lastPointHitAtMs: Long = 0L
    private var frozenCropOcrJob: Job? = null
    private var frozenFeedbackClearJob: Job? = null
    private var cardFeedbackClearJob: Job? = null
    private var cardCopiedClearJob: Job? = null

    private var activeFrozenBitmap: Bitmap? = null
    private var activeCroppedBitmap: Bitmap? = null
    private var dragSnapshotBitmap: Bitmap? = null
    private var cachedNodesSnapshot: List<ScreenTextNode> = emptyList()
    private var cachedOcrNodesSnapshot: List<ScreenTextNode> = emptyList()
    private var lastCropRectBitmapSpace: ScreenRect? = null
    private var lastUnpinnedCardX: Int? = null
    private var lastUnpinnedCardY: Int? = null
    private var customCardWidthPx: Int? = null
    private var customCardHeightPx: Int? = null

    // Compose 响应式状态
    private val configState = mutableStateOf(ScreenLensConfig())
    private val offlinePackState = mutableStateOf(OfflinePackStatus())
    private val ocrModelState = mutableStateOf<OcrModelInstallState>(OcrModelInstallState.NotInstalled)
    private val cacheCountState = mutableIntStateOf(0)

    private val semiHiddenState = mutableStateOf(false)
    private val projectionActiveState = mutableStateOf(false)
    private val overlayModeState = mutableStateOf(OverlayMode.NONE)
    private val radialAnchorCenterYPx = mutableFloatStateOf(400f)

    private val dragPointerX = mutableFloatStateOf(0f)
    private val dragPointerY = mutableFloatStateOf(0f)
    private val dragSnappedNode = mutableStateOf<ScreenTextNode?>(null)
    private val dragOcrCandidatesState = mutableStateOf<List<ScreenTextNode>>(emptyList())
    private val dragOcrScanningState = mutableStateOf(false)
    private val dragInStashZone = mutableStateOf(false)
    private val dragDockTargetState = mutableStateOf(DragDockTarget.NONE)
    private var lastSnappedNodeKey: String? = null

    private val frozenCropInitialBoxState = mutableStateOf<ScreenRect?>(null)
    private val frozenCropOcrBlocksState = mutableStateOf<List<ScreenTextNode>>(emptyList())
    private val frozenSavingImageState = mutableStateOf(false)
    private val frozenSavedImageState = mutableStateOf(false)
    private val frozenPickingWordsState = mutableStateOf(false)
    private val frozenFeedbackState = mutableStateOf<FrozenCropFeedback?>(null)

    private val resultUiState = mutableStateOf<FloatingResultUiState?>(null)
    private val fullScreenBlocks = mutableStateListOf<FullScreenTranslatedBlock>()
    private val fullScreenScanningState = mutableStateOf(false)
    private val fullScreenSummaryState = mutableStateOf("")
    private val fullScreenSummaryLoadingState = mutableStateOf(false)
    private val wordPickerText = mutableStateOf("")
    private val clipboardPreviewState = mutableStateOf<String?>(null)
    private val paragraphPickerBlocksState = mutableStateOf<List<ScreenTextNode>>(emptyList())
    private val composerUiState = mutableStateOf(QuickComposerUiState())
    private val askUiState = mutableStateOf(FloatingAskUiState())
    private val fxCardUiState = mutableStateOf(FloatingFxAndCardUiState())
    private val quickNoteUiState = mutableStateOf(FloatingQuickNoteUiState())
    private val foldableWorkbenchTabState = mutableStateOf(FoldableWorkbenchTab.COMPOSER)
    private var cropIntoComposerPending: Boolean = false
    private var cachedJpyToCnyRate: Double = 0.048

    private fun runOnMainSyncOrPost(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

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
            ScreenLensFloatingStateStore.saveDesiredState(appCtx, PersistedFloatingState.VISIBLE)
            // 若此前处于暂隐通知栏状态，恢复到无障碍宿主后自动收起暂隐通知服务
            if (ScreenLensOverlayService.isRunning) {
                ScreenLensOverlayService.stop(appCtx)
            }
            attachInternal(a11yHost, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
        } else if (Settings.canDrawOverlays(appCtx)) {
            ScreenLensFloatingStateStore.saveDesiredState(appCtx, PersistedFloatingState.VISIBLE)
            ScreenLensOverlayService.startShow(appCtx)
        } else {
            Toast.makeText(appCtx, "请先授予「悬浮窗」权限", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 版本覆盖升级、无障碍服务重连或 App 回到前台时，按用户上次持久化的开启状态自动无感恢复悬浮球。
     */
    fun restoreIfNeeded(context: Context, allowForegroundService: Boolean) {
        val appCtx = context.applicationContext
        val desired = ScreenLensFloatingStateStore.readDesiredState(appCtx)
        if (desired == PersistedFloatingState.OFF) return

        ScreenLensRuntime.refreshPermissions(appCtx)
        val runtime = ScreenLensRuntime.state.value
        val a11yHost = ScreenLensRuntime.accessibilityBridge?.getOverlayHostContext()
        val hasA11yHost = a11yHost != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1
        val canDraw = runCatching { Settings.canDrawOverlays(appCtx) }.getOrDefault(false)

        val action = ScreenLensFloatingStateStore.decideRestoreAction(
            desired = desired,
            alreadyVisible = runtime.floatingVisible && dockView != null,
            alreadyStashed = runtime.temporarilyStashed && ScreenLensOverlayService.isRunning,
            hasAccessibilityHost = hasA11yHost,
            canDrawOverlays = canDraw,
            allowForegroundService = allowForegroundService,
        )
        when (action) {
            FloatingRestoreAction.NONE -> Unit
            FloatingRestoreAction.ATTACH_ACCESSIBILITY -> {
                if (a11yHost != null) {
                    if (ScreenLensOverlayService.isRunning) {
                        ScreenLensOverlayService.stop(appCtx)
                    }
                    attachInternal(a11yHost, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
                }
            }
            FloatingRestoreAction.START_OVERLAY_SHOW -> {
                runCatching { ScreenLensOverlayService.startShow(appCtx) }
            }
            FloatingRestoreAction.START_OVERLAY_STASH -> {
                runCatching { ScreenLensOverlayService.startStash(appCtx) }
            }
        }
    }

    internal fun attachFromService(serviceContext: Context) {
        if (!Settings.canDrawOverlays(serviceContext)) return
        attachInternal(serviceContext, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
    }

    internal fun detachIfHostedBy(serviceContext: Context) {
        runOnMainSyncOrPost {
            if (hostContext === serviceContext) {
                detachAllWindows()
                ScreenLensRuntime.setFloatingVisibility(visible = false, stashed = false)
            }
        }
    }

    internal fun hideFromNotification(context: Context) {
        ScreenLensFloatingStateStore.saveDesiredState(context.applicationContext, PersistedFloatingState.OFF)
        runOnMainSyncOrPost {
            detachAllWindows()
            ScreenLensRuntime.setFloatingVisibility(visible = false, stashed = false)
        }
    }

    fun stashToNotification(context: Context) {
        ScreenLensFloatingStateStore.saveDesiredState(context.applicationContext, PersistedFloatingState.STASHED)
        runOnMainSyncOrPost {
            dismissStage()
            removeDockWindow()
            ScreenLensRuntime.setFloatingVisibility(visible = false, stashed = true)
        }
    }

    fun hide(context: Context, keepNotification: Boolean = false) {
        val nextState = if (keepNotification) PersistedFloatingState.STASHED else PersistedFloatingState.OFF
        ScreenLensFloatingStateStore.saveDesiredState(context.applicationContext, nextState)
        runOnMainSyncOrPost {
            detachAllWindows()
            ScreenLensRuntime.setFloatingVisibility(visible = false, stashed = keepNotification)
            if (!keepNotification && ScreenLensOverlayService.isRunning) {
                ScreenLensOverlayService.stop(context.applicationContext)
            }
        }
    }

    private fun attachInternal(context: Context, windowType: Int) {
        runOnMainSyncOrPost {
            if (dockView != null && hostContext === context && overlayWindowType == windowType) {
                dockView?.visibility = View.VISIBLE
                ScreenLensRuntime.setFloatingVisibility(visible = true, stashed = false)
                scheduleIdleSemiHide()
                return@runOnMainSyncOrPost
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
                    container.ocrModelManager.refreshState()
                    container.ocrModelManager.state.collect { st ->
                        ocrModelState.value = st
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

            ScreenLensRuntime.onScrollOrWindowChanged = null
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

    private fun applyDockSideToWindow(dockOnRight: Boolean, targetYPx: Int? = null) {
        val wm = windowManager ?: return
        val view = dockView ?: return
        val params = dockParams ?: return
        params.gravity = Gravity.TOP or if (dockOnRight) Gravity.END else Gravity.START
        params.x = 0
        if (targetYPx != null) {
            params.y = targetYPx
        }
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun updateSnappedNodeWithHaptic(node: ScreenTextNode?, feedbackView: View? = dockView) {
        dragSnappedNode.value = node
        val key = node?.let {
            "${it.rect.left},${it.rect.top},${it.rect.right},${it.rect.bottom}|${it.text.take(24)}"
        }
        if (key != lastSnappedNodeKey) {
            lastSnappedNodeKey = key
            if (node != null && latestConfig.hapticFeedback) {
                LensHaptics.tickSnap(feedbackView ?: dockView)
            }
        }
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
        var lastMoveResolveAtMs = 0L
        var pendingSingleTapRunnable: Runnable? = null
        var longPressRunnable: Runnable? = null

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
                    lastSnappedNodeKey = null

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
                            cachedNodesSnapshot = emptyList()
                            lastMoveResolveAtMs = 0L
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
                        val stashHeightPx = dpToPx(context, 118)
                        val edgeThresholdPx = dpToPx(context, 28)
                        val prevStash = dragInStashZone.value
                        val stash = event.rawY > curH - stashHeightPx
                        dragInStashZone.value = stash
                        val prevDockTarget = dragDockTargetState.value
                        val dockTarget = FloatingPositionCalculator.resolveDragEdgeDockTarget(
                            pointerX = event.rawX,
                            pointerY = event.rawY,
                            screenWidthPx = curW,
                            screenHeightPx = curH,
                            edgeThresholdPx = edgeThresholdPx,
                            stashZoneHeightPx = stashHeightPx,
                        )
                        dragDockTargetState.value = dockTarget
                        if ((!prevStash && stash) || (dockTarget != DragDockTarget.NONE && dockTarget != prevDockTarget)) {
                            if (latestConfig.hapticFeedback) LensHaptics.edgeSnap(v)
                        }

                        if (!stash && dockTarget == DragDockTarget.NONE) {
                            val rawX = event.rawX.toInt()
                            val rawY = event.rawY.toInt()
                            val now = SystemClock.uptimeMillis()
                            if (now - lastMoveResolveAtMs >= 24L) {
                                lastMoveResolveAtMs = now
                                val hit = NodeHitResolver.resolveAdaptiveHit(
                                    accessibilityNodes = cachedNodesSnapshot,
                                    ocrNodes = cachedOcrNodesSnapshot,
                                    x = rawX,
                                    y = rawY,
                                    screenBounds = ScreenRect(0, 0, curW, curH),
                                    density = context.resources.displayMetrics.density,
                                    selfPackageName = context.packageName,
                                )
                                updateSnappedNodeWithHaptic(hit, v)
                                val needsExactPointDrill = hit == null ||
                                    hit.packageName == OcrParagraphClusterer.SOURCE_PACKAGE_OCR ||
                                    !hit.rect.contains(rawX, rawY)
                                if (needsExactPointDrill) {
                                    scheduleDragPointHitTest(
                                        rawX = rawX,
                                        rawY = rawY,
                                        screenW = curW,
                                        screenH = curH,
                                        feedbackView = v,
                                    )
                                }
                            }
                        } else {
                            dragPointHitJob?.cancel()
                            dragSnappedNode.value = null
                            lastSnappedNodeKey = null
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
                            val dockTarget = dragDockTargetState.value
                            val hit = dragSnappedNode.value
                            val dropX = event.rawX.toInt()
                            val dropY = event.rawY.toInt()
                            if (stash) {
                                if (latestConfig.hapticFeedback) LensHaptics.confirm(v)
                                dismissStage()
                                ScreenLensOverlayService.startStash(context.applicationContext)
                            } else if (dockTarget != DragDockTarget.NONE) {
                                val dockOnRight = dockTarget == DragDockTarget.RIGHT
                                val dockH = dockView?.height?.takeIf { it > 0 } ?: dpToPx(context, 46)
                                val targetY = (dropY - dockH / 2).coerceIn(
                                    dpToPx(context, 60),
                                    curH - dpToPx(context, 120),
                                )
                                val newFraction = (targetY.toFloat() / curH.coerceAtLeast(1)).coerceIn(0.10f, 0.88f)
                                val expandedNow = isFoldExpanded(context, curW)
                                latestConfig = latestConfig.copy(
                                    dockOnRight = dockOnRight,
                                    dockYFractionInner = if (expandedNow) newFraction else latestConfig.dockYFractionInner,
                                    dockYFractionOuter = if (!expandedNow) newFraction else latestConfig.dockYFractionOuter,
                                )
                                configState.value = latestConfig
                                applyDockSideToWindow(dockOnRight = dockOnRight, targetYPx = targetY)
                                if (latestConfig.hapticFeedback) LensHaptics.confirm(v)
                                dismissStage()
                                val container = (context.applicationContext as YorozuyaApplication).container
                                scope.launch {
                                    container.screenLensPreferences.saveDockPosition(
                                        isInnerScreen = expandedNow,
                                        dockOnRight = dockOnRight,
                                        yFraction = newFraction,
                                    )
                                }
                            } else {
                                handleDragDrop(hit = hit, dropX = dropX, dropY = dropY, screenW = curW, screenH = curH)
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

    private fun isAccessibilityReadingEnabled(): Boolean =
        latestConfig.capturePreference != CapturePreference.PROJECTION_ONLY &&
            ScreenLensRuntime.accessibilityBridge != null

    private fun cachePointAccessibilityNode(node: ScreenTextNode) {
        val current = cachedNodesSnapshot
        if (current.any { it.rect == node.rect && it.text == node.text }) return
        cachedNodesSnapshot = if (current.size >= 240) {
            current.drop(1) + node
        } else {
            current + node
        }
    }

    /**
     * 后台按当前准星坐标 (rawX, rawY) 做最上层剪枝钻取：
     * 解决微信聊天气泡等超深视图树或被全屏扫描预算截断的节点，让悬停时立刻吸附为绿色「原字直读」。
     */
    private fun scheduleDragPointHitTest(
        rawX: Int,
        rawY: Int,
        screenW: Int,
        screenH: Int,
        feedbackView: View?,
    ) {
        if (!isAccessibilityReadingEnabled()) return
        val ctx = hostContext ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastPointHitAtMs < 55L) return
        lastPointHitAtMs = now

        val tolPx = dpToPx(ctx, 6)
        val stickDistPx = dpToPx(ctx, 18).toDouble()
        dragPointHitJob?.cancel()
        dragPointHitJob = scope.launch {
            val hit = withContext(Dispatchers.Default) {
                ScreenLensRuntime.hitTestAccessibilityNodeAt(
                    x = rawX,
                    y = rawY,
                    selfPackageName = ctx.packageName,
                    tolerancePx = tolPx,
                )
            }
            if (overlayModeState.value != OverlayMode.DRAGGING ||
                dragInStashZone.value ||
                dragDockTargetState.value != DragDockTarget.NONE ||
                hit == null
            ) {
                return@launch
            }
            cachePointAccessibilityNode(hit)
            val curX = dragPointerX.floatValue.toInt().coerceIn(0, screenW)
            val curY = dragPointerY.floatValue.toInt().coerceIn(0, screenH)
            if (hit.rect.distanceToPoint(curX, curY) <= stickDistPx) {
                updateSnappedNodeWithHaptic(hit, feedbackView)
            }
        }
    }

    private fun enterDragMode(x: Float, y: Float, screenW: Int, screenH: Int) {
        val ctx = hostContext ?: return
        val density = ctx.resources.displayMetrics.density
        dragOcrJob?.cancel()
        dragPointHitJob?.cancel()
        lastPointHitAtMs = 0L
        lastSnappedNodeKey = null
        cachedOcrNodesSnapshot = emptyList()
        dragOcrCandidatesState.value = emptyList()
        dragOcrScanningState.value = false
        recycleDragSnapshotBitmap()

        dragPointerX.floatValue = x
        dragPointerY.floatValue = y
        dragInStashZone.value = false
        dragDockTargetState.value = DragDockTarget.NONE
        dragSnappedNode.value = NodeHitResolver.resolveAdaptiveHit(
            accessibilityNodes = cachedNodesSnapshot,
            ocrNodes = emptyList(),
            x = x.toInt(),
            y = y.toInt(),
            screenBounds = ScreenRect(0, 0, screenW, screenH),
            density = density,
            selfPackageName = ctx.packageName,
        )
        mountStageWindow(
            mode = OverlayMode.DRAGGING,
            touchable = false,
            hideDockWhileStageOpen = false,
        )
        scheduleDragPointHitTest(
            rawX = x.toInt(),
            rawY = y.toInt(),
            screenW = screenW,
            screenH = screenH,
            feedbackView = dockView,
        )

        // 后台并行执行「视窗内无障碍节点快照 + 轻量 OCR 段落聚类」，彻底零阻塞 UI 主线程！
        val container = (ctx.applicationContext as YorozuyaApplication).container
        val allowA11y = isAccessibilityReadingEnabled()
        dragOcrScanningState.value = true
        dragOcrJob = scope.launch {
            val a11yDeferred = async(Dispatchers.Default) {
                if (allowA11y) ScreenLensRuntime.snapshotAccessibilityNodes(ctx.packageName) else emptyList()
            }
            val frameRes = captureFrameCleanly()

            val a11yNodes = a11yDeferred.await()
            if (overlayModeState.value != OverlayMode.DRAGGING) {
                dragOcrScanningState.value = false
                return@launch
            }
            if (a11yNodes.isNotEmpty()) {
                val merged = LinkedHashMap<Pair<ScreenRect, String>, ScreenTextNode>(cachedNodesSnapshot.size + a11yNodes.size)
                for (n in cachedNodesSnapshot) merged[n.rect to n.text] = n
                for (n in a11yNodes) merged[n.rect to n.text] = n
                cachedNodesSnapshot = merged.values.toList()
            }
            if (cachedNodesSnapshot.isNotEmpty() &&
                !dragInStashZone.value &&
                dragDockTargetState.value == DragDockTarget.NONE
            ) {
                val quickHit = NodeHitResolver.resolveAdaptiveHit(
                    accessibilityNodes = cachedNodesSnapshot,
                    ocrNodes = cachedOcrNodesSnapshot,
                    x = dragPointerX.floatValue.toInt(),
                    y = dragPointerY.floatValue.toInt(),
                    screenBounds = ScreenRect(0, 0, screenW, screenH),
                    density = density,
                    selfPackageName = ctx.packageName,
                )
                if (quickHit != null) {
                    updateSnappedNodeWithHaptic(quickHit, dockView)
                }
            }

            if (frameRes.isFailure) {
                dragOcrScanningState.value = false
                return@launch
            }
            val bmp = frameRes.getOrThrow().bitmap
            if (overlayModeState.value != OverlayMode.DRAGGING) {
                dragOcrScanningState.value = false
                return@launch
            }
            dragSnapshotBitmap = bmp
            // 拖拽预览态使用 1600px 长边兼顾小字召回与拖拽跟手度；松手后仍用原图做高精度局部重识
            val ocrRes = container.localOcrEngine.recognize(
                bitmap = bmp,
                maxEdge = 1600,
                engineType = latestConfig.ocrEngineType,
                enableTiling = false,
            ).getOrNull()
            if (overlayModeState.value != OverlayMode.DRAGGING) {
                dragOcrScanningState.value = false
                return@launch
            }
            val mappedBlocks = ocrRes?.blocks.orEmpty().map { block ->
                block.copy(rect = scaleBitmapRectToScreen(block.rect, bmp.width, bmp.height, screenW, screenH))
            }
            val clusters = OcrParagraphClusterer.cluster(
                blocks = mappedBlocks,
                screenBounds = ScreenRect(0, 0, screenW, screenH),
                density = density,
            )
            cachedOcrNodesSnapshot = clusters
            dragOcrCandidatesState.value = clusters
            dragOcrScanningState.value = false

            if (overlayModeState.value == OverlayMode.DRAGGING &&
                !dragInStashZone.value &&
                dragDockTargetState.value == DragDockTarget.NONE
            ) {
                val refreshed = NodeHitResolver.resolveAdaptiveHit(
                    accessibilityNodes = cachedNodesSnapshot,
                    ocrNodes = clusters,
                    x = dragPointerX.floatValue.toInt(),
                    y = dragPointerY.floatValue.toInt(),
                    screenBounds = ScreenRect(0, 0, screenW, screenH),
                    density = density,
                    selfPackageName = ctx.packageName,
                )
                if (refreshed != null) {
                    updateSnappedNodeWithHaptic(refreshed, dockView)
                }
            }
        }
    }

    private fun handleDragDrop(
        hit: ScreenTextNode?,
        dropX: Int,
        dropY: Int,
        screenW: Int,
        screenH: Int,
    ) {
        val ctx = hostContext ?: return
        val pendingJob = dragOcrJob
        dragPointHitJob?.cancel()
        val density = ctx.resources.displayMetrics.density

        scope.launch {
            var resolvedHit = hit
            // 松手瞬间补跑一次最上层坐标钻取：即使此前吸附到 OCR 或尚未扫完，也能优先拿到精确原字节点
            if (isAccessibilityReadingEnabled() &&
                (resolvedHit == null || resolvedHit.packageName == OcrParagraphClusterer.SOURCE_PACKAGE_OCR)
            ) {
                val exactPointNode = withTimeoutOrNull(80L) {
                    withContext(Dispatchers.Default) {
                        ScreenLensRuntime.hitTestAccessibilityNodeAt(
                            x = dropX,
                            y = dropY,
                            selfPackageName = ctx.packageName,
                            tolerancePx = dpToPx(ctx, 8),
                        )
                    }
                }
                if (exactPointNode != null) {
                    cachePointAccessibilityNode(exactPointNode)
                    resolvedHit = exactPointNode
                }
            }
            if (resolvedHit == null && pendingJob != null && pendingJob.isActive) {
                // 若松手极快且后台 OCR 仅差最后几十毫秒，短暂等待最多 380ms 即可拿到精确吸附气泡
                withTimeoutOrNull(380L) { pendingJob.join() }
                resolvedHit = NodeHitResolver.resolveAdaptiveHit(
                    accessibilityNodes = cachedNodesSnapshot,
                    ocrNodes = cachedOcrNodesSnapshot,
                    x = dropX,
                    y = dropY,
                    screenBounds = ScreenRect(0, 0, screenW, screenH),
                    density = density,
                    selfPackageName = ctx.packageName,
                )
            }
            dragOcrJob?.cancel()

            // 将后台抓拍帧平滑转交为 activeFrozenBitmap，供译卡「重框」瞬开微调，无需二次截屏
            val snapBmp = dragSnapshotBitmap
            dragSnapshotBitmap = null
            if (snapBmp != null && !snapBmp.isRecycled) {
                recycleFrozenBitmap()
                activeFrozenBitmap = snapBmp
            }

            if (resolvedHit != null) {
                translateAdaptiveHit(resolvedHit, screenW, screenH)
            } else {
                captureRegionAndTranslate(dropX, dropY)
            }
        }
    }

    private fun translateAdaptiveHit(hit: ScreenTextNode, screenW: Int, screenH: Int) {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        val frozen = activeFrozenBitmap
        val style = latestConfig.resultStyle
        val placement = computeCardPlacement(ctx, hit.rect, style)

        if (hit.packageName == OcrParagraphClusterer.SOURCE_PACKAGE_OCR && frozen != null && !frozen.isRecycled) {
            val cropped = cropBitmapSafely(frozen, hit.rect, screenW, screenH)
            lastCropRectBitmapSpace = mapScreenRectToBitmap(hit.rect, screenW, screenH, frozen.width, frozen.height)
            activeTranslationJob?.cancel()
            activeTranslationJob = scope.launch {
                translateCroppedImageRegion(
                    cropped = cropped,
                    sourcePrefix = "识图",
                    placement = placement,
                    targetRect = hit.rect,
                    resultStyle = style,
                    fallbackText = hit.text,
                )
            }
        } else {
            val cropped = if (frozen != null && !frozen.isRecycled) {
                lastCropRectBitmapSpace = mapScreenRectToBitmap(hit.rect, screenW, screenH, frozen.width, frozen.height)
                cropBitmapSafely(frozen, hit.rect, screenW, screenH)
            } else {
                null
            }
            showResultCardAndTranslate(
                sourcePrefix = "直读",
                sourceText = hit.text,
                placement = placement,
                croppedBitmap = cropped,
                targetRect = hit.rect,
                resultStyle = style,
                trustLevel = LensTextTrustLevel.ACCESSIBILITY_EXACT,
                isFromOcr = false,
            )
        }
    }

    private fun dispatchQuickAction(action: LensQuickAction) {
        when (action) {
            LensQuickAction.RADIAL_MENU -> openRadialMenu()
            LensQuickAction.QUICK_COMPOSER -> openQuickComposer()
            LensQuickAction.FULL_SCREEN_TRANSLATE -> startFullScreenBilingual()
            LensQuickAction.FREEZE_CROP -> startFrozenCropMode()
            LensQuickAction.WORD_PICKER -> startParagraphPicker()
            LensQuickAction.QUICK_SETTINGS -> openQuickSettings()
        }
    }

    private fun readClipboardText(context: Context): String? {
        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun refreshCachedExchangeRate(context: Context) {
        val container = (context.applicationContext as YorozuyaApplication).container
        scope.launch {
            val snap = runCatching { container.fxRateRepository.currentSnapshot() }.getOrNull()
            val cfg = runCatching { container.pocketToolConfigStore.currentConfig() }.getOrNull()
            val liveRate = snap?.takeIf { it.usdToJpy > 10.0 && it.usdToCny > 1.0 }
                ?.let { it.usdToCny / it.usdToJpy }
            cachedJpyToCnyRate = when {
                cfg?.fxManualLockEnabled == true && cfg.fxManualJpyToCnyRate > 0.0 -> cfg.fxManualJpyToCnyRate
                liveRate != null && liveRate > 0.0 -> liveRate
                cfg != null && cfg.jpyToCnyRate > 0.0 -> cfg.jpyToCnyRate
                else -> 0.048
            }
        }
    }

    private fun openRadialMenu() {
        val ctx = hostContext ?: return
        val dockH = dockView?.height?.takeIf { it > 0 } ?: dpToPx(ctx, 46)
        val curY = dockParams?.y ?: dpToPx(ctx, 320)
        // 精确同步原耳标像素中心，避免轮盘展开时错位
        radialAnchorCenterYPx.floatValue = (curY + dockH / 2f)
        clipboardPreviewState.value = readClipboardText(ctx)
        refreshCachedExchangeRate(ctx)
        mountStageWindow(
            mode = OverlayMode.RADIAL_MENU,
            touchable = true,
            hideDockWhileStageOpen = true,
        )
    }

    private fun openQuickComposer(
        initialText: String = "",
        preferredTargetCode: String? = null,
        keepInFoldablePane: Boolean = false,
    ) {
        val ctx = hostContext ?: return
        val favorites = latestConfig.favoriteTargetLanguages
        val baseTarget = preferredTargetCode ?: latestConfig.targetLanguage
        val guard = ScreenLanguageDetector.resolveTargetWithCollisionGuard(
            text = initialText,
            currentTargetCode = baseTarget,
            favoriteTargetCodes = favorites,
        )
        composerUiState.value = QuickComposerUiState(
            sourceText = initialText,
            detectedSourceCode = guard.detectedSourceCode,
            targetLanguageCode = guard.resolvedTargetCode,
            tone = if (guard.resolvedTargetCode == "ja" && guard.detectedSourceCode.startsWith("zh")) {
                ComposerTone.POLITE
            } else {
                ComposerTone.NATURAL
            },
            collisionHint = if (guard.autoSwitched) {
                "同语种自动避让：已切换目标为「${LensSupportedLanguages.label(guard.resolvedTargetCode)}」"
            } else {
                null
            },
            favoriteTargetCodes = favorites,
        )
        if (!keepInFoldablePane) {
            mountStageWindow(
                mode = OverlayMode.QUICK_COMPOSER,
                touchable = true,
                hideDockWhileStageOpen = true,
            )
        }
        if (initialText.isNotBlank()) {
            scheduleComposerTranslate(debounceMs = 80L)
        }
    }

    private fun updateComposerSource(newText: String) {
        val prev = composerUiState.value
        val guard = ScreenLanguageDetector.resolveTargetWithCollisionGuard(
            text = newText,
            currentTargetCode = prev.targetLanguageCode,
            favoriteTargetCodes = prev.favoriteTargetCodes,
        )
        composerUiState.value = prev.copy(
            sourceText = newText,
            detectedSourceCode = guard.detectedSourceCode,
            targetLanguageCode = guard.resolvedTargetCode,
            collisionHint = if (guard.autoSwitched) {
                "同语种自动避让：已切换目标为「${LensSupportedLanguages.label(guard.resolvedTargetCode)}」"
            } else {
                null
            },
            error = null,
        )
        if (newText.isBlank()) {
            composerJob?.cancel()
            composerUiState.value = composerUiState.value.copy(
                translatedText = "",
                furiganaLine = null,
                backTranslation = null,
                loading = false,
            )
        } else {
            scheduleComposerTranslate(debounceMs = 340L)
        }
    }

    private fun scheduleComposerTranslate(debounceMs: Long) {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        composerJob?.cancel()
        composerJob = scope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            val snap = composerUiState.value
            val text = snap.sourceText.trim()
            if (text.isEmpty()) return@launch
            composerUiState.value = snap.copy(loading = true, error = null)
            val res = container.screenTranslationEngine.translateForComposer(
                sourceText = text,
                targetLanguage = snap.targetLanguageCode,
                tone = snap.tone,
                config = latestConfig,
            ) { trans, furi, back, tag ->
                mainHandler.post {
                    composerUiState.value = composerUiState.value.copy(
                        translatedText = trans,
                        furiganaLine = furi,
                        backTranslation = back,
                        engineTag = tag,
                    )
                }
            }
            composerUiState.value = composerUiState.value.copy(
                loading = false,
                translatedText = res.getOrNull()?.translation ?: composerUiState.value.translatedText,
                furiganaLine = res.getOrNull()?.furiganaLine ?: composerUiState.value.furiganaLine,
                backTranslation = res.getOrNull()?.backTranslation ?: composerUiState.value.backTranslation,
                engineTag = res.getOrNull()?.engineTag ?: composerUiState.value.engineTag,
                error = res.exceptionOrNull()?.message,
            )
        }
    }

    private fun swapComposerLanguages() {
        val cur = composerUiState.value
        val prevSrc = cur.detectedSourceCode.takeIf { it != "auto" } ?: ScreenLanguageDetector.detectCode(cur.sourceText)
        val nextTarget = if (prevSrc != "auto" && prevSrc != cur.targetLanguageCode) {
            prevSrc
        } else {
            LensSupportedLanguages.nextFavoriteTarget(cur.targetLanguageCode, cur.favoriteTargetCodes)
        }
        val nextSource = cur.translatedText.trim().ifBlank { cur.sourceText }
        composerUiState.value = cur.copy(
            sourceText = nextSource,
            detectedSourceCode = ScreenLanguageDetector.detectCode(nextSource),
            targetLanguageCode = nextTarget,
            collisionHint = null,
        )
        if (nextSource.isNotBlank()) {
            scheduleComposerTranslate(debounceMs = 60L)
        }
    }

    private fun fillBackTextToHostApp(text: String) {
        val ctx = hostContext ?: return
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        copyToClipboard(ctx, cleaned)
        val stayInFoldable = overlayModeState.value == OverlayMode.FOLDABLE_WORKBENCH
        if (!stayInFoldable) {
            dismissStage()
        }
        scope.launch {
            delay(140L)
            val filled = withContext(Dispatchers.Default) {
                ScreenLensRuntime.fillFocusedInputText(ctx.packageName, cleaned)
            }
            Toast.makeText(
                ctx,
                if (filled) "已复制并回填至输入框" else "已复制译文，可直接粘贴",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private fun collectCurrentScreenContextText(context: Context): String {
        val (screenW, screenH) = getScreenSizePx(context)
        val nodes = ScreenLensRuntime.snapshotAccessibilityNodes(context.packageName)
        val blocks = NodeHitResolver.collectVisibleBlocks(
            nodes = nodes,
            screenBounds = ScreenRect(0, 0, screenW, screenH),
            selfPackageName = context.packageName,
            maxBlocks = 10,
        )
        return blocks.joinToString("\n") { it.text }.take(800)
    }

    private fun openWorkbenchTool(
        tool: FloatingWorkbenchTool,
        prefillContext: String? = null,
        prefillJpyAmount: Double? = null,
    ) {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        refreshCachedExchangeRate(ctx)
        scope.launch {
            val screenText = prefillContext ?: withContext(Dispatchers.Default) {
                collectCurrentScreenContextText(ctx)
            }
            val entities = ScreenEntityExtractor.extract(screenText)
            when (tool) {
                FloatingWorkbenchTool.ASK_YOROZUYA -> {
                    askUiState.value = FloatingAskUiState(screenContext = screenText)
                    mountStageWindow(OverlayMode.ASK_TOOL, touchable = true, hideDockWhileStageOpen = true)
                }
                FloatingWorkbenchTool.FX_TAX, FloatingWorkbenchTool.SHOW_CARD -> {
                    val pocketCfg = runCatching { container.pocketToolConfigStore.currentConfig() }.getOrNull()
                    val cards = buildList {
                        val selfProfile = pocketCfg?.resolvedAddressProfiles()?.firstOrNull { it.isSelf }
                            ?: pocketCfg?.resolvedAddressProfiles()?.firstOrNull()
                        if (selfProfile != null) {
                            val addrLine = listOf(
                                selfProfile.card.postalCode.takeIf { it.isNotBlank() }?.let { "〒$it" }.orEmpty(),
                                selfProfile.card.addressJa,
                                selfProfile.card.buildingJa,
                            ).filter { it.isNotBlank() }.joinToString(" ")
                            if (addrLine.isNotBlank()) {
                                add(FloatingShowCardItem("本人住址", "${selfProfile.name} · 快递/填表一键复制", addrLine))
                            }
                            if (selfProfile.card.bloodAndAllergy.isNotBlank()) {
                                add(FloatingShowCardItem("过敏 / 血型", "点餐或就医时直接出示", selfProfile.card.bloodAndAllergy))
                            }
                        }
                        val customPhrases = pocketCfg?.customPhraseCards.orEmpty()
                        val phrases = (customPhrases + BuiltinPhraseCatalog.builtinPhrases).take(8)
                        phrases.forEach { p ->
                            add(FloatingShowCardItem(p.category, p.zhTitle, p.jaText))
                        }
                    }
                    val amountNum = prefillJpyAmount ?: entities.primaryAmount?.takeIf { it.currencyCode == "JPY" }?.amount ?: 7600.0
                    fxCardUiState.value = FloatingFxAndCardUiState(
                        initialTab = if (tool == FloatingWorkbenchTool.SHOW_CARD) 1 else 0,
                        jpyAmountText = amountNum.roundToInt().toString(),
                        jpyToCnyRate = cachedJpyToCnyRate,
                        showCardItems = cards,
                    )
                    mountStageWindow(OverlayMode.FX_CARD_TOOL, touchable = true, hideDockWhileStageOpen = true)
                }
                FloatingWorkbenchTool.QUICK_NOTE -> {
                    val firstLine = screenText.lineSequence().map { it.trim() }.firstOrNull { it.length >= 2 }.orEmpty()
                    quickNoteUiState.value = FloatingQuickNoteUiState(
                        isTodo = true,
                        title = firstLine.take(26),
                        timeHint = entities.dateOrTimeHint.orEmpty(),
                        amountHint = entities.primaryAmount?.let {
                            if (it.currencyCode == "JPY") {
                                ScreenEntityExtractor.formatJpyToCnyBadge(it.amount, cachedJpyToCnyRate)
                            } else {
                                it.rawDisplay
                            }
                        }.orEmpty(),
                        noteBody = screenText.take(220),
                        selectedTags = setOf("屏幕速记"),
                    )
                    mountStageWindow(OverlayMode.QUICK_NOTE_TOOL, touchable = true, hideDockWhileStageOpen = true)
                }
            }
        }
    }

    private fun submitFloatingAsk(question: String) {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        val q = question.trim()
        if (q.isEmpty()) return
        val screenCtx = askUiState.value.screenContext.trim()
        val combinedQ = if (screenCtx.isNotEmpty()) {
            "【当前屏幕内容参考】\n${screenCtx.take(500)}\n\n【用户提问】\n$q"
        } else {
            q
        }
        askJob?.cancel()
        askUiState.value = askUiState.value.copy(
            question = q,
            answer = "",
            toolProgress = "正在结合屏幕与本地工具思考…",
            loading = true,
            error = null,
        )
        askJob = scope.launch {
            val sb = StringBuilder()
            container.askYorozuyaEngine.askStream(
                question = combinedQ,
                selectedContexts = setOf(LocalContextKind.ADDRESS_CARDS, LocalContextKind.WEB_SEARCH),
                history = emptyList(),
            ).collect { ev ->
                when (ev) {
                    is AskStreamEvent.ToolProgress -> {
                        askUiState.value = askUiState.value.copy(toolProgress = ev.label)
                    }
                    is AskStreamEvent.Delta -> {
                        sb.append(ev.text)
                        askUiState.value = askUiState.value.copy(answer = sb.toString(), toolProgress = null)
                    }
                    is AskStreamEvent.Error -> {
                        askUiState.value = askUiState.value.copy(error = ev.message, loading = false, toolProgress = null)
                    }
                    is AskStreamEvent.Completed -> {
                        askUiState.value = askUiState.value.copy(loading = false, toolProgress = null)
                    }
                    is AskStreamEvent.ToolEvidence -> Unit
                }
            }
        }
    }

    private fun openFoldableWorkbench(initialTab: FoldableWorkbenchTab = FoldableWorkbenchTab.COMPOSER) {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        foldableWorkbenchTabState.value = initialTab
        composerUiState.value = composerUiState.value.copy(
            favoriteTargetCodes = latestConfig.favoriteTargetLanguages,
            targetLanguageCode = if (composerUiState.value.sourceText.isBlank()) {
                latestConfig.targetLanguage
            } else {
                composerUiState.value.targetLanguageCode
            },
        )
        refreshCachedExchangeRate(ctx)
        scope.launch {
            val screenText = withContext(Dispatchers.Default) { collectCurrentScreenContextText(ctx) }
            val entities = ScreenEntityExtractor.extract(screenText)
            if (askUiState.value.screenContext.isBlank() && screenText.isNotBlank()) {
                askUiState.value = askUiState.value.copy(screenContext = screenText)
            }
            val pocketCfg = runCatching { container.pocketToolConfigStore.currentConfig() }.getOrNull()
            val cards = buildList {
                val selfProfile = pocketCfg?.resolvedAddressProfiles()?.firstOrNull { it.isSelf }
                    ?: pocketCfg?.resolvedAddressProfiles()?.firstOrNull()
                if (selfProfile != null) {
                    val addrLine = listOf(
                        selfProfile.card.postalCode.takeIf { it.isNotBlank() }?.let { "〒$it" }.orEmpty(),
                        selfProfile.card.addressJa,
                        selfProfile.card.buildingJa,
                    ).filter { it.isNotBlank() }.joinToString(" ")
                    if (addrLine.isNotBlank()) add(FloatingShowCardItem("本人住址", selfProfile.name, addrLine))
                }
                (pocketCfg?.customPhraseCards.orEmpty() + BuiltinPhraseCatalog.builtinPhrases).take(6).forEach { p ->
                    add(FloatingShowCardItem(p.category, p.zhTitle, p.jaText))
                }
            }
            fxCardUiState.value = FloatingFxAndCardUiState(
                initialTab = 0,
                jpyAmountText = (entities.primaryAmount?.takeIf { it.currencyCode == "JPY" }?.amount ?: 7600.0).roundToInt().toString(),
                jpyToCnyRate = cachedJpyToCnyRate,
                showCardItems = cards,
            )
            if (quickNoteUiState.value.title.isBlank()) {
                quickNoteUiState.value = quickNoteUiState.value.copy(
                    title = screenText.lineSequence().firstOrNull { it.isNotBlank() }?.take(26).orEmpty(),
                    timeHint = entities.dateOrTimeHint.orEmpty(),
                    amountHint = entities.primaryAmount?.rawDisplay.orEmpty(),
                    noteBody = screenText.take(220),
                )
            }
        }
        mountStageWindow(
            mode = OverlayMode.FOLDABLE_WORKBENCH,
            touchable = true,
            hideDockWhileStageOpen = true,
        )
        if (initialTab == FoldableWorkbenchTab.READER) {
            startFullScreenBilingual(keepInFoldablePane = true)
        }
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

    private fun openFullLensHub(context: Context) {
        dismissStage()
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(ScreenLensTileService.EXTRA_OPEN_SCREEN_LENS, true)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun captureRegionAndTranslate(dropX: Int, dropY: Int) {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        val (screenW, screenH) = getScreenSizePx(ctx)
        val halfW = dpToPx(ctx, 164)
        val halfH = dpToPx(ctx, 68)
        val roi = ScreenRect(
            left = (dropX - halfW).coerceIn(0, screenW - 40),
            top = (dropY - halfH).coerceIn(0, screenH - 40),
            right = (dropX + halfW).coerceIn(40, screenW),
            bottom = (dropY + halfH).coerceIn(40, screenH),
        )

        activeTranslationJob?.cancel()
        activeTranslationJob = scope.launch {
            val reusable = activeFrozenBitmap?.takeIf { !it.isRecycled }
            val fullBmp = if (reusable != null) {
                reusable
            } else {
                val frameRes = captureFrameCleanly()
                if (frameRes.isFailure) {
                    Toast.makeText(ctx, frameRes.exceptionOrNull()?.message ?: "截屏失败", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val bmp = frameRes.getOrThrow().bitmap
                recycleFrozenBitmap()
                activeFrozenBitmap = bmp
                bmp
            }
            val cropped = cropBitmapSafely(fullBmp, roi, screenW, screenH)
            lastCropRectBitmapSpace = mapScreenRectToBitmap(roi, screenW, screenH, fullBmp.width, fullBmp.height)

            val style = latestConfig.resultStyle
            val placement = computeCardPlacement(ctx, roi, style)
            translateCroppedImageRegion(
                cropped = cropped,
                sourcePrefix = "识图",
                placement = placement,
                targetRect = roi,
                resultStyle = style,
            )
        }
    }

    private fun handleInlineRectAdjusted(newScreenRect: ScreenRect) {
        val ctx = hostContext ?: return
        val (screenW, screenH) = getScreenSizePx(ctx)
        val style = latestConfig.resultStyle

        resultUiState.value = resultUiState.value?.copy(
            sourceLabel = "重识中",
            sourceText = "",
            translatedText = "",
            furiganaLine = null,
            loading = true,
            error = null,
            targetRect = newScreenRect,
            cropImageSaved = false,
            savedSuccess = false,
            inCardFeedback = null,
        )

        activeTranslationJob?.cancel()
        activeTranslationJob = scope.launch {
            val bmp = activeFrozenBitmap?.takeIf { !it.isRecycled } ?: run {
                val frameRes = captureFrameCleanly()
                if (frameRes.isFailure) {
                    val err = frameRes.exceptionOrNull()?.message ?: "无法截取选区"
                    resultUiState.value = resultUiState.value?.copy(loading = false, error = err)
                    Toast.makeText(ctx, err, Toast.LENGTH_SHORT).show()
                    return@launch
                }
                frameRes.getOrThrow().bitmap.also { activeFrozenBitmap = it }
            }
            val cropped = cropBitmapSafely(bmp, newScreenRect, screenW, screenH)
            lastCropRectBitmapSpace = mapScreenRectToBitmap(newScreenRect, screenW, screenH, bmp.width, bmp.height)
            val placement = computeCardPlacement(ctx, newScreenRect, style)
            translateCroppedImageRegion(
                cropped = cropped,
                sourcePrefix = "选区",
                placement = placement,
                targetRect = newScreenRect,
                resultStyle = style,
            )
        }
    }

    /**
     * 统一图片选区识字与翻译路由：
     * - 用户选择「看图直译」且有可用 AI 接口：跳过离线 OCR，直接视觉读图翻译；
     * - 否则先立即弹出加载中译卡（消除点击后等待 OCR 期间的无响应假死），再按「快速 / 增强」执行离线 OCR；
     * - 开启「低信心自动看图直译」且离线把握度低于阈值（或未识出文字）时自动升级为看图直译。
     */
    private suspend fun translateCroppedImageRegion(
        cropped: Bitmap,
        sourcePrefix: String,
        placement: FloatingCardPlacement,
        targetRect: ScreenRect,
        resultStyle: LensResultStyle,
        fallbackText: String? = null,
    ) {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        val canUseAi = latestConfig.translationMode != LensTranslationMode.LOCAL_ONLY &&
            latestConfig.translationMode != LensTranslationMode.LOCAL_OCR_ONLY &&
            container.screenTranslationEngine.hasConfiguredAiProvider(latestConfig.providerIdOverride)

        // 模式 3：直接看图直译（跳过本地 OCR）
        if (latestConfig.ocrQualityMode == LensOcrQualityMode.VISUAL && canUseAi) {
            startDeepReadCard(
                croppedBitmap = cropped,
                ocrHint = fallbackText,
                placement = placement,
                targetRect = targetRect,
                resultStyle = resultStyle,
            )
            return
        }

        // 立即进入译卡加载态，避免离线 OCR 期间停在框选界面无反馈
        setCroppedBitmap(cropped)
        lastUnpinnedCardX = placement.x
        lastUnpinnedCardY = placement.y
        resultUiState.value = buildResultState(
            sourceLabel = "识字中",
            sourceText = fallbackText.orEmpty(),
            translatedText = "",
            loading = true,
            canDeepReadImage = true,
            placement = placement,
            targetRect = targetRect,
            resultStyle = resultStyle,
            trustLevel = LensTextTrustLevel.OCR_HIGH,
        )
        mountStageWindow(OverlayMode.RESULT_CARD, touchable = true, hideDockWhileStageOpen = true)

        val ocr = container.localOcrEngine.recognizeRegion(
            bitmap = cropped,
            qualityMode = latestConfig.ocrQualityMode,
            engineType = latestConfig.ocrEngineType,
        ).getOrNull()
        val recognized = ocr?.fullText?.takeIf { it.isNotBlank() } ?: fallbackText.orEmpty()
        val avgConf = ocr?.averageConfidence
        val isSparseHit = cropped.width.toLong() * cropped.height.toLong() >= 90_000L &&
            LocalOcrEngine.effectiveCharCount(recognized) <= 4
        val autoUpgradeVisual = latestConfig.autoVisualOnLowConfidence && canUseAi && (
            recognized.isBlank() ||
                isSparseHit ||
                (avgConf != null && avgConf < LocalOcrEngine.AUTO_VISUAL_THRESHOLD)
            )
        val fallbackFromPaddle = ocr?.fallbackFromPaddle == true &&
            latestConfig.ocrEngineType == LensOcrEngineType.PADDLE_PP_OCR_V5 &&
            ocrModelState.value !is OcrModelInstallState.Installed

        if (autoUpgradeVisual) {
            startDeepReadCard(
                croppedBitmap = cropped,
                ocrHint = recognized.takeIf { it.isNotBlank() },
                placement = placement,
                targetRect = targetRect,
                resultStyle = resultStyle,
            )
            return
        }

        if (recognized.isNotBlank()) {
            val trust = if (ocr?.hasLowConfidence == true) {
                LensTextTrustLevel.OCR_LOW
            } else {
                LensTextTrustLevel.OCR_HIGH
            }
            showResultCardAndTranslate(
                sourcePrefix = sourcePrefix,
                sourceText = recognized,
                placement = placement,
                croppedBitmap = cropped,
                targetRect = targetRect,
                resultStyle = resultStyle,
                trustLevel = trust,
                isFromOcr = true,
                ocrConfidence = avgConf,
                lowConfidenceTokens = ocr?.lowConfidenceTokens.orEmpty(),
                showPaddleOcrDownloadNudge = fallbackFromPaddle,
            )
        } else {
            setCroppedBitmap(cropped)
            resultUiState.value = buildResultState(
                sourceLabel = "离线识别",
                sourceText = "",
                translatedText = "未识别到文字，可拖四角微调或点「看图」直译",
                loading = false,
                canDeepReadImage = true,
                placement = placement,
                targetRect = targetRect,
                resultStyle = resultStyle,
                trustLevel = LensTextTrustLevel.OCR_LOW,
                showPaddleOcrDownloadNudge = fallbackFromPaddle,
            )
            mountStageWindow(OverlayMode.RESULT_CARD, touchable = true, hideDockWhileStageOpen = true)
        }
    }

    private fun startFrozenCropMode(
        initialBoxBitmapSpace: ScreenRect? = null,
        initialBoxScreenSpace: ScreenRect? = null,
        reuseActiveFrozenFrame: Boolean = false,
    ) {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        val density = ctx.resources.displayMetrics.density
        val (screenW, screenH) = getScreenSizePx(ctx)

        frozenCropOcrJob?.cancel()
        frozenFeedbackClearJob?.cancel()
        frozenCropInitialBoxState.value = initialBoxBitmapSpace
        frozenCropOcrBlocksState.value = emptyList()
        frozenSavingImageState.value = false
        frozenSavedImageState.value = false
        frozenPickingWordsState.value = false
        frozenFeedbackState.value = null

        scope.launch {
            val bmp = if (reuseActiveFrozenFrame && activeFrozenBitmap != null && !activeFrozenBitmap!!.isRecycled) {
                activeFrozenBitmap!!
            } else {
                // 截屏前先隐身原耳标与旧阶段浮层，避免切换瞬间耳标闪现
                dockView?.visibility = View.GONE
                stageView?.alpha = 0f
                val frameRes = captureFrameCleanly()
                if (frameRes.isFailure) {
                    dockView?.visibility = View.VISIBLE
                    stageView?.alpha = 1f
                    Toast.makeText(ctx, frameRes.exceptionOrNull()?.message ?: "无法截取当前屏幕", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                recycleFrozenBitmap()
                frameRes.getOrThrow().bitmap.also { activeFrozenBitmap = it }
            }
            if (initialBoxBitmapSpace == null && initialBoxScreenSpace != null) {
                frozenCropInitialBoxState.value = mapScreenRectToBitmap(
                    rect = initialBoxScreenSpace,
                    screenW = screenW,
                    screenH = screenH,
                    bmpW = bmp.width,
                    bmpH = bmp.height,
                )
            }
            mountStageWindow(
                mode = OverlayMode.FROZEN_CROP,
                touchable = true,
                hideDockWhileStageOpen = true,
            )

            // 后台轻量 OCR 段落扫描，让自由框选空画布支持「轻点虚线段落秒选」
            frozenCropOcrJob = scope.launch {
                val ocr = container.localOcrEngine.recognize(
                    bitmap = bmp,
                    maxEdge = 2048,
                    engineType = latestConfig.ocrEngineType,
                    enableTiling = true,
                ).getOrNull() ?: return@launch
                val clusters = OcrParagraphClusterer.cluster(
                    blocks = ocr.blocks,
                    screenBounds = ScreenRect(0, 0, bmp.width, bmp.height),
                    density = density,
                )
                if (overlayModeState.value == OverlayMode.FROZEN_CROP) {
                    frozenCropOcrBlocksState.value = clusters
                }
            }
        }
    }

    private fun startFullScreenBilingual(keepInFoldablePane: Boolean = false) {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        val (screenW, screenH) = getScreenSizePx(ctx)
        val density = ctx.resources.displayMetrics.density
        val safeTopPx = dpToPx(ctx, 44)
        val safeBottomPx = dpToPx(ctx, 64)

        activeTranslationJob?.cancel()
        summaryJob?.cancel()
        fullScreenBlocks.clear()
        fullScreenSummaryState.value = ""
        fullScreenSummaryLoadingState.value = false
        fullScreenScanningState.value = true
        if (!keepInFoldablePane) {
            mountStageWindow(
                mode = OverlayMode.FULL_SCREEN_OVERLAY,
                touchable = true,
                hideDockWhileStageOpen = true,
            )
        }

        activeTranslationJob = scope.launch {
            val a11yNodes = withContext(Dispatchers.Default) {
                ScreenLensRuntime.snapshotAccessibilityNodes(ctx.packageName)
            }
            val a11yBlocks = NodeHitResolver.collectVisibleBlocks(
                nodes = a11yNodes,
                screenBounds = ScreenRect(0, 0, screenW, screenH),
                selfPackageName = ctx.packageName,
                maxBlocks = 28,
            )

            val ocrBlocks = run {
                val frameRes = captureFrameCleanly()
                if (frameRes.isFailure) return@run emptyList()
                val bmp = frameRes.getOrThrow().bitmap
                val ocr = container.localOcrEngine.recognize(
                    bitmap = bmp,
                    maxEdge = 2048,
                    engineType = latestConfig.ocrEngineType,
                    enableTiling = true,
                ).getOrNull()
                val mapped = ocr?.blocks.orEmpty().map { b ->
                    b.copy(rect = scaleBitmapRectToScreen(b.rect, bmp.width, bmp.height, screenW, screenH))
                }
                OcrParagraphClusterer.cluster(
                    blocks = mapped,
                    screenBounds = ScreenRect(0, 0, screenW, screenH),
                    density = density,
                )
            }

            val selected = FullScreenBlockSelector.selectTranslatableBlocks(
                accessibilityBlocks = a11yBlocks,
                ocrBlocks = ocrBlocks,
                screenBounds = ScreenRect(0, 0, screenW, screenH),
                safeTopPx = safeTopPx,
                safeBottomPx = safeBottomPx,
                targetLanguage = latestConfig.targetLanguage,
                maxBlocks = 24,
                mainPaneOnly = latestConfig.fullScreenMainPaneOnly && !keepInFoldablePane,
            )

            fullScreenScanningState.value = false
            if (selected.isEmpty()) {
                Toast.makeText(ctx, "本屏未检测到需要翻译的外文段落（已自动跳过中文与代码）", Toast.LENGTH_SHORT).show()
                if (!keepInFoldablePane) dismissStage()
                return@launch
            }

            fullScreenBlocks.clear()
            selected.forEach { node ->
                fullScreenBlocks += FullScreenTranslatedBlock(node = node, translated = "", loading = true)
            }

            val res = container.screenTranslationEngine.translateBatchWithConfig(
                sources = selected.map { it.text },
                config = latestConfig,
            ) { idx, translated, done ->
                mainHandler.post {
                    if (idx < fullScreenBlocks.size) {
                        fullScreenBlocks[idx] = fullScreenBlocks[idx].copy(
                            translated = translated,
                            loading = !done,
                        )
                    }
                }
            }
            if (res.isFailure) {
                val errText = res.exceptionOrNull()?.message ?: "批量翻译失败"
                mainHandler.post {
                    Toast.makeText(ctx, errText, Toast.LENGTH_SHORT).show()
                }
            }
            cacheCountState.intValue = container.screenTranslationEngine.cacheSize()
        }
    }

    private fun generateFullScreenSummary() {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        val sources = fullScreenBlocks.map { it.translated.ifBlank { it.node.text } }.filter { it.isNotBlank() }
        if (sources.isEmpty()) return
        summaryJob?.cancel()
        fullScreenSummaryState.value = ""
        fullScreenSummaryLoadingState.value = true
        summaryJob = scope.launch {
            val res = container.screenTranslationEngine.summarizeFullScreenBlocks(
                blocks = sources,
                config = latestConfig,
            ) { partial ->
                mainHandler.post { fullScreenSummaryState.value = partial }
            }
            fullScreenSummaryLoadingState.value = false
            res.onFailure { err ->
                fullScreenSummaryState.value = err.message ?: "摘要生成失败"
            }
        }
    }

    private fun startParagraphPicker() {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        val (screenW, screenH) = getScreenSizePx(ctx)
        val density = ctx.resources.displayMetrics.density

        scope.launch {
            val nodes = withContext(Dispatchers.Default) {
                ScreenLensRuntime.snapshotAccessibilityNodes(ctx.packageName)
            }
            val blocks = NodeHitResolver.collectVisibleBlocks(
                nodes = nodes,
                screenBounds = ScreenRect(0, 0, screenW, screenH),
                selfPackageName = ctx.packageName,
                maxBlocks = 16,
            )
            if (blocks.isNotEmpty()) {
                paragraphPickerBlocksState.value = blocks
                mountStageWindow(OverlayMode.PARAGRAPH_PICKER, touchable = true, hideDockWhileStageOpen = true)
                return@launch
            }

            val frameRes = captureFrameCleanly()
            if (frameRes.isFailure) {
                Toast.makeText(ctx, frameRes.exceptionOrNull()?.message ?: "无法提取画面文字", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val bmp = frameRes.getOrThrow().bitmap
            val ocr = container.localOcrEngine.recognize(
                bitmap = bmp,
                maxEdge = 2048,
                engineType = latestConfig.ocrEngineType,
                enableTiling = true,
            ).getOrNull()
            val mapped = ocr?.blocks.orEmpty().map { b ->
                b.copy(rect = scaleBitmapRectToScreen(b.rect, bmp.width, bmp.height, screenW, screenH))
            }
            val clusters = OcrParagraphClusterer.cluster(mapped, ScreenRect(0, 0, screenW, screenH), density)
            if (clusters.isEmpty()) {
                Toast.makeText(ctx, "当前画面未识别到文字", Toast.LENGTH_SHORT).show()
            } else {
                paragraphPickerBlocksState.value = clusters
                mountStageWindow(OverlayMode.PARAGRAPH_PICKER, touchable = true, hideDockWhileStageOpen = true)
            }
        }
    }

    private fun showResultCardAndTranslate(
        sourcePrefix: String,
        sourceText: String,
        placement: FloatingCardPlacement,
        croppedBitmap: Bitmap?,
        targetRect: ScreenRect? = null,
        resultStyle: LensResultStyle = latestConfig.resultStyle,
        trustLevel: LensTextTrustLevel = LensTextTrustLevel.ACCESSIBILITY_EXACT,
        isFromOcr: Boolean = false,
        ocrConfidence: Float? = null,
        lowConfidenceTokens: List<String> = emptyList(),
        showPaddleOcrDownloadNudge: Boolean = false,
    ) {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        setCroppedBitmap(croppedBitmap)
        lastUnpinnedCardX = placement.x
        lastUnpinnedCardY = placement.y

        // 学习模式下自动确保注音提示打开，让暖琥珀点读词片立即可用
        val effectiveConfig = if (latestConfig.readingMode == LensReadingMode.LEARNING) {
            latestConfig.copy(showFuriganaHint = true)
        } else {
            latestConfig
        }

        resultUiState.value = buildResultState(
            sourceLabel = effectiveConfig.translationMode.shortLabel,
            sourceText = sourceText,
            translatedText = "",
            loading = true,
            canDeepReadImage = croppedBitmap != null,
            placement = placement,
            targetRect = targetRect,
            resultStyle = resultStyle,
            trustLevel = trustLevel,
            ocrConfidence = ocrConfidence,
            lowConfidenceTokens = lowConfidenceTokens,
            showPaddleOcrDownloadNudge = showPaddleOcrDownloadNudge,
        )
        // 未钉住阅读译卡时自动隐藏右侧耳标，彻底根治耳标半压在译卡边框后的重叠问题
        mountStageWindow(OverlayMode.RESULT_CARD, touchable = true, hideDockWhileStageOpen = true)

        activeTranslationJob?.cancel()
        activeTranslationJob = scope.launch {
            val res = container.screenTranslationEngine.translateWithConfig(
                sourceText = sourceText,
                config = effectiveConfig,
                isFromOcr = isFromOcr,
            ) { delta, furigana, engineTag ->
                mainHandler.post {
                    resultUiState.value = resultUiState.value?.copy(
                        sourceLabel = engineTag,
                        translatedText = delta,
                        furiganaLine = furigana,
                    )
                }
            }
            cacheCountState.intValue = container.screenTranslationEngine.cacheSize()
            resultUiState.value = resultUiState.value?.copy(
                sourceLabel = res.getOrNull()?.engineTag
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
        targetRect: ScreenRect? = null,
        resultStyle: LensResultStyle = latestConfig.resultStyle,
    ) {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        setCroppedBitmap(croppedBitmap)
        lastUnpinnedCardX = placement.x
        lastUnpinnedCardY = placement.y

        resultUiState.value = buildResultState(
            sourceLabel = "看图直译",
            sourceText = ocrHint.orEmpty(),
            translatedText = "",
            loading = true,
            canDeepReadImage = false,
            placement = placement,
            targetRect = targetRect,
            resultStyle = resultStyle,
            trustLevel = LensTextTrustLevel.VISUAL_DIRECT,
        )
        mountStageWindow(OverlayMode.RESULT_CARD, touchable = true, hideDockWhileStageOpen = true)

        activeTranslationJob?.cancel()
        activeTranslationJob = scope.launch {
            val res = container.screenTranslationEngine.deepReadImageStream(
                bitmap = croppedBitmap,
                ocrHint = ocrHint,
                providerIdOverride = latestConfig.providerIdOverride,
                customSystemPrompt = latestConfig.deepReadSystemPrompt,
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
        targetRect: ScreenRect? = null,
        resultStyle: LensResultStyle = latestConfig.resultStyle,
        trustLevel: LensTextTrustLevel = LensTextTrustLevel.ACCESSIBILITY_EXACT,
        ocrConfidence: Float? = null,
        lowConfidenceTokens: List<String> = emptyList(),
        showPaddleOcrDownloadNudge: Boolean = false,
    ): FloatingResultUiState = FloatingResultUiState(
        sourceLabel = sourceLabel,
        sourceText = sourceText,
        translatedText = translatedText,
        loading = loading,
        canDeepReadImage = canDeepReadImage,
        hasCropImage = (activeCroppedBitmap != null && !activeCroppedBitmap!!.isRecycled) ||
            (targetRect != null && activeFrozenBitmap != null && !activeFrozenBitmap!!.isRecycled),
        canRecrop = (activeFrozenBitmap != null && !activeFrozenBitmap!!.isRecycled) || targetRect != null,
        targetRect = targetRect,
        readingMode = latestConfig.readingMode,
        resultStyle = resultStyle,
        placement = placement,
        fontSizeSp = latestConfig.resultFontSize.sp,
        cardBgAlpha = latestConfig.cardOpacity.alpha,
        defaultExpandOriginal = latestConfig.expandOriginalByDefault,
        trustLevel = trustLevel,
        showTrustBadge = latestConfig.showSourceTrustBadge,
        ocrConfidence = ocrConfidence,
        lowConfidenceTokens = lowConfidenceTokens,
        showPaddleOcrDownloadNudge = showPaddleOcrDownloadNudge,
        targetLanguageCode = latestConfig.targetLanguage,
        jpyToCnyRate = cachedJpyToCnyRate,
    )

    private fun showFrozenFeedback(message: String, isError: Boolean = false) {
        frozenFeedbackClearJob?.cancel()
        frozenFeedbackState.value = FrozenCropFeedback(message = message, isError = isError)
        frozenFeedbackClearJob = scope.launch {
            delay(2100L)
            frozenFeedbackState.value = null
        }
    }

    private fun showCardFeedback(message: String, isError: Boolean = false) {
        cardFeedbackClearJob?.cancel()
        resultUiState.value = resultUiState.value?.copy(
            inCardFeedback = message,
            inCardFeedbackIsError = isError,
        )
        cardFeedbackClearJob = scope.launch {
            delay(2000L)
            resultUiState.value = resultUiState.value?.copy(
                inCardFeedback = null,
                inCardFeedbackIsError = false,
            )
        }
    }

    private fun showCardCopiedFeedback() {
        cardCopiedClearJob?.cancel()
        resultUiState.value = resultUiState.value?.copy(copiedRecently = true)
        showCardFeedback("已复制译文")
        cardCopiedClearJob = scope.launch {
            delay(1800L)
            resultUiState.value = resultUiState.value?.copy(copiedRecently = false)
        }
    }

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
            params.height = placement.customHeightPx ?: WindowManager.LayoutParams.WRAP_CONTENT
            params.x = lastUnpinnedCardX ?: placement.x
            params.y = lastUnpinnedCardY ?: placement.y
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            dockView?.visibility = View.VISIBLE
        } else {
            params.width = WindowManager.LayoutParams.MATCH_PARENT
            params.height = WindowManager.LayoutParams.MATCH_PARENT
            params.x = 0
            params.y = 0
            params.flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            dockView?.visibility = View.GONE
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

    private fun resizePinnedWindowTo(widthPx: Int, heightPx: Int?) {
        val ctx = hostContext ?: return
        val wm = windowManager ?: return
        val view = stageView ?: return
        val params = stageParams ?: return
        val (sw, sh) = getScreenSizePx(ctx)
        val minW = dpToPx(ctx, 248)
        val maxW = (sw - dpToPx(ctx, 20)).coerceAtLeast(minW)
        val minH = dpToPx(ctx, 168)
        val maxH = (sh * 0.76f).roundToInt().coerceAtLeast(minH)

        val clampedW = widthPx.coerceIn(minW, maxW)
        val clampedH = heightPx?.coerceIn(minH, maxH)
        params.width = clampedW
        params.height = clampedH ?: WindowManager.LayoutParams.WRAP_CONTENT
        params.x = params.x.coerceIn(0, (sw - clampedW).coerceAtLeast(0))
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun mountStageWindow(
        mode: OverlayMode,
        touchable: Boolean,
        hideDockWhileStageOpen: Boolean,
    ) {
        val ctx = hostContext ?: return
        val wm = windowManager ?: return
        if (overlayModeState.value != mode) {
            JapaneseTtsPlayer.stop()
        }
        overlayModeState.value = mode

        // 彻底根治双耳标重叠 Bug：进入轮盘/框选/取字/快捷设置时隐藏原耳标
        dockView?.visibility = if (hideDockWhileStageOpen) View.GONE else View.VISIBLE

        // 模态浮层（轮盘/框选/取字/快捷设置/未钉住译卡/全屏双语对照）允许接管系统返回手势以收起自身，避免误退底层 App；
        // 拖拽高亮保持 FLAG_NOT_FOCUSABLE。
        val focusable = mode in setOf(
            OverlayMode.RADIAL_MENU,
            OverlayMode.FROZEN_CROP,
            OverlayMode.WORD_PICKER,
            OverlayMode.QUICK_COMPOSER,
            OverlayMode.PARAGRAPH_PICKER,
            OverlayMode.ASK_TOOL,
            OverlayMode.FX_CARD_TOOL,
            OverlayMode.QUICK_NOTE_TOOL,
            OverlayMode.FOLDABLE_WORKBENCH,
            OverlayMode.QUICK_SETTINGS,
            OverlayMode.RESULT_CARD,
            OverlayMode.FULL_SCREEN_OVERLAY,
        )
        val isFoldableNonModal = mode == OverlayMode.FOLDABLE_WORKBENCH
        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!focusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (isFoldableNonModal) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL

        val (screenW, screenH) = getScreenSizePx(ctx)
        val paneMargin = dpToPx(ctx, 12)
        val paneTop = dpToPx(ctx, 42)
        val paneBottom = dpToPx(ctx, 24)
        val foldPaneWidth = if (isFoldExpanded(ctx, screenW)) {
            ((screenW / 2) - dpToPx(ctx, 22)).coerceIn(dpToPx(ctx, 320), dpToPx(ctx, 460))
        } else {
            (screenW - paneMargin * 2).coerceAtLeast(dpToPx(ctx, 300))
        }
        val targetWidth = if (isFoldableNonModal) foldPaneWidth else WindowManager.LayoutParams.MATCH_PARENT
        val targetHeight = if (isFoldableNonModal) (screenH - paneTop - paneBottom).coerceAtLeast(dpToPx(ctx, 360)) else WindowManager.LayoutParams.MATCH_PARENT
        val targetX = if (isFoldableNonModal) (screenW - foldPaneWidth - paneMargin).coerceAtLeast(paneMargin) else 0
        val targetY = if (isFoldableNonModal) paneTop else 0

        val existing = stageView
        val existingParams = stageParams
        if (existing != null && existingParams != null) {
            existingParams.width = targetWidth
            existingParams.height = targetHeight
            existingParams.x = targetX
            existingParams.y = targetY
            existingParams.flags = flags
            existingParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            runCatching { wm.updateViewLayout(existing, existingParams) }
            return
        }

        val lifecycle = OverlayLifecycleOwner().apply { onCreateAndResume() }
        val composeView = ComposeView(ctx).apply {
            setContent {
                CompositionLocalProvider(LocalLensHapticEnabled provides configState.value.hapticFeedback) {
                when (overlayModeState.value) {
                    OverlayMode.NONE -> Unit

                    OverlayMode.DRAGGING -> DragHighlightOverlay(
                        pointerX = dragPointerX.floatValue,
                        pointerY = dragPointerY.floatValue,
                        snappedNode = dragSnappedNode.value,
                        ocrCandidates = dragOcrCandidatesState.value,
                        ocrScanning = dragOcrScanningState.value,
                        inStashZone = dragInStashZone.value,
                        dockTarget = dragDockTargetState.value,
                    )

                    OverlayMode.RADIAL_MENU -> {
                        val (sw, _) = getScreenSizePx(ctx)
                        RadialArcMenuOverlay(
                            dockOnRight = configState.value.dockOnRight,
                            anchorCenterYPx = radialAnchorCenterYPx.floatValue,
                            projectionActive = projectionActiveState.value,
                            readingMode = configState.value.readingMode,
                            modeShortLabel = configState.value.translationMode.shortLabel,
                            targetLanguageCode = configState.value.targetLanguage,
                            clipboardPreview = clipboardPreviewState.value,
                            isFoldExpanded = isFoldExpanded(ctx, sw),
                            onSelectCrop = {
                                cropIntoComposerPending = false
                                startFrozenCropMode()
                            },
                            onSelectFullScreen = {
                                startFullScreenBilingual()
                            },
                            onSelectQuickComposer = {
                                openQuickComposer()
                            },
                            onSelectWordPicker = {
                                startParagraphPicker()
                            },
                            onCycleTargetLanguage = {
                                val container = (ctx.applicationContext as YorozuyaApplication).container
                                val nextCode = LensSupportedLanguages.nextFavoriteTarget(
                                    currentTarget = configState.value.targetLanguage,
                                    favorites = configState.value.favoriteTargetLanguages,
                                )
                                scope.launch {
                                    container.screenLensPreferences.update { it.copy(targetLanguage = nextCode) }
                                }
                                Toast.makeText(
                                    ctx,
                                    "目标语言：${LensSupportedLanguages.label(nextCode)}",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onSelectClipboardTranslate = { clipText ->
                                openQuickComposer(initialText = clipText)
                            },
                            onSelectWorkbenchTool = { tool ->
                                openWorkbenchTool(tool)
                            },
                            onOpenFoldableWorkbench = {
                                openFoldableWorkbench(FoldableWorkbenchTab.COMPOSER)
                            },
                            onToggleReadingMode = {
                                val container = (ctx.applicationContext as YorozuyaApplication).container
                                val next = if (configState.value.readingMode == LensReadingMode.LEARNING) {
                                    LensReadingMode.NORMAL
                                } else {
                                    LensReadingMode.LEARNING
                                }
                                scope.launch {
                                    container.screenLensPreferences.update { it.copy(readingMode = next) }
                                }
                                Toast.makeText(
                                    ctx,
                                    if (next == LensReadingMode.LEARNING) "已开启学习模式：逐句双语对照 + 点词发音"
                                    else "已切回正常模式：原位极简速读",
                                    Toast.LENGTH_SHORT,
                                ).show()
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
                            onOpenFullSettings = {
                                openFullLensHub(ctx)
                            },
                            onDismiss = { dismissStage() },
                        )
                    }

                    OverlayMode.QUICK_SETTINGS -> {
                        val container = (ctx.applicationContext as YorozuyaApplication).container
                        QuickSettingsOverlay(
                            config = configState.value,
                            packStatus = offlinePackState.value,
                            ocrModelState = ocrModelState.value,
                            cacheCount = cacheCountState.intValue,
                            projectionActive = projectionActiveState.value,
                            onToggleProjection = {
                                dismissStage()
                                if (projectionActiveState.value) {
                                    ScreenProjectionService.stop(ctx.applicationContext)
                                } else {
                                    ScreenCaptureProxyActivity.launch(ctx.applicationContext)
                                }
                            },
                            onUpdateConfig = { transform ->
                                scope.launch { container.screenLensPreferences.update(transform) }
                            },
                            onDownloadPaddleOcr = {
                                Toast.makeText(ctx, "开始后台下载 PP-OCRv5 高精度识字包…", Toast.LENGTH_SHORT).show()
                                container.ocrModelManager.download {
                                    mainHandler.post {
                                        Toast.makeText(ctx, "PP-OCRv5 高精度识字包已就绪", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onCancelPaddleOcrDownload = {
                                container.ocrModelManager.cancelDownload()
                            },
                            onDeletePaddleOcr = {
                                scope.launch { container.paddleOcrEngine.reset() }
                                container.ocrModelManager.deleteModel {
                                    mainHandler.post {
                                        Toast.makeText(ctx, "已移除 PP-OCRv5 识字包", Toast.LENGTH_SHORT).show()
                                    }
                                }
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
                            onOpenFullHub = { openFullLensHub(ctx) },
                            onDismiss = { dismissStage() },
                        )
                    }

                    OverlayMode.RESULT_CARD -> {
                        val ui = resultUiState.value
                        if (ui != null) {
                            val container = (ctx.applicationContext as YorozuyaApplication).container
                            FloatingResultCardOverlay(
                                state = ui,
                                onCopy = {
                                    copyToClipboard(ctx, ui.translatedText.ifBlank { ui.sourceText })
                                    showCardCopiedFeedback()
                                },
                                onWordPick = {
                                    val text = ui.sourceText.ifBlank { ui.translatedText }
                                    if (text.isNotBlank()) {
                                        if (ui.pinned) applyPinnedWindowMode(false, ui.placement)
                                        openQuickComposer(initialText = text)
                                    }
                                },
                                onTogglePin = {
                                    val nextPinned = !ui.pinned
                                    val updatedPlacement = if (nextPinned) {
                                        ui.placement.copy(
                                            x = lastUnpinnedCardX ?: ui.placement.x,
                                            y = lastUnpinnedCardY ?: ui.placement.y,
                                        )
                                    } else {
                                        ui.placement
                                    }
                                    resultUiState.value = ui.copy(pinned = nextPinned, placement = updatedPlacement)
                                    applyPinnedWindowMode(nextPinned, updatedPlacement)
                                },
                                onToggleReadingMode = {
                                    val nextMode = if (ui.readingMode == LensReadingMode.LEARNING) {
                                        LensReadingMode.NORMAL
                                    } else {
                                        LensReadingMode.LEARNING
                                    }
                                    resultUiState.value = ui.copy(readingMode = nextMode)
                                    scope.launch {
                                        container.screenLensPreferences.update { it.copy(readingMode = nextMode) }
                                    }
                                },
                                onToggleResultStyle = {
                                    val nextStyle = if (ui.resultStyle == LensResultStyle.IN_PLACE) {
                                        LensResultStyle.FLOATING_BESIDE
                                    } else {
                                        LensResultStyle.IN_PLACE
                                    }
                                    val anchor = ui.targetRect
                                    val nextPlacement = if (anchor != null) {
                                        computeCardPlacement(ctx, anchor, nextStyle)
                                    } else {
                                        ui.placement
                                    }
                                    lastUnpinnedCardX = nextPlacement.x
                                    lastUnpinnedCardY = nextPlacement.y
                                    resultUiState.value = ui.copy(resultStyle = nextStyle, placement = nextPlacement)
                                    scope.launch {
                                        container.screenLensPreferences.update { it.copy(resultStyle = nextStyle) }
                                    }
                                },
                                onAdjustTargetRect = { newScreenRect ->
                                    handleInlineRectAdjusted(newScreenRect)
                                },
                                onSpeakText = { text -> speakJapanese(ctx, text) },
                                onSaveCropImage = {
                                    if (resultUiState.value?.savingCropImage == true) return@FloatingResultCardOverlay
                                    val bmp = activeCroppedBitmap?.takeIf { !it.isRecycled } ?: run {
                                        val rect = ui.targetRect
                                        val frozen = activeFrozenBitmap
                                        if (rect != null && frozen != null && !frozen.isRecycled) {
                                            val (sw, sh) = getScreenSizePx(ctx)
                                            cropBitmapSafely(frozen, rect, sw, sh).also { setCroppedBitmap(it) }
                                        } else {
                                            null
                                        }
                                    }
                                    if (bmp == null) {
                                        showCardFeedback("当前暂无选区截图", isError = true)
                                    } else {
                                        resultUiState.value = resultUiState.value?.copy(savingCropImage = true)
                                        scope.launch {
                                            val res = saveBitmapToGallery(ctx, bmp)
                                            resultUiState.value = resultUiState.value?.copy(
                                                savingCropImage = false,
                                                cropImageSaved = res.isSuccess || (resultUiState.value?.cropImageSaved == true),
                                            )
                                            if (res.isSuccess) {
                                                if (latestConfig.hapticFeedback) LensHaptics.confirm(stageView)
                                                showCardFeedback("已保存选区截图到相册")
                                            } else {
                                                showCardFeedback("保存失败：${res.exceptionOrNull()?.message ?: "未知错误"}", isError = true)
                                            }
                                        }
                                    }
                                },
                                onUnpinnedPositionChanged = { x, y ->
                                    lastUnpinnedCardX = x
                                    lastUnpinnedCardY = y
                                },
                                onPinnedWindowDrag = { dx, dy ->
                                    movePinnedWindowBy(dx, dy)
                                },
                                onCardSizeChanged = { widthPx, heightPx ->
                                    customCardWidthPx = widthPx
                                    customCardHeightPx = heightPx
                                    val latest = resultUiState.value
                                    if (latest != null) {
                                        val nextPlacement = latest.placement.copy(
                                            x = lastUnpinnedCardX ?: latest.placement.x,
                                            y = lastUnpinnedCardY ?: latest.placement.y,
                                            width = widthPx,
                                            customHeightPx = heightPx,
                                            maxHeight = heightPx?.coerceAtLeast(latest.placement.maxHeight)
                                                ?: latest.placement.maxHeight,
                                        )
                                        resultUiState.value = latest.copy(placement = nextPlacement)
                                        if (latest.pinned) {
                                            resizePinnedWindowTo(widthPx, heightPx)
                                        }
                                    }
                                },
                                onPinnedWindowResize = { widthPx, heightPx ->
                                    resizePinnedWindowTo(widthPx, heightPx)
                                },
                                onResetCardSize = {
                                    customCardWidthPx = null
                                    customCardHeightPx = null
                                    val latest = resultUiState.value
                                    if (latest != null) {
                                        val anchor = latest.targetRect
                                        val autoPlacement = if (anchor != null) {
                                            computeCardPlacement(ctx, anchor, latest.resultStyle)
                                        } else {
                                            val (sw, sh) = getScreenSizePx(ctx)
                                            val defaultW = dpToPx(ctx, 360).coerceAtMost(sw - dpToPx(ctx, 28))
                                            latest.placement.copy(
                                                width = defaultW,
                                                customHeightPx = null,
                                                maxHeight = (sh * 0.56f).roundToInt(),
                                            )
                                        }
                                        val finalPlacement = if (latest.pinned) {
                                            autoPlacement.copy(
                                                x = stageParams?.x ?: autoPlacement.x,
                                                y = stageParams?.y ?: autoPlacement.y,
                                            )
                                        } else {
                                            lastUnpinnedCardX = autoPlacement.x
                                            lastUnpinnedCardY = autoPlacement.y
                                            autoPlacement
                                        }
                                        resultUiState.value = latest.copy(placement = finalPlacement)
                                        if (latest.pinned) {
                                            resizePinnedWindowTo(finalPlacement.width, null)
                                        }
                                    }
                                },
                                onDeepRead = {
                                    val bmp = activeCroppedBitmap
                                    if (bmp != null && !bmp.isRecycled) {
                                        if (ui.pinned) applyPinnedWindowMode(false, ui.placement)
                                        startDeepReadCard(
                                            croppedBitmap = bmp,
                                            ocrHint = ui.sourceText,
                                            placement = ui.placement,
                                            targetRect = ui.targetRect,
                                            resultStyle = ui.resultStyle,
                                        )
                                    }
                                },
                                onRetranslateSource = { editedText ->
                                    if (ui.pinned) applyPinnedWindowMode(false, ui.placement)
                                    showResultCardAndTranslate(
                                        sourcePrefix = "重译",
                                        sourceText = editedText,
                                        placement = ui.placement,
                                        croppedBitmap = activeCroppedBitmap,
                                        targetRect = ui.targetRect,
                                        resultStyle = ui.resultStyle,
                                        trustLevel = LensTextTrustLevel.ACCESSIBILITY_EXACT,
                                        isFromOcr = false,
                                    )
                                },
                                onRequestUnpinForEdit = {
                                    if (ui.pinned) {
                                        resultUiState.value = ui.copy(pinned = false)
                                        applyPinnedWindowMode(false, ui.placement)
                                    }
                                },
                                onSaveRecord = {
                                    scope.launch {
                                        val saved = container.screenTranslationEngine.saveToRecords(
                                            sourceText = ui.sourceText,
                                            translatedText = ui.translatedText,
                                            croppedBitmap = activeCroppedBitmap,
                                        )
                                        if (saved.isSuccess) {
                                            resultUiState.value = resultUiState.value?.copy(savedSuccess = true)
                                            if (latestConfig.hapticFeedback) LensHaptics.confirm(stageView)
                                            showCardFeedback("已存入万事屋记录本")
                                        } else {
                                            showCardFeedback("保存失败：${saved.exceptionOrNull()?.message ?: "未知错误"}", isError = true)
                                        }
                                    }
                                },
                                onRecrop = {
                                    if (ui.pinned) applyPinnedWindowMode(false, ui.placement)
                                    startFrozenCropMode(
                                        initialBoxScreenSpace = ui.targetRect,
                                        reuseActiveFrozenFrame = activeFrozenBitmap != null && !activeFrozenBitmap!!.isRecycled,
                                    )
                                },
                                onDownloadPaddleOcr = {
                                    resultUiState.value = resultUiState.value?.copy(showPaddleOcrDownloadNudge = false)
                                    Toast.makeText(ctx, "开始后台下载 PP-OCRv5 高精度识字包…", Toast.LENGTH_SHORT).show()
                                    container.ocrModelManager.download {
                                        mainHandler.post {
                                            Toast.makeText(ctx, "PP-OCRv5 高精度识字包已就绪，下次识字自动启用", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                onSwitchTargetLanguage = { langCode ->
                                    scope.launch {
                                        container.screenLensPreferences.update { it.copy(targetLanguage = langCode) }
                                    }
                                    latestConfig = latestConfig.copy(targetLanguage = langCode)
                                    if (ui.pinned) applyPinnedWindowMode(false, ui.placement)
                                    showResultCardAndTranslate(
                                        sourcePrefix = "切语种",
                                        sourceText = ui.sourceText,
                                        placement = ui.placement,
                                        croppedBitmap = activeCroppedBitmap,
                                        targetRect = ui.targetRect,
                                        resultStyle = ui.resultStyle,
                                        trustLevel = ui.trustLevel,
                                        isFromOcr = false,
                                    )
                                },
                                onOpenFxWithAmount = { amount ->
                                    if (ui.pinned) applyPinnedWindowMode(false, ui.placement)
                                    openWorkbenchTool(
                                        tool = FloatingWorkbenchTool.FX_TAX,
                                        prefillContext = "${ui.sourceText}\n${ui.translatedText}",
                                        prefillJpyAmount = amount,
                                    )
                                },
                                onAskWithContext = { ctxText ->
                                    if (ui.pinned) applyPinnedWindowMode(false, ui.placement)
                                    openWorkbenchTool(
                                        tool = FloatingWorkbenchTool.ASK_YOROZUYA,
                                        prefillContext = ctxText,
                                    )
                                },
                                onReplyInComposer = { replySource ->
                                    if (ui.pinned) applyPinnedWindowMode(false, ui.placement)
                                    openQuickComposer(initialText = replySource)
                                },
                                onDismiss = { dismissStage() },
                            )
                        }
                    }

                    OverlayMode.FROZEN_CROP -> {
                        val frozen = activeFrozenBitmap
                        if (frozen != null && !frozen.isRecycled) {
                            val container = (ctx.applicationContext as YorozuyaApplication).container
                            val (screenW, screenH) = getScreenSizePx(ctx)
                            FrozenCropOverlay(
                                frozenBitmap = frozen,
                                initialBox = frozenCropInitialBoxState.value,
                                lastCropRect = lastCropRectBitmapSpace,
                                ocrBlocks = frozenCropOcrBlocksState.value,
                                savingImage = frozenSavingImageState.value,
                                savedImage = frozenSavedImageState.value,
                                pickingWords = frozenPickingWordsState.value,
                                feedback = frozenFeedbackState.value,
                                onBoxChanged = {
                                    if (frozenSavedImageState.value) {
                                        frozenSavedImageState.value = false
                                    }
                                },
                                onTranslateRect = { rect ->
                                    lastCropRectBitmapSpace = rect
                                    val cropped = cropBitmapDirect(frozen, rect)
                                    if (cropIntoComposerPending) {
                                        cropIntoComposerPending = false
                                        scope.launch {
                                            val ocr = container.localOcrEngine.recognizeRegion(
                                                bitmap = cropped,
                                                qualityMode = latestConfig.ocrQualityMode,
                                                engineType = latestConfig.ocrEngineType,
                                            ).getOrNull()
                                            val text = ocr?.fullText.orEmpty().trim()
                                            if (text.isBlank()) {
                                                Toast.makeText(ctx, "选区未识别到文字，已返回快译窗", Toast.LENGTH_SHORT).show()
                                                openQuickComposer(initialText = composerUiState.value.sourceText)
                                            } else {
                                                openQuickComposer(initialText = text)
                                            }
                                        }
                                    } else {
                                        val screenRect = scaleBitmapRectToScreen(rect, frozen.width, frozen.height, screenW, screenH)
                                        val style = latestConfig.resultStyle
                                        val placement = computeCardPlacement(ctx, screenRect, style)
                                        activeTranslationJob?.cancel()
                                        activeTranslationJob = scope.launch {
                                            translateCroppedImageRegion(
                                                cropped = cropped,
                                                sourcePrefix = "选区",
                                                placement = placement,
                                                targetRect = screenRect,
                                                resultStyle = style,
                                            )
                                        }
                                    }
                                },
                                onSaveImageRect = { rect ->
                                    if (frozenSavingImageState.value) return@FrozenCropOverlay
                                    lastCropRectBitmapSpace = rect
                                    val cropped = cropBitmapDirect(frozen, rect)
                                    frozenSavingImageState.value = true
                                    scope.launch {
                                        val res = saveBitmapToGallery(ctx, cropped)
                                        frozenSavingImageState.value = false
                                        if (res.isSuccess) {
                                            frozenSavedImageState.value = true
                                            if (latestConfig.hapticFeedback) LensHaptics.confirm(stageView)
                                            showFrozenFeedback("已保存选区截图到相册")
                                        } else {
                                            showFrozenFeedback("保存失败：${res.exceptionOrNull()?.message ?: "未知错误"}", isError = true)
                                        }
                                    }
                                },
                                onPickWordsRect = { rect ->
                                    if (frozenPickingWordsState.value) return@FrozenCropOverlay
                                    lastCropRectBitmapSpace = rect
                                    val cropped = cropBitmapDirect(frozen, rect)
                                    frozenPickingWordsState.value = true
                                    scope.launch {
                                        try {
                                            val ocr = container.localOcrEngine.recognizeRegion(
                                                bitmap = cropped,
                                                qualityMode = latestConfig.ocrQualityMode,
                                                engineType = latestConfig.ocrEngineType,
                                            ).getOrNull()
                                            val text = ocr?.fullText.orEmpty()
                                            if (text.isBlank()) {
                                                showFrozenFeedback("选区内未识别到文字，可拖大选框或点「精读」", isError = true)
                                            } else {
                                                if (latestConfig.hapticFeedback) LensHaptics.confirm(stageView)
                                                openQuickComposer(initialText = text)
                                            }
                                        } finally {
                                            frozenPickingWordsState.value = false
                                        }
                                    }
                                },
                                onDeepReadRect = { rect ->
                                    lastCropRectBitmapSpace = rect
                                    val cropped = cropBitmapDirect(frozen, rect)
                                    val screenRect = scaleBitmapRectToScreen(rect, frozen.width, frozen.height, screenW, screenH)
                                    val style = latestConfig.resultStyle
                                    val placement = computeCardPlacement(ctx, screenRect, style)
                                    // 0ms 复用后台已扫出的同区域 OCR 段落作为提示，点击「精读」瞬间弹出译卡流式输出
                                    val instantHint = frozenCropOcrBlocksState.value
                                        .filter { node ->
                                            node.rect.left < rect.right && node.rect.right > rect.left &&
                                                node.rect.top < rect.bottom && node.rect.bottom > rect.top
                                        }
                                        .joinToString("\n") { it.text }
                                        .takeIf { it.isNotBlank() }
                                    startDeepReadCard(
                                        croppedBitmap = cropped,
                                        ocrHint = instantHint,
                                        placement = placement,
                                        targetRect = screenRect,
                                        resultStyle = style,
                                    )
                                },
                                onDismiss = { dismissStage() },
                            )
                        }
                    }

                    OverlayMode.FULL_SCREEN_OVERLAY -> {
                        val container = (ctx.applicationContext as YorozuyaApplication).container
                        FullScreenBilingualOverlay(
                            blocks = fullScreenBlocks,
                            scanning = fullScreenScanningState.value,
                            readingMode = configState.value.readingMode,
                            displayMode = configState.value.fullScreenDisplayMode,
                            mainPaneOnly = configState.value.fullScreenMainPaneOnly,
                            screenSummary = fullScreenSummaryState.value,
                            summaryLoading = fullScreenSummaryLoadingState.value,
                            fontSizeSp = configState.value.resultFontSize.sp,
                            onRescan = { startFullScreenBilingual() },
                            onToggleDisplayMode = { nextMode ->
                                scope.launch {
                                    container.screenLensPreferences.update { it.copy(fullScreenDisplayMode = nextMode) }
                                }
                            },
                            onToggleMainPaneOnly = {
                                val nextVal = !latestConfig.fullScreenMainPaneOnly
                                latestConfig = latestConfig.copy(fullScreenMainPaneOnly = nextVal)
                                scope.launch {
                                    container.screenLensPreferences.update { it.copy(fullScreenMainPaneOnly = nextVal) }
                                }
                                startFullScreenBilingual()
                            },
                            onRequestSummary = { generateFullScreenSummary() },
                            onEditBlockInComposer = { srcText ->
                                openQuickComposer(initialText = srcText)
                            },
                            onCopySingle = { text ->
                                copyToClipboard(ctx, text)
                                Toast.makeText(ctx, "已复制该段", Toast.LENGTH_SHORT).show()
                            },
                            onAskScreen = { screenCtx ->
                                openWorkbenchTool(
                                    tool = FloatingWorkbenchTool.ASK_YOROZUYA,
                                    prefillContext = screenCtx,
                                )
                            },
                            onCopyAll = {
                                val combined = fullScreenBlocks.joinToString("\n\n") { item ->
                                    if (item.translated.isNotBlank()) "${item.node.text}\n${item.translated}"
                                    else item.node.text
                                }
                                copyToClipboard(ctx, combined)
                                Toast.makeText(ctx, "已复制全屏双语内容", Toast.LENGTH_SHORT).show()
                            },
                            onSpeakText = { text -> speakJapanese(ctx, text) },
                            onDismiss = { dismissStage() },
                        )
                    }

                    OverlayMode.QUICK_COMPOSER -> {
                        val container = (ctx.applicationContext as YorozuyaApplication).container
                        QuickComposerOverlay(
                            state = composerUiState.value,
                            onSourceChanged = { updateComposerSource(it) },
                            onSelectTargetLanguage = { code ->
                                composerUiState.value = composerUiState.value.copy(
                                    targetLanguageCode = code,
                                    collisionHint = null,
                                )
                                scope.launch {
                                    container.screenLensPreferences.update { it.copy(targetLanguage = code) }
                                }
                                scheduleComposerTranslate(debounceMs = 60L)
                            },
                            onToggleFavoriteLanguage = { code ->
                                val curFavs = configState.value.favoriteTargetLanguages
                                val nextFavs = if (code in curFavs && curFavs.size > 2) curFavs - code else (curFavs + code).distinct()
                                composerUiState.value = composerUiState.value.copy(favoriteTargetCodes = nextFavs)
                                scope.launch {
                                    container.screenLensPreferences.update { it.copy(favoriteTargetLanguages = nextFavs) }
                                }
                            },
                            onSwapLanguages = { swapComposerLanguages() },
                            onSelectTone = { tone ->
                                composerUiState.value = composerUiState.value.copy(tone = tone)
                                scheduleComposerTranslate(debounceMs = 60L)
                            },
                            onOutputEdited = { edited ->
                                composerUiState.value = composerUiState.value.copy(translatedText = edited)
                            },
                            onPasteClipboard = {
                                val clip = readClipboardText(ctx)
                                if (clip.isNullOrBlank()) {
                                    Toast.makeText(ctx, "剪贴板暂无文本", Toast.LENGTH_SHORT).show()
                                } else {
                                    updateComposerSource(clip)
                                }
                            },
                            onPickScreenParagraphs = {
                                startParagraphPicker()
                            },
                            onCropIntoComposer = {
                                cropIntoComposerPending = true
                                startFrozenCropMode()
                            },
                            onCopyOutput = { text ->
                                copyToClipboard(ctx, text)
                                Toast.makeText(ctx, "已复制译文", Toast.LENGTH_SHORT).show()
                            },
                            onFillBackOutput = { text ->
                                fillBackTextToHostApp(text)
                            },
                            onSpeakText = { text -> speakJapanese(ctx, text) },
                            onAskWithComposer = { text ->
                                openWorkbenchTool(
                                    tool = FloatingWorkbenchTool.ASK_YOROZUYA,
                                    prefillContext = text,
                                )
                            },
                            onDismiss = { dismissStage() },
                        )
                    }

                    OverlayMode.PARAGRAPH_PICKER -> ScreenParagraphPickerOverlay(
                        blocks = paragraphPickerBlocksState.value,
                        onCopySelected = { text ->
                            copyToClipboard(ctx, text)
                            Toast.makeText(ctx, "已复制选中段落", Toast.LENGTH_SHORT).show()
                            dismissStage()
                        },
                        onSendToComposer = { text ->
                            openQuickComposer(initialText = text)
                        },
                        onDismiss = { dismissStage() },
                    )

                    OverlayMode.ASK_TOOL -> {
                        val container = (ctx.applicationContext as YorozuyaApplication).container
                        FloatingAskOverlay(
                            state = askUiState.value,
                            onQuestionChanged = { q -> askUiState.value = askUiState.value.copy(question = q) },
                            onRemoveContext = { askUiState.value = askUiState.value.copy(screenContext = "") },
                            onSubmitQuestion = { q -> submitFloatingAsk(q) },
                            onCopyAnswer = { ans ->
                                copyToClipboard(ctx, ans)
                                Toast.makeText(ctx, "已复制回答", Toast.LENGTH_SHORT).show()
                            },
                            onSaveAnswer = { q, ans ->
                                scope.launch {
                                    val saved = container.screenTranslationEngine.saveToRecords(
                                        sourceText = q.ifBlank { askUiState.value.screenContext },
                                        translatedText = ans,
                                        croppedBitmap = null,
                                    )
                                    Toast.makeText(
                                        ctx,
                                        if (saved.isSuccess) "已存入万事屋记录本" else "保存失败",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onReplyInComposer = { ans ->
                                openQuickComposer(initialText = ans)
                            },
                            onDismiss = { dismissStage() },
                        )
                    }

                    OverlayMode.FX_CARD_TOOL -> FloatingFxAndCardOverlay(
                        state = fxCardUiState.value,
                        onCopyText = { text ->
                            copyToClipboard(ctx, text)
                            Toast.makeText(ctx, "已复制", Toast.LENGTH_SHORT).show()
                        },
                        onDismiss = { dismissStage() },
                    )

                    OverlayMode.QUICK_NOTE_TOOL -> {
                        val container = (ctx.applicationContext as YorozuyaApplication).container
                        FloatingQuickNoteOverlay(
                            state = quickNoteUiState.value,
                            onUpdate = { transform -> quickNoteUiState.value = transform(quickNoteUiState.value) },
                            onSave = {
                                val st = quickNoteUiState.value
                                quickNoteUiState.value = st.copy(saving = true)
                                scope.launch {
                                    val rate = runCatching { container.pocketToolConfigStore.currentConfig().jpyToCnyRate }
                                        .getOrDefault(0.048)
                                    val res = container.screenTranslationEngine.saveQuickNoteEntry(
                                        title = st.title,
                                        isTodo = st.isTodo,
                                        timeHint = st.timeHint,
                                        amountHint = st.amountHint,
                                        noteBody = st.noteBody,
                                        tags = st.selectedTags.toList(),
                                        jpyToCnyRate = rate,
                                    )
                                    quickNoteUiState.value = quickNoteUiState.value.copy(
                                        saving = false,
                                        saved = res.isSuccess,
                                    )
                                    if (res.isSuccess) {
                                        Toast.makeText(ctx, "已存入万事记", Toast.LENGTH_SHORT).show()
                                        delay(420L)
                                        dismissStage()
                                    } else {
                                        Toast.makeText(ctx, "保存失败：${res.exceptionOrNull()?.message}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onDismiss = { dismissStage() },
                        )
                    }

                    OverlayMode.FOLDABLE_WORKBENCH -> {
                        val container = (ctx.applicationContext as YorozuyaApplication).container
                        FoldableSideWorkbenchOverlay(
                            activeTab = foldableWorkbenchTabState.value,
                            onSelectTab = { tab ->
                                foldableWorkbenchTabState.value = tab
                                if (tab == FoldableWorkbenchTab.READER && fullScreenBlocks.isEmpty() && !fullScreenScanningState.value) {
                                    startFullScreenBilingual(keepInFoldablePane = true)
                                }
                            },
                            composerState = composerUiState.value,
                            fullScreenBlocks = fullScreenBlocks,
                            fullScreenScanning = fullScreenScanningState.value,
                            screenSummary = fullScreenSummaryState.value,
                            summaryLoading = fullScreenSummaryLoadingState.value,
                            askState = askUiState.value,
                            fxCardState = fxCardUiState.value,
                            quickNoteState = quickNoteUiState.value,
                            onComposerSourceChanged = { updateComposerSource(it) },
                            onComposerTargetLanguage = { code ->
                                composerUiState.value = composerUiState.value.copy(
                                    targetLanguageCode = code,
                                    collisionHint = null,
                                )
                                scope.launch { container.screenLensPreferences.update { it.copy(targetLanguage = code) } }
                                scheduleComposerTranslate(debounceMs = 60L)
                            },
                            onComposerToggleFav = { code ->
                                val curFavs = configState.value.favoriteTargetLanguages
                                val nextFavs = if (code in curFavs && curFavs.size > 2) curFavs - code else (curFavs + code).distinct()
                                composerUiState.value = composerUiState.value.copy(favoriteTargetCodes = nextFavs)
                                scope.launch { container.screenLensPreferences.update { it.copy(favoriteTargetLanguages = nextFavs) } }
                            },
                            onComposerSwap = { swapComposerLanguages() },
                            onComposerTone = { tone ->
                                composerUiState.value = composerUiState.value.copy(tone = tone)
                                scheduleComposerTranslate(debounceMs = 60L)
                            },
                            onComposerOutputEdited = { edited ->
                                composerUiState.value = composerUiState.value.copy(translatedText = edited)
                            },
                            onPasteClipboard = {
                                val clip = readClipboardText(ctx)
                                if (!clip.isNullOrBlank()) updateComposerSource(clip)
                                else Toast.makeText(ctx, "剪贴板暂无文本", Toast.LENGTH_SHORT).show()
                            },
                            onPickScreenParagraphs = { startParagraphPicker() },
                            onCropIntoComposer = {
                                cropIntoComposerPending = true
                                startFrozenCropMode()
                            },
                            onCopyText = { text ->
                                copyToClipboard(ctx, text)
                                Toast.makeText(ctx, "已复制", Toast.LENGTH_SHORT).show()
                            },
                            onFillBackOutput = { text -> fillBackTextToHostApp(text) },
                            onSpeakText = { text -> speakJapanese(ctx, text) },
                            onRescanReader = { startFullScreenBilingual(keepInFoldablePane = true) },
                            onRequestSummary = { generateFullScreenSummary() },
                            onAskQuestionChanged = { q -> askUiState.value = askUiState.value.copy(question = q) },
                            onAskWithContext = { c -> askUiState.value = askUiState.value.copy(screenContext = c) },
                            onAskRemoveContext = { askUiState.value = askUiState.value.copy(screenContext = "") },
                            onAskSubmit = { q -> submitFloatingAsk(q) },
                            onSaveAskAnswer = { q, ans ->
                                scope.launch {
                                    val saved = container.screenTranslationEngine.saveToRecords(q, ans, null)
                                    Toast.makeText(ctx, if (saved.isSuccess) "已存入记录本" else "保存失败", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onQuickNoteUpdate = { transform -> quickNoteUiState.value = transform(quickNoteUiState.value) },
                            onQuickNoteSave = {
                                val st = quickNoteUiState.value
                                quickNoteUiState.value = st.copy(saving = true)
                                scope.launch {
                                    val rate = runCatching { container.pocketToolConfigStore.currentConfig().jpyToCnyRate }
                                        .getOrDefault(0.048)
                                    val res = container.screenTranslationEngine.saveQuickNoteEntry(
                                        title = st.title,
                                        isTodo = st.isTodo,
                                        timeHint = st.timeHint,
                                        amountHint = st.amountHint,
                                        noteBody = st.noteBody,
                                        tags = st.selectedTags.toList(),
                                        jpyToCnyRate = rate,
                                    )
                                    quickNoteUiState.value = quickNoteUiState.value.copy(saving = false, saved = res.isSuccess)
                                    Toast.makeText(ctx, if (res.isSuccess) "已写入万事记" else "保存失败", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onBackToRadial = { openRadialMenu() },
                            onDismiss = { dismissStage() },
                        )
                    }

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
                            val style = latestConfig.resultStyle
                            showResultCardAndTranslate(
                                sourcePrefix = "取字查译",
                                sourceText = text,
                                placement = computeCardPlacement(ctx, centerRect, style),
                                croppedBitmap = null,
                                targetRect = centerRect,
                                resultStyle = style,
                            )
                        },
                        onSpeakSelected = { text -> speakJapanese(ctx, text) },
                        onDismiss = { dismissStage() },
                    )
                }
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
            targetWidth,
            targetHeight,
            overlayWindowType,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = targetX
            y = targetY
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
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
        JapaneseTtsPlayer.stop()
        activeTranslationJob?.cancel()
        composerJob?.cancel()
        askJob?.cancel()
        summaryJob?.cancel()
        cropIntoComposerPending = false
        dragOcrJob?.cancel()
        dragPointHitJob?.cancel()
        frozenCropOcrJob?.cancel()
        frozenFeedbackClearJob?.cancel()
        cardFeedbackClearJob?.cancel()
        cardCopiedClearJob?.cancel()
        dragOcrScanningState.value = false
        dragOcrCandidatesState.value = emptyList()
        dragDockTargetState.value = DragDockTarget.NONE
        lastSnappedNodeKey = null
        cachedOcrNodesSnapshot = emptyList()
        frozenCropInitialBoxState.value = null
        frozenCropOcrBlocksState.value = emptyList()
        frozenSavingImageState.value = false
        frozenSavedImageState.value = false
        frozenPickingWordsState.value = false
        frozenFeedbackState.value = null
        fullScreenScanningState.value = false
        overlayModeState.value = OverlayMode.NONE
        resultUiState.value = null
        fullScreenBlocks.clear()
        recycleDragSnapshotBitmap()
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
        JapaneseTtsPlayer.stop()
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

    private fun computeCardPlacement(
        context: Context,
        targetRect: ScreenRect,
        resultStyle: LensResultStyle = latestConfig.resultStyle,
    ): FloatingCardPlacement {
        val (sw, sh) = getScreenSizePx(context)
        val density = context.resources.displayMetrics.density
        val safeTop = dpToPx(context, 42)
        val safeBottom = dpToPx(context, 42)
        val base = when (resultStyle) {
            LensResultStyle.IN_PLACE -> FloatingPositionCalculator.placeInPlaceCard(
                targetRect = targetRect,
                screenWidthPx = sw,
                screenHeightPx = sh,
                density = density,
                safeTopPx = safeTop,
                safeBottomPx = safeBottom,
            )
            LensResultStyle.FLOATING_BESIDE -> FloatingPositionCalculator.placeResultCard(
                targetRect = targetRect,
                screenWidthPx = sw,
                screenHeightPx = sh,
                density = density,
                safeTopPx = safeTop,
                safeBottomPx = safeBottom,
                avoidFoldHinge = latestConfig.avoidFoldHinge,
            )
        }
        val savedW = customCardWidthPx
        val savedH = customCardHeightPx
        if (savedW == null && savedH == null) return base
        val marginPx = dpToPx(context, 12)
        val minW = dpToPx(context, 248)
        val maxW = (sw - marginPx * 2).coerceAtLeast(minW)
        val minH = dpToPx(context, 168)
        val maxH = (sh * 0.76f).roundToInt().coerceAtLeast(minH)
        val finalW = (savedW ?: base.width).coerceIn(minW, maxW)
        val finalH = savedH?.coerceIn(minH, maxH)
        val clampedX = base.x.coerceIn(marginPx, (sw - finalW - marginPx).coerceAtLeast(marginPx))
        val clampedY = if (finalH != null) {
            base.y.coerceIn(safeTop, (sh - safeBottom - finalH).coerceAtLeast(safeTop))
        } else {
            base.y
        }
        return base.copy(
            x = clampedX,
            y = clampedY,
            width = finalW,
            customHeightPx = finalH,
            maxHeight = finalH?.coerceAtLeast(base.maxHeight) ?: base.maxHeight,
        )
    }

    private fun scaleBitmapRectToScreen(
        rect: ScreenRect,
        bmpW: Int,
        bmpH: Int,
        screenW: Int,
        screenH: Int,
    ): ScreenRect {
        val sx = screenW.toFloat() / bmpW.coerceAtLeast(1)
        val sy = screenH.toFloat() / bmpH.coerceAtLeast(1)
        val l = (rect.left * sx).roundToInt().coerceIn(0, (screenW - 2).coerceAtLeast(0))
        val t = (rect.top * sy).roundToInt().coerceIn(0, (screenH - 2).coerceAtLeast(0))
        val r = (rect.right * sx).roundToInt().coerceIn(l + 1, screenW)
        val b = (rect.bottom * sy).roundToInt().coerceIn(t + 1, screenH)
        return ScreenRect(l, t, r, b)
    }

    private fun mapScreenRectToBitmap(
        rect: ScreenRect,
        screenW: Int,
        screenH: Int,
        bmpW: Int,
        bmpH: Int,
    ): ScreenRect {
        val sx = bmpW.toFloat() / screenW.coerceAtLeast(1)
        val sy = bmpH.toFloat() / screenH.coerceAtLeast(1)
        val l = (rect.left * sx).roundToInt().coerceIn(0, (bmpW - 2).coerceAtLeast(0))
        val t = (rect.top * sy).roundToInt().coerceIn(0, (bmpH - 2).coerceAtLeast(0))
        val r = (rect.right * sx).roundToInt().coerceIn(l + 1, bmpW)
        val b = (rect.bottom * sy).roundToInt().coerceIn(t + 1, bmpH)
        return ScreenRect(l, t, r, b)
    }

    private fun recycleDragSnapshotBitmap() {
        // Android 8+ 由 ART NativeAllocationRegistry 自动回收，避免与后台 ML Kit OCR 并发 recycle 崩溃
        dragSnapshotBitmap = null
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
        activeCroppedBitmap = bmp
    }

    private fun recycleCroppedBitmap() {
        activeCroppedBitmap = null
    }

    private fun recycleFrozenBitmap() {
        activeFrozenBitmap = null
    }

    private suspend fun saveBitmapToGallery(context: Context, bitmap: Bitmap): Result<Unit> {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                check(!bitmap.isRecycled) { "截图缓存已释放，请重新框选" }
                val fileName = "yorozuya_lens_${System.currentTimeMillis()}.png"
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Yorozuya")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("无法创建相册图片条目")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG 写入失败" }
                    } ?: error("无法打开相册写入流")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                        resolver.update(uri, done, null, null)
                    }
                } catch (t: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw t
                }
            }
        }
        return result
    }

    private fun copyToClipboard(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("yorozuya_screen_lens", text))
    }

    private fun speakJapanese(context: Context, text: String) {
        if (text.isBlank()) return
        val lang = if (
            dev.yorozuya.app.core.translate.LocalTranslateEngine.resolveMlKitSourceLanguage(text) ==
            com.google.mlkit.nl.translate.TranslateLanguage.CHINESE
        ) {
            dev.yorozuya.app.core.speech.TtsLang.ZH
        } else {
            dev.yorozuya.app.core.speech.TtsLang.JA
        }
        JapaneseTtsPlayer.toggleSpeak(context, text, slow = false, lang = lang)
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
