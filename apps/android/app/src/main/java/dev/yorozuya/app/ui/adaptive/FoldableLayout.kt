package dev.yorozuya.app.ui.adaptive

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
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
