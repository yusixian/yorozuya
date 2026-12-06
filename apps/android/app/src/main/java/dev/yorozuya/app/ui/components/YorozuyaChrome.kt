package dev.yorozuya.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.yorozuya.app.core.theme.LocalYorozuyaColors

/**
 * 轻量圆角搜索框（对齐 fold-v2-workspace .search：36dp 高度，柔和暖炭底色 + 细发丝边框）。
 */
@Composable
fun YorozuyaSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val textColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(extColors.inputSurface)
            .border(1.dp, extColors.hairline, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = mutedColor.copy(alpha = 0.85f),
            modifier = Modifier.size(15.dp),
        )
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodySmall,
                    color = mutedColor.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = textColor,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                ),
                cursorBrush = SolidColor(extColors.brandWarm),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onValueChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "清空",
                    tint = mutedColor,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

/**
 * 沉静内嵌输入框（替代厚重的默认 Material 3 OutlinedTextField，对齐 fold-v2-camera .note-box & .fu-input）。
 */
@Composable
fun YorozuyaTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minHeight: Dp = 40.dp,
    cornerRadius: Dp = 12.dp,
) {
    val extColors = LocalYorozuyaColors.current
    val textColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = minHeight)
            .clip(RoundedCornerShape(cornerRadius))
            .background(extColors.inputSurface)
            .border(1.dp, extColors.hairline, RoundedCornerShape(cornerRadius))
            .padding(horizontal = 13.dp, vertical = if (singleLine) 10.dp else 11.dp),
        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodySmall,
                color = mutedColor.copy(alpha = 0.78f),
                maxLines = if (singleLine) 1 else 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = TextStyle(
                color = textColor,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            ),
            cursorBrush = SolidColor(extColors.brandWarm),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * 无边框胶囊标签栏（对齐 fold-v2-workspace .tabs：选中态 #26221E 胶囊，未选中纯文字无边框）。
 */
@Composable
fun YorozuyaPillTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { idx, label ->
            val active = idx == selectedIndex
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (active) {
                            if (extColors.isDark) Color(0xFF26221E) else Color(0xFFEAE1D4)
                        } else {
                            Color.Transparent
                        },
                    )
                    .clickable { onSelect(idx) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (active) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 内嵌分段选择器（1:1 对齐 fold-v2-settings .seg：深槽底 #13110F + 象牙白 #EFE9DE 选中滑块）。
 */
@Composable
fun YorozuyaSegmentedBar(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(extColors.recessedSurface)
            .border(1.dp, extColors.hairline, RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, label ->
            val active = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                    )
                    .clickable { onSelect(index) }
                    .padding(horizontal = 6.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (active) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 极简圆角幽灵图标按钮（对齐 .icon-ghost：30dp 方圆角 + 4% 柔光底）。
 */
@Composable
fun YorozuyaGhostIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    tint: Color? = null,
    size: Dp = 32.dp,
) {
    val extColors = LocalYorozuyaColors.current
    val resolvedTint = tint ?: if (active) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(9.dp))
            .background(
                when {
                    active -> extColors.brandWarm.copy(alpha = 0.18f)
                    extColors.isDark -> Color(0x0AF4EFE6)
                    else -> Color(0x0D1F1C19)
                },
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = resolvedTint,
            modifier = Modifier.size(15.dp),
        )
    }
}

/**
 * 精致弹簧拨动开关（替代笨重刺眼的默认 Material 3 白色大开关）：
 * 42dp × 24dp，开启态焦糖琥珀柔光轨道 + 象牙圆珠，关闭态深炭凹槽 + 暖灰圆珠。
 */
@Composable
fun YorozuyaSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val extColors = LocalYorozuyaColors.current
    val trackColor by animateColorAsState(
        targetValue = when {
            checked -> extColors.brandWarm
            extColors.isDark -> Color(0xFF2B2621)
            else -> Color(0xFFDCD3C5)
        },
        animationSpec = tween(180),
        label = "switchTrack",
    )
    val thumbColor by animateColorAsState(
        targetValue = when {
            checked -> Color(0xFFFFFBF4)
            extColors.isDark -> Color(0xFF9C9387)
            else -> Color(0xFFFFFFFF)
        },
        animationSpec = tween(180),
        label = "switchThumb",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 18.dp else 0.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "switchOffset",
    )

    Box(
        modifier = modifier
            .width(42.dp)
            .height(24.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (enabled) trackColor else trackColor.copy(alpha = 0.4f))
            .border(
                width = 1.dp,
                color = if (checked) Color.Transparent else extColors.hairline.copy(alpha = if (extColors.isDark) 0.16f else 1f),
                shape = RoundedCornerShape(999.dp),
            )
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(18.dp)
                .clip(CircleShape)
                .background(thumbColor),
        )
    }
}

/**
 * 轻量圆角状态徽章（对齐 .pill-ok / .pill-warm）。
 */
@Composable
fun YorozuyaStatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.15f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = color,
            maxLines = 1,
        )
    }
}

/**
 * 象牙白主操作胶囊按钮（对齐 .pill-btn / .add-pill / .cta-primary）。
 */
@Composable
fun YorozuyaIvoryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    pill: Boolean = true,
    height: Dp = 34.dp,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
) {
    val extColors = LocalYorozuyaColors.current
    val shape = RoundedCornerShape(if (pill) 999.dp else 13.dp)
    val effectiveContainer = if (enabled) containerColor else extColors.cardSurface
    val effectiveContent = if (enabled) contentColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    Row(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(effectiveContainer)
            .then(
                if (!enabled) Modifier.border(1.dp, extColors.hairline, shape) else Modifier,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (pill) 13.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = effectiveContent,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = effectiveContent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 轻量描边次操作按钮（对齐 .ghost-btn / .btn-sub / .cta-sub）。
 */
@Composable
fun YorozuyaGhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 34.dp,
    cornerRadius: Dp = 10.dp,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color? = null,
    containerColor: Color = Color.Transparent,
) {
    val extColors = LocalYorozuyaColors.current
    val resolvedBorder = borderColor ?: extColors.hairline.copy(alpha = if (extColors.isDark) 0.14f else 1f)
    val effectiveText = if (enabled) textColor else textColor.copy(alpha = 0.4f)
    Row(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(cornerRadius))
            .background(containerColor)
            .border(1.dp, resolvedBorder, RoundedCornerShape(cornerRadius))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = effectiveText,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = effectiveText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 精致小节标题（对齐 .sec / .sec-title）。
 */
@Composable
fun YorozuyaSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
        modifier = modifier,
    )
}

/**
 * 16dp 圆角沉静容器卡片（对齐 .card：#1D1A17 + 1dp 极细发丝边）。
 */
@Composable
fun YorozuyaCard(
    modifier: Modifier = Modifier,
    padding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = extColors.cardSurface,
        border = BorderStroke(1.dp, extColors.hairline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(padding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

/**
 * 统一静奢弹窗容器（彻底替代笨重圆鼓鼓的默认 Material 3 AlertDialog）：
 * 18dp 圆角 #1D1A17 + 1dp 细发丝边 + 紧凑头栏 + 底部对齐操作条，折叠屏下最大宽 440dp 居中克制呈现。
 */
@Composable
fun YorozuyaDialog(
    title: String,
    onDismissRequest: () -> Unit,
    subtitle: String? = null,
    headerAction: (@Composable () -> Unit)? = null,
    maxWidth: Dp = 440.dp,
    scrollableBody: Boolean = false,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = maxWidth)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = extColors.cardSurface,
                border = BorderStroke(1.dp, extColors.hairline.copy(alpha = if (extColors.isDark) 0.14f else 1f)),
                shadowElevation = 18.dp,
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // 顶部标题栏
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!subtitle.isNullOrBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        headerAction?.invoke()
                    }
                    HorizontalDivider(color = extColors.hairline)

                    // 主体内容
                    val bodyMod = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .then(if (scrollableBody) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                    Column(
                        modifier = bodyMod,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        content = content,
                    )

                    // 底部操作区
                    HorizontalDivider(color = extColors.hairline)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(extColors.recessedSurface.copy(alpha = 0.55f))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                        content = actions,
                    )
                }
            }
        }
    }
}

/**
 * 带上方精致小标签的凹槽输入框（彻底替代割裂边框的默认 M3 OutlinedTextField）。
 */
@Composable
fun YorozuyaLabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    minHeight: Dp = if (singleLine) 40.dp else 72.dp,
    isPassword: Boolean = false,
) {
    val extColors = LocalYorozuyaColors.current
    val textColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = mutedColor,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = minHeight)
                .clip(RoundedCornerShape(11.dp))
                .background(extColors.recessedSurface)
                .border(1.dp, extColors.hairline.copy(alpha = if (extColors.isDark) 0.14f else 1f), RoundedCornerShape(11.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
        ) {
            if (value.isEmpty() && placeholder.isNotEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodySmall,
                    color = mutedColor.copy(alpha = 0.65f),
                    maxLines = if (singleLine) 1 else 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                textStyle = TextStyle(
                    color = textColor,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                ),
                cursorBrush = SolidColor(extColors.brandWarm),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * 轻量圆角单选胶囊（替代笨重 M3 FilterChip）。
 */
@Composable
fun YorozuyaChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary else extColors.recessedSurface,
            )
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else extColors.hairline.copy(alpha = if (extColors.isDark) 0.14f else 1f),
                shape = RoundedCornerShape(999.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/**
 * 圆角焦糖复选框（替代默认 M3 方框 Checkbox）。
 */
@Composable
fun YorozuyaCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val bg by animateColorAsState(
        targetValue = if (checked) extColors.brandWarm else extColors.recessedSurface,
        animationSpec = tween(140),
        label = "chkBg",
    )
    Box(
        modifier = modifier
            .size(20.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(
                width = 1.dp,
                color = if (checked) extColors.brandWarm else extColors.hairline.copy(alpha = if (extColors.isDark) 0.22f else 1f),
                shape = RoundedCornerShape(6.dp),
            )
            .clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = Color(0xFF161412),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/**
 * 弹窗内精致列表选项行（替代弹窗内平铺的默认 TextButton）。
 */
@Composable
fun YorozuyaDialogOptionRow(
    title: String,
    subtitle: String? = null,
    selected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(
                if (selected) extColors.brandWarm.copy(alpha = 0.14f) else extColors.recessedSurface,
            )
            .border(
                width = 1.dp,
                color = if (selected) extColors.brandWarm.copy(alpha = 0.38f) else extColors.hairline,
                shape = RoundedCornerShape(11.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) extColors.brandWarm else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = extColors.brandWarm,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * 静奢风格下拉菜单容器（统一深咖圆角与细发丝边框）。
 */
@Composable
fun YorozuyaDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        containerColor = extColors.cardSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, extColors.hairline.copy(alpha = if (extColors.isDark) 0.14f else 1f)),
        tonalElevation = 0.dp,
        shadowElevation = 10.dp,
        content = content,
    )
}

/**
 * 极简静奢细轨进度条（彻底替代带末梢圆点的原生 M3 LinearProgressIndicator）：
 * - `progress != null` 时以暖琥珀平滑过渡进度；
 * - `progress == null` 时以柔和无限扫光表现不确定加载态。
 */
@Composable
fun YorozuyaProgressBar(
    modifier: Modifier = Modifier,
    progress: Float? = null,
    height: Dp = 4.dp,
    fillColor: Color = LocalYorozuyaColors.current.brandWarm,
) {
    val extColors = LocalYorozuyaColors.current
    val trackShape = RoundedCornerShape(999.dp)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(trackShape)
            .background(extColors.recessedSurface)
            .border(0.5.dp, extColors.hairline, trackShape),
    ) {
        if (progress != null) {
            val animated by animateFloatAsState(
                targetValue = progress.coerceIn(0f, 1f),
                animationSpec = tween(durationMillis = 160),
                label = "yorozuya_progress",
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(animated)
                    .fillMaxHeight()
                    .clip(trackShape)
                    .background(fillColor),
            )
        } else {
            val transition = rememberInfiniteTransition(label = "yorozuya_indeterminate")
            val fraction by transition.animateFloat(
                initialValue = -0.35f,
                targetValue = 1.0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1150, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "yorozuya_indeterminate_offset",
            )
            val barWidth = maxWidth * 0.35f
            Box(
                modifier = Modifier
                    .offset(x = maxWidth * fraction)
                    .width(barWidth)
                    .fillMaxHeight()
                    .clip(trackShape)
                    .background(fillColor),
            )
        }
    }
}
