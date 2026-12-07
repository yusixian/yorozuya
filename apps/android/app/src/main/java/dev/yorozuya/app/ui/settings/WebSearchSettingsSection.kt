package dev.yorozuya.app.ui.settings

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.yorozuya.app.core.search.WebSearchConfigStore
import dev.yorozuya.app.core.search.WebSearchProviderProfile
import dev.yorozuya.app.core.search.WebSearchProviderType
import dev.yorozuya.app.core.search.WebSearchRepository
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
 * 「联网搜索服务（Brave Search）」设置区块：
 * - 支持查看云端托管下发的 Brave Search 配置与本地 Keystore 引用
 * - 支持新增/编辑本地个人 API Key 覆盖优先级
 * - 支持一键连通性检索测试
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WebSearchSettingsSection(
    configStore: WebSearchConfigStore,
    webSearchRepository: WebSearchRepository,
    modifier: Modifier = Modifier,
) {
    val palette = LocalYorozuyaColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val profiles by configStore.profiles.collectAsState()

    var editingProfile by remember { mutableStateOf<WebSearchProviderProfile?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            YorozuyaSectionLabel("联网搜索服务 (Brave)")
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
                    text = "供「问问万事屋」进行实时网页检索（Brave Search API，每月提供免费额度）。支持云端按人下发，也可添加本地个人 API Key 覆盖。",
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
                            text = "尚未配置 Brave Search API Key，勾选「@联网搜索」或询问实时资讯时需先配置或同步云端密钥。",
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
                                    text = "${prof.providerType.displayLabel} · 每次 ${prof.resultCount} 条\n存储引用：${prof.secretRef}",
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
                        text = if (testing) "测试中…" else "测试联网搜索",
                        enabled = !testing && profiles.isNotEmpty(),
                        icon = Icons.Outlined.Public,
                        onClick = {
                            scope.launch {
                                testing = true
                                val start = System.currentTimeMillis()
                                val out = webSearchRepository.search("Tokyo weather", countOverride = 1)
                                val ms = System.currentTimeMillis() - start
                                val first = out.results.firstOrNull()
                                testMessage = if (first != null) {
                                    "✓ [${out.usedSource}] ${ms}ms · ${first.title}"
                                } else {
                                    "检索失败：${out.errorMessage ?: "无返回结果"}"
                                }
                                testing = false
                            }
                        },
                    )
                    YorozuyaGhostButton(
                        text = "清缓存",
                        onClick = {
                            webSearchRepository.clearCache()
                            Toast.makeText(context, "已清理联网搜索缓存", Toast.LENGTH_SHORT).show()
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
        WebSearchEditDialog(
            initial = target,
            onDismiss = {
                showCreateDialog = false
                editingProfile = null
            },
            onSave = { name, resultCount, apiKey, isDefault ->
                configStore.upsertLocalProfile(
                    id = target?.id,
                    name = name,
                    providerType = WebSearchProviderType.BRAVE,
                    resultCount = resultCount,
                    rawApiKey = apiKey,
                    isDefault = isDefault,
                )
                showCreateDialog = false
                editingProfile = null
                Toast.makeText(context, "Brave 搜索配置已加密保存至 Keystore", Toast.LENGTH_SHORT).show()
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WebSearchEditDialog(
    initial: WebSearchProviderProfile?,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        resultCount: Int,
        apiKey: String?,
        isDefault: Boolean,
    ) -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial?.name ?: "Brave Personal Search") }
    var resultCount by remember(initial) { mutableIntStateOf(initial?.resultCount ?: 5) }
    var apiKey by remember(initial) { mutableStateOf("") }
    var isDefault by remember(initial) { mutableStateOf(initial?.isDefault ?: true) }

    YorozuyaDialog(
        title = if (initial == null) "新增 Brave 联网搜索配置" else "编辑联网搜索配置",
        subtitle = "密钥将存入 Android Keystore (AES-GCM)，绝不明文落盘",
        onDismissRequest = onDismiss,
        scrollableBody = true,
        actions = {
            YorozuyaGhostButton(text = "取消", onClick = onDismiss)
            YorozuyaIvoryButton(
                text = "保存",
                enabled = name.isNotBlank() && (initial != null || apiKey.isNotBlank()),
                onClick = { onSave(name, resultCount, apiKey.takeIf { it.isNotBlank() }, isDefault) },
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            YorozuyaLabeledField("配置名称", name, { name = it }, placeholder = "例：Brave Personal Search")

            YorozuyaLabeledField(
                label = if (initial == null) "Brave Search API Key" else "更换 API Key（留空则保持原密钥）",
                value = apiKey,
                onValueChange = { apiKey = it },
                placeholder = "BSA...",
            )

            Text("每次检索返回条数", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(3, 5, 8).forEach { count ->
                    YorozuyaChoiceChip(
                        label = "$count 条",
                        selected = resultCount == count,
                        onClick = { resultCount = count },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("设为默认联网搜索服务", style = MaterialTheme.typography.bodySmall)
                YorozuyaSwitch(checked = isDefault, onCheckedChange = { isDefault = it })
            }
        }
    }
}
