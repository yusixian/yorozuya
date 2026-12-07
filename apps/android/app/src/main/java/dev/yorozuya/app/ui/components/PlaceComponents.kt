package dev.yorozuya.app.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.core.places.PlaceRepository
import dev.yorozuya.app.core.places.PlaceSummary
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import kotlinx.coroutines.launch

/**
 * 通用地点实况卡片（夜喫茶 / 生成和纸双主题自适应）：
 * - 展示店名、营业状态徽章、评分、地址、电话
 * - 支持一键跳转 Google Maps 导航、一键拨号、复制地址、点开完整周营业时间弹窗
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaceSummaryCard(
    place: PlaceSummary,
    modifier: Modifier = Modifier,
    onOpenDetails: ((PlaceSummary) -> Unit)? = null,
) {
    val palette = LocalYorozuyaColors.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = RoundedCornerShape(16.dp),
        color = palette.cardSurface,
        border = BorderStroke(1.dp, palette.brandWarm.copy(alpha = 0.30f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = place.name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (place.address.isNotBlank()) {
                        Text(
                            text = place.address,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                OpenStatusBadge(openNow = place.openNow)
            }

            if (place.rating != null || !place.phoneNumber.isNullOrBlank()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (place.rating != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Star,
                                contentDescription = null,
                                tint = palette.brandWarm,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = buildString {
                                    append(String.format("%.1f", place.rating))
                                    place.userRatingCount?.let { append(" ($it)") }
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    if (!place.phoneNumber.isNullOrBlank()) {
                        Text(
                            text = place.phoneNumber,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                YorozuyaIvoryButton(
                    text = "Google Maps 导航",
                    onClick = {
                        val uri = Uri.parse(PlaceRepository.buildGoogleMapsUrl(place))
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                        }.onFailure {
                            Toast.makeText(context, "未找到可用的地图应用", Toast.LENGTH_SHORT).show()
                        }
                    },
                    icon = Icons.AutoMirrored.Outlined.OpenInNew,
                )
                if (!place.phoneNumber.isNullOrBlank()) {
                    YorozuyaGhostButton(
                        text = "拨号",
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${place.phoneNumber}")))
                            }
                        },
                        icon = Icons.Outlined.Call,
                    )
                }
                YorozuyaGhostButton(
                    text = "复制地址",
                    onClick = {
                        clipboard.setText(AnnotatedString(place.address.ifBlank { place.name }))
                        Toast.makeText(context, "已复制地点地址", Toast.LENGTH_SHORT).show()
                    },
                    icon = Icons.Outlined.ContentCopy,
                )
                if (onOpenDetails != null) {
                    YorozuyaGhostButton(
                        text = "营业时间/详情",
                        onClick = { onOpenDetails(place) },
                        icon = Icons.Outlined.CalendarMonth,
                    )
                }
            }
        }
    }
}

@Composable
fun OpenStatusBadge(openNow: Boolean?) {
    val palette = LocalYorozuyaColors.current
    val (label, color) = when (openNow) {
        true -> "营业中" to palette.success
        false -> "未营业" to MaterialTheme.colorScheme.error
        null -> "实况待查" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.14f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = color,
            )
        }
    }
}

/**
 * 按需拉取并展示 Place 完整详情（周营业时间表、电话、官网、导航与收藏）。
 */
@Composable
fun PlaceDetailDialog(
    initialPlace: PlaceSummary,
    placeRepository: PlaceRepository,
    onDismiss: () -> Unit,
    onSaveToAddressCard: ((PlaceSummary) -> Unit)? = null,
) {
    val palette = LocalYorozuyaColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var place by remember(initialPlace.placeId) { mutableStateOf(initialPlace) }
    var loading by remember(initialPlace.placeId) {
        mutableStateOf(!initialPlace.hasRichDetails && !initialPlace.placeId.startsWith("osm:"))
    }
    var errorMsg by remember(initialPlace.placeId) { mutableStateOf<String?>(null) }

    LaunchedEffect(initialPlace.placeId) {
        if (!place.hasRichDetails && !place.placeId.startsWith("osm:")) {
            loading = true
            placeRepository.getPlaceDetails(place.placeId).fold(
                onSuccess = {
                    place = it
                    loading = false
                },
                onFailure = {
                    errorMsg = it.message
                    loading = false
                },
            )
        }
    }

    YorozuyaDialog(
        title = place.name,
        onDismissRequest = onDismiss,
        subtitle = if (place.source == "cache") "来自本地缓存 · 0 API 消耗" else "Google Places 实况",
        scrollableBody = true,
        actions = {
            YorozuyaGhostButton(text = "关闭", onClick = onDismiss)
            YorozuyaIvoryButton(
                text = "在 Google Maps 打开",
                onClick = {
                    val uri = Uri.parse(PlaceRepository.buildGoogleMapsUrl(place))
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    onDismiss()
                },
                icon = Icons.AutoMirrored.Outlined.OpenInNew,
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OpenStatusBadge(openNow = place.openNow)
                place.rating?.let { r ->
                    Text(
                        text = "★ ${String.format("%.1f", r)} (${place.userRatingCount ?: 0})",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.brandWarm,
                    )
                }
            }

            if (place.address.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp).padding(top = 2.dp),
                    )
                    Text(
                        text = place.address,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            if (loading) {
                Text(
                    text = "正在拉取营业时间与联系方式…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AnimatedVisibility(visible = !errorMsg.isNullOrBlank()) {
                Text(
                    text = errorMsg.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (place.weekdayDescriptions.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.recessedSurface,
                    border = BorderStroke(1.dp, palette.hairline),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "一周营业时间",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.brandWarm,
                        )
                        place.weekdayDescriptions.forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!place.phoneNumber.isNullOrBlank()) {
                    YorozuyaGhostButton(
                        text = "拨打 ${place.phoneNumber}",
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${place.phoneNumber}")))
                            }
                        },
                        icon = Icons.Outlined.Call,
                    )
                }
                if (onSaveToAddressCard != null) {
                    YorozuyaGhostButton(
                        text = "存入地址卡",
                        onClick = {
                            scope.launch { onSaveToAddressCard(place) }
                            onDismiss()
                        },
                    )
                }
            }
        }
    }
}
