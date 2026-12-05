package dev.yorozuya.app.ui

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuOpen
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MicNone
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberSwipeToDismissBoxState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yorozuya.app.R
import dev.yorozuya.app.core.data.prefs.UserPreferences
import dev.yorozuya.app.core.di.AppContainer
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.RecordStatus
import dev.yorozuya.app.core.model.RecordToolType
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.theme.LocalYorozuyaSpacing
import dev.yorozuya.app.core.theme.YorozuyaTheme
import dev.yorozuya.app.core.util.RecordSummaryExtractor
import dev.yorozuya.app.core.update.AppUpdater
import dev.yorozuya.app.core.work.PendingAnalysisScheduler
import dev.yorozuya.app.tools.audio.AudioPlaybackBar
import dev.yorozuya.app.tools.audio.AudioRecordingService
import dev.yorozuya.app.tools.audio.AudioToolScreen
import dev.yorozuya.app.tools.audio.RecordingPhase
import dev.yorozuya.app.tools.vision.VisionToolScreen
import dev.yorozuya.app.ui.adaptive.FoldableLayoutMode
import dev.yorozuya.app.ui.adaptive.layoutModeForWidth
import dev.yorozuya.app.ui.adaptive.rememberFoldablePosture
import dev.yorozuya.app.ui.detail.RecordDetailPane
import dev.yorozuya.app.ui.settings.SettingsScreen
import kotlinx.coroutines.launch

enum class ActiveSection(val label: String) {
    RECORDS("记录"),
    VISION("拍照"),
    AUDIO("录音"),
    SETTINGS("设置"),
}

private enum class RecordFilter(val label: String) {
    ALL("全部"),
    VISION("图文"),
    AUDIO("录音"),
    PENDING("待办"),
}

@Composable
fun YorozuyaApp(
    container: AppContainer,
    incomingSharedImages: List<Uri> = emptyList(),
    onConsumeSharedImages: () -> Unit = {},
    incomingSharedAudio: Uri? = null,
    onConsumeSharedAudio: () -> Unit = {},
) {
    val context = LocalContext.current
    val prefs by container.userPreferences.preferencesFlow.collectAsState(initial = UserPreferences())
    val records by container.repository.observeRecords().collectAsState(initial = emptyList())
    val trashRecords by container.repository.observeTrashRecords().collectAsState(initial = emptyList())
    val providers by container.repository.observeProviders().collectAsState(initial = emptyList())
    val presets by container.repository.observePromptPresets().collectAsState(initial = container.repository.getBuiltinPresets())
    val requestLogs by container.repository.observeRequestLogs().collectAsState(initial = emptyList())
    val recState by AudioRecordingService.state.collectAsState()
    val posture = rememberFoldablePosture()
    val scope = rememberCoroutineScope()

    var activeSection by rememberSaveable { mutableStateOf(ActiveSection.RECORDS) }
    var pendingVisionPresetId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedRecordId by rememberSaveable { mutableStateOf<String?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var recordFilter by rememberSaveable { mutableStateOf(RecordFilter.ALL) }
    var sidebarExpanded by rememberSaveable { mutableStateOf(true) }

    val isRecordingNow = recState.phase == RecordingPhase.RECORDING || recState.phase == RecordingPhase.PAUSED

    LaunchedEffect(incomingSharedImages) {
        if (incomingSharedImages.isNotEmpty()) {
            activeSection = ActiveSection.VISION
        }
    }
    LaunchedEffect(incomingSharedAudio) {
        if (incomingSharedAudio != null) {
            activeSection = ActiveSection.AUDIO
            onConsumeSharedAudio()
        }
    }

    // 启动时自动清理回收站中超过 30 天的过期记录与本地媒体文件
    LaunchedEffect(Unit) {
        runCatching { container.repository.purgeExpiredTrash(container.mediaRootDir, retentionDays = 30L) }
    }

    // 若上次进程异常退出导致记录停留在「录音中」，启动时自动恢复为待解读/错误状态
    LaunchedEffect(records.size, recState.phase) {
        if (recState.phase == RecordingPhase.IDLE) {
            records.filter { it.status == RecordStatus.RECORDING }.forEach { stale ->
                val targetStatus = if (stale.mediaItems.isNotEmpty()) RecordStatus.PENDING else RecordStatus.ERROR
                container.repository.updateRecordStatus(stale.id, targetStatus)
            }
        }
    }

    val filteredRecords = remember(records, searchQuery, recordFilter) {
        records.filter { rec ->
            val matchesFilter = when (recordFilter) {
                RecordFilter.ALL -> true
                RecordFilter.VISION -> rec.toolType == RecordToolType.VISION || rec.toolType == RecordToolType.MIXED
                RecordFilter.AUDIO -> rec.toolType == RecordToolType.AUDIO || rec.toolType == RecordToolType.MIXED
                RecordFilter.PENDING -> rec.status in setOf(
                    RecordStatus.PENDING,
                    RecordStatus.PARTIAL_ERROR,
                    RecordStatus.ERROR,
                )
            }
            val q = searchQuery.trim()
            val matchesQuery = q.isEmpty() ||
                rec.title.contains(q, ignoreCase = true) ||
                rec.tags.any { it.contains(q, ignoreCase = true) } ||
                rec.analyses.any { it.markdown.contains(q, ignoreCase = true) }
            matchesFilter && matchesQuery
        }
    }

    val selectedRecord = remember(filteredRecords, selectedRecordId) {
        filteredRecords.firstOrNull { it.id == selectedRecordId } ?: filteredRecords.firstOrNull()
    }

    YorozuyaTheme(
        darkTheme = prefs.darkTheme,
        uiDensity = prefs.density,
        fontScaleMultiplier = prefs.fontScale,
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.navigationBars),
            ) {
                val layoutMode = layoutModeForWidth(maxWidth)
                val extColors = LocalYorozuyaColors.current

                val visionContent: @Composable () -> Unit = {
                    VisionToolScreen(
                        presets = presets,
                        providers = providers,
                        highResSmallText = prefs.highResSmallText,
                        initialPresetId = pendingVisionPresetId,
                        onConsumeInitialPreset = { pendingVisionPresetId = null },
                        incomingSharedUris = incomingSharedImages,
                        onConsumeSharedUris = onConsumeSharedImages,
                        imagePreprocessor = container.imagePreprocessor,
                        onSaveRecord = { record, preset, note, provider, analyzeNow ->
                            container.repository.saveRecord(record)
                            selectedRecordId = record.id
                            activeSection = ActiveSection.RECORDS
                            if (analyzeNow) {
                                scope.launch {
                                    val res = container.analysisOrchestrator.analyzeRecord(
                                        recordId = record.id,
                                        preset = preset,
                                        userNote = note,
                                        providerOverride = provider,
                                    )
                                    if (res.isFailure) {
                                        PendingAnalysisScheduler.enqueueWhenConnected(context)
                                    }
                                }
                            } else {
                                PendingAnalysisScheduler.enqueueWhenConnected(context)
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                val audioContent: @Composable () -> Unit = {
                    AudioToolScreen(
                        presets = presets,
                        providers = providers,
                        isTabletop = posture.isTabletop,
                        preferences = prefs,
                        speechModelManager = container.speechModelManager,
                        onSetLiveSubtitlesEnabled = {
                            scope.launch { container.userPreferences.setLiveSubtitlesEnabled(it) }
                        },
                        onSetLiveTranslateEnabled = {
                            scope.launch { container.userPreferences.setLiveTranslateEnabled(it) }
                        },
                        onOpenSpeechModelsSettings = {
                            activeSection = ActiveSection.SETTINGS
                        },
                        onFinishSaveOnly = { recordId ->
                            selectedRecordId = recordId
                            activeSection = ActiveSection.RECORDS
                        },
                        onFinishAnalyzeNow = { recordId, preset, provider ->
                            selectedRecordId = recordId
                            activeSection = ActiveSection.RECORDS
                            scope.launch {
                                val res = container.analysisOrchestrator.analyzeRecord(
                                    recordId = recordId,
                                    preset = preset,
                                    providerOverride = provider,
                                )
                                if (res.isFailure) {
                                    PendingAnalysisScheduler.enqueueWhenConnected(context)
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                val settingsContent: @Composable () -> Unit = {
                    SettingsScreen(
                        preferences = prefs,
                        providers = providers,
                        presets = presets,
                        trashRecords = trashRecords,
                        requestLogs = requestLogs,
                        aiClient = container.aiClient,
                        appUpdater = container.appUpdater,
                        speechModelManager = container.speechModelManager,
                        onRestoreTrashRecord = { id ->
                            scope.launch { container.repository.restoreRecord(id) }
                        },
                        onPermanentlyDeleteTrashRecord = { id ->
                            scope.launch { container.repository.permanentlyDeleteRecord(id, container.mediaRootDir) }
                        },
                        onEmptyTrash = {
                            scope.launch { container.repository.emptyTrash(container.mediaRootDir) }
                        },
                        onSetActiveAsrModel = { id ->
                            scope.launch { container.userPreferences.setActiveAsrModelId(id) }
                        },
                        onSetLiveSubtitlesEnabled = { enabled ->
                            scope.launch { container.userPreferences.setLiveSubtitlesEnabled(enabled) }
                        },
                        onSetLiveTranslateEnabled = { enabled ->
                            scope.launch { container.userPreferences.setLiveTranslateEnabled(enabled) }
                        },
                        onSetAutoRenameEnabled = { enabled ->
                            scope.launch { container.userPreferences.setAutoRenameEnabled(enabled) }
                        },
                        onSaveRenameModelConfig = { providerId, modelOverride ->
                            scope.launch {
                                container.userPreferences.setRenameModelConfig(providerId, modelOverride)
                            }
                        },
                        hasGithubToken = container.secretStore.hasSecret(AppUpdater.GITHUB_TOKEN_SECRET_REF),
                        getGithubToken = { container.secretStore.getSecret(AppUpdater.GITHUB_TOKEN_SECRET_REF) },
                        onSaveUpdateConfig = { repo, token ->
                            scope.launch {
                                container.userPreferences.setUpdateRepoSlug(repo)
                                if (!token.isNullOrBlank()) {
                                    container.secretStore.putSecret(AppUpdater.GITHUB_TOKEN_SECRET_REF, token)
                                }
                            }
                        },
                        hasSecret = { container.repository.hasProviderApiKey(it) },
                        getSecret = { container.repository.getProviderApiKey(it) },
                        onSetDarkTheme = { scope.launch { container.userPreferences.setDarkTheme(it) } },
                        onSetDensity = { scope.launch { container.userPreferences.setDensity(it) } },
                        onSetFontScale = { scope.launch { container.userPreferences.setFontScale(it) } },
                        onSetHighResSmallText = { scope.launch { container.userPreferences.setHighResSmallText(it) } },
                        onSaveProvider = { profile, key ->
                            scope.launch { container.repository.saveProvider(profile, key) }
                        },
                        onSetDefaultProvider = { id ->
                            scope.launch { container.repository.setDefaultProvider(id) }
                        },
                        onDeleteProvider = { profile ->
                            scope.launch { container.repository.deleteProvider(profile) }
                        },
                        onSaveCustomPreset = { preset ->
                            scope.launch { container.repository.saveCustomPromptPreset(preset) }
                        },
                        onDeleteCustomPreset = { id ->
                            scope.launch { container.repository.deleteCustomPromptPreset(id) }
                        },
                        onClearRequestLogs = {
                            scope.launch { container.repository.clearRequestLogs() }
                        },
                    )
                }

                val detailContent: @Composable (CaptureRecord, Boolean, (@Composable () -> Unit)?) -> Unit =
                    { record, isExpanded, leadingAction ->
                        RecordDetailPane(
                            record = record,
                            mediaRootDir = container.mediaRootDir,
                            presets = presets,
                            providers = providers,
                            isExpanded = isExpanded,
                            onRerunAnalysis = { rec, preset, provider ->
                                val res = container.analysisOrchestrator.analyzeRecord(
                                    recordId = rec.id,
                                    preset = preset,
                                    providerOverride = provider,
                                )
                                if (res.isFailure) {
                                    PendingAnalysisScheduler.enqueueWhenConnected(context)
                                }
                                res.map { Unit }
                            },
                            onSendFollowUp = { rec, analysisId, question, provider ->
                                container.analysisOrchestrator.sendFollowUp(
                                    recordId = rec.id,
                                    analysisId = analysisId,
                                    question = question,
                                    providerOverride = provider,
                                ).map { Unit }
                            },
                            onAutoRename = { recId ->
                                container.analysisOrchestrator.generateRecordTitle(recId)
                            },
                            onManualRename = { recId, newTitle ->
                                scope.launch {
                                    container.repository.updateRecordTitle(recId, newTitle)
                                }
                            },
                            onDeleteRecord = { recId ->
                                scope.launch {
                                    container.repository.softDeleteRecord(recId)
                                    if (selectedRecordId == recId) selectedRecordId = null
                                }
                            },
                            leadingHeaderAction = leadingAction,
                            audioPlaybackSlot = { rec ->
                                AudioPlaybackBar(record = rec, mediaRootDir = container.mediaRootDir)
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                val batchDeleteRecords: (Set<String>) -> Unit = { ids ->
                    scope.launch {
                        ids.forEach { id ->
                            container.repository.softDeleteRecord(id)
                        }
                        if (selectedRecordId != null && selectedRecordId in ids) {
                            selectedRecordId = null
                        }
                    }
                }
                val autoRenameRecord: suspend (String) -> Result<String> = { recId ->
                    container.analysisOrchestrator.generateRecordTitle(recId)
                }
                val manualRenameRecord: (String, String) -> Unit = { recId, newTitle ->
                    scope.launch {
                        container.repository.updateRecordTitle(recId, newTitle)
                    }
                }
                val quickJumpVisionPreset: (String?) -> Unit = { presetKeyword ->
                    if (!presetKeyword.isNullOrBlank()) {
                        pendingVisionPresetId = presets.firstOrNull {
                            it.id.contains(presetKeyword, ignoreCase = true) ||
                                it.title.contains(presetKeyword, ignoreCase = true)
                        }?.id
                    }
                    activeSection = ActiveSection.VISION
                }
                val quickJumpAudio: () -> Unit = {
                    activeSection = ActiveSection.AUDIO
                }

                when (layoutMode) {
                    FoldableLayoutMode.COMPACT -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Box(modifier = Modifier.weight(1f)) {
                                CompactShellBody(
                                    activeSection = activeSection,
                                    selectedRecord = if (selectedRecordId != null) selectedRecord else null,
                                    records = filteredRecords,
                                    searchQuery = searchQuery,
                                    recordFilter = recordFilter,
                                    providerCount = providers.size,
                                    onSearchChange = { searchQuery = it },
                                    onFilterChange = { recordFilter = it },
                                    onSelectRecord = {
                                        selectedRecordId = it.id
                                        activeSection = ActiveSection.RECORDS
                                    },
                                    onBatchDeleteRecords = batchDeleteRecords,
                                    onAutoRenameRecord = autoRenameRecord,
                                    onManualRenameRecord = manualRenameRecord,
                                    onQuickJumpVision = quickJumpVisionPreset,
                                    onQuickJumpAudio = quickJumpAudio,
                                    onCloseDetail = { selectedRecordId = null },
                                    visionContent = visionContent,
                                    audioContent = audioContent,
                                    settingsContent = settingsContent,
                                    detailContent = { rec -> detailContent(rec, false, null) },
                                )
                            }
                            HorizontalDivider(color = extColors.hairline)
                            YorozuyaBottomNavBar(
                                activeSection = activeSection,
                                isRecordingNow = isRecordingNow,
                                onSelect = {
                                    if (it != ActiveSection.RECORDS) selectedRecordId = null
                                    activeSection = it
                                },
                            )
                        }
                    }

                    FoldableLayoutMode.MEDIUM -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(modifier = Modifier.weight(1f)) {
                                AnimatedVisibility(
                                    visible = sidebarExpanded,
                                    enter = expandHorizontally(),
                                    exit = shrinkHorizontally(),
                                ) {
                                    Row(modifier = Modifier.fillMaxHeight()) {
                                        RecordListPane(
                                            records = filteredRecords,
                                            selectedRecordId = selectedRecord?.id,
                                            searchQuery = searchQuery,
                                            recordFilter = recordFilter,
                                            providerCount = providers.size,
                                            onSearchChange = { searchQuery = it },
                                            onFilterChange = { recordFilter = it },
                                            onSelectRecord = {
                                                selectedRecordId = it.id
                                                activeSection = ActiveSection.RECORDS
                                            },
                                            onBatchDeleteRecords = batchDeleteRecords,
                                            onAutoRenameRecord = autoRenameRecord,
                                            onManualRenameRecord = manualRenameRecord,
                                            onQuickJumpVision = quickJumpVisionPreset,
                                            onQuickJumpAudio = quickJumpAudio,
                                            onCollapseSidebar = { sidebarExpanded = false },
                                            modifier = Modifier
                                                .width(252.dp)
                                                .fillMaxHeight(),
                                        )
                                        VerticalDivider(color = extColors.hairline)
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                ) {
                                    val expandSidebarButton: (@Composable () -> Unit)? = if (!sidebarExpanded) {
                                        {
                                            SidebarExpandButton(
                                                count = filteredRecords.size,
                                                onClick = { sidebarExpanded = true },
                                            )
                                        }
                                    } else {
                                        null
                                    }

                                    RightWorkspaceContent(
                                        activeSection = activeSection,
                                        selectedRecord = selectedRecord,
                                        isTabletop = posture.isTabletop,
                                        expandSidebarButton = expandSidebarButton,
                                        visionContent = visionContent,
                                        audioContent = audioContent,
                                        settingsContent = settingsContent,
                                        detailContent = { rec -> detailContent(rec, false, expandSidebarButton) },
                                        onOpenVision = { activeSection = ActiveSection.VISION },
                                        onOpenAudio = { activeSection = ActiveSection.AUDIO },
                                    )
                                }
                            }
                            HorizontalDivider(color = extColors.hairline)
                            YorozuyaBottomNavBar(
                                activeSection = activeSection,
                                isRecordingNow = isRecordingNow,
                                onSelect = { activeSection = it },
                            )
                        }
                    }

                    FoldableLayoutMode.EXPANDED -> {
                        Row(modifier = Modifier.fillMaxSize()) {
                            val railItemColors = NavigationRailItemDefaults.colors(
                                selectedIconColor = extColors.brandWarm,
                                selectedTextColor = extColors.brandWarm,
                                indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            NavigationRail(
                                modifier = Modifier.width(68.dp),
                                containerColor = MaterialTheme.colorScheme.surface,
                            ) {
                                Spacer(Modifier.height(8.dp))
                                IconButton(
                                    onClick = { sidebarExpanded = !sidebarExpanded },
                                    modifier = Modifier.defaultMinSize(48.dp, 48.dp),
                                ) {
                                    Icon(
                                        imageVector = if (sidebarExpanded) Icons.AutoMirrored.Outlined.MenuOpen else Icons.Outlined.Menu,
                                        contentDescription = if (sidebarExpanded) "收起列表" else "展开列表",
                                        tint = extColors.brandWarm,
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                NavigationRailItem(
                                    selected = activeSection == ActiveSection.RECORDS,
                                    onClick = { activeSection = ActiveSection.RECORDS },
                                    colors = railItemColors,
                                    icon = {
                                        Icon(
                                            if (activeSection == ActiveSection.RECORDS) Icons.Rounded.Bookmarks else Icons.Outlined.Bookmarks,
                                            contentDescription = "记录",
                                        )
                                    },
                                    label = { Text("记录", style = MaterialTheme.typography.labelSmall) },
                                )
                                NavigationRailItem(
                                    selected = activeSection == ActiveSection.VISION,
                                    onClick = { activeSection = ActiveSection.VISION },
                                    colors = railItemColors,
                                    icon = {
                                        Icon(
                                            if (activeSection == ActiveSection.VISION) Icons.Rounded.PhotoCamera else Icons.Outlined.PhotoCamera,
                                            contentDescription = "拍照",
                                        )
                                    },
                                    label = { Text("拍照", style = MaterialTheme.typography.labelSmall) },
                                )
                                NavigationRailItem(
                                    selected = activeSection == ActiveSection.AUDIO,
                                    onClick = { activeSection = ActiveSection.AUDIO },
                                    colors = railItemColors,
                                    icon = {
                                        Icon(
                                            if (activeSection == ActiveSection.AUDIO) Icons.Rounded.Mic else Icons.Outlined.MicNone,
                                            contentDescription = "录音",
                                            tint = if (isRecordingNow) extColors.recording else LocalContentColor.current,
                                        )
                                    },
                                    label = { Text("录音", style = MaterialTheme.typography.labelSmall) },
                                )
                                Spacer(Modifier.weight(1f))
                                NavigationRailItem(
                                    selected = activeSection == ActiveSection.SETTINGS,
                                    onClick = { activeSection = ActiveSection.SETTINGS },
                                    colors = railItemColors,
                                    icon = {
                                        Icon(
                                            if (activeSection == ActiveSection.SETTINGS) Icons.Rounded.Tune else Icons.Outlined.Tune,
                                            contentDescription = "设置",
                                        )
                                    },
                                    label = { Text("设置", style = MaterialTheme.typography.labelSmall) },
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                            VerticalDivider(color = extColors.hairline)

                            AnimatedVisibility(
                                visible = sidebarExpanded,
                                enter = expandHorizontally(),
                                exit = shrinkHorizontally(),
                            ) {
                                Row(modifier = Modifier.fillMaxHeight()) {
                                    RecordListPane(
                                        records = filteredRecords,
                                        selectedRecordId = selectedRecord?.id,
                                        searchQuery = searchQuery,
                                        recordFilter = recordFilter,
                                        providerCount = providers.size,
                                        onSearchChange = { searchQuery = it },
                                        onFilterChange = { recordFilter = it },
                                        onSelectRecord = {
                                            selectedRecordId = it.id
                                            activeSection = ActiveSection.RECORDS
                                        },
                                        onBatchDeleteRecords = batchDeleteRecords,
                                        onAutoRenameRecord = autoRenameRecord,
                                        onManualRenameRecord = manualRenameRecord,
                                        onQuickJumpVision = quickJumpVisionPreset,
                                        onQuickJumpAudio = quickJumpAudio,
                                        onCollapseSidebar = { sidebarExpanded = false },
                                        modifier = Modifier
                                            .width(264.dp)
                                            .fillMaxHeight(),
                                    )
                                    VerticalDivider(color = extColors.hairline)
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            ) {
                                RightWorkspaceContent(
                                    activeSection = activeSection,
                                    selectedRecord = selectedRecord,
                                    isTabletop = posture.isTabletop,
                                    expandSidebarButton = null,
                                    visionContent = visionContent,
                                    audioContent = audioContent,
                                    settingsContent = settingsContent,
                                    detailContent = { rec -> detailContent(rec, true, null) },
                                    onOpenVision = { activeSection = ActiveSection.VISION },
                                    onOpenAudio = { activeSection = ActiveSection.AUDIO },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YorozuyaBottomNavBar(
    activeSection: ActiveSection,
    isRecordingNow: Boolean,
    onSelect: (ActiveSection) -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val itemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = extColors.brandWarm,
        selectedTextColor = extColors.brandWarm,
        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
    ) {
        NavigationBarItem(
            selected = activeSection == ActiveSection.RECORDS,
            onClick = { onSelect(ActiveSection.RECORDS) },
            colors = itemColors,
            icon = {
                Icon(
                    if (activeSection == ActiveSection.RECORDS) Icons.Rounded.Bookmarks else Icons.Outlined.Bookmarks,
                    contentDescription = "记录",
                )
            },
            label = { Text("记录", style = MaterialTheme.typography.labelSmall) },
        )
        NavigationBarItem(
            selected = activeSection == ActiveSection.VISION,
            onClick = { onSelect(ActiveSection.VISION) },
            colors = itemColors,
            icon = {
                Icon(
                    if (activeSection == ActiveSection.VISION) Icons.Rounded.PhotoCamera else Icons.Outlined.PhotoCamera,
                    contentDescription = "拍照",
                )
            },
            label = { Text("拍照", style = MaterialTheme.typography.labelSmall) },
        )
        NavigationBarItem(
            selected = activeSection == ActiveSection.AUDIO,
            onClick = { onSelect(ActiveSection.AUDIO) },
            colors = itemColors,
            icon = {
                Icon(
                    if (activeSection == ActiveSection.AUDIO) Icons.Rounded.Mic else Icons.Outlined.MicNone,
                    contentDescription = "录音",
                    tint = if (isRecordingNow) extColors.recording else LocalContentColor.current,
                )
            },
            label = {
                Text(
                    text = if (isRecordingNow) "录音中" else "录音",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isRecordingNow) extColors.recording else LocalContentColor.current,
                )
            },
        )
        NavigationBarItem(
            selected = activeSection == ActiveSection.SETTINGS,
            onClick = { onSelect(ActiveSection.SETTINGS) },
            colors = itemColors,
            icon = {
                Icon(
                    if (activeSection == ActiveSection.SETTINGS) Icons.Rounded.Tune else Icons.Outlined.Tune,
                    contentDescription = "设置",
                )
            },
            label = { Text("设置", style = MaterialTheme.typography.labelSmall) },
        )
    }
}

@Composable
private fun SidebarExpandButton(
    count: Int,
    onClick: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.4f)),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        modifier = Modifier.defaultMinSize(minHeight = 36.dp),
    ) {
        Icon(Icons.Outlined.Menu, contentDescription = "展开列表", tint = extColors.brandWarm, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text("列表 ($count)", style = MaterialTheme.typography.labelMedium, color = extColors.brandWarm, maxLines = 1)
    }
}

@Composable
private fun CompactShellBody(
    activeSection: ActiveSection,
    selectedRecord: CaptureRecord?,
    records: List<CaptureRecord>,
    searchQuery: String,
    recordFilter: RecordFilter,
    providerCount: Int,
    onSearchChange: (String) -> Unit,
    onFilterChange: (RecordFilter) -> Unit,
    onSelectRecord: (CaptureRecord) -> Unit,
    onBatchDeleteRecords: (Set<String>) -> Unit,
    onAutoRenameRecord: suspend (String) -> Result<String>,
    onManualRenameRecord: (String, String) -> Unit,
    onQuickJumpVision: (String?) -> Unit,
    onQuickJumpAudio: () -> Unit,
    onCloseDetail: () -> Unit,
    visionContent: @Composable () -> Unit,
    audioContent: @Composable () -> Unit,
    settingsContent: @Composable () -> Unit,
    detailContent: @Composable (CaptureRecord) -> Unit,
) {
    when {
        activeSection == ActiveSection.SETTINGS -> settingsContent()
        activeSection == ActiveSection.VISION -> visionContent()
        activeSection == ActiveSection.AUDIO -> audioContent()
        selectedRecord != null -> {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onCloseDetail, modifier = Modifier.defaultMinSize(48.dp, 48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                    Text("返回列表", style = MaterialTheme.typography.titleSmall)
                }
                Box(modifier = Modifier.weight(1f)) { detailContent(selectedRecord) }
            }
        }
        else -> {
            RecordListPane(
                records = records,
                selectedRecordId = null,
                searchQuery = searchQuery,
                recordFilter = recordFilter,
                providerCount = providerCount,
                onSearchChange = onSearchChange,
                onFilterChange = onFilterChange,
                onSelectRecord = onSelectRecord,
                onBatchDeleteRecords = onBatchDeleteRecords,
                onAutoRenameRecord = onAutoRenameRecord,
                onManualRenameRecord = onManualRenameRecord,
                onQuickJumpVision = onQuickJumpVision,
                onQuickJumpAudio = onQuickJumpAudio,
                onCollapseSidebar = null,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecordListPane(
    records: List<CaptureRecord>,
    selectedRecordId: String?,
    searchQuery: String,
    recordFilter: RecordFilter,
    providerCount: Int,
    onSearchChange: (String) -> Unit,
    onFilterChange: (RecordFilter) -> Unit,
    onSelectRecord: (CaptureRecord) -> Unit,
    onBatchDeleteRecords: (Set<String>) -> Unit = {},
    onAutoRenameRecord: suspend (String) -> Result<String> = { Result.failure(UnsupportedOperationException()) },
    onManualRenameRecord: (String, String) -> Unit = { _, _ -> },
    onQuickJumpVision: (String?) -> Unit = {},
    onQuickJumpAudio: () -> Unit = {},
    onCollapseSidebar: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalYorozuyaSpacing.current
    val extColors = LocalYorozuyaColors.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    var pendingSwipeDeleteRecord by remember { mutableStateOf<CaptureRecord?>(null) }
    var renamingRecord by remember { mutableStateOf<CaptureRecord?>(null) }
    var isAiRenaming by remember { mutableStateOf(false) }
    var renameError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(records) {
        val validIds = records.map { it.id }.toSet()
        selectedIds = selectedIds.intersect(validIds)
        if (records.isEmpty()) selectionMode = false
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = spacing.screenPadding),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Image(
                    painter = painterResource(id = R.drawable.otter_avatar),
                    contentDescription = "万事屋小海獭",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
                Column {
                    Text(
                        text = "万事屋",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = if (providerCount > 0) "$providerCount 个接口" else "未配接口",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (providerCount > 0) extColors.success else extColors.brandWarm,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (records.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            if (selectionMode) {
                                selectionMode = false
                                selectedIds = emptySet()
                            } else {
                                selectionMode = true
                            }
                        },
                        modifier = Modifier.defaultMinSize(40.dp, 40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Checklist,
                            contentDescription = if (selectionMode) "退出多选" else "批量管理",
                            tint = if (selectionMode) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (onCollapseSidebar != null) {
                    IconButton(
                        onClick = onCollapseSidebar,
                        modifier = Modifier.defaultMinSize(40.dp, 40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.MenuOpen,
                            contentDescription = "收起侧栏",
                            tint = extColors.brandWarm,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = selectionMode,
            enter = expandVertically(animationSpec = tween(180)) + fadeIn(animationSpec = tween(160)),
            exit = shrinkVertically(animationSpec = tween(160)) + fadeOut(animationSpec = tween(120)),
        ) {
            val allSelected = records.isNotEmpty() && selectedIds.size == records.size
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                shape = RoundedCornerShape(10.dp),
                color = extColors.highlightSurface,
                border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.4f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            selectedIds = if (allSelected) emptySet() else records.map { it.id }.toSet()
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(if (allSelected) "取消全选" else "全选 (${records.size})", style = MaterialTheme.typography.labelMedium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            enabled = selectedIds.isNotEmpty(),
                            onClick = { confirmBatchDelete = true },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = null,
                                tint = if (selectedIds.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(2.dp))
                            Text(
                                text = "删除(${selectedIds.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selectedIds.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = {
                                selectionMode = false
                                selectedIds = emptySet()
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text("完成", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("搜索...", style = MaterialTheme.typography.bodySmall) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
        )

        // 对齐 Anjian fold-v2-workspace 原型：快捷工具 2×2 便携入口（带场景预设联动）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(
                Triple("实时同传", Icons.Outlined.MicNone) { onQuickJumpAudio() },
                Triple("公文账单", Icons.Outlined.PhotoCamera) { onQuickJumpVision("公文") },
                Triple("医嘱药品", Icons.Outlined.PhotoCamera) { onQuickJumpVision("医嘱") },
                Triple("租房合同", Icons.Outlined.PhotoCamera) { onQuickJumpVision("租房") },
            ).forEach { (label, icon, action) ->
                Surface(
                    onClick = action,
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, extColors.hairline),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = extColors.brandWarm,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(label, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RecordFilter.entries.forEach { f ->
                FilterChip(
                    selected = recordFilter == f,
                    onClick = { onFilterChange(f) },
                    label = { Text(f.label, style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                )
            }
        }

        if (records.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.otter_avatar),
                        contentDescription = "小海獭",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    )
                    Text("暂无记录", style = MaterialTheme.typography.titleSmall, color = extColors.brandWarm)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spacing.itemGap),
            ) {
                items(records, key = { it.id }) { rec ->
                    val isChecked = rec.id in selectedIds
                    val isSelected = if (selectionMode) isChecked else rec.id == selectedRecordId
                    val cardBg by animateColorAsState(
                        targetValue = if (isSelected) extColors.highlightSurface else Color.Transparent,
                        animationSpec = tween(160),
                        label = "recordCardBg",
                    )
                    val cardBorder by animateColorAsState(
                        targetValue = if (isSelected) extColors.brandWarm.copy(alpha = 0.36f) else Color.Transparent,
                        animationSpec = tween(160),
                        label = "recordCardBorder",
                    )
                    val dismissState = rememberSwipeToDismissBoxState(
                        confirmValueChange = { target ->
                            when (target) {
                                SwipeToDismissBoxValue.EndToStart -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    pendingSwipeDeleteRecord = rec
                                    false
                                }
                                SwipeToDismissBoxValue.StartToEnd -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    renameError = null
                                    renamingRecord = rec
                                    false
                                }
                                SwipeToDismissBoxValue.Settled -> false
                            }
                        },
                    )

                    SwipeToDismissBox(
                        state = dismissState,
                        modifier = Modifier.animateItem(),
                        enableDismissFromStartToEnd = !selectionMode,
                        enableDismissFromEndToStart = !selectionMode,
                        backgroundContent = {
                            val dir = dismissState.dismissDirection
                            val isRightSwipe = dir == SwipeToDismissBoxValue.StartToEnd
                            val isLeftSwipe = dir == SwipeToDismissBoxValue.EndToStart
                            val bgColor by animateColorAsState(
                                targetValue = when {
                                    isLeftSwipe -> MaterialTheme.colorScheme.errorContainer
                                    isRightSwipe -> extColors.highlightSurface
                                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)
                                },
                                animationSpec = tween(150),
                                label = "swipeBg",
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(bgColor)
                                    .padding(horizontal = 16.dp),
                                contentAlignment = if (isLeftSwipe) Alignment.CenterEnd else Alignment.CenterStart,
                            ) {
                                if (isRightSwipe) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(Icons.Outlined.Edit, contentDescription = "重命名", tint = extColors.brandWarm, modifier = Modifier.size(18.dp))
                                        Text("重命名", style = MaterialTheme.typography.labelMedium, color = extColors.brandWarm)
                                    }
                                } else if (isLeftSwipe) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text("删除", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                                        Icon(Icons.Outlined.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        },
                    ) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        if (selectionMode) {
                                            selectedIds = if (isChecked) selectedIds - rec.id else selectedIds + rec.id
                                        } else {
                                            onSelectRecord(rec)
                                        }
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        selectionMode = true
                                        selectedIds = selectedIds + rec.id
                                    },
                                ),
                            colors = CardDefaults.cardColors(containerColor = cardBg),
                            border = if (isSelected) BorderStroke(width = 1.dp, color = cardBorder) else null,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Column {
                                if (!isSelected) {
                                    HorizontalDivider(color = extColors.hairline.copy(alpha = 0.65f))
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                                ) {
                                AnimatedVisibility(
                                    visible = selectionMode,
                                    enter = expandHorizontally(animationSpec = tween(160)) + fadeIn(animationSpec = tween(140)),
                                    exit = shrinkHorizontally(animationSpec = tween(140)) + fadeOut(animationSpec = tween(100)),
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            selectedIds = if (checked) selectedIds + rec.id else selectedIds - rec.id
                                        },
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                                // 对齐 Anjian flow-home 高密信息行：左侧类型小图标 + 标题/时间 + 1 行核心摘要
                                if (!selectionMode) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(
                                                if (isSelected) {
                                                    extColors.brandWarm.copy(alpha = 0.18f)
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                                },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = if (rec.toolType == RecordToolType.AUDIO) {
                                                Icons.Outlined.MicNone
                                            } else {
                                                Icons.Outlined.PhotoCamera
                                            },
                                            contentDescription = null,
                                            tint = if (isSelected) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = rec.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = RecordSummaryExtractor.formatCompactDateOrTime(rec.updatedAt),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = remember(rec.id, rec.updatedAt, rec.analyses.size) {
                                                RecordSummaryExtractor.extractOneLineSummary(rec)
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (rec.status != RecordStatus.READY) {
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = statusBadgeText(rec.status),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = statusBadgeColor(rec.status),
                                            )
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }

    renamingRecord?.let { target ->
        var draftTitle by remember(target.id, target.title) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { if (!isAiRenaming) renamingRecord = null },
            title = { Text("重命名记录") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = draftTitle,
                        onValueChange = { draftTitle = it },
                        label = { Text("标题") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        enabled = !isAiRenaming,
                        onClick = {
                            scope.launch {
                                isAiRenaming = true
                                renameError = null
                                val res = onAutoRenameRecord(target.id)
                                isAiRenaming = false
                                res.fold(
                                    onSuccess = { renamingRecord = null },
                                    onFailure = { e -> renameError = e.message ?: "生成失败" },
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isAiRenaming) "AI 生成标题中..." else "AI 按内容自动重命名")
                    }
                    renameError?.let { err ->
                        Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isAiRenaming && draftTitle.trim().isNotEmpty(),
                    onClick = {
                        onManualRenameRecord(target.id, draftTitle.trim())
                        renamingRecord = null
                    },
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(enabled = !isAiRenaming, onClick = { renamingRecord = null }) { Text("取消") }
            },
        )
    }

    pendingSwipeDeleteRecord?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingSwipeDeleteRecord = null },
            title = { Text("移入回收站") },
            text = { Text("将「${target.title}」移入回收站？30 天内可在「设置 → 回收站」随时恢复，过期后自动清理。") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    onClick = {
                        val id = target.id
                        pendingSwipeDeleteRecord = null
                        onBatchDeleteRecords(setOf(id))
                    },
                ) {
                    Text("移入回收站")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingSwipeDeleteRecord = null }) { Text("取消") }
            },
        )
    }

    if (confirmBatchDelete) {
        AlertDialog(
            onDismissRequest = { confirmBatchDelete = false },
            title = { Text("移入回收站") },
            text = { Text("将已选中的 ${selectedIds.size} 条记录移入回收站？30 天内可在「设置 → 回收站」恢复，过期后自动清理。") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    onClick = {
                        val toDelete = selectedIds
                        confirmBatchDelete = false
                        selectionMode = false
                        selectedIds = emptySet()
                        onBatchDeleteRecords(toDelete)
                    },
                ) {
                    Text("移入回收站")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmBatchDelete = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun RightWorkspaceContent(
    activeSection: ActiveSection,
    selectedRecord: CaptureRecord?,
    isTabletop: Boolean,
    expandSidebarButton: (@Composable () -> Unit)?,
    visionContent: @Composable () -> Unit,
    audioContent: @Composable () -> Unit,
    settingsContent: @Composable () -> Unit,
    detailContent: @Composable (CaptureRecord) -> Unit,
    onOpenVision: () -> Unit,
    onOpenAudio: () -> Unit,
) {
    val contentKey = Pair(activeSection, if (activeSection == ActiveSection.RECORDS) selectedRecord?.id else null)
    AnimatedContent(
        targetState = contentKey,
        transitionSpec = {
            fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(130))
        },
        label = "workspaceContentTransition",
    ) { (section, _) ->
        when (section) {
            ActiveSection.SETTINGS -> Column(modifier = Modifier.fillMaxSize()) {
                if (expandSidebarButton != null) {
                    Box(modifier = Modifier.padding(start = 12.dp, top = 8.dp)) { expandSidebarButton() }
                }
                Box(modifier = Modifier.weight(1f)) { settingsContent() }
            }
            ActiveSection.VISION -> Column(modifier = Modifier.fillMaxSize()) {
                if (expandSidebarButton != null) {
                    Box(modifier = Modifier.padding(start = 12.dp, top = 8.dp)) { expandSidebarButton() }
                }
                Box(modifier = Modifier.weight(1f)) { visionContent() }
            }
            ActiveSection.AUDIO -> Column(modifier = Modifier.fillMaxSize()) {
                if (expandSidebarButton != null) {
                    Box(modifier = Modifier.padding(start = 12.dp, top = 8.dp)) { expandSidebarButton() }
                }
                Box(modifier = Modifier.weight(1f)) { audioContent() }
            }
            ActiveSection.RECORDS -> {
                if (selectedRecord != null) {
                    detailContent(selectedRecord)
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (expandSidebarButton != null) {
                            Box(modifier = Modifier.padding(start = 12.dp, top = 8.dp)) { expandSidebarButton() }
                        }
                        EmptyWorkspaceWelcome(
                            isTabletop = isTabletop,
                            onOpenVision = onOpenVision,
                            onOpenAudio = onOpenAudio,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyWorkspaceWelcome(
    isTabletop: Boolean,
    onOpenVision: () -> Unit,
    onOpenAudio: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Image(
                painter = painterResource(id = R.drawable.otter_avatar),
                contentDescription = "万事屋小海獭",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(18.dp)),
            )
            Text(
                text = if (isTabletop) "半折桌面模式" else "今天想查什么？",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onOpenAudio,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = extColors.recording,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("开始录音")
                }
                Button(
                    onClick = onOpenVision,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.Rounded.PhotoCamera, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("拍照解读")
                }
            }
        }
    }
}

private fun statusBadgeText(status: RecordStatus): String = when (status) {
    RecordStatus.RECORDING -> "录音中"
    RecordStatus.PENDING -> "待解读"
    RecordStatus.PROCESSING -> "解读中"
    RecordStatus.READY -> "已完成"
    RecordStatus.PARTIAL_ERROR -> "部分失败"
    RecordStatus.ERROR -> "可重试"
}

@Composable
private fun statusBadgeColor(status: RecordStatus): Color {
    val ext = LocalYorozuyaColors.current
    return when (status) {
        RecordStatus.RECORDING -> ext.recording
        RecordStatus.PENDING, RecordStatus.PROCESSING -> ext.brandWarm
        RecordStatus.READY -> ext.success
        RecordStatus.PARTIAL_ERROR -> ext.warning
        RecordStatus.ERROR -> MaterialTheme.colorScheme.error
    }
}
