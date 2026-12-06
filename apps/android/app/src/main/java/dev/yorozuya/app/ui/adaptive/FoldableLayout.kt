package dev.yorozuya.app.ui.adaptive

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker

/**
 * 折叠屏工程断点规范（优先小米 18 Fold √2:1，兼顾 iPhone Duo）：
 * - COMPACT: < 600dp（外屏/直板）
 * - MEDIUM: 600..839dp（展开竖持约 680x960dp，双栏 Master-Detail）
 * - EXPANDED: >= 840dp（旋转横屏约 960x680dp，三栏工作台）
 */
enum class FoldableLayoutMode {
    COMPACT,
    MEDIUM,
    EXPANDED,
}

@Immutable
data class FoldablePosture(
    val isTabletop: Boolean = false,
    val isBookMode: Boolean = false,
    val hingeBoundsHeightPx: Int = 0,
)

fun layoutModeForWidth(width: Dp): FoldableLayoutMode = when {
    width < 600.dp -> FoldableLayoutMode.COMPACT
    width < 840.dp -> FoldableLayoutMode.MEDIUM
    else -> FoldableLayoutMode.EXPANDED
}

@Composable
fun rememberFoldablePosture(): FoldablePosture {
    val context = LocalContext.current
    var posture by remember { mutableStateOf(FoldablePosture()) }

    LaunchedEffect(context) {
        val activity = context as? Activity ?: return@LaunchedEffect
        WindowInfoTracker.getOrCreate(activity)
            .windowLayoutInfo(activity)
            .collect { info ->
                val fold = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
                posture = if (fold != null && fold.state == FoldingFeature.State.HALF_OPENED) {
                    val isHorizontal = fold.orientation == FoldingFeature.Orientation.HORIZONTAL
                    FoldablePosture(
                        isTabletop = isHorizontal,
                        isBookMode = !isHorizontal,
                        hingeBoundsHeightPx = fold.bounds.height(),
                    )
                } else {
                    FoldablePosture()
                }
            }
    }

    return posture
}

/**
 * 计算容器顶部安全避让高度：
 * - 全屏模式严格取系统上报的 systemBars / captionBar / displayCutout 最大值；
 * - 自由小窗 / 多窗口模式下，部分 OEM 在 edge-to-edge 下不把顶部「•••」拖动手柄计入 statusBars 或 captionBar，
 *   因此保底预留 >= 34.dp，防止顶部横向栏或按钮落进小窗拖动热区而无法滑动/点击。
 */
fun resolveEffectiveTopInsetDp(
    reportedSystemTopDp: Dp,
    reportedCaptionTopDp: Dp,
    reportedCutoutTopDp: Dp,
    isInMultiWindowMode: Boolean,
    freeformMinTopDp: Dp = 34.dp,
): Dp {
    val systemTop = maxOf(reportedSystemTopDp, reportedCaptionTopDp, reportedCutoutTopDp)
    return if (isInMultiWindowMode) maxOf(systemTop, freeformMinTopDp) else systemTop
}

private tailrec fun Context.findActivityOrNull(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityOrNull()
    else -> null
}

@Composable
fun rememberEffectiveTopSafeInset(): Dp {
    val context = LocalContext.current
    val density = LocalDensity.current
    val isInMultiWindow = context.findActivityOrNull()?.isInMultiWindowMode == true

    val sysTop = with(density) { WindowInsets.systemBars.getTop(density).toDp() }
    val captionTop = with(density) { WindowInsets.captionBar.getTop(density).toDp() }
    val cutoutTop = with(density) { WindowInsets.displayCutout.getTop(density).toDp() }

    return resolveEffectiveTopInsetDp(
        reportedSystemTopDp = sysTop,
        reportedCaptionTopDp = captionTop,
        reportedCutoutTopDp = cutoutTop,
        isInMultiWindowMode = isInMultiWindow,
    )
}
