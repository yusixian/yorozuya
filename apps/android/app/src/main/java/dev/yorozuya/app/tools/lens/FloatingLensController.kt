package dev.yorozuya.app.tools.lens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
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

private enum class OverlayMode {
    NONE,
    DRAGGING,
    RADIAL_MENU,
    RESULT_CARD,
    FROZEN_CROP,
    FULL_SCREEN_OVERLAY,
    WORD_PICKER,
}

/**
 * 双宿主屏幕翻译悬浮控制器：
 * - 窗口 1（常驻极轻）：仅包住贴边 6dp 半隐琥珀耳标，配置 systemGestureExclusionRects 防侧滑返回冲突。
 * - 窗口 2（按需挂载）：拖出磁吸高亮 / 4 键轮盘 / 译文浮卡 / 冻结框选 / 全屏双语 / 取字弹层。
 * - 支持区分「贴边纵向滑动调停靠高度」与「横向拉出 > 36dp 进选区翻译」，防误触。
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

    private var stageView: ComposeView? = null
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
    private val dockOnRightState = mutableStateOf(true)
    private val semiHiddenState = mutableStateOf(false)
    private val projectionActiveState = mutableStateOf(false)
    private val overlayModeState = mutableStateOf(OverlayMode.NONE)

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
                dockView?.visibility = android.view.View.VISIBLE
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
                dockOnRightState.value = latestConfig.dockOnRight
                createDockWindow(context)
                ScreenLensRuntime.setFloatingVisibility(visible = true, stashed = false)
                scheduleIdleSemiHide()

                launch {
                    container.screenLensPreferences.configFlow.collect { cfg ->
                        latestConfig = cfg
                        dockOnRightState.value = cfg.dockOnRight
                        if (!cfg.edgeAutoHide) {
                            semiHiddenState.value = false
                        }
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
                        dockView?.visibility = if (isSensitive) android.view.View.GONE else android.view.View.VISIBLE
                        if (isSensitive) dismissStage()
                    }
                }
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
                EdgeDockHandleView(
                    dockOnRight = dockOnRightState.value,
                    semiHidden = semiHiddenState.value,
                    projectionActive = projectionActiveState.value,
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

                    longPressRunnable?.let { mainHandler.removeCallbacks(it) }
                    longPressRunnable = Runnable {
                        if (!isDraggingLens && !isAdjustingDockY) {
                            longPressFired = true
                            LensHaptics.confirm(v)
                            dispatchQuickAction(latestConfig.longPressAction)
                        }
                    }
                    mainHandler.postDelayed(longPressRunnable!!, 320L)
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (longPressFired) return@setOnTouchListener true

                    if (!isDraggingLens && !isAdjustingDockY) {
                        val pulledInward = if (latestConfig.dockOnRight) -dx else dx
                        if (pulledInward > pullOutThresholdPx) {
                            longPressRunnable?.let { mainHandler.removeCallbacks(it) }
                            isDraggingLens = true
                            cachedNodesSnapshot = ScreenLensRuntime.snapshotAccessibilityNodes(context.packageName)
                            LensHaptics.tickSnap(v)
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
                                if (hit != null) LensHaptics.tickSnap(v)
                            }
                        } else {
                            dragSnappedNode.value = null
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    longPressRunnable?.let { mainHandler.removeCallbacks(it) }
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
                            // 区分轻点与双击（250ms 窗口）
                            val now = System.currentTimeMillis()
                            if (now - lastTapAtMs < 250L) {
                                pendingSingleTapRunnable?.let { mainHandler.removeCallbacks(it) }
                                lastTapAtMs = 0L
                                LensHaptics.confirm(v)
                                dispatchQuickAction(latestConfig.doubleTapAction)
                            } else {
                                lastTapAtMs = now
                                pendingSingleTapRunnable = Runnable {
                                    LensHaptics.tickSnap(v)
                                    dispatchQuickAction(latestConfig.tapAction)
                                }
                                mainHandler.postDelayed(pendingSingleTapRunnable!!, 250L)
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
            focusable = false,
        )
    }

    private fun dispatchQuickAction(action: LensQuickAction) {
        when (action) {
            LensQuickAction.RADIAL_MENU -> openRadialMenu()
            LensQuickAction.FULL_SCREEN_TRANSLATE -> startFullScreenBilingual()
            LensQuickAction.FREEZE_CROP -> startFrozenCropMode()
            LensQuickAction.WORD_PICKER -> startScreenWordPicker()
        }
    }

    private fun openRadialMenu() {
        mountStageWindow(
            mode = OverlayMode.RADIAL_MENU,
            touchable = true,
            focusable = false,
        )
    }

    private fun translateNodeHit(hit: ScreenTextNode) {
        val ctx = hostContext ?: return
        val placement = computeCardPlacement(ctx, hit.rect)
        recycleCroppedBitmap()
        showResultCardAndTranslate(
            sourceLabel = "日 → 中 · 文本直读",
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
            if (latestConfig.translationMode == LensTranslationMode.LOCAL_OCR_ONLY) {
                val ocr = container.localOcrEngine.recognize(cropped).getOrNull()
                setCroppedBitmap(cropped)
                resultUiState.value = FloatingResultUiState(
                    sourceLabel = "离线取字 · ${ocr?.latencyMs ?: 0}ms",
                    sourceText = ocr?.fullText.orEmpty(),
                    translatedText = ocr?.fullText.orEmpty().ifBlank { "未在选中区域识别到文字" },
                    loading = false,
                    canDeepReadImage = true,
                    placement = placement,
                )
                mountStageWindow(OverlayMode.RESULT_CARD, touchable = true, focusable = false)
                return@launch
            }

            // 先本地 ML Kit OCR，拿文字走极速流式翻译；若无字则直接走 VLM 精读
            val ocr = container.localOcrEngine.recognize(cropped).getOrNull()
            val recognized = ocr?.fullText.orEmpty()
            if (recognized.isNotBlank()) {
                showResultCardAndTranslate(
                    sourceLabel = "图片识字 · AI 译文",
                    sourceText = recognized,
                    placement = placement,
                    croppedBitmap = cropped,
                )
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
            mountStageWindow(OverlayMode.FROZEN_CROP, touchable = true, focusable = false)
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
            // 无可读无障碍节点时（如漫画/游戏），自动无缝切入冻结框选截译
            startFrozenCropMode()
            return
        }

        fullScreenBlocks.clear()
        blocks.forEach { fullScreenBlocks += FullScreenTranslatedBlock(node = it, translated = "", loading = true) }
        mountStageWindow(OverlayMode.FULL_SCREEN_OVERLAY, touchable = true, focusable = false)

        activeTranslationJob?.cancel()
        activeTranslationJob = scope.launch {
            blocks.mapIndexed { idx, node ->
                async {
                    val res = container.screenTranslationEngine.translateTextStream(
                        sourceText = node.text,
                        targetLanguage = latestConfig.targetLanguage,
                        showFuriganaHint = false,
                        modelOverride = latestConfig.fastModelOverride,
                    ) { delta, _ ->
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
            mountStageWindow(OverlayMode.WORD_PICKER, touchable = true, focusable = false)
            return
        }

        // 无障碍拿不到文本时，截屏离线 OCR 取字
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
                mountStageWindow(OverlayMode.WORD_PICKER, touchable = true, focusable = false)
            }
        }
    }

    private fun showResultCardAndTranslate(
        sourceLabel: String,
        sourceText: String,
        placement: FloatingCardPlacement,
        croppedBitmap: Bitmap?,
    ) {
        val ctx = hostContext ?: return
        val container = (ctx.applicationContext as YorozuyaApplication).container
        setCroppedBitmap(croppedBitmap)

        resultUiState.value = FloatingResultUiState(
            sourceLabel = sourceLabel,
            sourceText = sourceText,
            translatedText = "",
            loading = true,
            canDeepReadImage = croppedBitmap != null,
            placement = placement,
        )
        mountStageWindow(OverlayMode.RESULT_CARD, touchable = true, focusable = false)

        activeTranslationJob?.cancel()
        activeTranslationJob = scope.launch {
            val res = container.screenTranslationEngine.translateTextStream(
                sourceText = sourceText,
                targetLanguage = latestConfig.targetLanguage,
                showFuriganaHint = latestConfig.showFuriganaHint,
                modelOverride = latestConfig.fastModelOverride,
            ) { delta, furigana ->
                mainHandler.post {
                    resultUiState.value = resultUiState.value?.copy(
                        translatedText = delta,
                        furiganaLine = furigana,
                    )
                }
            }
            resultUiState.value = resultUiState.value?.copy(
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

        resultUiState.value = FloatingResultUiState(
            sourceLabel = "选区精读 · 多模态",
            sourceText = ocrHint.orEmpty(),
            translatedText = "",
            loading = true,
            canDeepReadImage = false,
            placement = placement,
        )
        mountStageWindow(OverlayMode.RESULT_CARD, touchable = true, focusable = false)

        activeTranslationJob?.cancel()
        activeTranslationJob = scope.launch {
            val res = container.screenTranslationEngine.deepReadImageStream(
                bitmap = croppedBitmap,
                ocrHint = ocrHint,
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

    private fun mountStageWindow(
        mode: OverlayMode,
        touchable: Boolean,
        focusable: Boolean,
    ) {
        val ctx = hostContext ?: return
        val wm = windowManager ?: return
        overlayModeState.value = mode

        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!focusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE

        val existing = stageView
        val existingParams = stageParams
        if (existing != null && existingParams != null) {
            existingParams.flags = flags
            runCatching { wm.updateViewLayout(existing, existingParams) }
            return
        }

        val lifecycle = OverlayLifecycleOwner().apply { onCreateAndResume() }
        val view = ComposeView(ctx).apply {
            lifecycle.attachTo(this)
            setContent {
                when (overlayModeState.value) {
                    OverlayMode.NONE -> Unit

                    OverlayMode.DRAGGING -> DragHighlightOverlay(
                        pointerX = dragPointerX.floatValue,
                        pointerY = dragPointerY.floatValue,
                        snappedNode = dragSnappedNode.value,
                        inStashZone = dragInStashZone.value,
                    )

                    OverlayMode.RADIAL_MENU -> {
                        val (sw, _) = getScreenSizePx(ctx)
                        val anchorY = if (isFoldExpanded(ctx, sw)) {
                            latestConfig.dockYFractionInner
                        } else {
                            latestConfig.dockYFractionOuter
                        }
                        RadialArcMenuOverlay(
                            dockOnRight = dockOnRightState.value,
                            anchorYFraction = anchorY,
                            projectionActive = projectionActiveState.value,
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
                                        overlayModeState.value = OverlayMode.WORD_PICKER
                                    }
                                },
                                onTogglePin = {
                                    val nextPinned = !ui.pinned
                                    resultUiState.value = ui.copy(pinned = nextPinned)
                                },
                                onDeepRead = {
                                    val bmp = activeCroppedBitmap
                                    if (bmp != null && !bmp.isRecycled) {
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
                                                sourceLabel = "选区译文",
                                                sourceText = text,
                                                placement = placement,
                                                croppedBitmap = cropped,
                                            )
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
                        onDismiss = { dismissStage() },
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
                                sourceLabel = "取字查译",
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

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        stageView = view
        stageLifecycle = lifecycle
        stageParams = params
        runCatching { wm.addView(view, params) }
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
        idleHideJob = scope.launch {
            delay(2000L)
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
