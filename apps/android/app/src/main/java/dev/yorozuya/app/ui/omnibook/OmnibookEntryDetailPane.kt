package dev.yorozuya.app.ui.omnibook

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.core.places.PlaceFieldTier
import dev.yorozuya.app.core.places.PlaceRepository
import dev.yorozuya.app.core.places.PlaceSummary
import dev.yorozuya.app.core.quickentry.QuickEntry
import dev.yorozuya.app.core.quickentry.QuickEntryChecklistItem
import dev.yorozuya.app.core.quickentry.QuickEntryKind
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.util.UuidV7
import dev.yorozuya.app.ui.components.PlaceDetailDialog
import dev.yorozuya.app.ui.components.PlaceSummaryCard
import dev.yorozuya.app.ui.components.YorozuyaCheckbox
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaGhostIconButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaLabeledField
import dev.yorozuya.app.ui.components.YorozuyaTextField
import dev.yorozuya.app.ui.components.yorozuyaClickable
import kotlinx.coroutines.launch

/**
 * 万事记详情面板（支持直板机钻取 / 折叠屏中屏双栏 / 折叠屏展开三栏）：
 * - 动态属性三栏卡 + 金额换算卡 + 子清单勾选；
 * - 按需关联 Google Places 实况卡（复用 PlaceSummaryCard，营业状态 + 拨号 + Intent 直达 Google Maps）；
 * - 底部 `@手账待办` 上下文追问入口。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OmnibookEntryDetailPane(
    entry: QuickEntry,
    jpyToCnyRate: Double,
    placeRepository: PlaceRepository? = null,
    leadingHeaderAction: (@Composable () -> Unit)? = null,
    onToggleTodo: (String) -> Unit,
    onToggleChecklistItem: (String, String) -> Unit,
    onSaveUpdatedEntry: (QuickEntry) -> Unit,
    onAttachPlace: (String, PlaceSummary) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onAskWithOmnibook: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isEditing by remember(entry.id) { mutableStateOf(false) }
    var draftTitle by remember(entry.id, entry.title) { mutableStateOf(entry.title) }
    var draftBody by remember(entry.id, entry.body) { mutableStateOf(entry.body) }
    var draftDueAt by remember(entry.id, entry.dueAt) { mutableStateOf(entry.dueAt.orEmpty()) }
    var newChecklistText by remember(entry.id) { mutableStateOf("") }
    var isFetchingPlace by remember(entry.id) { mutableStateOf(false) }
    var showPlaceSearchDialog by remember(entry.id) { mutableStateOf(false) }
    var placeSearchQuery by remember(entry.id, entry.placeRef?.name) {
        mutableStateOf(entry.placeRef?.name.orEmpty().ifBlank { entry.title })
    }
    var placeCandidates by remember(entry.id) { mutableStateOf<List<PlaceSummary>>(emptyList()) }
    var inspectingPlace by remember(entry.id) { mutableStateOf<PlaceSummary?>(null) }
    var confirmDelete by remember(entry.id) { mutableStateOf(false) }

    fun fetchPlaceLive(query: String, autoBindFirst: Boolean) {
        val repo = placeRepository ?: return
        val q = query.trim()
        if (q.isEmpty() || isFetchingPlace) return
        scope.launch {
            isFetchingPlace = true
            val outcome = runCatching {
                repo.searchText(
                    query = q,
                    scene = "omnibook_place",
                    forceTier = PlaceFieldTier.ENTERPRISE,
                )
            }.getOrNull()
            isFetchingPlace = false
            val found = outcome?.places.orEmpty()
            if (found.isEmpty()) {
                Toast.makeText(context, outcome?.fallbackReason ?: "未找到匹配地点", Toast.LENGTH_SHORT).show()
            } else if (autoBindFirst) {
                onAttachPlace(entry.id, found.first())
            } else {
                placeCandidates = found.take(5)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(extColors.detailCanvas),
    ) {
        // 顶栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                leadingHeaderAction?.invoke()
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(extColors.brandWarm.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = buildString {
                            append(entry.kind.label)
                            if (entry.domain.isNotBlank() && entry.domain != entry.kind.label) {
                                append(" · ")
                                append(entry.domain)
                            }
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = extColors.brandWarm,
                        maxLines = 1,
                    )
                }
                Text(
                    text = OmnibookFeedBuilder.dayGroupLabel(entry.updatedAt) + " " + OmnibookFeedBuilder.compactTime(entry.updatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                YorozuyaGhostIconButton(
                    icon = if (isEditing) Icons.Outlined.Check else Icons.Outlined.Edit,
                    contentDescription = if (isEditing) "保存" else "编辑",
                    active = isEditing,
                    onClick = {
                        if (isEditing) {
                            val cleanTitle = draftTitle.trim().ifBlank { entry.title }
                            onSaveUpdatedEntry(
                                entry.copy(
                                    title = cleanTitle,
                                    body = draftBody.trim(),
                                    dueAt = draftDueAt.trim().takeIf { it.isNotEmpty() },
                                ),
                            )
                            isEditing = false
                        } else {
                            isEditing = true
                        }
                    },
                    size = 32.dp,
                )
                YorozuyaGhostIconButton(
                    icon = Icons.Outlined.Delete,
                    contentDescription = "删除",
                    onClick = { confirmDelete = true },
                    size = 32.dp,
                )
            }
        }
        HorizontalDivider(color = extColors.hairline)

        // 主体滚动区
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 标题区（含 Todo 勾选）
            if (isEditing) {
                YorozuyaLabeledField(
                    label = "标题",
                    value = draftTitle,
                    onValueChange = { draftTitle = it },
                    placeholder = "输入标题",
                    singleLine = true,
                )
                if (entry.kind == QuickEntryKind.TODO) {
                    YorozuyaLabeledField(
                        label = "时间",
                        value = draftDueAt,
                        onValueChange = { draftDueAt = it },
                        placeholder = "如 明天 10:00",
                        singleLine = true,
                    )
                }
                YorozuyaLabeledField(
                    label = "正文",
                    value = draftBody,
                    onValueChange = { draftBody = it },
                    placeholder = "补充备忘内容",
                    singleLine = false,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (entry.kind == QuickEntryKind.TODO) {
                        Box(
                            modifier = Modifier.padding(top = 2.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            YorozuyaCheckbox(
                                checked = entry.isCompleted,
                                onCheckedChange = { onToggleTodo(entry.id) },
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = entry.title,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                textDecoration = if (entry.kind == QuickEntryKind.TODO && entry.isCompleted) {
                                    TextDecoration.LineThrough
                                } else {
                                    TextDecoration.None
                                },
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (!entry.dueAt.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(extColors.brandWarm.copy(alpha = 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    text = entry.dueAt,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = extColors.brandWarm,
                                )
                            }
                        }
                    }
                }

                if (entry.body.isNotBlank() && entry.body.trim() != entry.title.trim()) {
                    Text(
                        text = entry.body,
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                    )
                }
            }

            // 金额换算卡（记账条目）
            entry.amount?.let { amt ->
                val jpy = amt.resolvedJpy(jpyToCnyRate)
                val cny = amt.resolvedCny(jpyToCnyRate)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = extColors.cardSurface,
                    border = BorderStroke(1.dp, extColors.hairline),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = amt.category,
                                style = MaterialTheme.typography.labelSmall,
                                color = extColors.brandWarm,
                            )
                            Text(
                                text = OmnibookFeedBuilder.formatJpy(jpy),
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = "≈ ${OmnibookFeedBuilder.formatCny(cny)} CNY",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 动态属性三栏卡
            if (entry.attributes.isNotEmpty()) {
                val attrList = entry.attributes.entries.toList()
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = extColors.cardSurface,
                    border = BorderStroke(1.dp, extColors.hairline),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        attrList.chunked(3).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowItems.forEach { (k, v) ->
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(extColors.inputSurface)
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = k,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = v,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                repeat(3 - rowItems.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // 按需地点实况卡（复用 PlaceSummaryCard，零后台耗电）
            val placeRef = entry.placeRef
            val hasRichPlace = placeRef != null && (
                placeRef.address.isNotBlank() ||
                    placeRef.openNow != null ||
                    placeRef.rating != null ||
                    !placeRef.phoneNumber.isNullOrBlank()
                )
            if (hasRichPlace) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PlaceSummaryCard(
                        place = placeRef!!.toPlaceSummary(),
                        onOpenDetails = { inspectingPlace = it },
                    )
                    if (placeRepository != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            YorozuyaGhostButton(
                                text = if (isFetchingPlace) "刷新中…" else "刷新实况",
                                icon = Icons.Outlined.Refresh,
                                enabled = !isFetchingPlace,
                                height = 30.dp,
                                onClick = { fetchPlaceLive(placeRef.name, autoBindFirst = true) },
                            )
                        }
                    }
                }
            } else if (placeRepository != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = extColors.cardSurface,
                    border = BorderStroke(1.dp, extColors.hairline),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                Icons.Outlined.LocationOn,
                                contentDescription = null,
                                tint = extColors.brandWarm,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = placeRef?.name?.takeIf { it.isNotBlank() } ?: "关联地点",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (isFetchingPlace) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = extColors.brandWarm,
                            )
                        } else if (!placeRef?.name.isNullOrBlank()) {
                            YorozuyaGhostButton(
                                text = "查实况",
                                height = 30.dp,
                                textColor = extColors.brandWarm,
                                borderColor = extColors.brandWarm.copy(alpha = 0.35f),
                                onClick = { fetchPlaceLive(placeRef!!.name, autoBindFirst = true) },
                            )
                        } else {
                            YorozuyaGhostButton(
                                text = "绑定",
                                height = 30.dp,
                                onClick = {
                                    placeCandidates = emptyList()
                                    showPlaceSearchDialog = true
                                },
                            )
                        }
                    }
                }
            }

            // 子清单（待办与碎片通用）
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = extColors.cardSurface,
                border = BorderStroke(1.dp, extColors.hairline),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    entry.checklist.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .yorozuyaClickable(pressedScale = 0.99f) {
                                    onToggleChecklistItem(entry.id, item.id)
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            YorozuyaCheckbox(
                                checked = item.done,
                                onCheckedChange = { onToggleChecklistItem(entry.id, item.id) },
                            )
                            Text(
                                text = item.text,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                                ),
                                color = if (item.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            YorozuyaTextField(
                                value = newChecklistText,
                                onValueChange = { newChecklistText = it },
                                placeholder = "添加子事项…",
                                singleLine = true,
                            )
                        }
                        YorozuyaGhostIconButton(
                            icon = Icons.Outlined.Add,
                            contentDescription = "添加子事项",
                            active = newChecklistText.isNotBlank(),
                            onClick = {
                                val t = newChecklistText.trim()
                                if (t.isNotEmpty()) {
                                    val added = QuickEntryChecklistItem(id = UuidV7.generate(), text = t)
                                    onSaveUpdatedEntry(entry.copy(checklist = entry.checklist + added))
                                    newChecklistText = ""
                                }
                            },
                            size = 34.dp,
                        )
                    }
                }
            }
        }

        // 底部 @手账待办 追问入口
        HorizontalDivider(color = extColors.hairline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(extColors.inputSurface)
                    .border(1.dp, extColors.brandWarm.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                    .yorozuyaClickable(pressedScale = 0.98f, haptic = true) {
                        onAskWithOmnibook("结合我的 @手账待办，帮我确认一下「${entry.title}」的安排和注意事项")
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = extColors.brandWarm,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "@手账待办 追问…",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = extColors.brandWarm,
                )
            }
        }
    }

    inspectingPlace?.let { p ->
        if (placeRepository != null) {
            PlaceDetailDialog(
                initialPlace = p,
                placeRepository = placeRepository,
                onDismiss = { inspectingPlace = null },
            )
        }
    }

    if (showPlaceSearchDialog && placeRepository != null) {
        YorozuyaDialog(
            title = "关联地点",
            onDismissRequest = { showPlaceSearchDialog = false },
            actions = {
                YorozuyaGhostButton(text = "取消", height = 34.dp, onClick = { showPlaceSearchDialog = false })
                YorozuyaIvoryButton(
                    text = if (isFetchingPlace) "搜索中…" else "搜索",
                    enabled = !isFetchingPlace && placeSearchQuery.isNotBlank(),
                    height = 34.dp,
                    onClick = { fetchPlaceLive(placeSearchQuery, autoBindFirst = false) },
                )
            },
        ) {
            YorozuyaTextField(
                value = placeSearchQuery,
                onValueChange = { placeSearchQuery = it },
                placeholder = "输入店名、医院或地址",
                singleLine = true,
            )
            placeCandidates.forEach { candidate ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .yorozuyaClickable(pressedScale = 0.98f) {
                            onAttachPlace(entry.id, candidate)
                            showPlaceSearchDialog = false
                        },
                    shape = RoundedCornerShape(10.dp),
                    color = extColors.inputSurface,
                    border = BorderStroke(1.dp, extColors.hairline),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = candidate.name,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (candidate.address.isNotBlank()) {
                            Text(
                                text = candidate.address,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        YorozuyaDialog(
            title = "删除记录",
            onDismissRequest = { confirmDelete = false },
            actions = {
                YorozuyaGhostButton(text = "取消", height = 34.dp, onClick = { confirmDelete = false })
                YorozuyaIvoryButton(
                    text = "删除",
                    height = 34.dp,
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = androidx.compose.ui.graphics.Color.White,
                    onClick = {
                        confirmDelete = false
                        onDeleteEntry(entry.id)
                    },
                )
            },
        ) {
            Text(
                text = "确认移除「${entry.title}」？",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
