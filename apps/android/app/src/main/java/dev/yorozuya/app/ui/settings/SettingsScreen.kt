package dev.yorozuya.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VpnKey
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.BuildConfig
import dev.yorozuya.app.core.ai.AiClient
import dev.yorozuya.app.core.ai.AiConnectionTestResult
import dev.yorozuya.app.core.data.db.RequestLogEntity
import dev.yorozuya.app.core.data.prefs.UiDensity
import dev.yorozuya.app.core.data.prefs.UserPreferences
import dev.yorozuya.app.core.speech.ModelInstallState
import dev.yorozuya.app.core.speech.SpeechModelCatalog
import dev.yorozuya.app.core.speech.SpeechModelManager
import dev.yorozuya.app.core.update.AppUpdater
import dev.yorozuya.app.core.update.ReleaseUpdateInfo
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.PromptCategory
import dev.yorozuya.app.core.model.PromptOutputContract
import dev.yorozuya.app.core.model.PromptPreset
import dev.yorozuya.app.core.model.ProviderAudioMode
import dev.yorozuya.app.core.model.ProviderCapabilities
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ProviderProtocol
import dev.yorozuya.app.core.model.RecordToolType
import dev.yorozuya.app.core.model.ToolKind
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.theme.LocalYorozuyaSpacing
import dev.yorozuya.app.core.util.CrashDiagnostics
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaSectionLabel
import dev.yorozuya.app.ui.components.YorozuyaSegmentedBar
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class SettingsCategory(val label: String, val icon: ImageVector) {
    APPEARANCE("外观与显示", Icons.Outlined.Tune),
    PROVIDERS("接口与重命名", Icons.Outlined.VpnKey),
    SPEECH("离线语音字幕", Icons.Outlined.GraphicEq),
    PRESETS("场景预设", Icons.Outlined.AutoAwesome),
    TRASH("回收站", Icons.Outlined.DeleteOutline),
    ABOUT("关于与更新", Icons.Outlined.Info),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    providers: List<ProviderProfile>,
    presets: List<PromptPreset>,
    trashRecords: List<CaptureRecord> = emptyList(),
    requestLogs: List<RequestLogEntity> = emptyList(),
    aiClient: AiClient,
    appUpdater: AppUpdater? = null,
    speechModelManager: SpeechModelManager? = null,
    onRestoreTrashRecord: (String) -> Unit = {},
    onPermanentlyDeleteTrashRecord: (String) -> Unit = {},
    onEmptyTrash: () -> Unit = {},
    onSetActiveAsrModel: (String) -> Unit = {},
    onSetLiveSubtitlesEnabled: (Boolean) -> Unit = {},
    onSetLiveTranslateEnabled: (Boolean) -> Unit = {},
    onSetAutoRenameEnabled: (Boolean) -> Unit = {},
    onSaveRenameModelConfig: (String, String) -> Unit = { _, _ -> },
    hasGithubToken: Boolean = false,
    getGithubToken: () -> String? = { null },
    onSaveUpdateConfig: (String, String?) -> Unit = { _, _ -> },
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
    val context = LocalContext.current
    val spacing = LocalYorozuyaSpacing.current
    val extColors = LocalYorozuyaColors.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var editingProvider by remember { mutableStateOf<ProviderProfile?>(null) }
    var showNewProviderDialog by remember { mutableStateOf(false) }
    var editingPreset by remember { mutableStateOf<PromptPreset?>(null) }
    var inspectingLog by remember { mutableStateOf<RequestLogEntity?>(null) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var crashReportText by remember { mutableStateOf<String?>(null) }
    var onlyFailedLogs by remember { mutableStateOf(false) }
    val failedCount = remember(requestLogs) { requestLogs.count { !it.success } }
    var testResultMap by remember { mutableStateOf<Map<String, AiConnectionTestResult>>(emptyMap()) }
    var testingProviderId by remember { mutableStateOf<String?>(null) }

    var showUpdateConfigDialog by remember { mutableStateOf(false) }
    var showRenameConfigDialog by remember { mutableStateOf(false) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var localHasToken by remember(hasGithubToken) { mutableStateOf(hasGithubToken) }
    val effectiveRepoSlug = preferences.updateRepoSlug.ifBlank { BuildConfig.REPO_SLUG }
    fun openExternalUrl(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    var updateInfo by remember { mutableStateOf<ReleaseUpdateInfo?>(null) }
    var updateStatusMsg by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }
    var downloadedApkFile by remember { mutableStateOf<java.io.File?>(null) }

    val displayedLogs = remember(requestLogs, onlyFailedLogs) {
        if (onlyFailedLogs) requestLogs.filter { !it.success } else requestLogs
    }
    var selectedCategory by rememberSaveable { mutableStateOf(SettingsCategory.APPEARANCE) }
    var confirmEmptyTrash by remember { mutableStateOf(false) }

    fun categoryBadge(cat: SettingsCategory): String? = when (cat) {
        SettingsCategory.PROVIDERS -> providers.size.takeIf { it > 0 }?.toString()
        SettingsCategory.PRESETS -> presets.size.takeIf { it > 0 }?.toString()
        SettingsCategory.TRASH -> trashRecords.size.takeIf { it > 0 }?.toString()
        else -> null
    }

    val detailListContent: @Composable (Modifier) -> Unit = { listModifier ->
    LazyColumn(
        modifier = listModifier
            .fillMaxSize()
            .background(extColors.detailCanvas)
            .padding(horizontal = 22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = selectedCategory.label,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                )
                when (selectedCategory) {
                    SettingsCategory.PROVIDERS -> {
                        YorozuyaIvoryButton(
                            text = "添加接口",
                            icon = Icons.Outlined.Add,
                            height = 32.dp,
                            onClick = { showNewProviderDialog = true },
                        )
                    }
                    SettingsCategory.TRASH -> {
                        if (trashRecords.isNotEmpty()) {
                            YorozuyaGhostButton(
                                text = "清空回收站",
                                height = 30.dp,
                                textColor = extColors.recording,
                                borderColor = extColors.recording.copy(alpha = 0.35f),
                                onClick = { confirmEmptyTrash = true },
                            )
                        }
                    }
                    else -> {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = extColors.brandWarm.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} · ${BuildConfig.GIT_SHA}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = extColors.brandWarm,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }

        // 0. 应用内更新（GitHub Release）
        if (selectedCategory == SettingsCategory.ABOUT && appUpdater != null) {
            item {
                SettingsCard(title = "应用更新") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = effectiveRepoSlug.ifBlank { "未配置更新仓库" },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = if (localHasToken) "只读 Token 已加密保存" else "私有仓库需配置只读 Token",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (localHasToken) extColors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { showUpdateConfigDialog = true },
                                modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                            ) {
                                Text("配置")
                            }
                            Button(
                                enabled = !checkingUpdate && downloadProgress == null,
                                onClick = {
                                    if (effectiveRepoSlug.isBlank()) {
                                        showUpdateConfigDialog = true
                                        return@Button
                                    }
                                    scope.launch {
                                        checkingUpdate = true
                                        updateStatusMsg = null
                                        updateInfo = null
                                        downloadedApkFile = null
                                        try {
                                            val res = appUpdater.checkLatestRelease(
                                                repoSlug = effectiveRepoSlug,
                                                currentVersionName = BuildConfig.VERSION_NAME,
                                                githubToken = getGithubToken(),
                                            )
                                            res.fold(
                                                onSuccess = { info ->
                                                    updateInfo = info
                                                    updateStatusMsg = if (info.isNewer) {
                                                        "发现新版本 ${info.tagName}"
                                                    } else {
                                                        "已是最新（${info.tagName}）"
                                                    }
                                                },
                                                onFailure = { e ->
                                                    updateStatusMsg = "检查失败：${e.message ?: "网络超时或配置有误"}"
                                                },
                                            )
                                        } catch (e: Exception) {
                                            updateStatusMsg = "检查失败：${e.message ?: "未知异常"}"
                                        } finally {
                                            checkingUpdate = false
                                        }
                                    }
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                            ) {
                                Text(if (checkingUpdate) "检查中..." else "检查更新")
                            }
                        }
                    }

                    updateStatusMsg?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelMedium,
                            color = when {
                                msg.startsWith("发现新版本") -> extColors.brandWarm
                                msg.startsWith("已是最新") -> extColors.success
                                else -> MaterialTheme.colorScheme.error
                            },
                        )
                    }

                    val info = updateInfo
                    if (info != null && info.isNewer) {
                        if (info.notes.isNotBlank()) {
                            Text(
                                text = info.notes.trim(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        downloadProgress?.let { progress ->
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = "下载中 ${(progress * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = extColors.brandWarm,
                            )
                        }
                        val readyFile = downloadedApkFile
                        Button(
                            enabled = downloadProgress == null,
                            onClick = {
                                if (readyFile != null && readyFile.exists()) {
                                    val launched = AppUpdater.triggerApkInstall(context, readyFile)
                                    if (!launched) {
                                        updateStatusMsg = "请在系统设置中允许「安装未知应用」，返回后再点一次安装"
                                    }
                                } else {
                                    scope.launch {
                                        downloadProgress = 0f
                                        val res = appUpdater.downloadApk(
                                            cacheDir = context.cacheDir,
                                            info = info,
                                            githubToken = getGithubToken(),
                                            onProgress = { p -> downloadProgress = p },
                                        )
                                        downloadProgress = null
                                        res.fold(
                                            onSuccess = { file ->
                                                downloadedApkFile = file
                                                val launched = AppUpdater.triggerApkInstall(context, file)
                                                if (!launched) {
                                                    updateStatusMsg = "下载完成，请允许「安装未知应用」后再次点击安装"
                                                }
                                            },
                                            onFailure = { e ->
                                                updateStatusMsg = "下载失败：${e.message}"
                                            },
                                        )
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 46.dp),
                        ) {
                            val sizeMb = if (info.assetSizeBytes > 0L) {
                                " (%.1f MB)".format(info.assetSizeBytes / (1024f * 1024f))
                            } else {
                                ""
                            }
                            Text(if (readyFile != null) "安装 ${info.tagName}" else "下载并更新 ${info.tagName}$sizeMb")
                        }
                    }
                }
            }
        }

        // 0.5 离线语音与实时字幕模型
        if (selectedCategory == SettingsCategory.SPEECH && speechModelManager != null) {
            item {
                val modelStates by speechModelManager.states.collectAsState()
                SettingsCard(title = "离线语音与实时字幕") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 46.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("录音时开启实时字幕", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "端侧本地识别日语/多语种，同时照常分片保存原声",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = preferences.liveSubtitlesEnabled,
                            onCheckedChange = onSetLiveSubtitlesEnabled,
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 46.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("实时翻成中文字幕", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "联网时调用默认接口秒翻，断网自动保留本地原文字幕",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = preferences.liveTranslateEnabled,
                            onCheckedChange = onSetLiveTranslateEnabled,
                        )
                    }

                    HorizontalDivider(color = extColors.hairline)

                    val effectiveActiveId = preferences.activeAsrModelId.ifBlank {
                        SpeechModelCatalog.selectableAsrModels
                            .firstOrNull { modelStates[it.id] is ModelInstallState.Installed }
                            ?.id
                            .orEmpty()
                    }

                    SpeechModelCatalog.selectableAsrModels.forEach { spec ->
                        val st = modelStates[spec.id] ?: ModelInstallState.NotInstalled
                        val isActive = effectiveActiveId == spec.id && st is ModelInstallState.Installed

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = if (isActive) extColors.highlightSurface else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            border = BorderStroke(
                                1.dp,
                                if (isActive) extColors.brandWarm.copy(alpha = 0.45f) else extColors.hairline,
                            ),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(spec.title, style = MaterialTheme.typography.titleSmall)
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = extColors.brandWarm.copy(alpha = 0.16f),
                                        ) {
                                            Text(
                                                text = spec.badge,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = extColors.brandWarm,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = when (st) {
                                            is ModelInstallState.Installed -> SpeechModelManager.formatSize(st.sizeBytes)
                                            else -> "约 ${SpeechModelManager.formatSize(spec.approxSizeBytes)}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                Text(
                                    text = spec.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                when (st) {
                                    is ModelInstallState.NotInstalled -> {
                                        OutlinedButton(
                                            onClick = {
                                                speechModelManager.downloadModel(spec.id) {
                                                    if (effectiveActiveId.isBlank()) {
                                                        onSetActiveAsrModel(spec.id)
                                                    }
                                                }
                                            },
                                            modifier = Modifier.defaultMinSize(minHeight = 38.dp),
                                        ) {
                                            Text("下载模型")
                                        }
                                    }

                                    is ModelInstallState.Downloading -> {
                                        LinearProgressIndicator(
                                            progress = { st.progress },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "下载中 ${(st.progress * 100).roundToInt()}% · ${SpeechModelManager.formatSize(st.downloadedBytes)} / ${SpeechModelManager.formatSize(st.totalBytes)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = extColors.brandWarm,
                                            )
                                            TextButton(onClick = { speechModelManager.cancelDownload(spec.id) }) {
                                                Text("取消")
                                            }
                                        }
                                    }

                                    is ModelInstallState.Extracting -> {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                        Text(
                                            text = "正在解压模型文件，请稍候...",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = extColors.brandWarm,
                                        )
                                    }

                                    is ModelInstallState.Installed -> {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (isActive) {
                                                Text(
                                                    text = "✓ 当前使用中",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = extColors.success,
                                                )
                                            } else {
                                                OutlinedButton(
                                                    onClick = { onSetActiveAsrModel(spec.id) },
                                                    modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                                                ) {
                                                    Text("切换使用")
                                                }
                                            }
                                            TextButton(
                                                onClick = {
                                                    speechModelManager.deleteModel(spec.id)
                                                    if (isActive) onSetActiveAsrModel("")
                                                },
                                            ) {
                                                Text("删除", color = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    }

                                    is ModelInstallState.Error -> {
                                        Text(
                                            text = st.message,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                        OutlinedButton(
                                            onClick = { speechModelManager.downloadModel(spec.id) },
                                            modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                                        ) {
                                            Text("重试下载")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 0.6 会话自动重命名
        if (selectedCategory == SettingsCategory.PROVIDERS) item {
            val renameProvider = providers.firstOrNull { it.id == preferences.renameProviderId }
            val renameSummary = buildString {
                append(renameProvider?.name ?: "跟随默认接口")
                if (preferences.renameModelOverride.isNotBlank()) {
                    append(" · ${preferences.renameModelOverride}")
                }
            }
            SettingsCard(title = "会话自动重命名") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 46.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("解读完成后自动生成标题", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = "按内容自动概括 6～14 字中文标题，也可在详情右上角手动触发",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = preferences.autoRenameEnabled,
                        onCheckedChange = onSetAutoRenameEnabled,
                    )
                }

                HorizontalDivider(color = extColors.hairline)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("重命名模型", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = renameSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = { showRenameConfigDialog = true },
                        modifier = Modifier.defaultMinSize(minHeight = 38.dp),
                    ) {
                        Text("单独配置")
                    }
                }
            }
        }

        // 1. 外观与阅读（对齐 Anjian flow-byok / fold-v2-settings 内嵌分段选择器）
        if (selectedCategory == SettingsCategory.APPEARANCE) item {
            SettingsCard(title = "主题与信息密度") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("外观主题", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = if (preferences.darkTheme) "深夜咖啡" else "生成和纸",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    YorozuyaSegmentedBar(
                        options = listOf("深夜咖啡", "生成和纸"),
                        selectedIndex = if (preferences.darkTheme) 0 else 1,
                        onSelect = { idx -> onSetDarkTheme(idx == 0) },
                    )
                }

                HorizontalDivider(color = extColors.hairline)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("界面信息密度", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = preferences.density.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    YorozuyaSegmentedBar(
                        options = UiDensity.entries.map { it.label },
                        selectedIndex = UiDensity.entries.indexOf(preferences.density).coerceAtLeast(0),
                        onSelect = { idx -> onSetDensity(UiDensity.entries[idx]) },
                    )
                }

                HorizontalDivider(color = extColors.hairline)

                val percent = (preferences.fontScale * 100f).roundToInt()
                val fontSteps = listOf(0.9f to "90%", 1.0f to "100%", 1.1f to "110%", 1.2f to "120%")
                val closestFontIdx = fontSteps.indices.minByOrNull { kotlin.math.abs(fontSteps[it].first - preferences.fontScale) } ?: 1
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("全局字号缩放", style = MaterialTheme.typography.bodyMedium)
                        Text("$percent%", style = MaterialTheme.typography.labelSmall, color = extColors.brandWarm)
                    }
                    YorozuyaSegmentedBar(
                        options = fontSteps.map { it.second },
                        selectedIndex = closestFontIdx,
                        onSelect = { idx -> onSetFontScale(fontSteps[idx].first) },
                    )
                }

                HorizontalDivider(color = extColors.hairline)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("高清小字模式", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "细密合同/药袋提升至 2560px",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = preferences.highResSmallText, onCheckedChange = onSetHighResSmallText)
                }
            }
        }

        // 2. 模型接口
        if (selectedCategory == SettingsCategory.PROVIDERS) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("模型接口", style = MaterialTheme.typography.titleMedium)
                    Button(
                        onClick = { showNewProviderDialog = true },
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("添加")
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
                                text = "添加 API 后即可解读，离线仍可录音和存图。",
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
                                        text = if (hasSecret(profile)) "Key 已加密" else "未填 Key",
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
        }

        // 3. 场景预设
        if (selectedCategory == SettingsCategory.PRESETS) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("场景预设（${presets.size}）", style = MaterialTheme.typography.titleMedium)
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
                        modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("新建")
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
                                    text = if (preset.isBuiltin) "内置" else "自定义",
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
        }

        // 3.5 回收站（30 天自动过期清理）
        if (selectedCategory == SettingsCategory.TRASH) {
            item {
                SettingsCard(title = "30 天自动清理保护") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (trashRecords.isEmpty()) "回收站当前为空" else "共 ${trashRecords.size} 条待清理记录",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "删除的录音与拍照记录会保留 30 天，到期启动时自动彻底删除并释放本地空间。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (trashRecords.isNotEmpty()) {
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = { confirmEmptyTrash = true },
                                modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                            ) {
                                Text("清空", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            if (trashRecords.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, extColors.hairline),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("没有已删除的记录", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "在首页左滑或批量删除时，记录会先安全暂存在这里。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(trashRecords, key = { it.id }) { record ->
                    val remainingDays = remember(record.deletedAt) { remainingTrashDays(record.deletedAt) }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, extColors.hairline),
                    ) {
                        Column(
                            modifier = Modifier.padding(spacing.cardPadding),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = record.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    ) {
                                        Text(
                                            text = if (record.toolType == RecordToolType.AUDIO) "录音" else "拍照",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = "剩余 ${remainingDays} 天",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (remainingDays <= 3) MaterialTheme.colorScheme.error else extColors.brandWarm,
                                )
                            }

                            Text(
                                text = "删除于 ${TimeUtil.formatLocalTime(record.deletedAt ?: record.updatedAt)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(onClick = { onPermanentlyDeleteTrashRecord(record.id) }) {
                                    Text("彻底删除", color = MaterialTheme.colorScheme.error)
                                }
                                Spacer(Modifier.width(6.dp))
                                OutlinedButton(
                                    onClick = { onRestoreTrashRecord(record.id) },
                                    modifier = Modifier.defaultMinSize(minHeight = 38.dp),
                                ) {
                                    Text("恢复记录")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. 关于与诊断入口
        if (selectedCategory == SettingsCategory.ABOUT) item {
            SettingsCard(title = "关于") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("万事屋 Yorozuya", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "版本 v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${BuildConfig.GIT_SHA}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                HorizontalDivider(color = extColors.hairline)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showLogsDialog = true }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("请求日志与诊断", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = if (failedCount > 0) {
                                "共 ${requestLogs.size} 条 · 失败 $failedCount 条（已脱敏）"
                            } else {
                                "共 ${requestLogs.size} 条请求记录（已脱敏）"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (failedCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "查看",
                        style = MaterialTheme.typography.labelMedium,
                        color = extColors.brandWarm,
                    )
                }

                HorizontalDivider(color = extColors.hairline)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { crashReportText = CrashDiagnostics.buildReport(context) }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("崩溃诊断报告", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = "查看最近闪退原因、系统退出码与音频步骤记录",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "查看",
                        style = MaterialTheme.typography.labelMedium,
                        color = extColors.brandWarm,
                    )
                }

                HorizontalDivider(color = extColors.hairline)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (effectiveRepoSlug.isNotBlank()) {
                                openExternalUrl("https://github.com/$effectiveRepoSlug")
                            } else {
                                showUpdateConfigDialog = true
                            }
                        }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("GitHub 仓库", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = effectiveRepoSlug.ifBlank { "尚未配置仓库，点击设置" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = "打开 GitHub 仓库",
                        tint = extColors.brandWarm,
                    )
                }

                if (effectiveRepoSlug.isNotBlank()) {
                    HorizontalDivider(color = extColors.hairline)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { openExternalUrl("https://github.com/$effectiveRepoSlug/releases") }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Releases 发布页", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "查看历史版本更新日志与 APK 安装包",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = "打开 Releases",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                HorizontalDivider(color = extColors.hairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { openExternalUrl("https://github.com/settings/personal-access-tokens/new") }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("创建只读更新 Token", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = "前往 GitHub 生成仅含 Contents: Read 权限的 PAT",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = "创建 GitHub Token",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        if (maxWidth >= 540.dp) {
            // 1:1 对齐 fold-v2-settings：左侧 216dp #141210 极简图标分类栏 + 右侧 #161411 沉静详情页
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .width(216.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(horizontal = 12.dp, vertical = 16.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = "设置",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(start = 10.dp, bottom = 10.dp),
                    )

                    SettingsCategory.entries.forEach { cat ->
                        val active = selectedCategory == cat
                        val badge = categoryBadge(cat)
                        val isWarmBadge = cat == SettingsCategory.SPEECH || cat == SettingsCategory.ABOUT
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(11.dp))
                                .background(
                                    if (active) extColors.brandWarm.copy(alpha = 0.14f) else Color.Transparent,
                                )
                                .clickable { selectedCategory = cat }
                                .padding(horizontal = 11.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = cat.icon,
                                    contentDescription = null,
                                    tint = if (active) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = cat.label,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 12.5.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    ),
                                    color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (badge != null) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(
                                            if (active || isWarmBadge) {
                                                extColors.brandWarm.copy(alpha = 0.18f)
                                            } else if (extColors.isDark) {
                                                Color(0x12F4EFE6)
                                            } else {
                                                Color(0x141F1C19)
                                            },
                                        )
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = badge,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = if (active || isWarmBadge) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.weight(1f))
                    HorizontalDivider(
                        color = extColors.hairline,
                        modifier = Modifier.padding(vertical = 10.dp),
                    )
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "万事屋 Yorozuya",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                        )
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} · GitHub 自动更新",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        )
                    }
                }

                VerticalDivider(color = extColors.hairline)

                detailListContent(Modifier.weight(1f))
            }
        } else {
            // 手机 / 外屏：无边框顶部胶囊分类栏 + 详情列表
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SettingsCategory.entries.forEach { cat ->
                        val active = selectedCategory == cat
                        val badge = categoryBadge(cat)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (active) extColors.brandWarm.copy(alpha = 0.16f) else Color.Transparent,
                                )
                                .clickable { selectedCategory = cat }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = cat.icon,
                                contentDescription = null,
                                tint = if (active) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = cat.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (badge != null) {
                                Text(
                                    text = badge,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = if (active) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = extColors.hairline)
                detailListContent(Modifier.weight(1f))
            }
        }
    }

    if (confirmEmptyTrash) {
        AlertDialog(
            onDismissRequest = { confirmEmptyTrash = false },
            title = { Text("清空回收站？") },
            text = {
                Text("将永久删除回收站中的全部 ${trashRecords.size} 条记录以及本地音频/图片文件，此操作无法恢复。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmEmptyTrash = false
                        onEmptyTrash()
                    },
                ) {
                    Text("确认清空")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmptyTrash = false }) { Text("取消") }
            },
        )
    }

    crashReportText?.let { report ->
        AlertDialog(
            onDismissRequest = { crashReportText = null },
            title = { Text("崩溃诊断报告") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = report,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(report))
                        crashReportText = null
                    },
                ) {
                    Text("复制报告")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            CrashDiagnostics.clear(context)
                            crashReportText = CrashDiagnostics.buildReport(context)
                        },
                    ) {
                        Text("清空", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { crashReportText = null }) {
                        Text("关闭")
                    }
                }
            },
        )
    }

    if (showLogsDialog) {
        AlertDialog(
            onDismissRequest = { showLogsDialog = false },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("请求日志（${requestLogs.size}）")
                    if (requestLogs.isNotEmpty()) {
                        TextButton(onClick = onClearRequestLogs) {
                            Text("清空", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !onlyFailedLogs,
                            onClick = { onlyFailedLogs = false },
                            label = { Text("全部 (${requestLogs.size})") },
                        )
                        FilterChip(
                            selected = onlyFailedLogs,
                            onClick = { onlyFailedLogs = true },
                            label = { Text("失败 ($failedCount)") },
                        )
                    }
                    if (displayedLogs.isEmpty()) {
                        Text(
                            text = if (onlyFailedLogs) "没有失败记录" else "暂无请求记录",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            displayedLogs.take(40).forEach { log ->
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { inspectingLog = log },
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                    border = BorderStroke(
                                        1.dp,
                                        if (log.success) extColors.hairline else MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
                                    ),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = "${if (log.success) "✓" else "✗"} ${log.operation}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (log.success) extColors.success else MaterialTheme.colorScheme.error,
                                            )
                                            Text(
                                                text = "${log.httpStatus ?: "NET"} · ${log.latencyMs}ms",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            text = "${log.providerName} · ${TimeUtil.formatLocalTime(log.createdAt)}",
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
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLogsDialog = false }) { Text("关闭") }
            },
        )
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

    if (showRenameConfigDialog) {
        var selectedPid by remember(preferences.renameProviderId) { mutableStateOf(preferences.renameProviderId) }
        var modelInput by remember(preferences.renameModelOverride) { mutableStateOf(preferences.renameModelOverride) }
        AlertDialog(
            onDismissRequest = { showRenameConfigDialog = false },
            title = { Text("配置重命名模型") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "可指定更轻快、便宜的接口或小模型专门用于生成会话标题：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = selectedPid.isBlank(),
                            onClick = { selectedPid = "" },
                            label = { Text("跟随默认接口") },
                        )
                        providers.forEach { p ->
                            FilterChip(
                                selected = selectedPid == p.id,
                                onClick = { selectedPid = p.id },
                                label = { Text(p.name) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        label = { Text("轻量模型名（可选，留空用该接口默认模型）") },
                        placeholder = { Text("如 gpt-4o-mini / gemini-2.5-flash-lite") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveRenameModelConfig(selectedPid, modelInput)
                        showRenameConfigDialog = false
                    },
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameConfigDialog = false }) { Text("取消") }
            },
        )
    }

    if (showUpdateConfigDialog) {
        UpdateConfigDialog(
            initialRepo = effectiveRepoSlug,
            hasExistingToken = localHasToken,
            onDismiss = { showUpdateConfigDialog = false },
            onSave = { repo, token ->
                onSaveUpdateConfig(repo, token)
                if (!token.isNullOrBlank()) localHasToken = true
                showUpdateConfigDialog = false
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
private fun UpdateConfigDialog(
    initialRepo: String,
    hasExistingToken: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String?) -> Unit,
) {
    var repoSlug by remember { mutableStateOf(initialRepo) }
    var token by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("应用更新配置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = repoSlug,
                    onValueChange = { repoSlug = it },
                    label = { Text("GitHub 仓库（owner/repo）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = {
                        Text(if (hasExistingToken) "更新只读 Token（留空保持不变）" else "GitHub 只读 Token（Contents: Read）")
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(repoSlug.trim(), token.trim().takeIf { it.isNotBlank() })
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
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        YorozuyaSectionLabel(text = title)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = extColors.cardSurface,
            border = BorderStroke(1.dp, extColors.hairline),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 15.dp, vertical = 13.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                content()
            }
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

private fun remainingTrashDays(deletedAtIso: String?, retentionDays: Long = 30L): Int {
    if (deletedAtIso.isNullOrBlank()) return retentionDays.toInt()
    return runCatching {
        val deletedInstant = java.time.Instant.parse(deletedAtIso)
        val elapsedDays = java.time.Duration.between(deletedInstant, java.time.Instant.now()).toDays()
        (retentionDays - elapsedDays).coerceIn(1L, retentionDays).toInt()
    }.getOrDefault(retentionDays.toInt())
}
