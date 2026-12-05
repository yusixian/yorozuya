package dev.yorozuya.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yorozuya.app.BuildConfig
import dev.yorozuya.app.core.ai.AiClient
import dev.yorozuya.app.core.ai.AiConnectionTestResult
import dev.yorozuya.app.core.data.db.RequestLogEntity
import dev.yorozuya.app.core.data.prefs.UiDensity
import dev.yorozuya.app.core.data.prefs.UserPreferences
import dev.yorozuya.app.core.model.PromptCategory
import dev.yorozuya.app.core.model.PromptOutputContract
import dev.yorozuya.app.core.model.PromptPreset
import dev.yorozuya.app.core.model.ProviderAudioMode
import dev.yorozuya.app.core.model.ProviderCapabilities
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ProviderProtocol
import dev.yorozuya.app.core.model.ToolKind
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.theme.LocalYorozuyaSpacing
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    providers: List<ProviderProfile>,
    presets: List<PromptPreset>,
    requestLogs: List<RequestLogEntity> = emptyList(),
    aiClient: AiClient,
    hasSecret: (ProviderProfile) -> Boolean,
    getSecret: (ProviderProfile) -> String?,
    onSetDarkTheme: (Boolean) -> Unit,
    onSetDensity: (UiDensity) -> Unit,
    onSetFontScale: (Float) -> Unit,
    onSetHighResSmallText: (Boolean) -> Unit,
    onSaveProvider: (ProviderProfile, String?) -> Unit,
    onSetDefaultProvider: (String) -> Unit,
    onDeleteProvider: (ProviderProfile) -> Unit,
    onSaveCustomPreset: (PromptPreset) -> Unit,
    onDeleteCustomPreset: (String) -> Unit,
    onClearRequestLogs: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val spacing = LocalYorozuyaSpacing.current
    val extColors = LocalYorozuyaColors.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var editingProvider by remember { mutableStateOf<ProviderProfile?>(null) }
    var showNewProviderDialog by remember { mutableStateOf(false) }
    var editingPreset by remember { mutableStateOf<PromptPreset?>(null) }
    var inspectingLog by remember { mutableStateOf<RequestLogEntity?>(null) }
    var onlyFailedLogs by remember { mutableStateOf(false) }
    var testResultMap by remember { mutableStateOf<Map<String, AiConnectionTestResult>>(emptyMap()) }
    var testingProviderId by remember { mutableStateOf<String?>(null) }

    val displayedLogs = remember(requestLogs, onlyFailedLogs) {
        if (onlyFailedLogs) requestLogs.filter { !it.success } else requestLogs
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = spacing.screenPadding),
        verticalArrangement = Arrangement.spacedBy(spacing.itemGap),
    ) {
        item {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "设置与 BYOK 配置中心",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        // 1. 外观、密度与阅读缩放
        item {
            SettingsCard(title = "外观与阅读密度") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("深色模式（深夜咖啡 / 生成和纸）", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = if (preferences.darkTheme) "当前：深夜咖啡（护眼默认）" else "当前：生成和纸（日间浅色）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = preferences.darkTheme, onCheckedChange = onSetDarkTheme)
                }

                HorizontalDivider(color = extColors.hairline)

                Text("UI 密度", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UiDensity.entries.forEach { d ->
                        FilterChip(
                            selected = preferences.density == d,
                            onClick = { onSetDensity(d) },
                            label = { Text(d.label) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        )
                    }
                }

                HorizontalDivider(color = extColors.hairline)

                val percent = (preferences.fontScale * 100f).roundToInt()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("全局字号缩放", style = MaterialTheme.typography.titleSmall)
                    Text("$percent%", style = MaterialTheme.typography.labelLarge, color = extColors.brandWarm)
                }
                Slider(
                    value = preferences.fontScale,
                    onValueChange = { onSetFontScale((it * 20f).roundToInt() / 20f) },
                    valueRange = 0.9f..1.3f,
                    steps = 7,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("细密合同/小字高清档（2560px）", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "默认 2048px 省流量；开启后压缩上限提至 2560px",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = preferences.highResSmallText, onCheckedChange = onSetHighResSmallText)
                }
            }
        }

        // 2. BYOK Provider 配置中心
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("BYOK 模型提供商", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "密钥仅存于 Android Keystore AES-GCM，支持多源切换与不稳定兜底",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(
                    onClick = { showNewProviderDialog = true },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("新增")
                }
            }
        }

        if (providers.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = extColors.highlightSurface,
                    border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier.padding(spacing.cardPadding),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Security, contentDescription = null, tint = extColors.brandWarm)
                        Text(
                            text = "尚未配置 API 提供商。点右上角「新增」填入你的 OpenAI 兼容或 Gemini Base URL 与 Key；断网时仍可正常录音和保存照片。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        } else {
            items(providers, key = { it.id }) { profile ->
                val testResult = testResultMap[profile.id]
                val isTesting = testingProviderId == profile.id
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = if (profile.isDefault) BorderStroke(1.dp, extColors.brandWarm) else BorderStroke(1.dp, extColors.hairline),
                ) {
                    Column(
                        modifier = Modifier.padding(spacing.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(profile.name, style = MaterialTheme.typography.titleMedium)
                                    if (profile.isDefault) {
                                        Text(
                                            text = "默认",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = extColors.brandWarm,
                                        )
                                    }
                                }
                                Text(
                                    text = "${if (profile.protocol == ProviderProtocol.OPENAI_COMPATIBLE) "OpenAI 兼容" else "Gemini 原生"} · ${profile.defaultModel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = profile.baseUrl,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = if (hasSecret(profile)) "Keystore 已加密托管" else "未录入 Key",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (hasSecret(profile)) extColors.success else extColors.warning,
                                )
                            }
                            Row {
                                IconButton(
                                    onClick = { editingProvider = profile },
                                    modifier = Modifier.defaultMinSize(48.dp, 48.dp),
                                ) {
                                    Icon(Icons.Outlined.Edit, contentDescription = "编辑提供商")
                                }
                                IconButton(
                                    onClick = { onDeleteProvider(profile) },
                                    modifier = Modifier.defaultMinSize(48.dp, 48.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.Delete,
                                        contentDescription = "删除提供商",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!profile.isDefault) {
                                OutlinedButton(
                                    onClick = { onSetDefaultProvider(profile.id) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(Icons.Outlined.CheckCircle, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("设为默认")
                                }
                            }
                            OutlinedButton(
                                enabled = !isTesting,
                                onClick = {
                                    scope.launch {
                                        testingProviderId = profile.id
                                        val key = getSecret(profile).orEmpty()
                                        val res = aiClient.testConnection(profile, key)
                                        testResultMap = testResultMap + (profile.id to res)
                                        testingProviderId = null
                                    }
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text(if (isTesting) "测试中..." else "测试连通性")
                            }
                        }

                        testResult?.let { res ->
                            Text(
                                text = "${if (res.ok) "✓" else "✗"} ${res.message} (${res.latencyMs}ms)",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (res.ok) extColors.success else MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }

        // 3. Prompt 预设管理（内置 6 套 SSOT + 本地自定义）
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("场景 Prompt 预设（${presets.size}）", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "内置 6 套源自 SSOT 规范；可复制或新建个人场景预设",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = {
                        editingPreset = PromptPreset(
                            id = "custom-${UuidV7.generate().take(8)}",
                            title = "",
                            subtitle = "",
                            category = PromptCategory.FREEFORM,
                            supportedTools = listOf(ToolKind.VISION, ToolKind.AUDIO),
                            iconKey = "chat_bubble_outline",
                            systemPrompt = "请用简体中文清晰解读用户提供的日本生活资料，第一段固定为 `## 核心结论与行动项`。",
                            userPromptTemplate = "请帮我解读以下内容。{{userNote}}",
                            outputContract = PromptOutputContract("markdown", "## 核心结论与行动项"),
                            sortOrder = 100 + presets.size,
                            isBuiltin = false,
                            version = 1,
                        )
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("新建预设")
                }
            }
        }

        items(presets, key = { it.id }) { preset ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, extColors.hairline),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(spacing.cardPadding),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(preset.title, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (preset.isBuiltin) "内置 SSOT" else "自定义",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (preset.isBuiltin) extColors.brandWarm else extColors.success,
                            )
                        }
                        Text(
                            text = preset.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row {
                        if (preset.isBuiltin) {
                            IconButton(
                                onClick = {
                                    editingPreset = preset.copy(
                                        id = "custom-${preset.id}-${UuidV7.generate().take(4)}",
                                        title = "${preset.title}（自定义）",
                                        isBuiltin = false,
                                        sortOrder = 100 + presets.size,
                                    )
                                },
                                modifier = Modifier.defaultMinSize(48.dp, 48.dp),
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = "复制为自定义预设")
                            }
                        } else {
                            IconButton(
                                onClick = { editingPreset = preset },
                                modifier = Modifier.defaultMinSize(48.dp, 48.dp),
                            ) {
                                Icon(Icons.Outlined.Edit, contentDescription = "编辑自定义预设")
                            }
                            IconButton(
                                onClick = { onDeleteCustomPreset(preset.id) },
                                modifier = Modifier.defaultMinSize(48.dp, 48.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.Delete,
                                    contentDescription = "删除自定义预设",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. 请求日志（脱敏）
        item {
            val failedCount = requestLogs.count { !it.success }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "API 请求日志（${requestLogs.size} 条 · 失败 $failedCount）",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "自动记录每次拉模型/测活/流式解读/追问/STT 耗时与状态码（已脱敏，不含 Key）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (requestLogs.isNotEmpty()) {
                    TextButton(
                        onClick = onClearRequestLogs,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("清空", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !onlyFailedLogs,
                    onClick = { onlyFailedLogs = false },
                    label = { Text("全部 (${requestLogs.size})") },
                )
                FilterChip(
                    selected = onlyFailedLogs,
                    onClick = { onlyFailedLogs = true },
                    label = { Text("仅失败 ($failedCount)") },
                )
            }
        }

        if (displayedLogs.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, extColors.hairline),
                ) {
                    Text(
                        text = if (onlyFailedLogs) "当前没有失败的请求记录。" else "暂无请求日志。点击上方「测试连通性」「拉取模型」或发起解读后会自动记录在这里。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(spacing.cardPadding),
                    )
                }
            }
        } else {
            items(displayedLogs.take(50), key = { it.id }) { log ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { inspectingLog = log },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (log.success) extColors.hairline else MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(spacing.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${if (log.success) "✓" else "✗"} ${log.operation} · ${log.providerName}",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (log.success) extColors.success else MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${log.httpStatus ?: "NET"} · ${log.latencyMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "${log.model.orEmpty()} · ${log.createdAt.take(19).replace('T', ' ')} UTC",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = log.responseSummary,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "万事屋 Yorozuya · v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(60.dp))
        }
    }

    inspectingLog?.let { log ->
        val reportText = buildString {
            appendLine("Time: ${log.createdAt}")
            appendLine("Provider: ${log.providerName} (${log.protocol})")
            appendLine("Operation: ${log.operation}")
            appendLine("Model: ${log.model ?: "-"}")
            appendLine("Endpoint: ${log.endpoint}")
            appendLine("Status: ${if (log.success) "OK" else "FAIL"} (HTTP ${log.httpStatus ?: "N/A"}, ${log.latencyMs}ms)")
            if (log.inputTokens != null || log.outputTokens != null) {
                appendLine("Tokens: in=${log.inputTokens ?: 0}, out=${log.outputTokens ?: 0}")
            }
            appendLine("Request: ${log.requestSummary}")
            appendLine("Response: ${log.responseSummary}")
        }
        AlertDialog(
            onDismissRequest = { inspectingLog = null },
            title = { Text("请求详情（已脱敏）") },
            text = {
                Text(
                    text = reportText,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(reportText))
                        inspectingLog = null
                    },
                ) {
                    Text("复制日志")
                }
            },
            dismissButton = {
                TextButton(onClick = { inspectingLog = null }) { Text("关闭") }
            },
        )
    }

    if (showNewProviderDialog || editingProvider != null) {
        ProviderEditorDialog(
            initial = editingProvider,
            aiClient = aiClient,
            existingApiKey = editingProvider?.let(getSecret).orEmpty(),
            onDismiss = {
                showNewProviderDialog = false
                editingProvider = null
            },
            onSave = { profile, key ->
                onSaveProvider(profile, key)
                showNewProviderDialog = false
                editingProvider = null
            },
        )
    }

    editingPreset?.let { preset ->
        PromptPresetEditorDialog(
            initial = preset,
            onDismiss = { editingPreset = null },
            onSave = { saved ->
                onSaveCustomPreset(saved)
                editingPreset = null
            },
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    val spacing = LocalYorozuyaSpacing.current
    val extColors = LocalYorozuyaColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, extColors.hairline),
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderEditorDialog(
    initial: ProviderProfile?,
    aiClient: AiClient,
    existingApiKey: String,
    onDismiss: () -> Unit,
    onSave: (ProviderProfile, String?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val extColors = LocalYorozuyaColors.current

    var name by remember { mutableStateOf(initial?.name ?: "OpenAI 兼容主力") }
    var protocol by remember { mutableStateOf(initial?.protocol ?: ProviderProtocol.OPENAI_COMPATIBLE) }
    var baseUrl by remember {
        mutableStateOf(
            initial?.baseUrl ?: if (protocol == ProviderProtocol.OPENAI_COMPATIBLE) {
                "https://api.openai.com/v1"
            } else {
                "https://generativelanguage.googleapis.com"
            },
        )
    }
    var defaultModel by remember { mutableStateOf(initial?.defaultModel ?: "gpt-4o-mini") }
    var apiKey by remember { mutableStateOf("") }
    var audioMode by remember { mutableStateOf(initial?.audioMode ?: ProviderAudioMode.OPENAI_INPUT_AUDIO) }
    var sttModel by remember { mutableStateOf(initial?.sttModel ?: "whisper-1") }
    var extraHeadersText by remember {
        mutableStateOf(initial?.extraHeaders?.entries?.joinToString("\n") { "${it.key}: ${it.value}" }.orEmpty())
    }
    var discoveredModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var modelDropdownExpanded by remember { mutableStateOf(false) }
    var fetchMessage by remember { mutableStateOf<String?>(null) }
    var fetchingModels by remember { mutableStateOf(false) }

    fun buildCandidateProfile(): ProviderProfile {
        val now = TimeUtil.nowIsoUtc()
        val id = initial?.id ?: UuidV7.generate()
        val parsedHeaders = extraHeadersText.lines()
            .mapNotNull { line ->
                val idx = line.indexOf(':')
                if (idx > 0) line.substring(0, idx).trim() to line.substring(idx + 1).trim() else null
            }.toMap()
        return ProviderProfile(
            id = id,
            name = name.trim().ifBlank { "未命名提供商" },
            protocol = protocol,
            baseUrl = baseUrl.trim().trimEnd('/'),
            defaultModel = defaultModel.trim().ifBlank { "gpt-4o-mini" },
            secretRef = initial?.secretRef ?: "ks:provider_$id",
            capabilities = ProviderCapabilities(
                vision = true,
                audio = true,
                streaming = true,
                stt = audioMode == ProviderAudioMode.OPENAI_STT_TWO_STAGE,
            ),
            audioMode = if (protocol == ProviderProtocol.GEMINI_NATIVE) ProviderAudioMode.NATIVE_INLINE else audioMode,
            sttModel = if (audioMode == ProviderAudioMode.OPENAI_STT_TWO_STAGE) sttModel.trim().ifBlank { "whisper-1" } else null,
            extraHeaders = parsedHeaders,
            isDefault = initial?.isDefault ?: false,
            createdAt = initial?.createdAt ?: now,
            updatedAt = now,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新增 BYOK 提供商" else "编辑 BYOK 提供商") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("显示名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = protocol == ProviderProtocol.OPENAI_COMPATIBLE,
                        onClick = {
                            protocol = ProviderProtocol.OPENAI_COMPATIBLE
                            if (baseUrl.contains("googleapis")) baseUrl = "https://api.openai.com/v1"
                            if (audioMode == ProviderAudioMode.NATIVE_INLINE) audioMode = ProviderAudioMode.OPENAI_INPUT_AUDIO
                        },
                        label = { Text("OpenAI 兼容") },
                    )
                    FilterChip(
                        selected = protocol == ProviderProtocol.GEMINI_NATIVE,
                        onClick = {
                            protocol = ProviderProtocol.GEMINI_NATIVE
                            if (baseUrl.contains("openai")) baseUrl = "https://generativelanguage.googleapis.com"
                            audioMode = ProviderAudioMode.NATIVE_INLINE
                        },
                        label = { Text("Gemini 原生") },
                    )
                }
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text(if (initial == null) "API Key（Keystore 加密）" else "更新 API Key（留空保持不变）") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = defaultModel,
                        onValueChange = { defaultModel = it },
                        label = { Text("默认模型") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        enabled = !fetchingModels,
                        onClick = {
                            scope.launch {
                                fetchingModels = true
                                val candidate = buildCandidateProfile()
                                val keyToUse = apiKey.trim().ifBlank { existingApiKey }
                                val res = aiClient.fetchModels(candidate, keyToUse)
                                res.fold(
                                    onSuccess = { models ->
                                        discoveredModels = models
                                        fetchMessage = "拉取到 ${models.size} 个模型"
                                        if (models.isNotEmpty()) modelDropdownExpanded = true
                                    },
                                    onFailure = { e ->
                                        fetchMessage = "拉取失败：${e.message}"
                                    },
                                )
                                fetchingModels = false
                            }
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(if (fetchingModels) "拉取中" else "拉取模型")
                    }
                }
                if (discoveredModels.isNotEmpty()) {
                    DropdownMenu(
                        expanded = modelDropdownExpanded,
                        onDismissRequest = { modelDropdownExpanded = false },
                    ) {
                        discoveredModels.take(30).forEach { m ->
                            DropdownMenuItem(
                                text = { Text(m) },
                                onClick = {
                                    defaultModel = m
                                    modelDropdownExpanded = false
                                },
                            )
                        }
                    }
                }
                fetchMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (msg.startsWith("拉取到")) extColors.success else MaterialTheme.colorScheme.error,
                    )
                }

                if (protocol == ProviderProtocol.OPENAI_COMPATIBLE) {
                    Text("音频发送方式", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = audioMode == ProviderAudioMode.OPENAI_INPUT_AUDIO,
                            onClick = { audioMode = ProviderAudioMode.OPENAI_INPUT_AUDIO },
                            label = { Text("input_audio 直传") },
                        )
                        FilterChip(
                            selected = audioMode == ProviderAudioMode.OPENAI_STT_TWO_STAGE,
                            onClick = { audioMode = ProviderAudioMode.OPENAI_STT_TWO_STAGE },
                            label = { Text("Whisper 两段式") },
                        )
                    }
                    if (audioMode == ProviderAudioMode.OPENAI_STT_TWO_STAGE) {
                        OutlinedTextField(
                            value = sttModel,
                            onValueChange = { sttModel = it },
                            label = { Text("STT 模型名（如 whisper-1）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                OutlinedTextField(
                    value = extraHeadersText,
                    onValueChange = { extraHeadersText = it },
                    label = { Text("自定义请求头（可选，每行 Key: Value）") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val profile = buildCandidateProfile()
                    onSave(profile, apiKey.trim().takeIf { it.isNotBlank() })
                },
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun PromptPresetEditorDialog(
    initial: PromptPreset,
    onDismiss: () -> Unit,
    onSave: (PromptPreset) -> Unit,
) {
    var title by remember { mutableStateOf(initial.title) }
    var subtitle by remember { mutableStateOf(initial.subtitle) }
    var systemPrompt by remember { mutableStateOf(initial.systemPrompt) }
    var userTemplate by remember { mutableStateOf(initial.userPromptTemplate) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑自定义 Prompt 预设") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("场景标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = subtitle,
                    onValueChange = { subtitle = it },
                    label = { Text("一句话说明") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = systemPrompt,
                    onValueChange = { systemPrompt = it },
                    label = { Text("System Prompt（建议保留 ## 核心结论与行动项）") },
                    minLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = userTemplate,
                    onValueChange = { userTemplate = it },
                    label = { Text("User 模板（支持 {{userNote}} 占位）") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            title = title.trim().ifBlank { "自定义场景" },
                            subtitle = subtitle.trim().ifBlank { "个性化在日生活解读预设" },
                            systemPrompt = systemPrompt.trim(),
                            userPromptTemplate = userTemplate.trim().ifBlank { "请帮我解读以下内容。{{userNote}}" },
                            isBuiltin = false,
                        ),
                    )
                },
            ) {
                Text("保存预设")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
