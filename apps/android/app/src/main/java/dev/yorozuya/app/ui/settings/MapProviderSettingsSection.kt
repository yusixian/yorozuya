package dev.yorozuya.app.ui.settings

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.yorozuya.app.core.places.MapProviderConfigStore
import dev.yorozuya.app.core.places.MapProviderProfile
import dev.yorozuya.app.core.places.MapProviderType
import dev.yorozuya.app.core.places.PlaceFieldTier
import dev.yorozuya.app.core.places.PlaceRepository
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.ui.components.YorozuyaCard
import dev.yorozuya.app.ui.components.YorozuyaChoiceChip
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaLabeledField
import dev.yorozuya.app.ui.components.YorozuyaSectionLabel
import dev.yorozuya.app.ui.components.YorozuyaStatusPill
import dev.yorozuya.app.ui.components.YorozuyaSwitch
import kotlinx.coroutines.launch

/**
 * 「地图与 Google Places 服务」设置区块：
 * - 支持查看云端托管下发的 Places 配置与本地 Keystore 引用
 * - 支持新增/编辑本地个人 Key 覆盖优先级
 * - 支持一键连通性检索测试与清理本地缓存
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MapProviderSettingsSection(
    configStore: MapProviderConfigStore,
    placeRepository: PlaceRepository,
    modifier: Modifier = Modifier,
) {
    val palette = LocalYorozuyaColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val profiles by configStore.profiles.collectAsState()

    var editingProfile by remember { mutableStateOf<MapProviderProfile?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testMessage by remember { mutableStateOf<String?>(null) }
    var cacheCount by remember(profiles) { mutableStateOf(placeRepository.getCachedPlacesCount()) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            YorozuyaSectionLabel("地图与 Places 服务")
            YorozuyaGhostButton(
                text = "添加本地 Key",
                height = 30.dp,
                icon = Icons.Outlined.Add,
                onClick = { showCreateDialog = true },
            )
        }

        YorozuyaCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "供「问问万事屋」「地址卡联想」「急用寻店」「证件夹导航」统一调用。支持云端按人下发，也可添加本地个人 Google Places API Key 覆盖。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (profiles.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.recessedSurface,
                        border = BorderStroke(1.dp, palette.hairline),
                    ) {
                        Text(
                            text = "尚未配置 Google Places API Key，当前将自动使用免费的 Photon (OpenStreetMap) 基础地理检索。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                        )
                    }
                } else {
                    profiles.forEach { prof ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.recessedSurface,
                            border = BorderStroke(
                                1.dp,
                                if (prof.isDefault) palette.brandWarm.copy(alpha = 0.45f) else palette.hairline,
                            ),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = prof.name,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (prof.isCloudManaged) {
                                            YorozuyaStatusPill(text = "云端托管", color = palette.brandWarm)
                                        }
                                        if (prof.isDefault) {
                                            YorozuyaStatusPill(text = "当前默认", color = palette.success)
                                        }
                                    }
                                }
                                Text(
                                    text = "${prof.providerType.displayLabel} · ${prof.fieldTier.displayLabel}\n存储引用：${prof.secretRef}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (!prof.isDefault) {
                                        YorozuyaGhostButton(
                                            text = "设为默认",
                                            height = 30.dp,
                                            onClick = { configStore.setDefault(prof.id) },
                                        )
                                    }
                                    if (!prof.isCloudManaged) {
                                        YorozuyaGhostButton(
                                            text = "编辑",
                                            height = 30.dp,
                                            onClick = { editingProfile = prof },
                                        )
                                        YorozuyaGhostButton(
                                            text = "删除",
                                            height = 30.dp,
                                            textColor = MaterialTheme.colorScheme.error,
                                            icon = Icons.Outlined.DeleteOutline,
                                            onClick = { configStore.deleteProfile(prof.id) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    YorozuyaIvoryButton(
                        text = if (testing) "测试中…" else "测试检索（东京站）",
                        enabled = !testing,
                        icon = Icons.Outlined.LocationOn,
                        onClick = {
                            scope.launch {
                                testing = true
                                val start = System.currentTimeMillis()
                                val out = placeRepository.searchText("Tokyo Station", scene = "settings_test")
                                val ms = System.currentTimeMillis() - start
                                val first = out.places.firstOrNull()
                                testMessage = if (first != null) {
                                    "✓ [${out.usedSource}] ${ms}ms · ${first.name} (${first.address})"
                                } else {
                                    "检索失败：${out.fallbackReason ?: "无返回结果"}"
                                }
                                cacheCount = placeRepository.getCachedPlacesCount()
                                testing = false
                            }
                        },
                    )
                    YorozuyaGhostButton(
                        text = "清理缓存 ($cacheCount)",
                        onClick = {
                            placeRepository.clearCache()
                            cacheCount = 0
                            Toast.makeText(context, "已清理本地地点缓存", Toast.LENGTH_SHORT).show()
                        },
                    )
                }

                AnimatedVisibility(visible = !testMessage.isNullOrBlank()) {
                    Text(
                        text = testMessage.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (testMessage?.startsWith("✓") == true) palette.success else MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    if (showCreateDialog || editingProfile != null) {
        val target = editingProfile
        MapProviderEditDialog(
            initial = target,
            onDismiss = {
                showCreateDialog = false
                editingProfile = null
            },
            onSave = { name, type, tier, fallback, apiKey, isDefault ->
                configStore.upsertLocalProfile(
                    id = target?.id,
                    name = name,
                    providerType = type,
                    fieldTier = tier,
                    fallbackToOsm = fallback,
                    rawApiKey = apiKey,
                    isDefault = isDefault,
                )
                showCreateDialog = false
                editingProfile = null
                Toast.makeText(context, "地图配置已加密保存至 Keystore", Toast.LENGTH_SHORT).show()
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MapProviderEditDialog(
    initial: MapProviderProfile?,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        type: MapProviderType,
        tier: PlaceFieldTier,
        fallback: Boolean,
        apiKey: String?,
        isDefault: Boolean,
    ) -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial?.name ?: "Personal Google Places") }
    var type by remember(initial) { mutableStateOf(initial?.providerType ?: MapProviderType.GOOGLE_PLACES_NEW) }
    var tier by remember(initial) { mutableStateOf(initial?.fieldTier ?: PlaceFieldTier.PRO) }
    var fallback by remember(initial) { mutableStateOf(initial?.fallbackToOsm ?: true) }
    var apiKey by remember(initial) { mutableStateOf("") }
    var isDefault by remember(initial) { mutableStateOf(initial?.isDefault ?: true) }

    YorozuyaDialog(
        title = if (initial == null) "新增地图 / Places 配置" else "编辑地图配置",
        subtitle = "密钥将存入 Android Keystore (AES-GCM)，绝不明文落盘",
        onDismissRequest = onDismiss,
        scrollableBody = true,
        actions = {
            YorozuyaGhostButton(text = "取消", onClick = onDismiss)
            YorozuyaIvoryButton(
                text = "保存",
                enabled = name.isNotBlank() && (initial != null || type == MapProviderType.PHOTON_OSM || apiKey.isNotBlank()),
                onClick = { onSave(name, type, tier, fallback, apiKey.takeIf { it.isNotBlank() }, isDefault) },
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            YorozuyaLabeledField("配置名称", name, { name = it }, placeholder = "例：Tokyo Personal Places")

            Text("数据源", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MapProviderType.entries.forEach { t ->
                    YorozuyaChoiceChip(
                        label = t.displayLabel,
                        selected = type == t,
                        onClick = { type = t },
                    )
                }
            }

            if (type == MapProviderType.GOOGLE_PLACES_NEW) {
                YorozuyaLabeledField(
                    label = if (initial == null) "Google Places API Key" else "更换 API Key（留空则保持原密钥）",
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    placeholder = "AIza...",
                )
                Text("默认 FieldMask 计费档位", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlaceFieldTier.entries.forEach { ft ->
                        YorozuyaChoiceChip(
                            label = ft.displayLabel,
                            selected = tier == ft,
                            onClick = { tier = ft },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("超额/无 Key 自动降级 OSM 免费底座", style = MaterialTheme.typography.bodySmall)
                YorozuyaSwitch(checked = fallback, onCheckedChange = { fallback = it })
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("设为默认地图服务", style = MaterialTheme.typography.bodySmall)
                YorozuyaSwitch(checked = isDefault, onCheckedChange = { isDefault = it })
            }
        }
    }
}
