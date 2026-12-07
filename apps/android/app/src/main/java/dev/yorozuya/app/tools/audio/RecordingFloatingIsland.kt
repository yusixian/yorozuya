package dev.yorozuya.app.tools.audio

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.yorozuya.app.AppForegroundTracker
import dev.yorozuya.app.MainActivity
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.tools.lens.ScreenLensRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 后台灵动录音胶囊：
 * - 当长录音进行中（录音中/已暂停）且 App 切到后台时，自动在屏幕顶部显示墨玉灵动胶囊；
 * - 支持水平拖拽避开挖孔/摄像头；点按展开控制卡片（记重点 / 暂停继续 / 结束 / 回应用 + 实时字幕预览）；
 * - 返回 App 或结束录音时自动收起卸载，零内存与触摸泄漏。
 */
object RecordingFloatingIsland {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var observeJob: Job? = null
    private var appContext: Context? = null

    private var hostWindowManager: WindowManager? = null
    private var rootView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var attachedWithA11yOverlay: Boolean = false

    private var isExpanded: Boolean = false
    private var horizontalOffsetPx: Int = 0
    private var markToastUntilMs: Long = 0L

    // 收起态控件引用
    private var collapsedContainer: View? = null
    private var collapsedDot: View? = null
    private var collapsedBars: List<View> = emptyList()
    private var collapsedTimer: TextView? = null
    private var collapsedChunkBadge: TextView? = null

    // 展开态控件引用
    private var expandedContainer: View? = null
    private var expandedDot: View? = null
    private var expandedTitle: TextView? = null
    private var expandedTimer: TextView? = null
    private var expandedMeta: TextView? = null
    private var expandedProgressTrack: View? = null
    private var expandedProgressFill: View? = null
    private var expandedSubtitleBox: View? = null
    private var expandedSubtitleSource: TextView? = null
    private var expandedSubtitleZh: TextView? = null
    private var expandedMarkBtn: TextView? = null
    private var expandedToggleBtn: TextView? = null

    private var dotPulseAnimator: ObjectAnimator? = null
    private var lastRenderedState: RecordingUiState = RecordingUiState()

    fun startObserving(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        if (observeJob?.isActive == true) return
        observeJob = scope.launch {
            combine(
                AudioRecordingService.state,
                AppForegroundTracker.isInForeground,
                RecordingKeepAliveHelper.displayMode,
            ) { recState, inForeground, mode ->
                Triple(recState, inForeground, mode)
            }.collect { (recState, inForeground, _) ->
                lastRenderedState = recState
                val active = recState.phase == RecordingPhase.RECORDING || recState.phase == RecordingPhase.PAUSED
                val shouldShowCapsule = RecordingKeepAliveHelper.resolveEffectiveDisplay(appCtx) ==
                    EffectiveRecordingDisplay.FLOATING_CAPSULE
                if (active && !inForeground && shouldShowCapsule) {
                    ensureMounted(appCtx)
                    bindState(recState)
                } else {
                    if (!active) {
                        isExpanded = false
                        markToastUntilMs = 0L
                    }
                    detachWindow()
                }
            }
        }
    }

    fun stopObserving() {
        observeJob?.cancel()
        observeJob = null
        mainHandler.post {
            isExpanded = false
            markToastUntilMs = 0L
            detachWindow()
        }
    }

    fun refreshVisibility(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        mainHandler.post {
            val recState = AudioRecordingService.state.value
            val active = recState.phase == RecordingPhase.RECORDING || recState.phase == RecordingPhase.PAUSED
            val inForeground = AppForegroundTracker.isInForeground.value
            val shouldShowCapsule = RecordingKeepAliveHelper.resolveEffectiveDisplay(appCtx) ==
                EffectiveRecordingDisplay.FLOATING_CAPSULE
            if (active && !inForeground && shouldShowCapsule) {
                ensureMounted(appCtx)
                bindState(recState)
            } else {
                detachWindow()
            }
        }
    }

    private fun resolveOverlayHost(appCtx: Context): Pair<Context, Boolean>? {
        val a11yContext = ScreenLensRuntime.accessibilityBridge as? Context
        if (a11yContext != null) {
            return a11yContext to true
        }
        val canDraw = runCatching { Settings.canDrawOverlays(appCtx) }.getOrDefault(false)
        return if (canDraw) appCtx to false else null
    }

    private fun ensureMounted(appCtx: Context) {
        val (hostCtx, useA11y) = resolveOverlayHost(appCtx) ?: run {
            detachWindow()
            return
        }
        if (rootView != null && attachedWithA11yOverlay == useA11y) return
        if (rootView != null) detachWindow()

        val wm = hostCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val container = buildIslandRoot(hostCtx)
        val type = when {
            useA11y -> WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else -> @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = horizontalOffsetPx
            y = resolveTopY(hostCtx)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val added = runCatching { wm.addView(container, lp) }.isSuccess
        if (!added) return

        hostWindowManager = wm
        rootView = container
        layoutParams = lp
        attachedWithA11yOverlay = useA11y
        applyExpandedMode(expanded = isExpanded, animate = false)
        startDotPulse()
    }

    private fun detachWindow() {
        stopDotPulse()
        val wm = hostWindowManager
        val view = rootView
        hostWindowManager = null
        rootView = null
        layoutParams = null
        collapsedContainer = null
        collapsedDot = null
        collapsedBars = emptyList()
        collapsedTimer = null
        collapsedChunkBadge = null
        expandedContainer = null
        expandedDot = null
        expandedTitle = null
        expandedTimer = null
        expandedMeta = null
        expandedProgressTrack = null
        expandedProgressFill = null
        expandedSubtitleBox = null
        expandedSubtitleSource = null
        expandedSubtitleZh = null
        expandedMarkBtn = null
        expandedToggleBtn = null
        if (wm != null && view != null) {
            runCatching { wm.removeViewImmediate(view) }
        }
    }

    private fun resolveTopY(context: Context): Int {
        val statusRes = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        val statusBarPx = if (statusRes > 0) context.resources.getDimensionPixelSize(statusRes) else dp(context, 28f)
        // 紧贴状态栏下方轻盈悬停，视觉接近原生灵动岛又避免与系统下拉冲突
        return (statusBarPx + dp(context, 6f)).coerceAtLeast(dp(context, 28f))
    }

    private fun buildIslandRoot(ctx: Context): View {
        val frame = object : FrameLayout(ctx) {
            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (event.action == MotionEvent.ACTION_OUTSIDE && isExpanded) {
                    setExpanded(false)
                    return true
                }
                return super.onTouchEvent(event)
            }
        }

        val collapsed = buildCollapsedPill(ctx)
        val expanded = buildExpandedCard(ctx)
        expanded.visibility = View.GONE

        collapsedContainer = collapsed
        expandedContainer = expanded
        frame.addView(collapsed)
        frame.addView(expanded)
        return frame
    }

    private fun buildCollapsedPill(ctx: Context): View {
        val pill = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 12f), dp(ctx, 7f), dp(ctx, 12f), dp(ctx, 7f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(ctx, 999f).toFloat()
                setColor(Color.parseColor("#EE161412"))
                setStroke(dp(ctx, 1f), Color.parseColor("#38FFFFFF"))
            }
            elevation = dp(ctx, 8f).toFloat()
        }

        val dot = View(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COLOR_VERMILION)
            }
        }
        collapsedDot = dot
        pill.addView(dot, LinearLayout.LayoutParams(dp(ctx, 8f), dp(ctx, 8f)))

        // 3 条微型声波柱
        val waveRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val bars = List(3) { idx ->
            View(ctx).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(ctx, 2f).toFloat()
                    setColor(COLOR_WARM_GOLD)
                }
                val lp = LinearLayout.LayoutParams(dp(ctx, 2.5f), dp(ctx, if (idx == 1) 12f else 7f)).apply {
                    marginStart = dp(ctx, if (idx == 0) 7f else 2.5f)
                }
                waveRow.addView(this, lp)
            }
        }
        collapsedBars = bars
        pill.addView(waveRow)

        val timer = TextView(ctx).apply {
            setTextColor(Color.parseColor("#F5F1EA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.MONOSPACE
            text = "00:00"
        }
        collapsedTimer = timer
        pill.addView(
            timer,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = dp(ctx, 8f)
            },
        )

        val chunkBadge = TextView(ctx).apply {
            setTextColor(COLOR_SAGE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.DEFAULT_BOLD
            visibility = View.GONE
        }
        collapsedChunkBadge = chunkBadge
        pill.addView(
            chunkBadge,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = dp(ctx, 6f)
            },
        )

        // 支持轻点展开 + 水平拖拽避开挖孔
        var downRawX = 0f
        var startOffsetX = 0
        var dragged = false
        val touchSlop = dp(ctx, 6f)
        pill.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    startOffsetX = horizontalOffsetPx
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downRawX).roundToInt()
                    if (!dragged && abs(dx) > touchSlop) {
                        dragged = true
                    }
                    if (dragged) {
                        val maxShift = (ctx.resources.displayMetrics.widthPixels * 0.34f).roundToInt()
                        horizontalOffsetPx = (startOffsetX + dx).coerceIn(-maxShift, maxShift)
                        updateWindowPosition()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) {
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        setExpanded(true)
                    }
                    true
                }
                else -> false
            }
        }
        return pill
    }

    private fun buildExpandedCard(ctx: Context): View {
        val screenW = ctx.resources.displayMetrics.widthPixels
        val cardWidth = (screenW - dp(ctx, 28f)).coerceAtMost(dp(ctx, 324f))

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 14f), dp(ctx, 12f), dp(ctx, 14f), dp(ctx, 12f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(ctx, 22f).toFloat()
                setColor(Color.parseColor("#F5161412"))
                setStroke(dp(ctx, 1f), Color.parseColor("#32FFFFFF"))
            }
            elevation = dp(ctx, 14f).toFloat()
            layoutParams = FrameLayout.LayoutParams(cardWidth, FrameLayout.LayoutParams.WRAP_CONTENT)
        }

        // 顶行：呼吸点 + 标题 + 计时 + 收起按钮
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dot = View(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COLOR_VERMILION)
            }
        }
        expandedDot = dot
        header.addView(dot, LinearLayout.LayoutParams(dp(ctx, 9f), dp(ctx, 9f)))

        val titleView = TextView(ctx).apply {
            setTextColor(Color.parseColor("#F5F1EA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            text = "万事屋录音中"
        }
        expandedTitle = titleView
        header.addView(
            titleView,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(ctx, 8f)
                marginEnd = dp(ctx, 8f)
            },
        )

        val timerView = TextView(ctx).apply {
            setTextColor(COLOR_WARM_GOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.MONOSPACE
            text = "00:00"
        }
        expandedTimer = timerView
        header.addView(timerView)

        val collapseBtn = TextView(ctx).apply {
            text = "收起"
            setTextColor(Color.parseColor("#A8A095"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(ctx, 8f), dp(ctx, 4f), dp(ctx, 4f), dp(ctx, 4f))
            setOnClickListener { setExpanded(false) }
        }
        header.addView(
            collapseBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = dp(ctx, 6f)
            },
        )
        card.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // 次行：当前分段进度 + 落盘/重点数 + 4 分钟切片进度条
        val metaView = TextView(ctx).apply {
            setTextColor(Color.parseColor("#B5ADA2"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            text = "第 1 段录制中 · 00:00 / 04:00"
        }
        expandedMeta = metaView
        card.addView(
            metaView,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(ctx, 4f)
            },
        )

        val progressTrack = FrameLayout(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(ctx, 99f).toFloat()
                setColor(Color.parseColor("#1FFFFFFF"))
            }
        }
        val progressFill = View(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(ctx, 99f).toFloat()
                setColor(COLOR_WARM_GOLD)
            }
        }
        progressTrack.addView(progressFill, FrameLayout.LayoutParams(dp(ctx, 8f), FrameLayout.LayoutParams.MATCH_PARENT))
        expandedProgressTrack = progressTrack
        expandedProgressFill = progressFill
        card.addView(
            progressTrack,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 4f)).apply {
                topMargin = dp(ctx, 6f)
            },
        )

        // 实时双语字幕预览（有内容时自动展示）
        val subBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 10f), dp(ctx, 7f), dp(ctx, 10f), dp(ctx, 7f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(ctx, 12f).toFloat()
                setColor(Color.parseColor("#24FFFFFF"))
            }
            visibility = View.GONE
        }
        val subSource = TextView(ctx).apply {
            setTextColor(Color.parseColor("#D5CEC4"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val subZh = TextView(ctx).apply {
            setTextColor(Color.parseColor("#FFF8EE"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        expandedSubtitleSource = subSource
        expandedSubtitleZh = subZh
        expandedSubtitleBox = subBox
        subBox.addView(subSource)
        subBox.addView(
            subZh,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(ctx, 2f)
            },
        )
        card.addView(
            subBox,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(ctx, 8f)
            },
        )

        // 底行 4 按钮：记重点 / 暂停(继续) / 结束 / 回应用
        val actionRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val markBtn = buildActionButton(
            ctx = ctx,
            label = "记重点",
            bgColor = Color.parseColor("#2EE0A865"),
            textColor = COLOR_WARM_GOLD,
        ) {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            appContext?.let { c -> AudioRecordingService.sendAction(c, AudioRecordingService.ACTION_MARK) }
            markToastUntilMs = System.currentTimeMillis() + 1400L
            bindState(lastRenderedState)
            mainHandler.postDelayed({ bindState(lastRenderedState) }, 1450L)
        }
        expandedMarkBtn = markBtn

        val toggleBtn = buildActionButton(
            ctx = ctx,
            label = "暂停",
            bgColor = Color.parseColor("#22FFFFFF"),
            textColor = Color.parseColor("#F5F1EA"),
        ) {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            val paused = lastRenderedState.phase == RecordingPhase.PAUSED
            val action = if (paused) AudioRecordingService.ACTION_RESUME else AudioRecordingService.ACTION_PAUSE
            appContext?.let { c -> AudioRecordingService.sendAction(c, action) }
        }
        expandedToggleBtn = toggleBtn

        val stopBtn = buildActionButton(
            ctx = ctx,
            label = "结束",
            bgColor = Color.parseColor("#33E04A38"),
            textColor = Color.parseColor("#FF8A7A"),
        ) {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            appContext?.let { c -> AudioRecordingService.sendAction(c, AudioRecordingService.ACTION_STOP) }
            setExpanded(false)
        }

        val openAppBtn = buildActionButton(
            ctx = ctx,
            label = "回应用",
            bgColor = Color.parseColor("#22FFFFFF"),
            textColor = Color.parseColor("#F5F1EA"),
        ) {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            setExpanded(false)
            appContext?.let { c ->
                val intent = Intent(c, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    putExtra(AudioRecordingService.EXTRA_OPEN_AUDIO_TOOL, true)
                }
                runCatching { c.startActivity(intent) }
            }
        }

        listOf(markBtn, toggleBtn, stopBtn, openAppBtn).forEachIndexed { idx, btn ->
            actionRow.addView(
                btn,
                LinearLayout.LayoutParams(0, dp(ctx, 34f), 1f).apply {
                    if (idx > 0) marginStart = dp(ctx, 6f)
                },
            )
        }
        card.addView(
            actionRow,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(ctx, 10f)
            },
        )
        return card
    }

    private fun buildActionButton(
        ctx: Context,
        label: String,
        bgColor: Int,
        textColor: Int,
        onClick: (View) -> Unit,
    ): TextView = TextView(ctx).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = Typeface.DEFAULT_BOLD
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, 10f).toFloat()
            setColor(bgColor)
        }
        setOnClickListener(onClick)
    }

    private fun setExpanded(expanded: Boolean) {
        if (isExpanded == expanded) return
        isExpanded = expanded
        applyExpandedMode(expanded = expanded, animate = true)
    }

    private fun applyExpandedMode(expanded: Boolean, animate: Boolean) {
        val collapsed = collapsedContainer ?: return
        val expandedView = expandedContainer ?: return
        collapsed.visibility = if (expanded) View.GONE else View.VISIBLE
        expandedView.visibility = if (expanded) View.VISIBLE else View.GONE
        if (animate) {
            val target = if (expanded) expandedView else collapsed
            target.alpha = 0f
            target.scaleX = 0.94f
            target.scaleY = 0.94f
            target.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(150L)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .start()
        }
        updateWindowPosition()
    }

    private fun updateWindowPosition() {
        val wm = hostWindowManager ?: return
        val view = rootView ?: return
        val lp = layoutParams ?: return
        lp.x = if (isExpanded) 0 else horizontalOffsetPx
        runCatching { wm.updateViewLayout(view, lp) }
    }

    private fun bindState(state: RecordingUiState) {
        val ctx = rootView?.context ?: return
        val isPaused = state.phase == RecordingPhase.PAUSED
        val dotColor = if (isPaused) COLOR_AMBER else COLOR_VERMILION
        val timeText = TimeUtil.formatDurationMs(state.elapsedMs)

        (collapsedDot?.background as? GradientDrawable)?.setColor(dotColor)
        (expandedDot?.background as? GradientDrawable)?.setColor(dotColor)

        collapsedTimer?.text = timeText
        expandedTimer?.text = timeText

        // 微型声波柱实时随音量跳动
        val level = if (isPaused) 0.12f else state.amplitudeLevel.coerceIn(0.12f, 1f)
        val factors = floatArrayOf(0.65f, 1f, 0.78f)
        collapsedBars.forEachIndexed { idx, bar ->
            val hPx = dp(ctx, 5f + 10f * level * factors[idx])
            val lp = bar.layoutParams
            if (lp != null && lp.height != hPx) {
                lp.height = hPx
                bar.layoutParams = lp
            }
        }

        val formatted = RecordingNotificationFormatter.format(state, AudioRecordingService.CHUNK_ROTATE_INTERVAL_MS)

        // 收起态右侧小角标
        val now = System.currentTimeMillis()
        val markJustAdded = now < markToastUntilMs
        collapsedChunkBadge?.let { badge ->
            when {
                markJustAdded -> {
                    badge.text = "已标重点"
                    badge.setTextColor(COLOR_WARM_GOLD)
                    badge.visibility = View.VISIBLE
                }
                isPaused -> {
                    badge.text = "暂停"
                    badge.setTextColor(COLOR_AMBER)
                    badge.visibility = View.VISIBLE
                }
                else -> {
                    badge.text = "第${state.savedChunkCount + 1}段 ${formatted.chunkPercent}%"
                    badge.setTextColor(COLOR_SAGE)
                    badge.visibility = View.VISIBLE
                }
            }
        }

        // 展开态信息（与系统 Live Update 保持同一数据源）
        expandedTitle?.text = formatted.title
        expandedMeta?.text = formatted.segmentSummary

        expandedProgressTrack?.let { track ->
            val trackWidth = track.width.takeIf { it > 0 } ?: dp(ctx, 290f)
            val fillWidth = ((trackWidth * formatted.chunkPercent) / 100f).roundToInt().coerceIn(dp(ctx, 6f), trackWidth)
            expandedProgressFill?.let { fill ->
                val lp = fill.layoutParams
                if (lp != null && lp.width != fillWidth) {
                    lp.width = fillWidth
                    fill.layoutParams = lp
                }
            }
        }

        expandedMarkBtn?.text = if (markJustAdded) "已记重点" else "记重点"
        expandedToggleBtn?.text = if (isPaused) "继续" else "暂停"

        // 展开态实时字幕预览
        val partialSrc = state.partialTranscript.trim()
        val partialZh = state.partialTranslatedText.trim()
        val lastLine = state.subtitles.lastOrNull()
        val srcText = partialSrc.ifBlank { lastLine?.sourceText.orEmpty() }
        val zhText = if (partialSrc.isNotBlank()) partialZh else lastLine?.translatedText.orEmpty()
        if (state.liveSubtitlesActive && !state.liveAsrPaused && (srcText.isNotBlank() || zhText.isNotBlank())) {
            expandedSubtitleBox?.visibility = View.VISIBLE
            expandedSubtitleSource?.apply {
                text = srcText
                visibility = if (srcText.isNotBlank()) View.VISIBLE else View.GONE
            }
            expandedSubtitleZh?.apply {
                text = zhText.ifBlank { srcText }
                visibility = if (zhText.isNotBlank()) View.VISIBLE else View.GONE
            }
        } else {
            expandedSubtitleBox?.visibility = View.GONE
        }

        // 暂停时停止呼吸动画，录音时恢复
        if (isPaused) {
            dotPulseAnimator?.pause()
            collapsedDot?.alpha = 0.85f
        } else if (dotPulseAnimator?.isPaused == true) {
            dotPulseAnimator?.resume()
        }
    }

    private fun startDotPulse() {
        stopDotPulse()
        val dot = collapsedDot ?: return
        dotPulseAnimator = ObjectAnimator.ofFloat(dot, View.ALPHA, 0.35f, 1f).apply {
            duration = 850L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }
    }

    private fun stopDotPulse() {
        dotPulseAnimator?.cancel()
        dotPulseAnimator = null
    }

    private fun dp(ctx: Context, dpVal: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dpVal, ctx.resources.displayMetrics).roundToInt()

    private val COLOR_VERMILION = Color.parseColor("#E04A38")
    private val COLOR_AMBER = Color.parseColor("#D89C4E")
    private val COLOR_WARM_GOLD = Color.parseColor("#E8BA7A")
    private val COLOR_SAGE = Color.parseColor("#86B89A")
}
