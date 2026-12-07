package dev.yorozuya.app.ui.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuOpen
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.DeleteOutline
import dev.yorozuya.app.core.cloud.CloudSessionManager
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.nl.translate.TranslateLanguage
import dev.yorozuya.app.BuildConfig
import dev.yorozuya.app.core.ai.AiClient
import dev.yorozuya.app.core.ai.AiConnectionTestResult
import dev.yorozuya.app.core.ai.AiPricing
import dev.yorozuya.app.core.ai.ProviderModelCatalog
import dev.yorozuya.app.core.data.db.RequestLogEntity
import dev.yorozuya.app.core.data.prefs.LiveTranslateMode
import dev.yorozuya.app.core.data.prefs.UiDensity
import dev.yorozuya.app.core.data.prefs.UserPreferences
import dev.yorozuya.app.core.speech.ModelInstallState
import dev.yorozuya.app.core.speech.SpeechModelCatalog
import dev.yorozuya.app.core.speech.SpeechModelManager
import dev.yorozuya.app.core.translate.LocalTranslateEngine
import dev.yorozuya.app.core.translate.OfflinePackStatus
import dev.yorozuya.app.core.update.ApkDownloadState
import dev.yorozuya.app.core.update.AppUpdateManager
import dev.yorozuya.app.core.update.AppUpdateUiState
import dev.yorozuya.app.core.update.AppUpdater
import dev.yorozuya.app.core.update.ReleaseUpdateInfo
import dev.yorozuya.app.core.update.UpdateStatusKind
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
import dev.yorozuya.app.tools.audio.EffectiveRecordingDisplay
import dev.yorozuya.app.tools.audio.RecordingBackgroundDisplayMode
import dev.yorozuya.app.tools.audio.RecordingKeepAliveDialog
import dev.yorozuya.app.tools.audio.RecordingKeepAliveHelper
import dev.yorozuya.app.tools.lens.LensOcrEngineType
import dev.yorozuya.app.tools.lens.OcrEngineSelectorSection
import dev.yorozuya.app.tools.lens.OcrModelManager
import dev.yorozuya.app.ui.components.ProviderModelPickerDialog
import dev.yorozuya.app.ui.components.YorozuyaChoiceChip
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaDropdownMenu
import dev.yorozuya.app.ui.components.YorozuyaKeepAliveTabHost
import dev.yorozuya.app.ui.components.YorozuyaMarkdown
import dev.yorozuya.app.ui.components.YorozuyaMotion
import dev.yorozuya.app.ui.components.YorozuyaProgressBar
import dev.yorozuya.app.ui.components.yorozuyaClickable
import dev.yorozuya.app.ui.components.yorozuyaPressScale
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaGhostIconButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaLabeledField
import dev.yorozuya.app.ui.components.YorozuyaSectionLabel
import dev.yorozuya.app.ui.components.YorozuyaSegmentedBar
import dev.yorozuya.app.ui.components.YorozuyaStatusPill
import dev.yorozuya.app.ui.components.YorozuyaSwitch
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class SettingsCategory(val label: String, val icon: ImageVector) {
    CLOUD("云端与反馈", Icons.Outlined.Cloud),
    APPEARANCE("外观与显示", Icons.Outlined.Tune),
    PROVIDERS("接口与重命名", Icons.Outlined.VpnKey),
    AI_USAGE("AI 用量", Icons.Outlined.CalendarMonth),
    SPEECH("离线与端侧引擎", Icons.Outlined.GraphicEq),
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
    modelCatalog: ProviderModelCatalog? = null,
    appUpdateManager: AppUpdateManager? = null,
    speechModelManager: SpeechModelManager? = null,
    localTranslateEngine: LocalTranslateEngine? = null,
    ocrEngineType: LensOcrEngineType = LensOcrEngineType.PADDLE_PP_OCR_V5,
    ocrModelManager: OcrModelManager? = null,
    onSelectOcrEngine: (LensOcrEngineType) -> Unit = {},
    cloudSessionManager: CloudSessionManager? = null,
    mapProviderConfigStore: dev.yorozuya.app.core.places.MapProviderConfigStore? = null,
    placeRepository: dev.yorozuya.app.core.places.PlaceRepository? = null,
    webSearchConfigStore: dev.yorozuya.app.core.search.WebSearchConfigStore? = null,
    webSearchRepository: dev.yorozuya.app.core.search.WebSearchRepository? = null,
    onRestoreTrashRecord: (String) -> Unit = {},
    onPermanentlyDeleteTrashRecord: (String) -> Unit = {},
    onEmptyTrash: () -> Unit = {},
    onSetActiveAsrModel: (String) -> Unit = {},
    onSetLiveSubtitlesEnabled: (Boolean) -> Unit = {},
    onSetLiveTranslateEnabled: (Boolean) -> Unit = {},
    onSetLiveTranslateMode: (LiveTranslateMode) -> Unit = {},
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

    var showRenameConfigDialog by remember { mutableStateOf(false) }
    var showBugReportDialog by remember { mutableStateOf(false) }
    var showKeepAliveDialog by remember { mutableStateOf(false) }
    val effectiveRepoSlug = preferences.updateRepoSlug
        .ifBlank { BuildConfig.REPO_SLUG }
        .ifBlank { "yusixian/yorozuya" }
    val cloudState by (cloudSessionManager?.state?.collectAsState() ?: remember {
        mutableStateOf(dev.yorozuya.app.core.cloud.CloudSessionUiState())
    })
    val effectiveCloudBaseUrl = cloudState.baseUrl.ifBlank {
        preferences.cloudBaseUrl.ifBlank { BuildConfig.CLOUD_BASE_URL }
    }.trim().trimEnd('/')
    fun openExternalUrl(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    val updateState by (appUpdateManager?.state?.collectAsState() ?: remember { mutableStateOf(AppUpdateUiState()) })
    val checkingUpdate = updateState.checking
    val updateInfo = updateState.releaseInfo
    val updateStatusMsg = updateState.statusMessage
    val downloadState = updateState.downloadState

    val displayedLogs = remember(requestLogs, onlyFailedLogs) {
        if (onlyFailedLogs) requestLogs.filter { !it.success } else requestLogs
    }
    val selectedCategoryState = rememberSaveable { mutableStateOf(SettingsCategory.APPEARANCE) }
    var confirmEmptyTrash by remember { mutableStateOf(false) }

    val aiUsage30dCostBadge = remember(requestLogs) {
        val summary30d = computeAiUsageSummary(
            logs = requestLogs,
            timeRange = UsageTimeRange.DAYS_30,
            sourceFilter = UsageSourceFilter.ALL,
        )
        AiPricing.formatCompactJpyBadge(summary30d.totalCostMicroUsd)
    }

    fun categoryBadge(cat: SettingsCategory): String? = when (cat) {
        SettingsCategory.CLOUD -> if (cloudState.loggedIn) "已连" else null
        SettingsCategory.PROVIDERS -> providers.size.takeIf { it > 0 }?.toString()
        SettingsCategory.AI_USAGE -> aiUsage30dCostBadge
        SettingsCategory.PRESETS -> presets.size.takeIf { it > 0 }?.toString()
        SettingsCategory.TRASH -> trashRecords.size.takeIf { it > 0 }?.toString()
        SettingsCategory.ABOUT -> when (val ds = downloadState) {
            is ApkDownloadState.Downloading -> "${(ds.fraction * 100).roundToInt()}%"
            is ApkDownloadState.Reconnecting -> "续传"
            is ApkDownloadState.Ready -> "可装"
            is ApkDownloadState.Paused -> "${(ds.fraction * 100).roundToInt()}%"
            else -> if (updateInfo?.isNewer == true) "新" else null
        }
        else -> null
    }

    fun triggerUpdateCheck() {
        val manager = appUpdateManager ?: return
        if (effectiveCloudBaseUrl.isNotBlank()) {
            manager.checkForSelfHostedUpdate(
                cloudBaseUrl = effectiveCloudBaseUrl,
                currentVersionName = BuildConfig.VERSION_NAME,
            )
            return
        }
        if (effectiveRepoSlug.isBlank()) {
            Toast.makeText(context, "当前构建未配置更新地址", Toast.LENGTH_SHORT).show()
            return
        }
        manager.checkForUpdate(
            repoSlug = effectiveRepoSlug,
            currentVersionName = BuildConfig.VERSION_NAME,
            githubToken = getGithubToken(),
        )
    }

    val detailListContent: @Composable (SettingsCategory, Modifier) -> Unit = { category, listModifier ->
    LazyColumn(
        modifier = listModifier
            .fillMaxSize()
            .background(extColors.detailCanvas)
            .padding(horizontal = 22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = category.label,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                )
                when (category) {
                    SettingsCategory.PROVIDERS -> {
                        YorozuyaIvoryButton(
                            text = "添加接口",
                            icon = Icons.Outlined.Add,
                            height = 32.dp,
                            onClick = { showNewProviderDialog = true },
                        )
                    }
                    SettingsCategory.PRESETS -> {
                        YorozuyaIvoryButton(
                            text = "新建预设",
                            icon = Icons.Outlined.Add,
                            height = 32.dp,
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
                    SettingsCategory.ABOUT -> {
                        if (appUpdateManager != null) {
                            YorozuyaGhostButton(
                                text = if (checkingUpdate) "检查中..." else "检查更新",
                                icon = Icons.Outlined.Refresh,
                                enabled = !checkingUpdate && !updateState.isDownloadingOrRetrying,
                                height = 32.dp,
                                cornerRadius = 999.dp,
                                textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                containerColor = extColors.cardSurface,
                                onClick = { triggerUpdateCheck() },
                            )
                        }
                    }
                    else -> {
                        YorozuyaStatusPill(
                            text = "v${BuildConfig.VERSION_NAME} · ${BuildConfig.GIT_SHA}",
                            color = extColors.brandWarm,
                        )
                    }
                }
            }
        }

        // 0. 应用内更新（GitHub Release · App 级后台下载 + HTTP Range 断点续传 + 自动重连）
        if (category == SettingsCategory.CLOUD && cloudSessionManager != null) {
            item {
                CloudAccountAndFeedbackSection(
                    cloudSessionManager = cloudSessionManager,
                    onOpenBugReport = { showBugReportDialog = true },
                )
            }
        }

        if (category == SettingsCategory.AI_USAGE) {
            item {
                AiUsagePanel(
                    requestLogs = requestLogs,
                    onInspectLog = { inspectingLog = it },
                    onClearLogs = onClearRequestLogs,
                )
            }
        }

        if (category == SettingsCategory.ABOUT && appUpdateManager != null) {
            item {
                val info = updateInfo
                val ds = downloadState
                SettingsCard(title = "应用更新") {
                    // 单层卡片头：左侧版本与状态过渡，右侧唯一状态胶囊，消除版本号复读
                    val headerSubtitle = when {
                        info != null && info.isNewer && ds is ApkDownloadState.Downloading ->
                            "v${BuildConfig.VERSION_NAME} → ${info.tagName} · 正在后台下载"
                        info != null && info.isNewer && ds is ApkDownloadState.Reconnecting ->
                            "v${BuildConfig.VERSION_NAME} → ${info.tagName} · 网络重连中"
                        info != null && info.isNewer && ds is ApkDownloadState.Paused ->
                            "v${BuildConfig.VERSION_NAME} → ${info.tagName} · 下载已暂停"
                        info != null && info.isNewer && ds is ApkDownloadState.Ready ->
                            "v${BuildConfig.VERSION_NAME} → ${info.tagName} · 安装包已就绪"
                        info != null && info.isNewer ->
                            "当前 v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · 发现新版本"
                        else ->
                            "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${BuildConfig.GIT_SHA}"
                    }

                    val pillPair: Pair<String, Color>? = when {
                        info != null && info.isNewer && ds is ApkDownloadState.Downloading ->
                            "${(ds.fraction * 100).roundToInt()}%" to extColors.brandWarm
                        info != null && info.isNewer && ds is ApkDownloadState.Reconnecting ->
                            "重连中" to extColors.warning
                        info != null && info.isNewer && ds is ApkDownloadState.Ready ->
                            "可安装" to extColors.success
                        info != null && info.isNewer -> {
                            val sizeSuffix = when {
                                info.hasDeltaPatch -> " · 增量 ${AppUpdater.formatBytes(info.deltaAssetSizeBytes)}"
                                info.assetSizeBytes > 0L -> " · ${AppUpdater.formatBytes(info.assetSizeBytes)}"
                                else -> ""
                            }
                            "${info.tagName}$sizeSuffix" to extColors.brandWarm
                        }
                        updateState.statusKind == UpdateStatusKind.UP_TO_DATE ->
                            "已是最新版本" to extColors.success
                        updateState.statusKind == UpdateStatusKind.ERROR ->
                            "检查失败" to MaterialTheme.colorScheme.error
                        else -> null
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = "万事屋 Yorozuya",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            )
                            Text(
                                text = headerSubtitle,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        pillPair?.let { (pillText, pillColor) ->
                            Spacer(Modifier.width(10.dp))
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(pillColor.copy(alpha = 0.12f))
                                    .border(1.dp, pillColor.copy(alpha = 0.30f), RoundedCornerShape(999.dp))
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(pillColor),
                                )
                                Text(
                                    text = pillText,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = pillColor,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    // 仅在出错或有特殊提示（如授权安装未知应用）时显示单行提示，避免和顶行重复
                    val showExtraNotice = updateStatusMsg != null && (
                        updateState.statusKind == UpdateStatusKind.ERROR ||
                            updateState.statusKind == UpdateStatusKind.NEUTRAL ||
                            (updateState.statusKind == UpdateStatusKind.NEW_VERSION && updateStatusMsg.contains("安装未知应用"))
                        )
                    if (showExtraNotice) {
                        Text(
                            text = updateStatusMsg.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = when (updateState.statusKind) {
                                UpdateStatusKind.ERROR -> MaterialTheme.colorScheme.error
                                UpdateStatusKind.NEW_VERSION -> extColors.brandWarm
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }

                    val notesMatchCurrentOrNewer = info != null &&
                        info.notes.isNotBlank() &&
                        (info.isNewer || info.tagName.removePrefix("v") == BuildConfig.VERSION_NAME)
                    AnimatedVisibility(
                        visible = notesMatchCurrentOrNewer,
                        enter = YorozuyaMotion.drawerEnter,
                        exit = YorozuyaMotion.drawerExit,
                    ) {
                        if (info != null && notesMatchCurrentOrNewer) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                HorizontalDivider(color = extColors.hairline)
                                ReleaseNotesEditorialSection(
                                    tagName = info.tagName,
                                    markdown = info.notes.trim(),
                                )
                            }
                        }
                    }
                    AnimatedVisibility(
                        visible = info != null && info.isNewer,
                        enter = YorozuyaMotion.drawerEnter,
                        exit = YorozuyaMotion.drawerExit,
                    ) {
                        if (info != null && info.isNewer) {
                            val sizeLabel = when {
                                info.hasDeltaPatch && info.assetSizeBytes > 0L ->
                                    " · 增量 ${AppUpdater.formatBytes(info.deltaAssetSizeBytes)}（原 ${AppUpdater.formatBytes(info.assetSizeBytes)}）"
                                info.hasDeltaPatch ->
                                    " · 增量 ${AppUpdater.formatBytes(info.deltaAssetSizeBytes)}"
                                info.assetSizeBytes > 0L ->
                                    " · ${AppUpdater.formatBytes(info.assetSizeBytes)}"
                                else -> ""
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (info.notes.isBlank()) {
                                    HorizontalDivider(color = extColors.hairline)
                                }
                                when (ds) {
                                    is ApkDownloadState.Downloading -> {
                                        HorizontalDivider(color = extColors.hairline)
                                        YorozuyaProgressBar(
                                            progress = ds.fraction,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                val speedText = AppUpdater.formatSpeed(ds.speedBytesPerSec)
                                                val detail = buildString {
                                                    if (ds.totalBytes > 0L) {
                                                        append("${AppUpdater.formatBytes(ds.downloadedBytes)} / ${AppUpdater.formatBytes(ds.totalBytes)}")
                                                    } else if (ds.downloadedBytes > 0L) {
                                                        append(AppUpdater.formatBytes(ds.downloadedBytes))
                                                    } else {
                                                        append("下载中 ${(ds.fraction * 100).roundToInt()}%")
                                                    }
                                                    if (speedText.isNotEmpty()) append(" · $speedText")
                                                }
                                                Text(
                                                    text = detail,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            YorozuyaGhostButton(
                                                text = "暂停",
                                                height = 30.dp,
                                                onClick = { appUpdateManager.pauseDownload() },
                                            )
                                        }
                                    }

                                    is ApkDownloadState.Reconnecting -> {
                                        HorizontalDivider(color = extColors.hairline)
                                        YorozuyaProgressBar(
                                            progress = ds.fraction,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${ds.waitSec}s 后重连 (${ds.attempt}/${ds.maxRetries})",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = extColors.warning,
                                                )
                                                if (ds.downloadedBytes > 0L) {
                                                    Text(
                                                        text = "已下 ${AppUpdater.formatBytes(ds.downloadedBytes)} / ${AppUpdater.formatBytes(ds.totalBytes)}",
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            fontSize = 10.5.sp,
                                                            fontFamily = FontFamily.Monospace,
                                                        ),
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            YorozuyaGhostButton(
                                                text = "暂停",
                                                height = 30.dp,
                                                onClick = { appUpdateManager.pauseDownload() },
                                            )
                                        }
                                    }

                                    is ApkDownloadState.Paused -> {
                                        HorizontalDivider(color = extColors.hairline)
                                        YorozuyaProgressBar(
                                            progress = ds.fraction,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Text(
                                            text = "已暂停 · ${AppUpdater.formatBytes(ds.downloadedBytes)} / ${AppUpdater.formatBytes(ds.totalBytes)}（${(ds.fraction * 100).roundToInt()}%）",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            YorozuyaIvoryButton(
                                                text = "继续下载 ${info.tagName}",
                                                pill = false,
                                                height = 42.dp,
                                                onClick = {
                                                    appUpdateManager.startOrResumeDownload(
                                                        info = info,
                                                        githubToken = getGithubToken(),
                                                    )
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                            YorozuyaGhostButton(
                                                text = "重下",
                                                height = 42.dp,
                                                cornerRadius = 13.dp,
                                                onClick = {
                                                    appUpdateManager.startOrResumeDownload(
                                                        info = info,
                                                        githubToken = getGithubToken(),
                                                        resetExisting = true,
                                                    )
                                                },
                                            )
                                        }
                                    }

                                    is ApkDownloadState.Failed -> {
                                        if (ds.downloadedBytes > 0L) {
                                            YorozuyaProgressBar(
                                                progress = ds.fraction,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                        Text(
                                            text = ds.message,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            YorozuyaIvoryButton(
                                                text = if (ds.downloadedBytes > 0L) {
                                                    "从 ${AppUpdater.formatBytes(ds.downloadedBytes)} 续传"
                                                } else {
                                                    "重试下载 ${info.tagName}"
                                                },
                                                pill = false,
                                                height = 42.dp,
                                                onClick = {
                                                    appUpdateManager.startOrResumeDownload(
                                                        info = info,
                                                        githubToken = getGithubToken(),
                                                    )
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (ds.downloadedBytes > 0L) {
                                                YorozuyaGhostButton(
                                                    text = "重下",
                                                    height = 42.dp,
                                                    cornerRadius = 13.dp,
                                                    onClick = {
                                                        appUpdateManager.startOrResumeDownload(
                                                            info = info,
                                                            githubToken = getGithubToken(),
                                                            resetExisting = true,
                                                        )
                                                    },
                                                )
                                            }
                                        }
                                    }

                                    is ApkDownloadState.Ready -> {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            YorozuyaIvoryButton(
                                                text = "安装 ${info.tagName} · ${AppUpdater.formatBytes(ds.sizeBytes)}",
                                                pill = false,
                                                height = 42.dp,
                                                onClick = {
                                                    if (ds.apkFile.exists()) {
                                                        val launched = AppUpdater.triggerApkInstall(context, ds.apkFile)
                                                        if (!launched) {
                                                            appUpdateManager.setStatusNotice(
                                                                "请先允许「安装未知应用」，返回后再点安装",
                                                                UpdateStatusKind.NEW_VERSION,
                                                            )
                                                        }
                                                    } else {
                                                        appUpdateManager.startOrResumeDownload(
                                                            info = info,
                                                            githubToken = getGithubToken(),
                                                            resetExisting = true,
                                                        )
                                                    }
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                            YorozuyaGhostButton(
                                                text = "重下",
                                                height = 42.dp,
                                                cornerRadius = 13.dp,
                                                onClick = {
                                                    appUpdateManager.startOrResumeDownload(
                                                        info = info,
                                                        githubToken = getGithubToken(),
                                                        resetExisting = true,
                                                    )
                                                },
                                            )
                                        }
                                    }

                                    ApkDownloadState.Idle -> {
                                        YorozuyaIvoryButton(
                                            text = "下载 ${info.tagName}$sizeLabel",
                                            pill = false,
                                            height = 42.dp,
                                            onClick = {
                                                appUpdateManager.startOrResumeDownload(
                                                    info = info,
                                                    githubToken = getGithubToken(),
                                                )
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 0.5 离线语音与实时字幕 + 后台录音防中断
        if (category == SettingsCategory.SPEECH) {
            item {
                val displayMode by RecordingKeepAliveHelper.displayMode.collectAsState()
                val autoStartDone by RecordingKeepAliveHelper.autoStartConfirmed.collectAsState()
                val keepAliveStatus = remember(displayMode, autoStartDone, showKeepAliveDialog) {
                    RecordingKeepAliveHelper.inspectStatus(context)
                }
                val displayModes = RecordingBackgroundDisplayMode.entries
                SettingsCard(title = "后台录音与防中断") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "后台状态显示",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            )
                            val activeBadge = when (keepAliveStatus.effectiveDisplay) {
                                EffectiveRecordingDisplay.SYSTEM_LIVE -> "系统实况"
                                EffectiveRecordingDisplay.FLOATING_CAPSULE -> "悬浮胶囊"
                            }
                            if (displayMode == RecordingBackgroundDisplayMode.AUTO) {
                                YorozuyaStatusPill(
                                    text = "当前：$activeBadge",
                                    color = extColors.brandWarm,
                                )
                            }
                        }
                        YorozuyaSegmentedBar(
                            options = displayModes.map { it.label },
                            selectedIndex = displayModes.indexOf(displayMode).coerceAtLeast(0),
                            onSelect = { idx ->
                                RecordingKeepAliveHelper.setDisplayMode(context, displayModes[idx])
                            },
                        )
                        Text(
                            text = RecordingKeepAliveHelper.describeEffectiveDisplay(keepAliveStatus),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (
                            keepAliveStatus.effectiveDisplay == EffectiveRecordingDisplay.FLOATING_CAPSULE &&
                            !keepAliveStatus.overlayAvailable
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                YorozuyaGhostButton(
                                    text = "开启悬浮窗权限",
                                    height = 28.dp,
                                    onClick = { RecordingKeepAliveHelper.openOverlayPermissionSettings(context) },
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = extColors.hairline)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "后台保活检查",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                )
                                YorozuyaStatusPill(
                                    text = "${keepAliveStatus.readyCount}/${keepAliveStatus.totalCount}",
                                    color = if (keepAliveStatus.allReady) extColors.success else extColors.warning,
                                )
                            }
                            Text(
                                text = "检查电池无限制、自启动、常驻通知与悬浮权限",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        YorozuyaGhostButton(
                            text = "检查设置",
                            height = 30.dp,
                            onClick = { showKeepAliveDialog = true },
                        )
                    }
                }
            }
        }
        if (category == SettingsCategory.SPEECH && speechModelManager != null) {
            item {
                val packStatus by (localTranslateEngine?.packStatus?.collectAsState()
                    ?: remember { mutableStateOf(OfflinePackStatus()) })
                LaunchedEffect(localTranslateEngine) {
                    localTranslateEngine?.refreshDownloadedModels()
                }
                SettingsCard(title = "实时字幕") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "录音实时字幕",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                        YorozuyaSwitch(
                            checked = preferences.liveSubtitlesEnabled,
                            onCheckedChange = onSetLiveSubtitlesEnabled,
                        )
                    }

                    HorizontalDivider(color = extColors.hairline)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "同步翻成中文",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                        YorozuyaSwitch(
                            checked = preferences.liveTranslateEnabled,
                            onCheckedChange = onSetLiveTranslateEnabled,
                        )
                    }

                    AnimatedVisibility(
                        visible = preferences.liveTranslateEnabled,
                        enter = YorozuyaMotion.drawerEnter,
                        exit = YorozuyaMotion.drawerExit,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            HorizontalDivider(color = extColors.hairline)
                            val modes = LiveTranslateMode.entries
                            YorozuyaSegmentedBar(
                                options = modes.map { it.shortLabel },
                                selectedIndex = modes.indexOf(preferences.liveTranslateMode).coerceAtLeast(0),
                                onSelect = { idx -> onSetLiveTranslateMode(modes[idx]) },
                            )
                            Text(
                                text = preferences.liveTranslateMode.summary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            if (preferences.liveTranslateMode != LiveTranslateMode.AI_ONLY && localTranslateEngine != null) {
                                val jaZhReady = packStatus.isJaZhReady()
                                val jaZhDownloading = packStatus.isAnyDownloading(
                                    TranslateLanguage.JAPANESE,
                                    TranslateLanguage.CHINESE,
                                )
                                HorizontalDivider(color = extColors.hairline)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = "离线翻译语言包",
                                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                            )
                                            YorozuyaStatusPill(
                                                text = if (jaZhReady) "✓ 中日就绪" else "需下载",
                                                color = if (jaZhReady) extColors.success else extColors.brandWarm,
                                            )
                                        }
                                        Text(
                                            text = "约 30 MB/语种 · 与屏幕翻译共用，支持实时半句预览",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    when {
                                        jaZhDownloading -> {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(14.dp),
                                                    strokeWidth = 1.8.dp,
                                                    color = extColors.brandWarm,
                                                )
                                                Text(
                                                    text = "下载中",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = extColors.brandWarm,
                                                )
                                            }
                                        }
                                        !jaZhReady -> {
                                            YorozuyaGhostButton(
                                                text = "一键下载",
                                                height = 30.dp,
                                                onClick = {
                                                    scope.launch {
                                                        val res = localTranslateEngine.ensureLanguagePacks(
                                                            TranslateLanguage.JAPANESE,
                                                            TranslateLanguage.CHINESE,
                                                        )
                                                        if (res.isFailure) {
                                                            Toast.makeText(
                                                                context,
                                                                "语言包下载失败：${res.exceptionOrNull()?.message}",
                                                                Toast.LENGTH_SHORT,
                                                            ).show()
                                                        } else {
                                                            Toast.makeText(context, "中日离线翻译包已就绪", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }

                                val langItems = listOf(
                                    TranslateLanguage.JAPANESE to "日语",
                                    TranslateLanguage.CHINESE to "中文",
                                    TranslateLanguage.ENGLISH to "英语",
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    langItems.forEach { (code, label) ->
                                        val installed = code in packStatus.downloadedLanguages
                                        val busy = code in packStatus.downloadingLanguages
                                        val chipLabel = when {
                                            busy -> "$label 下载中…"
                                            installed -> "✓ $label"
                                            else -> "+ $label"
                                        }
                                        YorozuyaChoiceChip(
                                            label = chipLabel,
                                            selected = installed,
                                            onClick = {
                                                if (!busy && !installed) {
                                                    scope.launch {
                                                        val res = localTranslateEngine.ensureLanguagePack(code)
                                                        if (res.isFailure) {
                                                            Toast.makeText(
                                                                context,
                                                                "$label 下载失败：${res.exceptionOrNull()?.message}",
                                                                Toast.LENGTH_SHORT,
                                                            ).show()
                                                        }
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }

                                packStatus.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                                    Text(
                                        text = "语言包异常：$err",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                val modelStates by speechModelManager.states.collectAsState()
                val effectiveActiveId = preferences.activeAsrModelId.ifBlank {
                    SpeechModelCatalog.selectableAsrModels
                        .firstOrNull { modelStates[it.id] is ModelInstallState.Installed }
                        ?.id
                        .orEmpty()
                }

                SettingsCard(title = "离线语音模型") {
                    SpeechModelCatalog.selectableAsrModels.forEachIndexed { idx, spec ->
                        if (idx > 0) {
                            HorizontalDivider(color = extColors.hairline)
                        }
                        val st = modelStates[spec.id] ?: ModelInstallState.NotInstalled
                        val isActive = effectiveActiveId == spec.id && st is ModelInstallState.Installed
                        val sizeText = when (st) {
                            is ModelInstallState.Installed -> SpeechModelManager.formatSize(st.sizeBytes)
                            else -> "约 ${SpeechModelManager.formatSize(spec.approxSizeBytes)}"
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        Text(
                                            text = spec.title,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        )
                                        YorozuyaStatusPill(text = spec.badge, color = extColors.brandWarm)
                                    }
                                    Text(
                                        text = "$sizeText · ${spec.summary}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                Spacer(Modifier.width(10.dp))

                                when (st) {
                                    is ModelInstallState.NotInstalled -> {
                                        YorozuyaGhostButton(
                                            text = "下载",
                                            height = 30.dp,
                                            onClick = {
                                                speechModelManager.downloadModel(spec.id) {
                                                    if (effectiveActiveId.isBlank()) {
                                                        onSetActiveAsrModel(spec.id)
                                                    }
                                                }
                                            },
                                        )
                                    }
                                    is ModelInstallState.Installed -> {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            if (isActive) {
                                                YorozuyaStatusPill(text = "✓ 使用中", color = extColors.success)
                                            } else {
                                                YorozuyaGhostButton(
                                                    text = "切换",
                                                    height = 28.dp,
                                                    onClick = { onSetActiveAsrModel(spec.id) },
                                                )
                                            }
                                            YorozuyaGhostIconButton(
                                                icon = Icons.Outlined.DeleteOutline,
                                                contentDescription = "删除模型",
                                                tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                                size = 28.dp,
                                                onClick = {
                                                    speechModelManager.deleteModel(spec.id)
                                                    if (isActive) onSetActiveAsrModel("")
                                                },
                                            )
                                        }
                                    }
                                    is ModelInstallState.Error -> {
                                        YorozuyaGhostButton(
                                            text = "重试",
                                            height = 28.dp,
                                            textColor = extColors.brandWarm,
                                            onClick = { speechModelManager.downloadModel(spec.id) },
                                        )
                                    }
                                    else -> Unit
                                }
                            }

                            when (st) {
                                is ModelInstallState.Downloading -> {
                                    YorozuyaProgressBar(
                                        progress = st.progress,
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
                                        YorozuyaGhostButton(
                                            text = "取消",
                                            height = 26.dp,
                                            onClick = { speechModelManager.cancelDownload(spec.id) },
                                        )
                                    }
                                }
                                is ModelInstallState.Extracting -> {
                                    YorozuyaProgressBar(modifier = Modifier.fillMaxWidth())
                                    Text(
                                        text = "解压中...",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extColors.brandWarm,
                                    )
                                }
                                is ModelInstallState.Error -> {
                                    Text(
                                        text = st.message,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }
        if (category == SettingsCategory.SPEECH && ocrModelManager != null) {
            item {
                val ocrModelState by ocrModelManager.state.collectAsState()
                LaunchedEffect(ocrModelManager) {
                    ocrModelManager.refreshState()
                }
                SettingsCard(title = "端侧识字引擎（OCR）") {
                    Text(
                        text = "统一作用于屏幕翻译、工具 AI 帮填与证件夹离线提字；默认优先使用 PP-OCRv5 高精度引擎，未下载时自动无感回退内置轻量引擎。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OcrEngineSelectorSection(
                        selectedEngine = ocrEngineType,
                        ocrModelState = ocrModelState,
                        onSelectEngine = onSelectOcrEngine,
                        onDownloadPaddleOcr = {
                            ocrModelManager.download {
                                Toast.makeText(context, "PP-OCRv5 高精度识字包已就绪", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onCancelPaddleOcrDownload = {
                            ocrModelManager.cancelDownload()
                        },
                        onDeletePaddleOcr = {
                            ocrModelManager.deleteModel {
                                Toast.makeText(context, "已移除 PP-OCRv5 识字包", Toast.LENGTH_SHORT).show()
                            }
                        },
                        fallbackHintText = "当前模型包尚未下载：屏幕翻译、工具帮填与证件识别仍可立即使用，会自动临时回退到「内置轻量引擎」，下载完成后自动切换。",
                    )
                }
            }
        }

        // 1. 外观与显示（全套象牙白嵌入式分段控制器 + 自定义拨动开关）
        if (category == SettingsCategory.APPEARANCE) item {
            SettingsCard(title = "显示") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("主题", style = MaterialTheme.typography.bodyMedium)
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
                        Text("密度", style = MaterialTheme.typography.bodyMedium)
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
                        Text("字号", style = MaterialTheme.typography.bodyMedium)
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
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("高清小字拍照", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "合同、药袋提升至 2560px",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    YorozuyaSwitch(checked = preferences.highResSmallText, onCheckedChange = onSetHighResSmallText)
                }
            }
        }

        // 2. 接口与重命名（模型接口置顶统一卡片，去除重复添加钮与大按钮）
        if (category == SettingsCategory.PROVIDERS) {
            if (mapProviderConfigStore != null && placeRepository != null) {
                item {
                    MapProviderSettingsSection(
                        configStore = mapProviderConfigStore,
                        placeRepository = placeRepository,
                    )
                }
            }
            if (webSearchConfigStore != null && webSearchRepository != null) {
                item {
                    WebSearchSettingsSection(
                        configStore = webSearchConfigStore,
                        webSearchRepository = webSearchRepository,
                    )
                }
            }
            item {
                if (providers.isEmpty()) {
                    SettingsCard(title = "模型接口") {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Security, contentDescription = null, tint = extColors.brandWarm, modifier = Modifier.size(18.dp))
                            Text(
                                text = "点右上角「+ 添加接口」启用 AI 解读，密钥本地加密保存。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    SettingsCard(title = "模型接口") {
                        providers.forEachIndexed { idx, profile ->
                            if (idx > 0) {
                                HorizontalDivider(color = extColors.hairline)
                            }
                            val testResult = testResultMap[profile.id]
                            val isTesting = testingProviderId == profile.id
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = profile.name,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            )
                                            if (profile.isDefault) {
                                                YorozuyaStatusPill(text = "默认", color = extColors.brandWarm)
                                            }
                                            if (profile.isCloudManaged) {
                                                YorozuyaStatusPill(text = "云端托管", color = extColors.success)
                                            } else {
                                                YorozuyaStatusPill(
                                                    text = if (hasSecret(profile)) "Key 已加密" else "未填 Key",
                                                    color = if (hasSecret(profile)) extColors.success else extColors.warning,
                                                )
                                            }
                                        }
                                        Text(
                                            text = "${if (profile.protocol == ProviderProtocol.OPENAI_COMPATIBLE) "OpenAI 兼容" else "Gemini 原生"} · ${profile.defaultModel}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = if (profile.isCloudManaged) "由云端控制台下发 · 密钥硬件加密隐藏" else profile.baseUrl,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (!profile.isCloudManaged) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            YorozuyaGhostIconButton(
                                                icon = Icons.Outlined.Edit,
                                                contentDescription = "编辑提供商",
                                                size = 30.dp,
                                                onClick = { editingProvider = profile },
                                            )
                                            YorozuyaGhostIconButton(
                                                icon = Icons.Outlined.DeleteOutline,
                                                contentDescription = "删除提供商",
                                                tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                                size = 30.dp,
                                                onClick = { onDeleteProvider(profile) },
                                            )
                                        }
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    YorozuyaGhostButton(
                                        text = if (isTesting) "测试中..." else "连通性测试",
                                        icon = Icons.Outlined.Refresh,
                                        enabled = !isTesting,
                                        height = 28.dp,
                                        cornerRadius = 8.dp,
                                        onClick = {
                                            scope.launch {
                                                testingProviderId = profile.id
                                                val key = getSecret(profile).orEmpty()
                                                val res = aiClient.testConnection(profile, key)
                                                testResultMap = testResultMap + (profile.id to res)
                                                testingProviderId = null
                                            }
                                        },
                                    )
                                    if (!profile.isDefault) {
                                        YorozuyaGhostButton(
                                            text = "设为默认",
                                            icon = Icons.Outlined.CheckCircle,
                                            height = 28.dp,
                                            cornerRadius = 8.dp,
                                            textColor = extColors.brandWarm,
                                            onClick = { onSetDefaultProvider(profile.id) },
                                        )
                                    }
                                    testResult?.let { res ->
                                        YorozuyaStatusPill(
                                            text = "${if (res.ok) "✓" else "✗"} ${res.latencyMs}ms",
                                            color = if (res.ok) extColors.success else MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }

                                if (testResult != null && !testResult.ok) {
                                    Text(
                                        text = testResult.message,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                val renameProvider = providers.firstOrNull { it.id == preferences.renameProviderId }
                val renameSummary = buildString {
                    append(renameProvider?.name ?: "跟随默认接口")
                    if (preferences.renameModelOverride.isNotBlank()) {
                        append(" · ${preferences.renameModelOverride}")
                    }
                }
                SettingsCard(title = "自动命名") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "解读后自动生成标题",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                        YorozuyaSwitch(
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
                            Text("命名模型", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = renameSummary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        YorozuyaGhostButton(
                            text = "配置",
                            height = 30.dp,
                            onClick = { showRenameConfigDialog = true },
                        )
                    }
                }
            }
        }

        // 3. 场景预设（单张统一卡片 + 细发丝线分隔 + 30dp 幽灵图标钮）
        if (category == SettingsCategory.PRESETS) {
            item {
                SettingsCard(title = "全部场景预设（${presets.size}）") {
                    presets.forEachIndexed { idx, preset ->
                        if (idx > 0) {
                            HorizontalDivider(color = extColors.hairline)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    Text(
                                        text = preset.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                    YorozuyaStatusPill(
                                        text = if (preset.isBuiltin) "内置" else "自定义",
                                        color = if (preset.isBuiltin) extColors.brandWarm else extColors.success,
                                    )
                                }
                                Text(
                                    text = preset.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (preset.isBuiltin) {
                                    YorozuyaGhostIconButton(
                                        icon = Icons.Outlined.ContentCopy,
                                        contentDescription = "复制为自定义预设",
                                        size = 30.dp,
                                        onClick = {
                                            editingPreset = preset.copy(
                                                id = "custom-${preset.id}-${UuidV7.generate().take(4)}",
                                                title = "${preset.title}（自定义）",
                                                isBuiltin = false,
                                                sortOrder = 100 + presets.size,
                                            )
                                        },
                                    )
                                } else {
                                    YorozuyaGhostIconButton(
                                        icon = Icons.Outlined.Edit,
                                        contentDescription = "编辑自定义预设",
                                        size = 30.dp,
                                        onClick = { editingPreset = preset },
                                    )
                                    YorozuyaGhostIconButton(
                                        icon = Icons.Outlined.DeleteOutline,
                                        contentDescription = "删除自定义预设",
                                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                        size = 30.dp,
                                        onClick = { onDeleteCustomPreset(preset.id) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3.5 回收站（1:1 对齐 fold-v2-settings .trash-row：单张主卡 + 内嵌深槽条目）
        if (category == SettingsCategory.TRASH) {
            item {
                SettingsCard(title = "回收站") {
                    Text(
                        text = if (trashRecords.isEmpty()) {
                            "回收站为空，删除的记录会暂存 30 天。"
                        } else {
                            "共 ${trashRecords.size} 条，满 30 天自动清理。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    trashRecords.forEach { record ->
                        val remainingDays = remember(record.deletedAt) { remainingTrashDays(record.deletedAt) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(11.dp))
                                .background(extColors.recessedSurface)
                                .border(1.dp, extColors.hairline, RoundedCornerShape(11.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = record.title,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "剩余 ${remainingDays} 天 · ${if (record.toolType == RecordToolType.AUDIO) "录音" else "拍照"} · 删除于 ${TimeUtil.formatLocalTime(record.deletedAt ?: record.updatedAt)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = if (remainingDays <= 3) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                YorozuyaGhostButton(
                                    text = "恢复",
                                    height = 28.dp,
                                    cornerRadius = 8.dp,
                                    onClick = { onRestoreTrashRecord(record.id) },
                                )
                                YorozuyaGhostIconButton(
                                    icon = Icons.Outlined.DeleteOutline,
                                    contentDescription = "彻底删除",
                                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                    size = 28.dp,
                                    onClick = { onPermanentlyDeleteTrashRecord(record.id) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. 关于与诊断入口
        if (category == SettingsCategory.ABOUT) item {
            SettingsCard(title = "诊断与链接") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .yorozuyaClickable(pressedScale = 0.985f) { showLogsDialog = true }
                        .padding(horizontal = 4.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("请求日志", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                        Text(
                            text = if (failedCount > 0) {
                                "${requestLogs.size} 条 · 失败 $failedCount 条"
                            } else {
                                "${requestLogs.size} 条"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (failedCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    YorozuyaGhostButton(
                        text = "查看",
                        height = 28.dp,
                        onClick = { showLogsDialog = true },
                    )
                }

                HorizontalDivider(color = extColors.hairline)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .yorozuyaClickable(pressedScale = 0.985f) { crashReportText = CrashDiagnostics.buildReport(context) }
                        .padding(horizontal = 4.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "崩溃诊断",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        modifier = Modifier.weight(1f),
                    )
                    YorozuyaGhostButton(
                        text = "查看",
                        height = 28.dp,
                        onClick = { crashReportText = CrashDiagnostics.buildReport(context) },
                    )
                }

                HorizontalDivider(color = extColors.hairline)

                if (cloudSessionManager != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .yorozuyaClickable(pressedScale = 0.985f) { showBugReportDialog = true }
                            .padding(horizontal = 4.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("反馈 Bug / 提建议", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                            Text(
                                text = "附带问题日志与截图反馈",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        YorozuyaGhostButton(
                            text = "反馈",
                            height = 28.dp,
                            onClick = { showBugReportDialog = true },
                        )
                    }

                    HorizontalDivider(color = extColors.hairline)
                }

                if (effectiveCloudBaseUrl.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .yorozuyaClickable(pressedScale = 0.985f) {
                                openExternalUrl(effectiveCloudBaseUrl)
                            }
                            .padding(horizontal = 4.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("万事屋官网与 APK 下载", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                            Text(
                                text = effectiveCloudBaseUrl,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = "打开万事屋官网",
                            tint = extColors.brandWarm,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    HorizontalDivider(color = extColors.hairline)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .yorozuyaClickable(pressedScale = 0.985f) {
                                openExternalUrl("$effectiveCloudBaseUrl/changelog")
                            }
                            .padding(horizontal = 4.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("更新说明与历史版本", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "查看各版本更新亮点与历史记录",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = "打开更新说明",
                            tint = extColors.brandWarm,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    HorizontalDivider(color = extColors.hairline)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .yorozuyaClickable(pressedScale = 0.985f) {
                                openExternalUrl("$effectiveCloudBaseUrl/faq")
                            }
                            .padding(horizontal = 4.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("使用指南与常见问题（FAQ）", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "安装升级、配对登录、隐私与排障解答",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = "打开常见问题",
                            tint = extColors.brandWarm,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    HorizontalDivider(color = extColors.hairline)
                }

                if (effectiveRepoSlug.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .yorozuyaClickable(pressedScale = 0.985f) {
                                openExternalUrl("https://github.com/$effectiveRepoSlug")
                            }
                            .padding(horizontal = 4.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("GitHub 开源仓库", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                            Text(
                                text = "github.com/$effectiveRepoSlug · AGPL-3.0",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = "打开 GitHub 仓库",
                            tint = extColors.brandWarm,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    HorizontalDivider(color = extColors.hairline)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .yorozuyaClickable(pressedScale = 0.985f) {
                                openExternalUrl("https://github.com/$effectiveRepoSlug/releases")
                            }
                            .padding(horizontal = 4.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Releases",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = "打开 Releases",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        if (maxWidth >= 540.dp) {
            dev.yorozuya.app.ui.components.YorozuyaResizableSplitPane(
                paneKey = "settings",
                defaultWidthDp = 216.dp,
                minWidthDp = 176.dp,
                maxWidthDp = 300.dp,
                maxWidthFraction = 0.44f,
                collapseThresholdDp = 128.dp,
                collapsedWidthDp = 56.dp,
                collapseLabel = "松手切为图标 Rail",
                railContent = { onExpand ->
                    SettingsIconRail(
                        selectedCategoryProvider = { selectedCategoryState.value },
                        categoryBadge = ::categoryBadge,
                        onSelect = { selectedCategoryState.value = it },
                        onExpand = onExpand,
                    )
                },
                leftContent = { onCollapse ->
                    SettingsWideSidebar(
                        selectedCategoryProvider = { selectedCategoryState.value },
                        categoryBadge = ::categoryBadge,
                        onSelect = { selectedCategoryState.value = it },
                        onCollapseToRail = onCollapse,
                    )
                },
                rightContent = { _, _ ->
                    YorozuyaKeepAliveTabHost(
                        activeTabProvider = { selectedCategoryState.value },
                        modifier = Modifier
                            .fillMaxSize()
                            .background(extColors.detailCanvas),
                    ) { category ->
                        detailListContent(category, Modifier.fillMaxSize())
                    }
                },
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                SettingsNarrowCategoryBar(
                    selectedCategoryProvider = { selectedCategoryState.value },
                    categoryBadge = ::categoryBadge,
                    onSelect = { selectedCategoryState.value = it },
                )
                HorizontalDivider(color = extColors.hairline)
                YorozuyaKeepAliveTabHost(
                    activeTabProvider = { selectedCategoryState.value },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(extColors.detailCanvas),
                ) { category ->
                    detailListContent(category, Modifier.fillMaxSize())
                }
            }
        }
    }

    if (confirmEmptyTrash) {
        YorozuyaDialog(
            title = "清空回收站？",
            subtitle = "共 ${trashRecords.size} 条，操作不可撤销",
            onDismissRequest = { confirmEmptyTrash = false },
            actions = {
                YorozuyaGhostButton(
                    text = "取消",
                    height = 34.dp,
                    onClick = { confirmEmptyTrash = false },
                )
                YorozuyaIvoryButton(
                    text = "清空",
                    height = 34.dp,
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = Color.White,
                    onClick = {
                        confirmEmptyTrash = false
                        onEmptyTrash()
                    },
                )
            },
        ) {
            Text(
                text = "将永久删除全部 ${trashRecords.size} 条记录及本地文件。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    crashReportText?.let { report ->
        YorozuyaDialog(
            title = "崩溃诊断",
            maxWidth = 520.dp,
            scrollableBody = true,
            onDismissRequest = { crashReportText = null },
            headerAction = {
                YorozuyaGhostButton(
                    text = "清空",
                    height = 28.dp,
                    textColor = MaterialTheme.colorScheme.error,
                    borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
                    onClick = {
                        CrashDiagnostics.clear(context)
                        crashReportText = CrashDiagnostics.buildReport(context)
                    },
                )
            },
            actions = {
                YorozuyaGhostButton(
                    text = "关闭",
                    height = 34.dp,
                    onClick = { crashReportText = null },
                )
                YorozuyaIvoryButton(
                    text = "复制报告",
                    icon = Icons.Outlined.ContentCopy,
                    height = 34.dp,
                    onClick = {
                        clipboard.setText(AnnotatedString(report))
                        crashReportText = null
                    },
                )
            },
        ) {
            Text(
                text = report,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
            )
        }
    }

    if (showLogsDialog) {
        YorozuyaDialog(
            title = "请求日志（${requestLogs.size}）",
            maxWidth = 520.dp,
            onDismissRequest = { showLogsDialog = false },
            headerAction = {
                if (requestLogs.isNotEmpty()) {
                    YorozuyaGhostButton(
                        text = "清空",
                        height = 28.dp,
                        textColor = MaterialTheme.colorScheme.error,
                        borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
                        onClick = onClearRequestLogs,
                    )
                }
            },
            actions = {
                YorozuyaIvoryButton(
                    text = "关闭",
                    height = 34.dp,
                    onClick = { showLogsDialog = false },
                )
            },
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                YorozuyaChoiceChip(
                    label = "全部 (${requestLogs.size})",
                    selected = !onlyFailedLogs,
                    onClick = { onlyFailedLogs = false },
                )
                YorozuyaChoiceChip(
                    label = "失败 ($failedCount)",
                    selected = onlyFailedLogs,
                    onClick = { onlyFailedLogs = true },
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
                        .weight(1f, fill = false)
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    displayedLogs.take(40).forEach { log ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(11.dp))
                                .yorozuyaClickable(pressedScale = 0.985f) { inspectingLog = log },
                            shape = RoundedCornerShape(11.dp),
                            color = extColors.recessedSurface,
                            border = BorderStroke(
                                1.dp,
                                if (log.success) extColors.hairline else MaterialTheme.colorScheme.error.copy(alpha = 0.42f),
                            ),
                        ) {
                            Column(
                                modifier = Modifier.padding(11.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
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
        YorozuyaDialog(
            title = "请求详情",
            maxWidth = 500.dp,
            scrollableBody = true,
            onDismissRequest = { inspectingLog = null },
            actions = {
                YorozuyaGhostButton(
                    text = "关闭",
                    height = 34.dp,
                    onClick = { inspectingLog = null },
                )
                YorozuyaIvoryButton(
                    text = "复制日志",
                    icon = Icons.Outlined.ContentCopy,
                    height = 34.dp,
                    onClick = {
                        clipboard.setText(AnnotatedString(reportText))
                        inspectingLog = null
                    },
                )
            },
        ) {
            Text(
                text = reportText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
            )
        }
    }

    if (showRenameConfigDialog) {
        val effectiveCatalog = remember(modelCatalog, aiClient) {
            modelCatalog ?: ProviderModelCatalog(
                aiClient = aiClient,
                getApiKey = { profile -> getSecret(profile) },
            )
        }
        ProviderModelPickerDialog(
            title = "重命名模型",
            providers = providers,
            modelCatalog = effectiveCatalog,
            initialProviderId = preferences.renameProviderId,
            initialModelOverride = preferences.renameModelOverride,
            allowFollowDefaultProvider = true,
            onDismiss = { showRenameConfigDialog = false },
            onConfirm = { selectedPid, modelInput ->
                onSaveRenameModelConfig(selectedPid, modelInput)
                showRenameConfigDialog = false
            },
        )
    }

    if (showKeepAliveDialog) {
        RecordingKeepAliveDialog(
            onDismiss = { showKeepAliveDialog = false },
            primaryButtonText = "完成",
            onPrimaryAction = { showKeepAliveDialog = false },
            showDismissForever = false,
        )
    }

    if (showBugReportDialog && cloudSessionManager != null) {
        BugReportDialog(
            cloudSessionManager = cloudSessionManager,
            onDismiss = { showBugReportDialog = false },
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

    YorozuyaDialog(
        title = if (initial == null) "添加接口" else "编辑接口",
        maxWidth = 480.dp,
        scrollableBody = true,
        onDismissRequest = onDismiss,
        actions = {
            YorozuyaGhostButton(
                text = "取消",
                height = 34.dp,
                onClick = onDismiss,
            )
            YorozuyaIvoryButton(
                text = "保存",
                height = 34.dp,
                onClick = {
                    val profile = buildCandidateProfile()
                    onSave(profile, apiKey.trim().takeIf { it.isNotBlank() })
                },
            )
        },
    ) {
        YorozuyaLabeledField(
            label = "显示名称",
            value = name,
            onValueChange = { name = it },
            placeholder = "如 OpenAI 兼容主力",
            singleLine = true,
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("接口协议", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                YorozuyaChoiceChip(
                    label = "OpenAI 兼容",
                    selected = protocol == ProviderProtocol.OPENAI_COMPATIBLE,
                    onClick = {
                        protocol = ProviderProtocol.OPENAI_COMPATIBLE
                        if (baseUrl.contains("googleapis")) baseUrl = "https://api.openai.com/v1"
                        if (audioMode == ProviderAudioMode.NATIVE_INLINE) audioMode = ProviderAudioMode.OPENAI_INPUT_AUDIO
                    },
                )
                YorozuyaChoiceChip(
                    label = "Gemini 原生",
                    selected = protocol == ProviderProtocol.GEMINI_NATIVE,
                    onClick = {
                        protocol = ProviderProtocol.GEMINI_NATIVE
                        if (baseUrl.contains("openai")) baseUrl = "https://generativelanguage.googleapis.com"
                        audioMode = ProviderAudioMode.NATIVE_INLINE
                    },
                )
            }
        }
        YorozuyaLabeledField(
            label = "Base URL",
            value = baseUrl,
            onValueChange = { baseUrl = it },
            placeholder = "https://api.openai.com/v1",
            singleLine = true,
        )
        YorozuyaLabeledField(
            label = if (initial == null) "API Key" else "API Key（留空不变）",
            value = apiKey,
            onValueChange = { apiKey = it },
            placeholder = "sk-...",
            singleLine = true,
            isPassword = true,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            YorozuyaLabeledField(
                label = "默认模型",
                value = defaultModel,
                onValueChange = { defaultModel = it },
                placeholder = "gpt-4o-mini",
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            YorozuyaGhostButton(
                text = if (fetchingModels) "拉取中" else "拉取模型",
                enabled = !fetchingModels,
                height = 40.dp,
                cornerRadius = 11.dp,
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
            )
        }
        if (discoveredModels.isNotEmpty()) {
            YorozuyaDropdownMenu(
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
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("音频发送方式", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    YorozuyaChoiceChip(
                        label = "input_audio 直传",
                        selected = audioMode == ProviderAudioMode.OPENAI_INPUT_AUDIO,
                        onClick = { audioMode = ProviderAudioMode.OPENAI_INPUT_AUDIO },
                    )
                    YorozuyaChoiceChip(
                        label = "Whisper 两段式",
                        selected = audioMode == ProviderAudioMode.OPENAI_STT_TWO_STAGE,
                        onClick = { audioMode = ProviderAudioMode.OPENAI_STT_TWO_STAGE },
                    )
                }
            }
            if (audioMode == ProviderAudioMode.OPENAI_STT_TWO_STAGE) {
                YorozuyaLabeledField(
                    label = "STT 模型名（如 whisper-1）",
                    value = sttModel,
                    onValueChange = { sttModel = it },
                    singleLine = true,
                )
            }
        }

        YorozuyaLabeledField(
            label = "自定义请求头（可选）",
            value = extraHeadersText,
            onValueChange = { extraHeadersText = it },
            placeholder = "每行 Key: Value",
            singleLine = false,
            minHeight = 64.dp,
        )
    }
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

    YorozuyaDialog(
        title = "编辑场景预设",
        subtitle = "保留 ## 核心结论与行动项 可自动高亮摘要",
        maxWidth = 480.dp,
        scrollableBody = true,
        onDismissRequest = onDismiss,
        actions = {
            YorozuyaGhostButton(
                text = "取消",
                height = 34.dp,
                onClick = onDismiss,
            )
            YorozuyaIvoryButton(
                text = "保存预设",
                height = 34.dp,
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
            )
        },
    ) {
        YorozuyaLabeledField(
            label = "场景标题",
            value = title,
            onValueChange = { title = it },
            placeholder = "如 快递单 / 租房排查",
            singleLine = true,
        )
        YorozuyaLabeledField(
            label = "一句话说明",
            value = subtitle,
            onValueChange = { subtitle = it },
            placeholder = "简要描述适用场景",
            singleLine = true,
        )
        YorozuyaLabeledField(
            label = "System Prompt",
            value = systemPrompt,
            onValueChange = { systemPrompt = it },
            singleLine = false,
            minHeight = 112.dp,
        )
        YorozuyaLabeledField(
            label = "User 模板（支持 {{userNote}} 占位）",
            value = userTemplate,
            onValueChange = { userTemplate = it },
            singleLine = false,
            minHeight = 68.dp,
        )
    }
}

private fun remainingTrashDays(deletedAtIso: String?, retentionDays: Long = 30L): Int {
    if (deletedAtIso.isNullOrBlank()) return retentionDays.toInt()
    return runCatching {
        val deletedInstant = java.time.Instant.parse(deletedAtIso)
        val elapsedDays = java.time.Duration.between(deletedInstant, java.time.Instant.now()).toDays()
        (retentionDays - elapsedDays).coerceIn(1L, retentionDays).toInt()
    }.getOrDefault(retentionDays.toInt())
}

/**
 * 版本更新说明出版物级单层排版：
 * 去掉冗余内嵌暗盒与版本号横栏，仅以左侧 2dp 暖琥珀竖线锚定阅读区；
 * 超长说明默认平滑渐隐至 184dp，底部无框文字按钮一键展开/收起。
 */
@Composable
private fun ReleaseNotesEditorialSection(
    tagName: String,
    markdown: String,
) {
    val extColors = LocalYorozuyaColors.current
    val isLong = remember(markdown) {
        markdown.lines().count { it.isNotBlank() } > 6 || markdown.length > 220
    }
    var expanded by remember(tagName, markdown) { mutableStateOf(false) }
    val accentColor = extColors.brandWarm.copy(alpha = 0.58f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    val strokeW = 2.dp.toPx()
                    drawRoundRect(
                        color = accentColor,
                        topLeft = Offset(0f, 3.dp.toPx()),
                        size = Size(strokeW, (size.height - 6.dp.toPx()).coerceAtLeast(0f)),
                        cornerRadius = CornerRadius(strokeW, strokeW),
                    )
                }
                .padding(start = 12.dp)
                .then(
                    if (isLong && !expanded) {
                        Modifier.heightIn(max = 184.dp)
                    } else {
                        Modifier
                    },
                )
                .clip(RoundedCornerShape(4.dp)),
        ) {
            YorozuyaMarkdown(
                markdown = markdown,
                compact = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
            )
            if (isLong && !expanded) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(48.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    extColors.cardSurface.copy(alpha = 0.96f),
                                ),
                            ),
                        )
                        .yorozuyaClickable(pressedScale = 1f, haptic = true) { expanded = true },
                )
            }
        }

        if (isLong) {
            Text(
                text = if (expanded) "收起说明 ▴" else "展开全部说明 ▾",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = extColors.brandWarm,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .yorozuyaClickable(pressedScale = 0.95f, haptic = true) { expanded = !expanded }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun SettingsWideSidebar(
    selectedCategoryProvider: () -> SettingsCategory,
    categoryBadge: (SettingsCategory) -> String?,
    onSelect: (SettingsCategory) -> Unit,
    onCollapseToRail: (() -> Unit)? = null,
) {
    val selectedCategory = selectedCategoryProvider()
    val extColors = LocalYorozuyaColors.current
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 12.dp, vertical = 16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "设置",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (onCollapseToRail != null) {
                dev.yorozuya.app.ui.components.YorozuyaGhostIconButton(
                    icon = Icons.AutoMirrored.Outlined.MenuOpen,
                    contentDescription = "收起为图标 Rail",
                    onClick = onCollapseToRail,
                    size = 30.dp,
                )
            }
        }

        SettingsCategory.entries.forEach { cat ->
            val active = selectedCategory == cat
            val badge = categoryBadge(cat)
            val isWarmBadge = cat == SettingsCategory.SPEECH || cat == SettingsCategory.ABOUT
            val interaction = remember { MutableInteractionSource() }
            val rowBg by animateColorAsState(
                targetValue = if (active) extColors.brandWarm.copy(alpha = 0.14f) else Color.Transparent,
                animationSpec = tween(90),
                label = "settingsCatBg",
            )
            val iconTint by animateColorAsState(
                targetValue = if (active) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = tween(90),
                label = "settingsCatIcon",
            )
            val textTint by animateColorAsState(
                targetValue = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = tween(90),
                label = "settingsCatText",
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .yorozuyaPressScale(interaction, pressedScale = 0.97f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(rowBg)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                    ) {
                        if (!active) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(cat)
                    }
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
                        tint = iconTint,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = cat.label,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 12.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = textTint,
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
                text = "v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
            )
        }
    }
}

@Composable
private fun SettingsIconRail(
    selectedCategoryProvider: () -> SettingsCategory,
    categoryBadge: (SettingsCategory) -> String?,
    onSelect: (SettingsCategory) -> Unit,
    onExpand: () -> Unit,
) {
    val selectedCategory = selectedCategoryProvider()
    val extColors = LocalYorozuyaColors.current
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(extColors.brandWarm.copy(alpha = 0.14f))
                .border(1.dp, extColors.brandWarm.copy(alpha = 0.36f), RoundedCornerShape(10.dp))
                .yorozuyaClickable(pressedScale = 0.94f, haptic = true, onClick = onExpand),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "展开设置侧栏",
                tint = extColors.brandWarm,
                modifier = Modifier.size(19.dp),
            )
        }

        HorizontalDivider(
            modifier = Modifier
                .width(24.dp)
                .padding(vertical = 3.dp),
            color = extColors.hairline,
        )

        SettingsCategory.entries.forEach { cat ->
            val active = selectedCategory == cat
            val hasBadge = categoryBadge(cat) != null
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (active) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(3.dp)
                            .height(20.dp)
                            .clip(RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp))
                            .background(extColors.brandWarm),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) extColors.brandWarm.copy(alpha = 0.14f) else Color.Transparent)
                        .border(
                            1.dp,
                            if (active) extColors.brandWarm.copy(alpha = 0.36f) else Color.Transparent,
                            RoundedCornerShape(10.dp),
                        )
                        .yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                            if (!active) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(cat)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = cat.icon,
                        contentDescription = cat.label,
                        tint = if (active) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    if (hasBadge) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 6.dp, end = 6.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(extColors.brandWarm),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsNarrowCategoryBar(
    selectedCategoryProvider: () -> SettingsCategory,
    categoryBadge: (SettingsCategory) -> String?,
    onSelect: (SettingsCategory) -> Unit,
) {
    val selectedCategory = selectedCategoryProvider()
    val extColors = LocalYorozuyaColors.current
    val haptic = LocalHapticFeedback.current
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
            val interaction = remember { MutableInteractionSource() }
            val chipBg by animateColorAsState(
                targetValue = if (active) extColors.brandWarm.copy(alpha = 0.16f) else Color.Transparent,
                animationSpec = tween(90),
                label = "settingsNarrowChipBg",
            )
            val iconTint by animateColorAsState(
                targetValue = if (active) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = tween(90),
                label = "settingsNarrowChipIcon",
            )
            val txtTint by animateColorAsState(
                targetValue = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = tween(90),
                label = "settingsNarrowChipTxt",
            )
            Row(
                modifier = Modifier
                    .yorozuyaPressScale(interaction, pressedScale = 0.96f)
                    .clip(RoundedCornerShape(999.dp))
                    .background(chipBg)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                    ) {
                        if (!active) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(cat)
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = cat.icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = cat.label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = txtTint,
                )
                if (badge != null) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = iconTint,
                    )
                }
            }
        }
    }
}
