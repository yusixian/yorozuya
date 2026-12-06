package dev.yorozuya.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yorozuya.app.core.ai.ProviderModelCatalog
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import kotlinx.coroutines.launch

/**
 * 全 App 统一的「Provider + 自动 Fetch 模型」选择弹窗：
 * - 支持选择已配置的 Provider（可选允许「跟随默认接口」）。
 * - 自动或一键拉取该 Provider 的可用模型列表并共享缓存，支持搜索过滤点选。
 * - 同时保留直接输入自定义模型 ID 或清空覆盖（沿用 Provider 默认模型）的兜底能力。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProviderModelPickerDialog(
    title: String,
    providers: List<ProviderProfile>,
    modelCatalog: ProviderModelCatalog,
    initialProviderId: String,
    initialModelOverride: String,
    allowFollowDefaultProvider: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: (providerId: String, modelOverride: String) -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()
    val cacheMap by modelCatalog.cache.collectAsState()

    val defaultProvider = remember(providers) {
        providers.firstOrNull { it.isDefault } ?: providers.firstOrNull()
    }
    var selectedProviderId by remember(initialProviderId, providers) {
        val valid = providers.any { it.id == initialProviderId }
        mutableStateOf(
            when {
                valid -> initialProviderId
                allowFollowDefaultProvider -> ""
                else -> defaultProvider?.id.orEmpty()
            },
        )
    }
    val activeProvider = remember(selectedProviderId, providers, defaultProvider) {
        if (selectedProviderId.isBlank()) defaultProvider
        else providers.firstOrNull { it.id == selectedProviderId } ?: defaultProvider
    }

    var selectedModel by remember(initialModelOverride) { mutableStateOf(initialModelOverride.trim()) }
    var searchOrCustom by remember { mutableStateOf("") }
    var fetching by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val cachedEntry = activeProvider?.let { cacheMap[it.id] }
    val fetchedModels = cachedEntry?.models.orEmpty()

    fun triggerFetch(force: Boolean) {
        val target = activeProvider ?: return
        fetching = true
        statusMessage = null
        scope.launch {
            val res = modelCatalog.fetchModels(target, forceRefresh = force)
            fetching = false
            res.onSuccess { list ->
                statusMessage = if (list.isEmpty()) "该接口返回了空模型列表，可手动输入模型 ID" else "已拉取 ${list.size} 个可用模型"
            }.onFailure { err ->
                statusMessage = "拉取失败：${err.message ?: "请检查网络与 API Key"}"
            }
        }
    }

    // 切换 Provider 且暂无缓存时自动静默拉取一次，无需用户先手动点
    LaunchedEffect(activeProvider?.id) {
        val target = activeProvider ?: return@LaunchedEffect
        if (modelCatalog.cachedFor(target.id) == null) {
            triggerFetch(force = false)
        }
    }

    val filteredModels = remember(fetchedModels, searchOrCustom, activeProvider?.defaultModel) {
        val query = searchOrCustom.trim()
        val base = buildList {
            activeProvider?.defaultModel?.takeIf { it.isNotBlank() }?.let { add(it) }
            addAll(fetchedModels)
        }.distinct()
        if (query.isBlank()) base else base.filter { it.contains(query, ignoreCase = true) }
    }

    YorozuyaDialog(
        title = title,
        subtitle = "自动调用 Provider 接口拉取并缓存模型列表，告别手填",
        scrollableBody = true,
        onDismissRequest = onDismiss,
        actions = {
            if (selectedModel.isNotBlank()) {
                YorozuyaGhostButton(
                    text = "跟随默认",
                    height = 34.dp,
                    onClick = {
                        onConfirm(selectedProviderId, "")
                        onDismiss()
                    },
                )
            }
            val customQuery = searchOrCustom.trim()
            if (customQuery.isNotBlank() && customQuery != selectedModel) {
                YorozuyaGhostButton(
                    text = "用输入 ID",
                    height = 34.dp,
                    onClick = {
                        onConfirm(selectedProviderId, customQuery)
                        onDismiss()
                    },
                )
            }
            YorozuyaIvoryButton(
                text = "确认使用",
                height = 34.dp,
                enabled = providers.isNotEmpty(),
                onClick = {
                    onConfirm(selectedProviderId, selectedModel)
                    onDismiss()
                },
            )
        },
    ) {
        if (providers.isEmpty()) {
            Text(
                text = "尚未配置任何 AI 接口，请先在「设置 → 接口与重命名」添加一个 Provider。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            // 1. Provider 选择行
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "已配置的 Provider",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (cachedEntry != null) {
                    val minsAgo = ((System.currentTimeMillis() - cachedEntry.fetchedAtMs) / 60_000L).coerceAtLeast(0L)
                    Text(
                        text = if (minsAgo == 0L) "已拉取 · 刚刚" else "已缓存 · ${minsAgo} 分钟前",
                        style = MaterialTheme.typography.labelSmall,
                        color = extColors.success,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (allowFollowDefaultProvider) {
                    YorozuyaChoiceChip(
                        label = "默认 (${defaultProvider?.name ?: "未配"})",
                        selected = selectedProviderId.isBlank(),
                        onClick = { selectedProviderId = "" },
                    )
                }
                providers.forEach { p ->
                    YorozuyaChoiceChip(
                        label = p.name,
                        selected = selectedProviderId == p.id,
                        onClick = { selectedProviderId = p.id },
                    )
                }
            }

            // 2. 搜索框 + 拉取按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                YorozuyaTextField(
                    value = searchOrCustom,
                    onValueChange = { searchOrCustom = it },
                    placeholder = "搜索模型，或直接输入自定义 ID",
                    modifier = Modifier.weight(1f),
                    minHeight = 36.dp,
                )
                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(extColors.brandWarm.copy(alpha = 0.12f))
                        .border(1.dp, extColors.brandWarm.copy(alpha = 0.34f), RoundedCornerShape(10.dp))
                        .yorozuyaClickable(enabled = !fetching && activeProvider != null, pressedScale = 0.94f, haptic = true) {
                            triggerFetch(force = true)
                        }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (fetching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(13.dp),
                                strokeWidth = 1.8.dp,
                                color = extColors.brandWarm,
                            )
                        } else {
                            Icon(
                                Icons.Outlined.Refresh,
                                contentDescription = null,
                                tint = extColors.brandWarm,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = if (fetching) "拉取中" else "拉取",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = extColors.brandWarm,
                        )
                    }
                }
            }

            statusMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (msg.startsWith("拉取失败")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 3. 模型列表（细线分隔、零嵌套卡片）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(extColors.recessedSurface)
                    .border(1.dp, extColors.hairline, RoundedCornerShape(12.dp))
                    .verticalScroll(rememberScrollState()),
            ) {
                val defaultModelId = activeProvider?.defaultModel.orEmpty()
                if (filteredModels.isEmpty()) {
                    Text(
                        text = if (fetching) "正在向 Provider 拉取可用模型..." else "无匹配模型，可点击下方「用输入 ID」直接使用",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                } else {
                    filteredModels.forEachIndexed { idx, modelId ->
                        if (idx > 0) HorizontalDivider(color = extColors.hairline)
                        val isDefault = modelId == defaultModelId
                        val isSelected = (selectedModel == modelId) || (selectedModel.isBlank() && isDefault)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isSelected) extColors.brandWarm.copy(alpha = 0.11f) else Color.Transparent)
                                .yorozuyaClickable(pressedScale = 0.99f, haptic = true) {
                                    selectedModel = if (isDefault && selectedModel.isBlank()) "" else modelId
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = modelId,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = if (isSelected) extColors.brandWarm else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (isDefault) {
                                    Text(
                                        text = "默认",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        Icons.Outlined.Check,
                                        contentDescription = null,
                                        tint = extColors.brandWarm,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(2.dp))
            Text(
                text = "当前生效：${activeProvider?.name ?: "默认"} · ${selectedModel.ifBlank { activeProvider?.defaultModel ?: "默认模型" }}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
