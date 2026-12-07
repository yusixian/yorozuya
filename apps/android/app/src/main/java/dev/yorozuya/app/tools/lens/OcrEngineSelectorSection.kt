package dev.yorozuya.app.tools.lens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.yorozuyaClickable
import java.util.Locale

/**
 * 全局可复用的端侧离线识字（OCR）引擎选型与 PP-OCRv5 模型包管理组件：
 * - 在「设置 → 离线与端侧引擎」与「工具箱 → 屏幕翻译」两处共用，读写同一份全局配置；
 * - 默认推荐 PP-OCRv5 高精度，未下载时自动无感回退 ML Kit 内置轻量。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OcrEngineSelectorSection(
    selectedEngine: LensOcrEngineType,
    ocrModelState: OcrModelInstallState,
    onSelectEngine: (LensOcrEngineType) -> Unit,
    onDownloadPaddleOcr: () -> Unit,
    onCancelPaddleOcrDownload: () -> Unit,
    onDeletePaddleOcr: () -> Unit,
    modifier: Modifier = Modifier,
    fallbackHintText: String = "当前模型包尚未下载：拖拽与全屏翻译仍可立即使用，会自动临时回退到「内置轻量引擎」，下载完成后自动切换。",
) {
    val extColors = LocalYorozuyaColors.current
    val isPaddleSelected = selectedEngine == LensOcrEngineType.PADDLE_PP_OCR_V5
    val isPaddleInstalled = ocrModelState is OcrModelInstallState.Installed

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 选项 1：PP-OCRv5 高精度引擎（默认推荐）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(13.dp))
                .background(
                    if (isPaddleSelected) extColors.brandWarm.copy(alpha = 0.08f)
                    else extColors.detailCanvas,
                )
                .border(
                    width = if (isPaddleSelected) 1.2.dp else 1.dp,
                    color = if (isPaddleSelected) extColors.brandWarm.copy(alpha = 0.48f) else extColors.hairline,
                    shape = RoundedCornerShape(13.dp),
                )
                .yorozuyaClickable(pressedScale = 0.99f, haptic = true) {
                    onSelectEngine(LensOcrEngineType.PADDLE_PP_OCR_V5)
                }
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OcrEngineRadioDot(selected = isPaddleSelected, activeColor = extColors.brandWarm)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "PP-OCRv5 高精度",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                        OcrEnginePill(
                            text = "推荐",
                            fg = extColors.brandWarm,
                            bg = extColors.brandWarm.copy(alpha = 0.14f),
                        )
                        if (isPaddleInstalled) {
                            OcrEnginePill(
                                text = "已就绪",
                                fg = extColors.success,
                                bg = extColors.success.copy(alpha = 0.14f),
                            )
                        }
                    }
                    Text(
                        text = "针对屏幕机器字、UI 按钮、暗底白字与密排小字优化，日 / 中 / 英混排一次精准召回。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 内嵌模型包下载/状态条
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, extColors.hairline, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = when (ocrModelState) {
                                is OcrModelInstallState.Installed -> "离线识字包已就绪 · ${String.format(Locale.US, "%.1f", ocrModelState.sizeBytes / (1024f * 1024f))} MB"
                                is OcrModelInstallState.Downloading -> "正在下载 ${ocrModelState.stepLabel} · ${(ocrModelState.progress * 100).toInt()}%"
                                is OcrModelInstallState.Error -> "下载失败，请重试"
                                OcrModelInstallState.NotInstalled -> "离线识字包 · 约 ${OcrModelManager.APPROX_TOTAL_MB_TEXT}"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (isPaddleInstalled) extColors.success else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                        Text(
                            text = when (ocrModelState) {
                                is OcrModelInstallState.Installed -> "DBNet 检测 + 多语种识别 · 本地离线运行"
                                is OcrModelInstallState.Downloading -> {
                                    val dlMb = ocrModelState.downloadedBytes / (1024f * 1024f)
                                    val totMb = ocrModelState.totalBytes / (1024f * 1024f)
                                    "已下载 ${String.format(Locale.US, "%.1f", dlMb)} / ${String.format(Locale.US, "%.1f", totMb)} MB"
                                }
                                is OcrModelInstallState.Error -> ocrModelState.message
                                OcrModelInstallState.NotInstalled -> "按需下载到本地，不占 APK 体积，全程离线运行"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    when (ocrModelState) {
                        is OcrModelInstallState.Installed -> {
                            YorozuyaGhostButton(
                                text = "移除",
                                icon = Icons.Outlined.DeleteOutline,
                                height = 30.dp,
                                onClick = onDeletePaddleOcr,
                            )
                        }
                        is OcrModelInstallState.Downloading -> {
                            YorozuyaGhostButton(
                                text = "取消",
                                height = 30.dp,
                                onClick = onCancelPaddleOcrDownload,
                            )
                        }
                        else -> {
                            YorozuyaGhostButton(
                                text = "下载",
                                icon = Icons.Outlined.Download,
                                height = 30.dp,
                                onClick = onDownloadPaddleOcr,
                            )
                        }
                    }
                }

                if (ocrModelState is OcrModelInstallState.Downloading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(extColors.hairline),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(ocrModelState.progress.coerceIn(0.04f, 1f))
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(99.dp))
                                .background(extColors.brandWarm),
                        )
                    }
                }
            }

            if (isPaddleSelected && !isPaddleInstalled) {
                Text(
                    text = fallbackHintText,
                    style = MaterialTheme.typography.labelSmall,
                    color = extColors.brandWarm,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(extColors.brandWarm.copy(alpha = 0.10f))
                        .border(1.dp, extColors.brandWarm.copy(alpha = 0.25f), RoundedCornerShape(9.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                )
            }
        }

        // 选项 2：内置轻量引擎（ML Kit）
        val isMlKitSelected = selectedEngine == LensOcrEngineType.MLKIT_LIGHT
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(13.dp))
                .background(
                    if (isMlKitSelected) extColors.brandWarm.copy(alpha = 0.08f)
                    else extColors.detailCanvas,
                )
                .border(
                    width = if (isMlKitSelected) 1.2.dp else 1.dp,
                    color = if (isMlKitSelected) extColors.brandWarm.copy(alpha = 0.48f) else extColors.hairline,
                    shape = RoundedCornerShape(13.dp),
                )
                .yorozuyaClickable(pressedScale = 0.99f, haptic = true) {
                    onSelectEngine(LensOcrEngineType.MLKIT_LIGHT)
                }
                .padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OcrEngineRadioDot(selected = isMlKitSelected, activeColor = extColors.brandWarm)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "ML Kit 内置轻量",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    OcrEnginePill(
                        text = "免下载",
                        fg = MaterialTheme.colorScheme.onSurfaceVariant,
                        bg = extColors.hairline,
                    )
                }
                Text(
                    text = "随应用内置、零额外存储占用；适合常规大号正文，小号 UI 字与暗底画面召回率较弱。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun OcrEngineRadioDot(
    selected: Boolean,
    activeColor: Color,
) {
    val borderColor = if (selected) activeColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    Box(
        modifier = Modifier
            .padding(top = 2.dp)
            .size(18.dp)
            .clip(CircleShape)
            .border(1.5.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(activeColor),
            )
        }
    }
}

@Composable
private fun OcrEnginePill(
    text: String,
    fg: Color,
    bg: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = fg,
            maxLines = 1,
            softWrap = false,
        )
    }
}
