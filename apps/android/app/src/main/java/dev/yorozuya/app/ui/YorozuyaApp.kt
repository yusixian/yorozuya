package dev.yorozuya.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuOpen
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.HomeWork
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MicNone
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.R
import dev.yorozuya.app.core.ai.AiMediaAttachment
import dev.yorozuya.app.core.ai.AiRequest
import dev.yorozuya.app.core.ai.AiStreamEvent
import dev.yorozuya.app.core.data.prefs.UserPreferences
import dev.yorozuya.app.core.di.AppContainer
import dev.yorozuya.app.core.model.AnalysisResult
import dev.yorozuya.app.core.model.AnalysisStatus
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.ProviderCapabilities
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.model.ProviderProtocol
import dev.yorozuya.app.core.model.RecordStatus
import dev.yorozuya.app.core.model.RecordToolType
import dev.yorozuya.app.core.places.LocalContextKind
import dev.yorozuya.app.core.quickentry.QuickEntry
import dev.yorozuya.app.core.quickentry.QuickEntryDraftCard
import dev.yorozuya.app.core.quickentry.QuickEntryKind
import dev.yorozuya.app.core.quickentry.QuickEntryRepository
import dev.yorozuya.app.core.quickentry.QuickEntrySourceRef
import dev.yorozuya.app.core.quickentry.QuickEntrySourceType
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.theme.LocalYorozuyaSpacing
import dev.yorozuya.app.core.theme.YorozuyaTheme
import dev.yorozuya.app.ui.omnibook.MonthlyLedgerCard
import dev.yorozuya.app.ui.omnibook.OmnibookEntryDetailPane
import dev.yorozuya.app.ui.omnibook.OmnibookFeedBuilder
import dev.yorozuya.app.ui.omnibook.OmnibookFeedItem
import dev.yorozuya.app.ui.omnibook.OmnibookFilter
import dev.yorozuya.app.ui.omnibook.OmnibookQuickCaptureBar
import dev.yorozuya.app.ui.omnibook.OmnibookQuickEntryRow
import dev.yorozuya.app.ui.omnibook.QuickCapturePreviewDialog
import dev.yorozuya.app.ui.omnibook.QuickVoiceCaptureHelper
import java.io.File
import java.time.YearMonth
import dev.yorozuya.app.core.util.RecordSummaryExtractor
import dev.yorozuya.app.core.util.TimeUtil
import dev.yorozuya.app.core.util.UuidV7
import dev.yorozuya.app.core.update.AppUpdater
import dev.yorozuya.app.core.work.PendingAnalysisScheduler
import dev.yorozuya.app.tools.audio.AudioPlaybackBar
import dev.yorozuya.app.tools.audio.AudioRecordingService
import dev.yorozuya.app.tools.audio.AudioToolScreen
import dev.yorozuya.app.tools.audio.RecordingPhase
import dev.yorozuya.app.tools.lens.LensOcrEngineType
import dev.yorozuya.app.tools.lens.ScreenLensHubScreen
import dev.yorozuya.app.tools.lens.ScreenLensRuntime
import dev.yorozuya.app.tools.pocket.PocketToolAiAssistEngine
import dev.yorozuya.app.tools.pocket.PocketToolIds
import dev.yorozuya.app.tools.pocket.PocketToolRegistry
import dev.yorozuya.app.tools.pocket.PocketToolsConfig
import dev.yorozuya.app.tools.pocket.PocketToolsHubScreen
import dev.yorozuya.app.tools.pocket.ToolAssistModelMode
import dev.yorozuya.app.tools.pocket.pocketToolIcon
import dev.yorozuya.app.tools.vision.VisionToolScreen
import dev.yorozuya.app.ui.adaptive.FoldableLayoutMode
import dev.yorozuya.app.ui.adaptive.layoutModeForWidth
import dev.yorozuya.app.ui.adaptive.rememberEffectiveTopSafeInset
import dev.yorozuya.app.ui.adaptive.rememberFoldablePosture
import dev.yorozuya.app.ui.components.YorozuyaCheckbox
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaGhostIconButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaKeepAliveTabHost
import dev.yorozuya.app.ui.components.YorozuyaLabeledField
import dev.yorozuya.app.ui.components.YorozuyaMotion
import dev.yorozuya.app.ui.components.YorozuyaPillTabs
import dev.yorozuya.app.ui.components.YorozuyaSearchField
import dev.yorozuya.app.ui.components.yorozuyaClickable
import dev.yorozuya.app.ui.components.yorozuyaPressScale
import dev.yorozuya.app.ui.detail.RecordDetailPane
import dev.yorozuya.app.ui.settings.SettingsScreen
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

enum class ActiveSection(val label: String) {
    RECORDS("记录"),
    VISION("拍照"),
    AUDIO("录音"),
    TOOLS("工具"),
    SETTINGS("设置"),
}

@Composable
fun YorozuyaApp(
    container: AppContainer,
    incomingSharedImages: List<Uri> = emptyList(),
    onConsumeSharedImages: () -> Unit = {},
    incomingSharedAudio: Uri? = null,
    onConsumeSharedAudio: () -> Unit = {},
    openScreenLensRequest: Boolean = false,
    onConsumeOpenScreenLens: () -> Unit = {},
    openAudioToolRequest: Boolean = false,
    onConsumeOpenAudioTool: () -> Unit = {},
) {
    val context = LocalContext.current
    val prefs by container.userPreferences.preferencesFlow.collectAsState(initial = UserPreferences())
    val records by container.repository.observeRecords().collectAsState(initial = emptyList())
    val quickEntries by container.quickEntryRepository.observeActiveEntries().collectAsState(initial = emptyList())
    val trashRecords by container.repository.observeTrashRecords().collectAsState(initial = emptyList())
    val providers by container.repository.observeProviders().collectAsState(initial = emptyList())
    val presets by container.repository.observePromptPresets().collectAsState(initial = container.repository.getBuiltinPresets())
    val requestLogs by container.repository.observeRequestLogs().collectAsState(initial = emptyList())
    // 仅订阅录音阶段与悬浮球显隐布尔值，彻底阻断录音期间 250ms 音量跳动引发的全 App 根树高频重组
    val recPhase by remember {
        AudioRecordingService.state.map { it.phase }.distinctUntilChanged()
    }.collectAsState(initial = RecordingPhase.IDLE)
    val lensFloatingVisible by remember {
        ScreenLensRuntime.state.map { it.floatingVisible }.distinctUntilChanged()
    }.collectAsState(initial = false)
    val ocrEngineType by remember {
        container.screenLensPreferences.configFlow.map { it.ocrEngineType }.distinctUntilChanged()
    }.collectAsState(initial = LensOcrEngineType.PADDLE_PP_OCR_V5)
    val ocrModelState by container.ocrModelManager.state.collectAsState()
    LaunchedEffect(container.ocrModelManager) {
        container.ocrModelManager.refreshState()
    }
    val pocketConfig by container.pocketToolConfigStore.configFlow.collectAsState(initial = PocketToolsConfig())
    val posture = rememberFoldablePosture()
    val scope = rememberCoroutineScope()

    val activeSectionState = rememberSaveable { mutableStateOf(ActiveSection.RECORDS) }
    val sectionBackStack = remember { mutableStateListOf<ActiveSection>() }
    var showScreenLensHub by rememberSaveable { mutableStateOf(false) }
    var pendingVisionPresetId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingPocketToolId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingAskDraft by remember { mutableStateOf<String?>(null) }
    var pendingAskContexts by remember { mutableStateOf<Set<LocalContextKind>>(emptySet()) }
    var toolsTabResetSignal by remember { mutableStateOf(0) }
    var selectedRecordId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedQuickEntryId by rememberSaveable { mutableStateOf<String?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var omnibookFilter by rememberSaveable { mutableStateOf(OmnibookFilter.ALL) }
    var sidebarExpanded by rememberSaveable { mutableStateOf(true) }

    // 轻量月度账本状态
    var ledgerYearMonth by remember { mutableStateOf(YearMonth.now()) }
    var ledgerCurrency by rememberSaveable { mutableStateOf("JPY") }
    var ledgerCategoryFilter by rememberSaveable { mutableStateOf<String?>(null) }

    // 一句话 AI 速记状态
    var quickInputText by rememberSaveable { mutableStateOf("") }
    var quickAttachedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var isVoiceQuickCapturing by remember { mutableStateOf(false) }
    var isParsingQuickEntry by remember { mutableStateOf(false) }
    var showQuickPreviewDialog by remember { mutableStateOf(false) }
    var quickPreviewRawInput by remember { mutableStateOf("") }
    var quickPreviewDrafts by remember { mutableStateOf<List<QuickEntryDraftCard>>(emptyList()) }
    var quickPreviewUsedAi by remember { mutableStateOf(false) }
    var quickPreviewNotice by remember { mutableStateOf<String?>(null) }
    var quickPreviewSourceRef by remember { mutableStateOf(QuickEntrySourceRef(QuickEntrySourceType.QUICK)) }

    val quickVoiceHelper = remember(container.speechModelManager) {
        QuickVoiceCaptureHelper(
            speechModelManager = container.speechModelManager,
            activeAsrModelIdProvider = { prefs.activeAsrModelId },
        )
    }
    DisposableEffect(quickVoiceHelper) {
        onDispose { quickVoiceHelper.stop() }
    }

    val quickImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            quickAttachedUris = (quickAttachedUris + uris).distinct().take(4)
        }
    }

    val quickVoicePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            isVoiceQuickCapturing = true
            quickVoiceHelper.start(
                scope = scope,
                onTranscriptUpdate = { text -> quickInputText = text },
                onError = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() },
                onStopped = { isVoiceQuickCapturing = false },
            )
        } else {
            Toast.makeText(context, "需要麦克风权限", Toast.LENGTH_SHORT).show()
        }
    }

    val toggleQuickVoice: () -> Unit = {
        if (isVoiceQuickCapturing) {
            quickVoiceHelper.stop()
            isVoiceQuickCapturing = false
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                isVoiceQuickCapturing = true
                quickVoiceHelper.start(
                    scope = scope,
                    onTranscriptUpdate = { text -> quickInputText = text },
                    onError = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() },
                    onStopped = { isVoiceQuickCapturing = false },
                )
            } else {
                quickVoicePermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val launchQuickParse: (String, List<Uri>, QuickEntrySourceRef) -> Unit = { rawText, uris, sourceRef ->
        val cleaned = rawText.trim()
        if (cleaned.isNotEmpty() || uris.isNotEmpty()) {
            if (isVoiceQuickCapturing) {
                quickVoiceHelper.stop()
                isVoiceQuickCapturing = false
            }
            quickPreviewRawInput = cleaned
            quickPreviewDrafts = emptyList()
            quickPreviewUsedAi = false
            quickPreviewNotice = null
            quickPreviewSourceRef = sourceRef
            showQuickPreviewDialog = true
            isParsingQuickEntry = true
            scope.launch {
                val attachments = if (uris.isNotEmpty()) {
                    runCatching {
                        val tempId = "quick_${UuidV7.generate()}"
                        val items = container.imagePreprocessor.importAndCompress(
                            recordId = tempId,
                            sourceUris = uris,
                            highResSmallText = true,
                        )
                        items.mapNotNull { item ->
                            val f = File(container.mediaRootDir, item.relativePath)
                            if (f.exists()) {
                                AiMediaAttachment(
                                    mimeType = item.mimeType,
                                    bytes = f.readBytes(),
                                    fileName = f.name,
                                )
                            } else {
                                null
                            }
                        }
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val result = container.quickEntryAiParser.parseInput(
                    rawText = cleaned,
                    attachments = attachments,
                )
                quickPreviewDrafts = result.cards
                quickPreviewUsedAi = result.usedAi
                quickPreviewNotice = result.rawNotice
                isParsingQuickEntry = false
            }
        }
    }

    val navigateToSection: (ActiveSection, Boolean) -> Unit = { target, clearRecordOnSameTab ->
        val cur = activeSectionState.value
        if (target == cur) {
            if (clearRecordOnSameTab && target == ActiveSection.RECORDS) {
                selectedRecordId = null
                selectedQuickEntryId = null
            }
            if (clearRecordOnSameTab && target == ActiveSection.TOOLS) {
                toolsTabResetSignal += 1
            }
        } else {
            if (target == ActiveSection.RECORDS) {
                sectionBackStack.clear()
            } else {
                sectionBackStack.removeAll { it == target }
                if (sectionBackStack.lastOrNull() != cur) {
                    sectionBackStack.add(cur)
                }
            }
            activeSectionState.value = target
        }
    }

    val openRecord: (String) -> Unit = { recordId ->
        selectedQuickEntryId = null
        selectedRecordId = recordId
        navigateToSection(ActiveSection.RECORDS, false)
    }

    val openQuickEntry: (String) -> Unit = { entryId ->
        selectedRecordId = null
        selectedQuickEntryId = entryId
        navigateToSection(ActiveSection.RECORDS, false)
    }

    val openAskWithOmnibook: (String) -> Unit = { draft ->
        pendingAskDraft = draft
        pendingAskContexts = setOf(LocalContextKind.OMNIBOOK)
        pendingPocketToolId = PocketToolIds.ASK_YOROZUYA
        navigateToSection(ActiveSection.TOOLS, false)
    }

    val isRecordingNow = recPhase == RecordingPhase.RECORDING || recPhase == RecordingPhase.PAUSED

    LaunchedEffect(Unit) {
        container.cloudSessionManager.syncNow(silent = true)
    }

    LaunchedEffect(openScreenLensRequest) {
        if (openScreenLensRequest) {
            showScreenLensHub = true
            onConsumeOpenScreenLens()
        }
    }

    LaunchedEffect(openAudioToolRequest) {
        if (openAudioToolRequest) {
            showScreenLensHub = false
            navigateToSection(ActiveSection.AUDIO, false)
            onConsumeOpenAudioTool()
        }
    }

    LaunchedEffect(incomingSharedImages) {
        if (incomingSharedImages.isNotEmpty()) {
            navigateToSection(ActiveSection.VISION, false)
        }
    }
    LaunchedEffect(incomingSharedAudio) {
        if (incomingSharedAudio != null) {
            navigateToSection(ActiveSection.AUDIO, false)
            onConsumeSharedAudio()
        }
    }

    // 启动时自动清理回收站中超过 30 天的过期记录与本地媒体文件
    LaunchedEffect(Unit) {
        runCatching { container.repository.purgeExpiredTrash(container.mediaRootDir, retentionDays = 30L) }
    }

    // 若上次进程异常退出导致记录停留在「录音中」，启动时自动恢复为待解读/错误状态
    LaunchedEffect(records.size, recPhase) {
        if (recPhase == RecordingPhase.IDLE) {
            records.filter { it.status == RecordStatus.RECORDING }.forEach { stale ->
                val targetStatus = if (stale.mediaItems.isNotEmpty()) RecordStatus.PENDING else RecordStatus.ERROR
                container.repository.updateRecordStatus(stale.id, targetStatus)
            }
        }
    }

    val feedItems = remember(quickEntries, records, searchQuery, omnibookFilter, ledgerCategoryFilter) {
        OmnibookFeedBuilder.buildFeed(
            quickEntries = quickEntries,
            records = records,
            filter = omnibookFilter,
            query = searchQuery,
            expenseCategoryFilter = ledgerCategoryFilter,
        )
    }

    val filteredRecords = remember(feedItems) {
        feedItems.filterIsInstance<OmnibookFeedItem.Capture>().map { it.record }
    }

    val monthlyLedgerSummary = remember(quickEntries, ledgerYearMonth, pocketConfig.jpyToCnyRate) {
        QuickEntryRepository.computeMonthlyLedger(
            entries = quickEntries,
            year = ledgerYearMonth.year,
            month = ledgerYearMonth.monthValue,
            jpyToCnyRate = pocketConfig.jpyToCnyRate,
        )
    }

    val selectedQuickEntry = remember(quickEntries, selectedQuickEntryId, feedItems, selectedRecordId) {
        when {
            selectedQuickEntryId != null -> quickEntries.firstOrNull { it.id == selectedQuickEntryId }
            selectedRecordId == null -> (feedItems.firstOrNull() as? OmnibookFeedItem.Quick)?.entry
            else -> null
        }
    }

    val selectedRecord = remember(filteredRecords, selectedRecordId, selectedQuickEntryId, feedItems) {
        when {
            selectedQuickEntryId != null -> null
            selectedRecordId != null -> filteredRecords.firstOrNull { it.id == selectedRecordId }
                ?: records.firstOrNull { it.id == selectedRecordId }
            else -> (feedItems.firstOrNull() as? OmnibookFeedItem.Capture)?.record
        }
    }

    YorozuyaTheme(
        darkTheme = prefs.darkTheme,
        uiDensity = prefs.density,
        fontScaleMultiplier = prefs.fontScale,
    ) {
        val animatedRootBg by animateColorAsState(
            targetValue = MaterialTheme.colorScheme.background,
            animationSpec = tween(220),
            label = "rootThemeBg",
        )
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = animatedRootBg,
        ) {
            val topSafeInset = rememberEffectiveTopSafeInset()
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topSafeInset)
                    .windowInsetsPadding(
                        WindowInsets.systemBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                    ),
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
                            openRecord(record.id)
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
                        localTranslateEngine = container.localTranslateEngine,
                        onSetLiveSubtitlesEnabled = {
                            scope.launch { container.userPreferences.setLiveSubtitlesEnabled(it) }
                        },
                        onSetLiveTranslateEnabled = {
                            scope.launch { container.userPreferences.setLiveTranslateEnabled(it) }
                        },
                        onSetLiveTranslateMode = { mode ->
                            scope.launch { container.userPreferences.setLiveTranslateMode(mode) }
                        },
                        onOpenSpeechModelsSettings = {
                            navigateToSection(ActiveSection.SETTINGS, false)
                        },
                        onFinishSaveOnly = { recordId ->
                            openRecord(recordId)
                        },
                        onFinishAnalyzeNow = { recordId, preset, provider ->
                            openRecord(recordId)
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
                        modelCatalog = container.providerModelCatalog,
                        appUpdateManager = container.appUpdateManager,
                        speechModelManager = container.speechModelManager,
                        localTranslateEngine = container.localTranslateEngine,
                        ocrEngineType = ocrEngineType,
                        ocrModelManager = container.ocrModelManager,
                        onSelectOcrEngine = { engine ->
                            scope.launch {
                                container.screenLensPreferences.update { it.copy(ocrEngineType = engine) }
                            }
                        },
                        cloudSessionManager = container.cloudSessionManager,
                        mapProviderConfigStore = container.mapProviderConfigStore,
                        placeRepository = container.placeRepository,
                        webSearchConfigStore = container.webSearchConfigStore,
                        webSearchRepository = container.webSearchRepository,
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
                        onSetLiveTranslateMode = { mode ->
                            scope.launch { container.userPreferences.setLiveTranslateMode(mode) }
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
                            onRerunWithSubtitlesOnly = { rec, preset, provider ->
                                container.analysisOrchestrator.analyzeRecord(
                                    recordId = rec.id,
                                    preset = preset,
                                    providerOverride = provider,
                                    skipUnreadyAudioChunks = true,
                                ).map { Unit }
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
                            onArchiveToVault = { rec ->
                                container.documentVaultStore.archiveFromCaptureRecord(
                                    record = rec,
                                    mediaRootDir = container.mediaRootDir,
                                ).map { Unit }
                            },
                            onConvertToOmnibook = { rec ->
                                val summaryBody = rec.analyses.firstOrNull()?.markdown.orEmpty().take(600)
                                val marksText = rec.marks.mapNotNull { m ->
                                    m.label?.takeIf { it.isNotBlank() }
                                }.joinToString("\n")
                                val payload = buildString {
                                    appendLine(rec.title)
                                    if (marksText.isNotBlank()) appendLine(marksText)
                                    if (summaryBody.isNotBlank()) appendLine(summaryBody)
                                }.trim()
                                val srcType = if (rec.toolType == RecordToolType.AUDIO) {
                                    QuickEntrySourceType.AUDIO
                                } else {
                                    QuickEntrySourceType.VISION
                                }
                                launchQuickParse(
                                    payload,
                                    emptyList(),
                                    QuickEntrySourceRef(sourceType = srcType, recordId = rec.id),
                                )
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

                val quickEntryDetailContent: @Composable (QuickEntry, (@Composable () -> Unit)?) -> Unit =
                    { entry, leadingAction ->
                        OmnibookEntryDetailPane(
                            entry = entry,
                            jpyToCnyRate = pocketConfig.jpyToCnyRate,
                            placeRepository = container.placeRepository,
                            leadingHeaderAction = leadingAction,
                            onToggleTodo = { id ->
                                scope.launch { container.quickEntryRepository.toggleTodoCompleted(id) }
                            },
                            onToggleChecklistItem = { entryId, itemId ->
                                scope.launch { container.quickEntryRepository.toggleChecklistItem(entryId, itemId) }
                            },
                            onSaveUpdatedEntry = { updated ->
                                scope.launch { container.quickEntryRepository.saveEntry(updated) }
                            },
                            onAttachPlace = { entryId, place ->
                                scope.launch { container.quickEntryRepository.attachPlace(entryId, place) }
                            },
                            onDeleteEntry = { entryId ->
                                scope.launch {
                                    container.quickEntryRepository.softDelete(entryId)
                                    if (selectedQuickEntryId == entryId) selectedQuickEntryId = null
                                }
                            },
                            onAskWithOmnibook = openAskWithOmnibook,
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
                    navigateToSection(ActiveSection.VISION, false)
                }
                val quickJumpAudio: () -> Unit = {
                    navigateToSection(ActiveSection.AUDIO, false)
                }
                val openScreenLens: () -> Unit = {
                    showScreenLensHub = true
                }
                val openToolsTab: () -> Unit = {
                    navigateToSection(ActiveSection.TOOLS, false)
                }
                val openPocketTool: (String) -> Unit = { toolId ->
                    when (toolId) {
                        PocketToolIds.QUICK_AUDIO -> quickJumpAudio()
                        PocketToolIds.QUICK_DOC -> quickJumpVisionPreset("公文")
                        PocketToolIds.QUICK_MED -> quickJumpVisionPreset("医嘱")
                        PocketToolIds.QUICK_RENT -> quickJumpVisionPreset("租房")
                        else -> {
                            pendingPocketToolId = toolId
                            navigateToSection(ActiveSection.TOOLS, false)
                        }
                    }
                }

                val streamPocketAi: suspend (
                    String,
                    String,
                    List<AiMediaAttachment>,
                    (String) -> Unit,
                ) -> Result<String> = { sysPrompt, userPrompt, attachments, onDelta ->
                    val profile = providers.firstOrNull { it.isDefault } ?: providers.firstOrNull()
                    if (profile == null) {
                        Result.failure(IllegalStateException("请先在「设置 → 接口与重命名」配置一个 AI 接口"))
                    } else {
                        val apiKey = container.repository.getProviderApiKey(profile).orEmpty()
                        if (apiKey.isBlank()) {
                            Result.failure(IllegalStateException("当前接口未配置 API Key"))
                        } else {
                            val sb = StringBuilder()
                            var errText: String? = null
                            runCatching {
                                container.aiClient.streamAnalyze(
                                    request = AiRequest(
                                        profile = profile,
                                        systemPrompt = sysPrompt,
                                        userPrompt = userPrompt,
                                        attachments = attachments,
                                    ),
                                    apiKey = apiKey,
                                ).collect { ev ->
                                    when (ev) {
                                        is AiStreamEvent.Delta -> {
                                            sb.append(ev.text)
                                            onDelta(sb.toString())
                                        }
                                        is AiStreamEvent.Error -> errText = ev.message
                                        is AiStreamEvent.Completed -> Unit
                                    }
                                }
                            }.onFailure { errText = it.message ?: "AI 请求异常" }
                            val text = sb.toString().trim()
                            if (text.isBlank()) {
                                Result.failure(IllegalStateException(errText ?: "AI 未返回内容"))
                            } else {
                                Result.success(text)
                            }
                        }
                    }
                }

                val askPocketAiSimple: suspend (String, String, List<AiMediaAttachment>) -> Result<String> =
                    { sys, user, atts -> streamPocketAi(sys, user, atts) {} }

                val askToolAssistAi: suspend (String, String, List<AiMediaAttachment>) -> Result<String> =
                    { sysPrompt, userPrompt, attachments ->
                        val cfg = container.pocketToolConfigStore.currentConfig()
                        val assistMode = PocketToolAiAssistEngine.resolveAssistMode(cfg)
                        val resolvedPair: Result<Pair<ProviderProfile, String>> = when (assistMode) {
                            ToolAssistModelMode.ON_DEVICE_LOCAL -> {
                                val baseUrl = cfg.toolAssistLocalBaseUrl.trim()
                                val localModel = cfg.toolAssistLocalModel.trim()
                                when {
                                    baseUrl.isBlank() -> Result.failure(IllegalStateException("请先在模型设置中填写端侧/本地服务地址"))
                                    localModel.isBlank() -> Result.failure(IllegalStateException("请先在模型设置中填写本地模型名称"))
                                    else -> {
                                        val now = TimeUtil.nowIsoUtc()
                                        Result.success(
                                            ProviderProfile(
                                                id = "tool_assist_local",
                                                name = "端侧本地模型",
                                                protocol = ProviderProtocol.OPENAI_COMPATIBLE,
                                                baseUrl = baseUrl,
                                                defaultModel = localModel,
                                                secretRef = "",
                                                capabilities = ProviderCapabilities(
                                                    vision = cfg.toolAssistLocalVision,
                                                    audio = false,
                                                    streaming = true,
                                                    stt = false,
                                                ),
                                                createdAt = now,
                                                updatedAt = now,
                                            ) to "",
                                        )
                                    }
                                }
                            }

                            ToolAssistModelMode.SAVED_PROVIDER -> {
                                val profile = providers.firstOrNull { it.id == cfg.toolAssistProviderId && cfg.toolAssistProviderId.isNotBlank() }
                                    ?: providers.firstOrNull { it.isDefault }
                                    ?: providers.firstOrNull()
                                if (profile == null) {
                                    Result.failure(IllegalStateException("请先在「切换端侧/模型」配置端侧模型，或在设置中配置接口"))
                                } else {
                                    val key = container.repository.getProviderApiKey(profile).orEmpty()
                                    val allowEmptyKey = PocketToolAiAssistEngine.isLocalEndpoint(profile.baseUrl)
                                    if (key.isBlank() && !allowEmptyKey) {
                                        Result.failure(IllegalStateException("接口「${profile.name}」未配置 API Key"))
                                    } else {
                                        Result.success(profile to key)
                                    }
                                }
                            }
                        }

                        resolvedPair.fold(
                            onFailure = { Result.failure(it) },
                            onSuccess = { (profile, apiKey) ->
                                val modelOverride = if (assistMode == ToolAssistModelMode.SAVED_PROVIDER) {
                                    cfg.toolAssistModelOverride.trim().takeIf { it.isNotEmpty() }
                                } else {
                                    null
                                }
                                val sb = StringBuilder()
                                var errText: String? = null
                                runCatching {
                                    container.aiClient.streamAnalyze(
                                        request = AiRequest(
                                            profile = profile,
                                            systemPrompt = sysPrompt,
                                            userPrompt = userPrompt,
                                            attachments = attachments,
                                            modelOverride = modelOverride,
                                        ),
                                        apiKey = apiKey,
                                    ).collect { ev ->
                                        when (ev) {
                                            is AiStreamEvent.Delta -> sb.append(ev.text)
                                            is AiStreamEvent.Error -> errText = ev.message
                                            is AiStreamEvent.Completed -> Unit
                                        }
                                    }
                                }.onFailure { errText = it.message ?: "工具 AI 请求异常" }
                                val text = sb.toString().trim()
                                if (text.isBlank()) {
                                    Result.failure(IllegalStateException(errText ?: "AI 未返回内容"))
                                } else {
                                    Result.success(text)
                                }
                            },
                        )
                    }

                val extractLocalOcrForUri: suspend (android.net.Uri) -> Result<String> = { uri ->
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            if (dev.yorozuya.app.tools.pocket.isPdfUri(context, uri)) {
                                val pages = dev.yorozuya.app.tools.pocket.renderPdfPagesToBitmaps(context, uri, maxPages = 3)
                                check(pages.isNotEmpty()) { "无法读取所选 PDF 文件" }
                                try {
                                    pages.mapNotNull { bmp ->
                                        container.localOcrEngine.recognize(
                                            bitmap = bmp,
                                            engineType = ocrEngineType,
                                        ).getOrThrow().fullText.trim().takeIf { it.isNotEmpty() }
                                    }.joinToString("\n\n")
                                } finally {
                                    pages.forEach { if (!it.isRecycled) it.recycle() }
                                }
                            } else {
                                val bmp = context.contentResolver.openInputStream(uri)?.use { stream ->
                                    android.graphics.BitmapFactory.decodeStream(stream)
                                } ?: error("无法读取所选图片")
                                try {
                                    container.localOcrEngine.recognize(
                                        bitmap = bmp,
                                        engineType = ocrEngineType,
                                    ).getOrThrow().fullText
                                } finally {
                                    if (!bmp.isRecycled) bmp.recycle()
                                }
                            }
                        }
                    }
                }

                val probeLocalAssistModels: suspend (String) -> Result<List<String>> = { baseUrl ->
                    val now = TimeUtil.nowIsoUtc()
                    val probeProfile = ProviderProfile(
                        id = "tool_assist_local_probe",
                        name = "端侧本地模型探测",
                        protocol = ProviderProtocol.OPENAI_COMPATIBLE,
                        baseUrl = baseUrl.trim(),
                        defaultModel = "local",
                        secretRef = "",
                        capabilities = ProviderCapabilities(vision = false, audio = false, streaming = true),
                        createdAt = now,
                        updatedAt = now,
                    )
                    container.aiClient.fetchModels(probeProfile, apiKey = "")
                }

                val streamFxAdvisorAi: suspend (
                    String,
                    String,
                    String,
                    String,
                    List<dev.yorozuya.app.core.model.FollowUpMessage>,
                    (String) -> Unit,
                ) -> Result<String> = { providerIdOverride, modelOverride, sysPrompt, userPrompt, history, onDelta ->
                    val profile = providers.firstOrNull { it.id == providerIdOverride && providerIdOverride.isNotBlank() }
                        ?: providers.firstOrNull { it.isDefault }
                        ?: providers.firstOrNull()
                    if (profile == null) {
                        Result.failure(IllegalStateException("请先在「设置 → 接口与重命名」配置一个 AI 接口"))
                    } else {
                        val apiKey = container.repository.getProviderApiKey(profile).orEmpty()
                        if (apiKey.isBlank()) {
                            Result.failure(IllegalStateException("接口「${profile.name}」未配置 API Key"))
                        } else {
                            val sb = StringBuilder()
                            var errText: String? = null
                            runCatching {
                                container.aiClient.streamAnalyze(
                                    request = AiRequest(
                                        profile = profile,
                                        systemPrompt = sysPrompt,
                                        userPrompt = userPrompt,
                                        history = history,
                                        modelOverride = modelOverride.trim().takeIf { it.isNotEmpty() },
                                    ),
                                    apiKey = apiKey,
                                ).collect { ev ->
                                    when (ev) {
                                        is AiStreamEvent.Delta -> {
                                            sb.append(ev.text)
                                            onDelta(sb.toString())
                                        }
                                        is AiStreamEvent.Error -> errText = ev.message
                                        is AiStreamEvent.Completed -> Unit
                                    }
                                }
                            }.onFailure { errText = it.message ?: "AI 请求异常" }
                            val text = sb.toString().trim()
                            if (text.isBlank()) {
                                Result.failure(IllegalStateException(errText ?: "AI 未返回内容"))
                            } else {
                                Result.success(text)
                            }
                        }
                    }
                }

                val savePocketRecord: suspend (String, String) -> Result<String> = { title, markdown ->
                    runCatching {
                        val now = TimeUtil.nowIsoUtc()
                        val recId = UuidV7.generate()
                        val rec = CaptureRecord(
                            id = recId,
                            toolType = RecordToolType.VISION,
                            title = title.ifBlank { "便携工具记录" },
                            status = RecordStatus.READY,
                            tags = listOf("便携小工具"),
                            analyses = listOf(
                                AnalysisResult(
                                    id = UuidV7.generate(),
                                    providerProfileId = providers.firstOrNull { it.isDefault }?.id
                                        ?: providers.firstOrNull()?.id
                                        ?: "local_pocket",
                                    model = "pocket-tool",
                                    promptSnapshot = title,
                                    status = AnalysisStatus.COMPLETED,
                                    markdown = markdown,
                                    createdAt = now,
                                    updatedAt = now,
                                ),
                            ),
                            createdAt = now,
                            updatedAt = now,
                        )
                        container.repository.saveRecord(rec)
                        recId
                    }
                }

                val toolsContent: @Composable () -> Unit = {
                    PocketToolsHubScreen(
                        config = pocketConfig,
                        configStore = container.pocketToolConfigStore,
                        documentVaultStore = container.documentVaultStore,
                        fxRateRepository = container.fxRateRepository,
                        providers = providers,
                        modelCatalog = container.providerModelCatalog,
                        askYorozuyaEngine = container.askYorozuyaEngine,
                        placeRepository = container.placeRepository,
                        liveSubtitleTranslator = container.liveSubtitleTranslator,
                        speechModelManager = container.speechModelManager,
                        activeAsrModelId = prefs.activeAsrModelId,
                        isTabletop = posture.isTabletop,
                        initialAskDraft = pendingAskDraft,
                        initialAskContexts = pendingAskContexts,
                        onSaveF2fTurnToOmnibook = { turn ->
                            scope.launch {
                                val now = TimeUtil.nowIsoUtc()
                                container.quickEntryRepository.saveEntry(
                                    QuickEntry(
                                        id = UuidV7.generate(),
                                        kind = QuickEntryKind.NOTE,
                                        domain = "同传",
                                        title = turn.displayTranslation.ifBlank { turn.sourceText }.take(48),
                                        body = "${turn.sourceText}\n${turn.displayTranslation}".trim(),
                                        attributes = mapOf(
                                            "方向" to if (turn.sourceLang == "zh") "中→日" else "日→中",
                                            "语气" to turn.tone.label,
                                        ),
                                        sourceRef = QuickEntrySourceRef(sourceType = QuickEntrySourceType.F2F),
                                        createdAt = now,
                                        updatedAt = now,
                                    ),
                                )
                            }
                        },
                        imagePreprocessor = container.imagePreprocessor,
                        hasAiProvider = providers.isNotEmpty(),
                        screenLensActive = lensFloatingVisible,
                        initialToolId = pendingPocketToolId,
                        resetToolSignal = toolsTabResetSignal,
                        onConsumeInitialTool = { pendingPocketToolId = null },
                        onOpenScreenLens = openScreenLens,
                        onQuickJumpAudio = quickJumpAudio,
                        onQuickJumpVision = quickJumpVisionPreset,
                        onStreamAi = streamPocketAi,
                        onStreamFxAdvisor = streamFxAdvisorAi,
                        onAskAiSimple = askPocketAiSimple,
                        onAskToolAssistAi = askToolAssistAi,
                        onAskAiWithOverride = { providerIdOverride, modelOverride, scene, sysPrompt, userPrompt, attachments ->
                            val profile = providers.firstOrNull { it.id == providerIdOverride && providerIdOverride.isNotBlank() }
                                ?: providers.firstOrNull { it.isDefault }
                                ?: providers.firstOrNull()
                            if (profile == null) {
                                Result.failure(IllegalStateException("请先在「设置 → 接口与重命名」配置一个 AI 接口"))
                            } else {
                                val apiKey = container.repository.getProviderApiKey(profile).orEmpty()
                                if (apiKey.isBlank()) {
                                    Result.failure(IllegalStateException("接口「${profile.name}」未配置 API Key"))
                                } else {
                                    val sb = StringBuilder()
                                    var errText: String? = null
                                    runCatching {
                                        container.aiClient.streamAnalyze(
                                            request = AiRequest(
                                                profile = profile,
                                                systemPrompt = sysPrompt,
                                                userPrompt = userPrompt,
                                                attachments = attachments,
                                                modelOverride = modelOverride.trim().takeIf { it.isNotEmpty() },
                                                scene = scene,
                                            ),
                                            apiKey = apiKey,
                                        ).collect { ev ->
                                            when (ev) {
                                                is AiStreamEvent.Delta -> sb.append(ev.text)
                                                is AiStreamEvent.Error -> errText = ev.message
                                                is AiStreamEvent.Completed -> Unit
                                            }
                                        }
                                    }.onFailure { errText = it.message ?: "AI 请求异常" }
                                    val text = sb.toString().trim()
                                    if (text.isBlank()) {
                                        Result.failure(IllegalStateException(errText ?: "AI 未返回内容"))
                                    } else {
                                        Result.success(text)
                                    }
                                }
                            }
                        },
                        onExtractLocalOcr = extractLocalOcrForUri,
                        ocrEngineType = ocrEngineType,
                        ocrModelState = ocrModelState,
                        onSelectOcrEngine = { engine ->
                            scope.launch {
                                container.screenLensPreferences.update { it.copy(ocrEngineType = engine) }
                            }
                        },
                        onDownloadPaddleOcr = {
                            container.ocrModelManager.download {
                                Toast.makeText(context, "PP-OCRv5 高精度识字包已就绪", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onCancelPaddleOcrDownload = {
                            container.ocrModelManager.cancelDownload()
                        },
                        onTestLocalAssistEndpoint = probeLocalAssistModels,
                        onSaveToRecords = savePocketRecord,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // 全局返回优先级（内层组件优先拦截；通过独立子 Composable 读取 activeSectionState，避免顶层重组）
                GlobalSectionBackHandler(
                    layoutMode = layoutMode,
                    showScreenLensHub = showScreenLensHub,
                    activeSectionProvider = { activeSectionState.value },
                    hasSelectedDetail = selectedRecordId != null || selectedQuickEntryId != null,
                    searchQuery = searchQuery,
                    onClearSelectedDetail = {
                        selectedRecordId = null
                        selectedQuickEntryId = null
                    },
                    onClearSearch = { searchQuery = "" },
                    onPopSection = {
                        val previous = sectionBackStack.removeLastOrNull() ?: ActiveSection.RECORDS
                        activeSectionState.value = previous
                    },
                )

                val quickCaptureBarSlot: @Composable () -> Unit = {
                    OmnibookQuickCaptureBar(
                        value = quickInputText,
                        onValueChange = { quickInputText = it },
                        isListeningVoice = isVoiceQuickCapturing,
                        attachedImageCount = quickAttachedUris.size,
                        isParsing = isParsingQuickEntry,
                        onToggleVoice = toggleQuickVoice,
                        onPickImage = { quickImagePicker.launch("image/*") },
                        onClearAttachments = { quickAttachedUris = emptyList() },
                        onSubmit = {
                            val text = quickInputText
                            val uris = quickAttachedUris
                            launchQuickParse(
                                text,
                                uris,
                                QuickEntrySourceRef(sourceType = QuickEntrySourceType.QUICK),
                            )
                        },
                    )
                }

                val ledgerCardSlot: (@Composable () -> Unit)? = if (omnibookFilter == OmnibookFilter.EXPENSE) {
                    {
                        MonthlyLedgerCard(
                            summary = monthlyLedgerSummary,
                            primaryCurrency = ledgerCurrency,
                            selectedCategory = ledgerCategoryFilter,
                            onToggleCurrency = {
                                ledgerCurrency = if (ledgerCurrency == "JPY") "CNY" else "JPY"
                            },
                            onShiftMonth = { delta ->
                                ledgerYearMonth = ledgerYearMonth.plusMonths(delta.toLong())
                            },
                            onSelectCategory = { cat -> ledgerCategoryFilter = cat },
                        )
                    }
                } else {
                    null
                }

                val toggleQuickTodo: (String) -> Unit = { id ->
                    scope.launch { container.quickEntryRepository.toggleTodoCompleted(id) }
                }

                when (layoutMode) {
                    FoldableLayoutMode.COMPACT -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Box(modifier = Modifier.weight(1f)) {
                                CompactShellBody(
                                    activeSectionProvider = { activeSectionState.value },
                                    selectedRecord = if (selectedRecordId != null) selectedRecord else null,
                                    selectedQuickEntry = if (selectedQuickEntryId != null) selectedQuickEntry else null,
                                    feedItems = feedItems,
                                    allQuickEntries = quickEntries,
                                    records = filteredRecords,
                                    allRecords = records,
                                    searchQuery = searchQuery,
                                    omnibookFilter = omnibookFilter,
                                    jpyToCnyRate = pocketConfig.jpyToCnyRate,
                                    providerCount = providers.size,
                                    onSearchChange = { searchQuery = it },
                                    onFilterChange = {
                                        omnibookFilter = it
                                        if (it != OmnibookFilter.EXPENSE) ledgerCategoryFilter = null
                                    },
                                    onSelectRecord = { openRecord(it.id) },
                                    onSelectQuickEntry = { openQuickEntry(it.id) },
                                    onToggleQuickTodo = toggleQuickTodo,
                                    onBatchDeleteRecords = batchDeleteRecords,
                                    onAutoRenameRecord = autoRenameRecord,
                                    onManualRenameRecord = manualRenameRecord,
                                    onQuickJumpVision = quickJumpVisionPreset,
                                    onQuickJumpAudio = quickJumpAudio,
                                    onOpenScreenLens = openScreenLens,
                                    screenLensActive = lensFloatingVisible,
                                    pocketConfig = pocketConfig,
                                    onOpenPocketTool = openPocketTool,
                                    onOpenToolsTab = openToolsTab,
                                    onCloseDetail = {
                                        selectedRecordId = null
                                        selectedQuickEntryId = null
                                    },
                                    ledgerCardSlot = ledgerCardSlot,
                                    quickCaptureBarSlot = quickCaptureBarSlot,
                                    visionContent = visionContent,
                                    audioContent = audioContent,
                                    toolsContent = toolsContent,
                                    settingsContent = settingsContent,
                                    detailContent = { rec -> detailContent(rec, false, null) },
                                    quickEntryDetailContent = { qe -> quickEntryDetailContent(qe, null) },
                                )
                            }
                            HorizontalDivider(color = extColors.hairline)
                            YorozuyaBottomNavBar(
                                activeSectionProvider = { activeSectionState.value },
                                isRecordingNow = isRecordingNow,
                                onSelect = {
                                    if (it != ActiveSection.RECORDS) {
                                        selectedRecordId = null
                                        selectedQuickEntryId = null
                                    }
                                    navigateToSection(it, true)
                                },
                            )
                        }
                    }

                    FoldableLayoutMode.MEDIUM -> {
                        val expandSidebarButton: (@Composable () -> Unit)? = if (!sidebarExpanded) {
                            {
                                SidebarExpandButton(
                                    count = feedItems.size,
                                    onClick = { sidebarExpanded = true },
                                )
                            }
                        } else {
                            null
                        }
                        Column(modifier = Modifier.fillMaxSize()) {
                            YorozuyaKeepAliveTabHost(
                                activeTabProvider = { activeSectionState.value },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            ) { section ->
                                when (section) {
                                    ActiveSection.RECORDS -> {
                                        dev.yorozuya.app.ui.components.YorozuyaResizableSplitPane(
                                            paneKey = "records",
                                            defaultWidthDp = 268.dp,
                                            minWidthDp = 204.dp,
                                            maxWidthDp = 380.dp,
                                            maxWidthFraction = 0.48f,
                                            collapseThresholdDp = 148.dp,
                                            collapsedWidthDp = 0.dp,
                                            collapseLabel = "松手收起记录列表",
                                            externalCollapsed = !sidebarExpanded,
                                            onExternalCollapsedChange = { collapsed -> sidebarExpanded = !collapsed },
                                            leftContent = { onCollapse ->
                                                RecordListPane(
                                                    feedItems = feedItems,
                                                    allQuickEntries = quickEntries,
                                                    records = filteredRecords,
                                                    allRecords = records,
                                                    selectedRecordId = selectedRecord?.id,
                                                    selectedQuickEntryId = selectedQuickEntry?.id,
                                                    searchQuery = searchQuery,
                                                    omnibookFilter = omnibookFilter,
                                                    jpyToCnyRate = pocketConfig.jpyToCnyRate,
                                                    providerCount = providers.size,
                                                    onSearchChange = { searchQuery = it },
                                                    onFilterChange = {
                                                        omnibookFilter = it
                                                        if (it != OmnibookFilter.EXPENSE) ledgerCategoryFilter = null
                                                    },
                                                    onSelectRecord = { openRecord(it.id) },
                                                    onSelectQuickEntry = { openQuickEntry(it.id) },
                                                    onToggleQuickTodo = toggleQuickTodo,
                                                    onBatchDeleteRecords = batchDeleteRecords,
                                                    onAutoRenameRecord = autoRenameRecord,
                                                    onManualRenameRecord = manualRenameRecord,
                                                    onQuickJumpVision = quickJumpVisionPreset,
                                                    onQuickJumpAudio = quickJumpAudio,
                                                    onOpenScreenLens = openScreenLens,
                                                    screenLensActive = lensFloatingVisible,
                                                    pocketConfig = pocketConfig,
                                                    onOpenPocketTool = openPocketTool,
                                                    onOpenToolsTab = openToolsTab,
                                                    onCollapseSidebar = onCollapse,
                                                    ledgerCardSlot = ledgerCardSlot,
                                                    quickCaptureBarSlot = quickCaptureBarSlot,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            },
                                            rightContent = { _, _ ->
                                                RecordDetailOrWelcome(
                                                    selectedRecord = selectedRecord,
                                                    selectedQuickEntry = selectedQuickEntry,
                                                    isTabletop = posture.isTabletop,
                                                    expandSidebarButton = expandSidebarButton,
                                                    detailContent = { rec -> detailContent(rec, false, expandSidebarButton) },
                                                    quickEntryDetailContent = { qe -> quickEntryDetailContent(qe, expandSidebarButton) },
                                                    onOpenVision = { navigateToSection(ActiveSection.VISION, false) },
                                                    onOpenAudio = { navigateToSection(ActiveSection.AUDIO, false) },
                                                )
                                            },
                                        )
                                    }
                                    ActiveSection.VISION -> visionContent()
                                    ActiveSection.AUDIO -> audioContent()
                                    ActiveSection.TOOLS -> toolsContent()
                                    ActiveSection.SETTINGS -> settingsContent()
                                }
                            }
                            HorizontalDivider(color = extColors.hairline)
                            YorozuyaBottomNavBar(
                                activeSectionProvider = { activeSectionState.value },
                                isRecordingNow = isRecordingNow,
                                onSelect = { navigateToSection(it, true) },
                            )
                        }
                    }

                    FoldableLayoutMode.EXPANDED -> {
                        Row(modifier = Modifier.fillMaxSize()) {
                            YorozuyaSideNavRail(
                                activeSectionProvider = { activeSectionState.value },
                                isRecordingNow = isRecordingNow,
                                sidebarExpanded = sidebarExpanded,
                                onToggleSidebar = { sidebarExpanded = !sidebarExpanded },
                                onSelect = { navigateToSection(it, true) },
                            )
                            VerticalDivider(color = extColors.hairline)

                            YorozuyaKeepAliveTabHost(
                                activeTabProvider = { activeSectionState.value },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            ) { section ->
                                when (section) {
                                    ActiveSection.RECORDS -> {
                                        dev.yorozuya.app.ui.components.YorozuyaResizableSplitPane(
                                            paneKey = "records",
                                            defaultWidthDp = 268.dp,
                                            minWidthDp = 204.dp,
                                            maxWidthDp = 380.dp,
                                            maxWidthFraction = 0.48f,
                                            collapseThresholdDp = 148.dp,
                                            collapsedWidthDp = 0.dp,
                                            collapseLabel = "松手收起记录列表",
                                            externalCollapsed = !sidebarExpanded,
                                            onExternalCollapsedChange = { collapsed -> sidebarExpanded = !collapsed },
                                            leftContent = { onCollapse ->
                                                RecordListPane(
                                                    feedItems = feedItems,
                                                    allQuickEntries = quickEntries,
                                                    records = filteredRecords,
                                                    allRecords = records,
                                                    selectedRecordId = selectedRecord?.id,
                                                    selectedQuickEntryId = selectedQuickEntry?.id,
                                                    searchQuery = searchQuery,
                                                    omnibookFilter = omnibookFilter,
                                                    jpyToCnyRate = pocketConfig.jpyToCnyRate,
                                                    providerCount = providers.size,
                                                    onSearchChange = { searchQuery = it },
                                                    onFilterChange = {
                                                        omnibookFilter = it
                                                        if (it != OmnibookFilter.EXPENSE) ledgerCategoryFilter = null
                                                    },
                                                    onSelectRecord = { openRecord(it.id) },
                                                    onSelectQuickEntry = { openQuickEntry(it.id) },
                                                    onToggleQuickTodo = toggleQuickTodo,
                                                    onBatchDeleteRecords = batchDeleteRecords,
                                                    onAutoRenameRecord = autoRenameRecord,
                                                    onManualRenameRecord = manualRenameRecord,
                                                    onQuickJumpVision = quickJumpVisionPreset,
                                                    onQuickJumpAudio = quickJumpAudio,
                                                    onOpenScreenLens = openScreenLens,
                                                    screenLensActive = lensFloatingVisible,
                                                    pocketConfig = pocketConfig,
                                                    onOpenPocketTool = openPocketTool,
                                                    onOpenToolsTab = openToolsTab,
                                                    onCollapseSidebar = onCollapse,
                                                    ledgerCardSlot = ledgerCardSlot,
                                                    quickCaptureBarSlot = quickCaptureBarSlot,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            },
                                            rightContent = { _, _ ->
                                                RecordDetailOrWelcome(
                                                    selectedRecord = selectedRecord,
                                                    selectedQuickEntry = selectedQuickEntry,
                                                    isTabletop = posture.isTabletop,
                                                    expandSidebarButton = null,
                                                    detailContent = { rec -> detailContent(rec, true, null) },
                                                    quickEntryDetailContent = { qe -> quickEntryDetailContent(qe, null) },
                                                    onOpenVision = { navigateToSection(ActiveSection.VISION, false) },
                                                    onOpenAudio = { navigateToSection(ActiveSection.AUDIO, false) },
                                                )
                                            },
                                        )
                                    }
                                    ActiveSection.VISION -> visionContent()
                                    ActiveSection.AUDIO -> audioContent()
                                    ActiveSection.TOOLS -> toolsContent()
                                    ActiveSection.SETTINGS -> settingsContent()
                                }
                            }
                        }
                    }
                }

                if (showQuickPreviewDialog) {
                    QuickCapturePreviewDialog(
                        rawInput = quickPreviewRawInput,
                        isParsing = isParsingQuickEntry,
                        usedAi = quickPreviewUsedAi,
                        notice = quickPreviewNotice,
                        drafts = quickPreviewDrafts,
                        onUpdateDraft = { updated ->
                            quickPreviewDrafts = quickPreviewDrafts.map { if (it.id == updated.id) updated else it }
                        },
                        onDismiss = { showQuickPreviewDialog = false },
                        onConfirmSave = {
                            val toSave = quickPreviewDrafts
                            val srcRef = quickPreviewSourceRef
                            showQuickPreviewDialog = false
                            quickInputText = ""
                            quickAttachedUris = emptyList()
                            scope.launch {
                                val saved = container.quickEntryRepository.saveDrafts(
                                    drafts = toSave,
                                    jpyToCnyRate = pocketConfig.jpyToCnyRate,
                                    sourceRef = srcRef,
                                )
                                if (saved.isNotEmpty()) {
                                    openQuickEntry(saved.first().id)
                                    Toast.makeText(context, "已写入 ${saved.size} 条万事记", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    )
                }

                AnimatedVisibility(
                    visible = showScreenLensHub,
                    enter = fadeIn(tween(115, easing = FastOutSlowInEasing)),
                    exit = fadeOut(tween(85, easing = FastOutSlowInEasing)),
                ) {
                    BackHandler(enabled = showScreenLensHub) {
                        showScreenLensHub = false
                    }
                    ScreenLensHubScreen(
                        container = container,
                        onBack = { showScreenLensHub = false },
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                    )
                }
            }
        }
    }
}

@Composable
private fun GlobalSectionBackHandler(
    layoutMode: FoldableLayoutMode,
    showScreenLensHub: Boolean,
    activeSectionProvider: () -> ActiveSection,
    hasSelectedDetail: Boolean,
    searchQuery: String,
    onClearSelectedDetail: () -> Unit,
    onClearSearch: () -> Unit,
    onPopSection: () -> Unit,
) {
    val activeSection = activeSectionProvider()
    val canReturnFromCompactDetail = layoutMode == FoldableLayoutMode.COMPACT &&
        activeSection == ActiveSection.RECORDS &&
        hasSelectedDetail
    val canClearSearchOnBack = activeSection == ActiveSection.RECORDS &&
        !canReturnFromCompactDetail &&
        searchQuery.isNotBlank()
    val canPopSectionOnBack = activeSection != ActiveSection.RECORDS
    BackHandler(
        enabled = !showScreenLensHub && (canReturnFromCompactDetail || canClearSearchOnBack || canPopSectionOnBack),
    ) {
        when {
            canReturnFromCompactDetail -> onClearSelectedDetail()
            canClearSearchOnBack -> onClearSearch()
            canPopSectionOnBack -> onPopSection()
        }
    }
}

@Composable
private fun YorozuyaBottomNavBar(
    activeSectionProvider: () -> ActiveSection,
    isRecordingNow: Boolean,
    onSelect: (ActiveSection) -> Unit,
) {
    val activeSection = activeSectionProvider()
    val extColors = LocalYorozuyaColors.current
    val haptic = LocalHapticFeedback.current
    val items = listOf(
        Triple(ActiveSection.RECORDS, "记录", Pair(Icons.Rounded.Bookmarks, Icons.Outlined.Bookmarks)),
        Triple(ActiveSection.VISION, "拍照", Pair(Icons.Rounded.PhotoCamera, Icons.Outlined.PhotoCamera)),
        Triple(ActiveSection.AUDIO, if (isRecordingNow) "录音中" else "录音", Pair(Icons.Rounded.Mic, Icons.Outlined.MicNone)),
        Triple(ActiveSection.TOOLS, "工具", Pair(Icons.Rounded.GridView, Icons.Outlined.GridView)),
        Triple(ActiveSection.SETTINGS, "设置", Pair(Icons.Rounded.Tune, Icons.Outlined.Tune)),
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { (section, label, icons) ->
            val selected = activeSection == section
            val isLiveAudioTab = section == ActiveSection.AUDIO && isRecordingNow
            val activeTint = if (isLiveAudioTab) extColors.recording else extColors.brandWarm
            val targetPillBg = if (selected) {
                if (isLiveAudioTab) extColors.recording.copy(alpha = 0.16f) else extColors.brandWarm.copy(alpha = 0.16f)
            } else {
                Color.Transparent
            }
            val targetTint = when {
                selected -> activeTint
                isLiveAudioTab -> extColors.recording
                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
            }
            val pillBg by animateColorAsState(targetValue = targetPillBg, animationSpec = tween(90), label = "bottomNavBg")
            val contentTint by animateColorAsState(targetValue = targetTint, animationSpec = tween(90), label = "bottomNavTint")
            val interaction = remember { MutableInteractionSource() }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .yorozuyaPressScale(interaction, pressedScale = 0.95f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = {
                            if (!selected) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(section)
                        },
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(pillBg)
                        .padding(horizontal = 16.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (selected) icons.first else icons.second,
                        contentDescription = label,
                        tint = contentTint,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = contentTint,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun YorozuyaSideNavRail(
    activeSectionProvider: () -> ActiveSection,
    isRecordingNow: Boolean,
    sidebarExpanded: Boolean,
    onToggleSidebar: () -> Unit,
    onSelect: (ActiveSection) -> Unit,
) {
    val activeSection = activeSectionProvider()
    val showSidebarToggle = activeSection == ActiveSection.RECORDS
    val extColors = LocalYorozuyaColors.current
    val topItems = listOf(
        Triple(ActiveSection.RECORDS, "记录", Pair(Icons.Rounded.Bookmarks, Icons.Outlined.Bookmarks)),
        Triple(ActiveSection.VISION, "拍照", Pair(Icons.Rounded.PhotoCamera, Icons.Outlined.PhotoCamera)),
        Triple(ActiveSection.AUDIO, if (isRecordingNow) "录音中" else "录音", Pair(Icons.Rounded.Mic, Icons.Outlined.MicNone)),
        Triple(ActiveSection.TOOLS, "工具", Pair(Icons.Rounded.GridView, Icons.Outlined.GridView)),
    )

    Column(
        modifier = Modifier
            .width(64.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.background)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showSidebarToggle) {
            YorozuyaGhostIconButton(
                icon = if (sidebarExpanded) Icons.AutoMirrored.Outlined.MenuOpen else Icons.Outlined.Menu,
                contentDescription = if (sidebarExpanded) "收起列表" else "展开列表",
                active = sidebarExpanded,
                onClick = onToggleSidebar,
                size = 34.dp,
            )
            Spacer(Modifier.height(4.dp))
        }

        topItems.forEach { (section, label, icons) ->
            SideNavItem(
                label = label,
                icon = if (activeSection == section) icons.first else icons.second,
                selected = activeSection == section,
                highlightRecording = section == ActiveSection.AUDIO && isRecordingNow,
                onClick = { onSelect(section) },
            )
        }

        Spacer(Modifier.weight(1f))

        SideNavItem(
            label = "设置",
            icon = if (activeSection == ActiveSection.SETTINGS) Icons.Rounded.Tune else Icons.Outlined.Tune,
            selected = activeSection == ActiveSection.SETTINGS,
            highlightRecording = false,
            onClick = { onSelect(ActiveSection.SETTINGS) },
        )
    }
}

@Composable
private fun SideNavItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    highlightRecording: Boolean,
    onClick: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val activeTint = if (highlightRecording) extColors.recording else extColors.brandWarm
    val targetPillBg = if (selected) {
        if (highlightRecording) extColors.recording.copy(alpha = 0.16f) else extColors.brandWarm.copy(alpha = 0.16f)
    } else {
        Color.Transparent
    }
    val targetTint = when {
        selected -> activeTint
        highlightRecording -> extColors.recording
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
    }
    val pillBg by animateColorAsState(targetValue = targetPillBg, animationSpec = tween(160), label = "sideNavBg")
    val contentTint by animateColorAsState(targetValue = targetTint, animationSpec = tween(160), label = "sideNavTint")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .yorozuyaPressScale(interaction, pressedScale = 0.95f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = {
                    if (!selected) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            )
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(pillBg)
                .padding(horizontal = 13.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentTint,
                modifier = Modifier.size(19.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = contentTint,
            maxLines = 1,
        )
    }
}

@Composable
private fun SidebarExpandButton(
    count: Int,
    onClick: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    YorozuyaGhostButton(
        text = "列表 ($count)",
        icon = Icons.Outlined.Menu,
        height = 32.dp,
        cornerRadius = 9.dp,
        textColor = extColors.brandWarm,
        borderColor = extColors.brandWarm.copy(alpha = 0.35f),
        onClick = onClick,
    )
}

@Composable
private fun CompactShellBody(
    activeSectionProvider: () -> ActiveSection,
    selectedRecord: CaptureRecord?,
    selectedQuickEntry: QuickEntry?,
    feedItems: List<OmnibookFeedItem>,
    allQuickEntries: List<QuickEntry>,
    records: List<CaptureRecord>,
    allRecords: List<CaptureRecord>,
    searchQuery: String,
    omnibookFilter: OmnibookFilter,
    jpyToCnyRate: Double,
    providerCount: Int,
    onSearchChange: (String) -> Unit,
    onFilterChange: (OmnibookFilter) -> Unit,
    onSelectRecord: (CaptureRecord) -> Unit,
    onSelectQuickEntry: (QuickEntry) -> Unit,
    onToggleQuickTodo: (String) -> Unit,
    onBatchDeleteRecords: (Set<String>) -> Unit,
    onAutoRenameRecord: suspend (String) -> Result<String>,
    onManualRenameRecord: (String, String) -> Unit,
    onQuickJumpVision: (String?) -> Unit,
    onQuickJumpAudio: () -> Unit,
    onOpenScreenLens: () -> Unit,
    screenLensActive: Boolean,
    pocketConfig: PocketToolsConfig,
    onOpenPocketTool: (String) -> Unit,
    onOpenToolsTab: () -> Unit,
    onCloseDetail: () -> Unit,
    ledgerCardSlot: (@Composable () -> Unit)?,
    quickCaptureBarSlot: @Composable () -> Unit,
    visionContent: @Composable () -> Unit,
    audioContent: @Composable () -> Unit,
    toolsContent: @Composable () -> Unit,
    settingsContent: @Composable () -> Unit,
    detailContent: @Composable (CaptureRecord) -> Unit,
    quickEntryDetailContent: @Composable (QuickEntry) -> Unit,
) {
    YorozuyaKeepAliveTabHost(
        activeTabProvider = activeSectionProvider,
        modifier = Modifier.fillMaxSize(),
    ) { section ->
        when (section) {
            ActiveSection.SETTINGS -> settingsContent()
            ActiveSection.VISION -> visionContent()
            ActiveSection.AUDIO -> audioContent()
            ActiveSection.TOOLS -> toolsContent()
            ActiveSection.RECORDS -> {
                val detailKey = when {
                    selectedQuickEntry != null -> "qe_${selectedQuickEntry.id}"
                    selectedRecord != null -> "rec_${selectedRecord.id}"
                    else -> null
                }
                AnimatedContent(
                    targetState = detailKey,
                    transitionSpec = {
                        if (initialState == null && targetState != null) {
                            YorozuyaMotion.drillTransition(forward = true)
                        } else if (initialState != null && targetState == null) {
                            YorozuyaMotion.drillTransition(forward = false)
                        } else {
                            YorozuyaMotion.pageTransition()
                        }
                    },
                    label = "compactRecordsDrill",
                ) { activeKey ->
                    val slotQuick = if (activeKey?.startsWith("qe_") == true) {
                        val id = activeKey.removePrefix("qe_")
                        allQuickEntries.firstOrNull { it.id == id } ?: selectedQuickEntry
                    } else {
                        null
                    }
                    val slotRecord = if (activeKey?.startsWith("rec_") == true) {
                        val id = activeKey.removePrefix("rec_")
                        allRecords.firstOrNull { it.id == id } ?: selectedRecord
                    } else {
                        null
                    }
                    if (slotQuick != null || slotRecord != null) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 46.dp)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .yorozuyaClickable(pressedScale = 0.96f, haptic = true, onClick = onCloseDetail)
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Outlined.ArrowBack,
                                        contentDescription = "返回",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "返回列表",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                if (slotQuick != null) {
                                    quickEntryDetailContent(slotQuick)
                                } else if (slotRecord != null) {
                                    detailContent(slotRecord)
                                }
                            }
                        }
                    } else {
                        RecordListPane(
                            feedItems = feedItems,
                            allQuickEntries = allQuickEntries,
                            records = records,
                            allRecords = allRecords,
                            selectedRecordId = null,
                            selectedQuickEntryId = null,
                            searchQuery = searchQuery,
                            omnibookFilter = omnibookFilter,
                            jpyToCnyRate = jpyToCnyRate,
                            providerCount = providerCount,
                            onSearchChange = onSearchChange,
                            onFilterChange = onFilterChange,
                            onSelectRecord = onSelectRecord,
                            onSelectQuickEntry = onSelectQuickEntry,
                            onToggleQuickTodo = onToggleQuickTodo,
                            onBatchDeleteRecords = onBatchDeleteRecords,
                            onAutoRenameRecord = onAutoRenameRecord,
                            onManualRenameRecord = onManualRenameRecord,
                            onQuickJumpVision = onQuickJumpVision,
                            onQuickJumpAudio = onQuickJumpAudio,
                            onOpenScreenLens = onOpenScreenLens,
                            screenLensActive = screenLensActive,
                            pocketConfig = pocketConfig,
                            onOpenPocketTool = onOpenPocketTool,
                            onOpenToolsTab = onOpenToolsTab,
                            onCollapseSidebar = null,
                            ledgerCardSlot = ledgerCardSlot,
                            quickCaptureBarSlot = quickCaptureBarSlot,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecordListPane(
    feedItems: List<OmnibookFeedItem>,
    allQuickEntries: List<QuickEntry>,
    records: List<CaptureRecord>,
    allRecords: List<CaptureRecord> = records,
    selectedRecordId: String?,
    selectedQuickEntryId: String?,
    searchQuery: String,
    omnibookFilter: OmnibookFilter,
    jpyToCnyRate: Double,
    providerCount: Int,
    onSearchChange: (String) -> Unit,
    onFilterChange: (OmnibookFilter) -> Unit,
    onSelectRecord: (CaptureRecord) -> Unit,
    onSelectQuickEntry: (QuickEntry) -> Unit,
    onToggleQuickTodo: (String) -> Unit,
    onBatchDeleteRecords: (Set<String>) -> Unit = {},
    onAutoRenameRecord: suspend (String) -> Result<String> = { Result.failure(UnsupportedOperationException()) },
    onManualRenameRecord: (String, String) -> Unit = { _, _ -> },
    onQuickJumpVision: (String?) -> Unit = {},
    onQuickJumpAudio: () -> Unit = {},
    onOpenScreenLens: () -> Unit = {},
    screenLensActive: Boolean = false,
    pocketConfig: PocketToolsConfig = PocketToolsConfig(),
    onOpenPocketTool: (String) -> Unit = {},
    onOpenToolsTab: () -> Unit = {},
    onCollapseSidebar: (() -> Unit)?,
    ledgerCardSlot: (@Composable () -> Unit)? = null,
    quickCaptureBarSlot: (@Composable () -> Unit)? = null,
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

    val openTodoCount = remember(allQuickEntries) {
        allQuickEntries.count { it.kind == QuickEntryKind.TODO && !it.isCompleted }
    }
    val expenseCount = remember(allQuickEntries) {
        allQuickEntries.count { it.kind == QuickEntryKind.EXPENSE }
    }
    val noteCount = remember(allQuickEntries) {
        allQuickEntries.count { it.kind == QuickEntryKind.NOTE || it.kind == QuickEntryKind.FRAGMENT }
    }
    val audioCount = remember(allRecords) { allRecords.count { it.toolType == RecordToolType.AUDIO } }
    val visionCount = remember(allRecords) { allRecords.count { it.toolType == RecordToolType.VISION } }
    val totalCount = allRecords.size + allQuickEntries.size

    LaunchedEffect(records) {
        val validIds = records.map { it.id }.toSet()
        selectedIds = selectedIds.intersect(validIds)
        if (records.isEmpty()) selectionMode = false
    }

    // 批量多选状态优先响应系统返回手势/返回键：退出多选而非直接退回桌面
    BackHandler(enabled = selectionMode) {
        selectionMode = false
        selectedIds = emptySet()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 品牌头行：小海獭 + 万事屋 + 印章式接口角标 + 极简幽灵操作钮（对齐 fold-v2-workspace .brand-row）
        Row(
            modifier = Modifier.fillMaxWidth(),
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
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .border(1.dp, extColors.brandWarm.copy(alpha = 0.35f), RoundedCornerShape(9.dp)),
                )
                Text(
                    text = "万事屋",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .border(
                            1.dp,
                            if (providerCount > 0) extColors.brandWarm.copy(alpha = 0.38f) else extColors.warning.copy(alpha = 0.45f),
                            RoundedCornerShape(5.dp),
                        )
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = if (providerCount > 0) "$providerCount 接口" else "未配接口",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        color = if (providerCount > 0) extColors.brandWarm else extColors.warning,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (records.isNotEmpty()) {
                    YorozuyaGhostIconButton(
                        icon = Icons.Outlined.Checklist,
                        contentDescription = if (selectionMode) "退出多选" else "批量管理",
                        active = selectionMode,
                        onClick = {
                            if (selectionMode) {
                                selectionMode = false
                                selectedIds = emptySet()
                            } else {
                                selectionMode = true
                            }
                        },
                        size = 30.dp,
                    )
                }
                if (onCollapseSidebar != null) {
                    YorozuyaGhostIconButton(
                        icon = Icons.AutoMirrored.Outlined.MenuOpen,
                        contentDescription = "收起侧栏",
                        onClick = onCollapseSidebar,
                        size = 30.dp,
                    )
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
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = extColors.highlightSurface,
                border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.4f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (allSelected) "取消全选" else "全选 (${records.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = extColors.brandWarm,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                                selectedIds = if (allSelected) emptySet() else records.map { it.id }.toSet()
                            }
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val canDel = selectedIds.isNotEmpty()
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .yorozuyaClickable(enabled = canDel, pressedScale = 0.94f, haptic = true) {
                                    confirmBatchDelete = true
                                }
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = null,
                                tint = if (canDel) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "删除(${selectedIds.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (canDel) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "完成",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                                    selectionMode = false
                                    selectedIds = emptySet()
                                }
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }

        // 36dp 轻量圆角搜索框（替代臃肿 M3 OutlinedTextField）
        YorozuyaSearchField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = "搜索记录、重点或字幕...",
        )

        // 重型便携工具显性外露入口：屏幕翻译（可在工具管理中关闭）
        if (pocketConfig.showScreenLensOnHome) {
            val lensCardInteraction = remember { MutableInteractionSource() }
            val lensBg by animateColorAsState(
                targetValue = if (screenLensActive) extColors.brandWarm.copy(alpha = 0.14f) else extColors.inputSurface,
                animationSpec = tween(160),
                label = "lensQuickBg",
            )
            val lensBorder by animateColorAsState(
                targetValue = if (screenLensActive) extColors.brandWarm.copy(alpha = 0.38f) else extColors.hairline,
                animationSpec = tween(160),
                label = "lensQuickBorder",
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .yorozuyaPressScale(lensCardInteraction, pressedScale = 0.97f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(lensBg)
                    .border(1.dp, lensBorder, RoundedCornerShape(10.dp))
                    .clickable(
                        interactionSource = lensCardInteraction,
                        indication = null,
                        onClick = onOpenScreenLens,
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CenterFocusWeak,
                        contentDescription = null,
                        tint = extColors.brandWarm,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "屏幕翻译",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                }
                Text(
                    text = if (screenLensActive) "浮球已开启" else "悬浮球 · 圈选",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (screenLensActive) extColors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }

        // A+B 混搭可配置 2×2 便携快捷位（关闭总开关即完全隐藏；超过 4 项第 4 格收口为「全部工具」）
        if (pocketConfig.showHomeShelf) {
            val (pinnedItems, showMoreSlot) = remember(pocketConfig) { PocketToolRegistry.homeShelfItems(pocketConfig) }
            val enabledTotalCount = remember(pocketConfig) { PocketToolRegistry.enabledDescriptorsInOrder(pocketConfig).size }
            val shelfCells = buildList<Triple<String, androidx.compose.ui.graphics.vector.ImageVector, Pair<Boolean, () -> Unit>>> {
                pinnedItems.forEach { desc ->
                    add(Triple(desc.shortTitle, pocketToolIcon(desc.iconKey), false to { onOpenPocketTool(desc.id) }))
                }
                if (showMoreSlot) {
                    add(Triple("全部工具 · $enabledTotalCount", Icons.Outlined.GridView, true to onOpenToolsTab))
                }
            }
            if (shelfCells.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    shelfCells.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            pair.forEach { (label, icon, meta) ->
                                val (isMore, action) = meta
                                val toolInteraction = remember { MutableInteractionSource() }
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .yorozuyaPressScale(toolInteraction, pressedScale = 0.96f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isMore) extColors.brandWarm.copy(alpha = 0.13f) else extColors.inputSurface)
                                        .border(
                                            1.dp,
                                            if (isMore) extColors.brandWarm.copy(alpha = 0.36f) else extColors.hairline,
                                            RoundedCornerShape(10.dp),
                                        )
                                        .clickable(
                                            interactionSource = toolInteraction,
                                            indication = null,
                                            onClick = action,
                                        )
                                        .padding(horizontal = 9.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = extColors.brandWarm,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontSize = 11.5.sp,
                                            fontWeight = if (isMore) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                        color = if (isMore) extColors.brandWarm else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // 6 维横向可滑胶囊筛选（全部 / 待办 / 记账 / 笔记 / 图文 / 录音，单行防折断）
        val filterEntries = OmnibookFilter.entries
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            filterEntries.forEach { f ->
                val active = omnibookFilter == f
                val count = when (f) {
                    OmnibookFilter.ALL -> totalCount
                    OmnibookFilter.TODO -> openTodoCount
                    OmnibookFilter.EXPENSE -> expenseCount
                    OmnibookFilter.NOTE -> noteCount
                    OmnibookFilter.VISION -> visionCount
                    OmnibookFilter.AUDIO -> audioCount
                }
                val label = if (count > 0) "${f.label} $count" else f.label
                val bg by animateColorAsState(
                    targetValue = if (active) extColors.brandWarm.copy(alpha = 0.16f) else extColors.inputSurface,
                    animationSpec = tween(120),
                    label = "omnibookFilterBg",
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(bg)
                        .border(
                            1.dp,
                            if (active) extColors.brandWarm.copy(alpha = 0.42f) else extColors.hairline,
                            RoundedCornerShape(999.dp),
                        )
                        .yorozuyaClickable(pressedScale = 0.95f, haptic = true) { onFilterChange(f) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (active) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }

        ledgerCardSlot?.invoke()

        if (feedItems.isEmpty()) {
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
                            .size(56.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    )
                    Text("暂无记录", style = MaterialTheme.typography.titleSmall, color = extColors.brandWarm)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(feedItems, key = { _, it -> it.itemKey }) { index, feedItem ->
                    val dayLabel = OmnibookFeedBuilder.dayGroupLabel(feedItem.updatedAt)
                    val prevDayLabel = if (index > 0) {
                        OmnibookFeedBuilder.dayGroupLabel(feedItems[index - 1].updatedAt)
                    } else {
                        null
                    }
                    val showDayHeader = index == 0 || dayLabel != prevDayLabel

                    val prevSelected = index > 0 && when (val prev = feedItems[index - 1]) {
                        is OmnibookFeedItem.Quick -> prev.entry.id == selectedQuickEntryId
                        is OmnibookFeedItem.Capture -> if (selectionMode) prev.record.id in selectedIds else prev.record.id == selectedRecordId
                    }

                    Column(modifier = Modifier.animateItem()) {
                        if (showDayHeader) {
                            Text(
                                text = dayLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                                modifier = Modifier.padding(
                                    start = 8.dp,
                                    top = if (index == 0) 2.dp else 10.dp,
                                    bottom = 4.dp,
                                ),
                            )
                        }

                        when (feedItem) {
                            is OmnibookFeedItem.Quick -> {
                                val entry = feedItem.entry
                                OmnibookQuickEntryRow(
                                    entry = entry,
                                    selected = entry.id == selectedQuickEntryId,
                                    showTopDivider = !showDayHeader && !prevSelected,
                                    jpyToCnyRate = jpyToCnyRate,
                                    onToggleTodo = { onToggleQuickTodo(entry.id) },
                                    onClick = { onSelectQuickEntry(entry) },
                                )
                            }

                            is OmnibookFeedItem.Capture -> {
                                val rec = feedItem.record
                                val isChecked = rec.id in selectedIds
                                val isSelected = if (selectionMode) isChecked else rec.id == selectedRecordId
                                val rowBg by animateColorAsState(
                                    targetValue = if (isSelected) extColors.brandWarm.copy(alpha = 0.10f) else Color.Transparent,
                                    animationSpec = tween(160),
                                    label = "recordRowBg",
                                )
                                val rowBorder by animateColorAsState(
                                    targetValue = if (isSelected) extColors.brandWarm.copy(alpha = 0.28f) else Color.Transparent,
                                    animationSpec = tween(160),
                                    label = "recordRowBorder",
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
                                    enableDismissFromStartToEnd = !selectionMode,
                                    enableDismissFromEndToStart = !selectionMode,
                                    backgroundContent = {
                                        val dir = dismissState.dismissDirection
                                        val isRightSwipe = dir == SwipeToDismissBoxValue.StartToEnd
                                        val isLeftSwipe = dir == SwipeToDismissBoxValue.EndToStart
                                        val bgColor by animateColorAsState(
                                            targetValue = when {
                                                isLeftSwipe -> extColors.recording.copy(alpha = 0.18f)
                                                isRightSwipe -> extColors.brandWarm.copy(alpha = 0.16f)
                                                else -> Color.Transparent
                                            },
                                            animationSpec = tween(140),
                                            label = "swipeBg",
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(bgColor)
                                                .padding(horizontal = 14.dp),
                                            contentAlignment = if (isLeftSwipe) Alignment.CenterEnd else Alignment.CenterStart,
                                        ) {
                                            if (isRightSwipe) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                ) {
                                                    Icon(Icons.Outlined.Edit, contentDescription = "重命名", tint = extColors.brandWarm, modifier = Modifier.size(15.dp))
                                                    Text("重命名", style = MaterialTheme.typography.labelSmall, color = extColors.brandWarm)
                                                }
                                            } else if (isLeftSwipe) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                ) {
                                                    Text("回收站", style = MaterialTheme.typography.labelSmall, color = extColors.recording)
                                                    Icon(Icons.Outlined.Delete, contentDescription = "回收站", tint = extColors.recording, modifier = Modifier.size(15.dp))
                                                }
                                            }
                                        }
                                    },
                                ) {
                                    val rowInteraction = remember { MutableInteractionSource() }
                                    val rowPressed by rowInteraction.collectIsPressedAsState()
                                    val pressOverlayAlpha by animateFloatAsState(
                                        targetValue = if (rowPressed) 0.08f else 0f,
                                        animationSpec = tween(if (rowPressed) 70 else 140),
                                        label = "recordRowPressOverlay",
                                    )
                                    val pressOverlayColor = if (extColors.isDark) Color(0xFFF4EFE6) else Color(0xFF1F1C19)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .yorozuyaPressScale(rowInteraction, pressedScale = 0.985f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(rowBg)
                                            .then(
                                                if (isSelected) {
                                                    Modifier.border(1.dp, rowBorder, RoundedCornerShape(10.dp))
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .drawWithContent {
                                                drawContent()
                                                if (pressOverlayAlpha > 0.002f) {
                                                    drawRect(pressOverlayColor.copy(alpha = pressOverlayAlpha))
                                                }
                                            }
                                            .combinedClickable(
                                                interactionSource = rowInteraction,
                                                indication = null,
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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
                                    ) {
                                        if (!isSelected && !showDayHeader && !prevSelected) {
                                            HorizontalDivider(color = extColors.hairline)
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.Top,
                                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier.size(28.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (selectionMode) {
                                                    YorozuyaCheckbox(
                                                        checked = isChecked,
                                                        onCheckedChange = { checked ->
                                                            selectedIds = if (checked) selectedIds + rec.id else selectedIds - rec.id
                                                        },
                                                    )
                                                } else {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(26.dp)
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .background(
                                                                if (isSelected) {
                                                                    extColors.brandWarm.copy(alpha = 0.18f)
                                                                } else if (extColors.isDark) {
                                                                    Color(0x0DF4EFE6)
                                                                } else {
                                                                    Color(0x0D1F1C19)
                                                                },
                                                            ),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Icon(
                                                            imageVector = if (rec.toolType == RecordToolType.AUDIO) {
                                                                Icons.Outlined.MicNone
                                                            } else {
                                                                Icons.Outlined.Description
                                                            },
                                                            contentDescription = null,
                                                            tint = if (isSelected) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                                                            modifier = Modifier.size(14.dp),
                                                        )
                                                    }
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
                                                        style = MaterialTheme.typography.titleSmall.copy(
                                                            fontSize = 13.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                        ),
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        text = RecordSummaryExtractor.formatCompactDateOrTime(rec.updatedAt),
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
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
                                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    if (rec.status != RecordStatus.READY) {
                                                        Spacer(Modifier.width(6.dp))
                                                        Text(
                                                            text = statusBadgeText(rec.status),
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                            color = statusBadgeColor(rec.status),
                                                        )
                                                    }
                                                }
                                                if (rec.marks.isNotEmpty()) {
                                                    Text(
                                                        text = "⚑ ${rec.marks.size} 个重点标记",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                        color = extColors.brandWarm,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(6.dp)) }
            }
        }

        quickCaptureBarSlot?.invoke()
    }

    renamingRecord?.let { target ->
        var draftTitle by remember(target.id, target.title) { mutableStateOf(target.title) }
        YorozuyaDialog(
            title = "重命名",
            onDismissRequest = { if (!isAiRenaming) renamingRecord = null },
            actions = {
                YorozuyaGhostButton(
                    text = "取消",
                    enabled = !isAiRenaming,
                    height = 34.dp,
                    onClick = { renamingRecord = null },
                )
                YorozuyaIvoryButton(
                    text = "保存",
                    enabled = !isAiRenaming && draftTitle.trim().isNotEmpty(),
                    height = 34.dp,
                    onClick = {
                        onManualRenameRecord(target.id, draftTitle.trim())
                        renamingRecord = null
                    },
                )
            },
        ) {
            YorozuyaLabeledField(
                label = "标题",
                value = draftTitle,
                onValueChange = { draftTitle = it },
                placeholder = "输入新标题",
                singleLine = true,
            )
            YorozuyaGhostButton(
                text = if (isAiRenaming) "生成中..." else "AI 生成标题",
                icon = Icons.Outlined.AutoAwesome,
                enabled = !isAiRenaming,
                height = 38.dp,
                cornerRadius = 11.dp,
                textColor = extColors.brandWarm,
                borderColor = extColors.brandWarm.copy(alpha = 0.32f),
                containerColor = extColors.brandWarm.copy(alpha = 0.08f),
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
            )
            renameError?.let { err ->
                Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }

    pendingSwipeDeleteRecord?.let { target ->
        YorozuyaDialog(
            title = "移入回收站",
            subtitle = "保留 30 天，到期自动清理",
            onDismissRequest = { pendingSwipeDeleteRecord = null },
            actions = {
                YorozuyaGhostButton(
                    text = "取消",
                    height = 34.dp,
                    onClick = { pendingSwipeDeleteRecord = null },
                )
                YorozuyaIvoryButton(
                    text = "移入回收站",
                    height = 34.dp,
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = Color.White,
                    onClick = {
                        val id = target.id
                        pendingSwipeDeleteRecord = null
                        onBatchDeleteRecords(setOf(id))
                    },
                )
            },
        ) {
            Text(
                text = "将「${target.title}」移入回收站？可在设置中恢复。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (confirmBatchDelete) {
        YorozuyaDialog(
            title = "移入回收站",
            subtitle = "已选 ${selectedIds.size} 条 · 保留 30 天",
            onDismissRequest = { confirmBatchDelete = false },
            actions = {
                YorozuyaGhostButton(
                    text = "取消",
                    height = 34.dp,
                    onClick = { confirmBatchDelete = false },
                )
                YorozuyaIvoryButton(
                    text = "移入回收站",
                    height = 34.dp,
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = Color.White,
                    onClick = {
                        val toDelete = selectedIds
                        confirmBatchDelete = false
                        selectionMode = false
                        selectedIds = emptySet()
                        onBatchDeleteRecords(toDelete)
                    },
                )
            },
        ) {
            Text(
                text = "将已选 ${selectedIds.size} 条记录移入回收站？30 天内可恢复。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RecordDetailOrWelcome(
    selectedRecord: CaptureRecord?,
    selectedQuickEntry: QuickEntry?,
    isTabletop: Boolean,
    expandSidebarButton: (@Composable () -> Unit)?,
    detailContent: @Composable (CaptureRecord) -> Unit,
    quickEntryDetailContent: @Composable (QuickEntry) -> Unit,
    onOpenVision: () -> Unit,
    onOpenAudio: () -> Unit,
) {
    if (selectedQuickEntry != null) {
        androidx.compose.runtime.key("qe_${selectedQuickEntry.id}") {
            quickEntryDetailContent(selectedQuickEntry)
        }
    } else if (selectedRecord != null) {
        androidx.compose.runtime.key("rec_${selectedRecord.id}") {
            detailContent(selectedRecord)
        }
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
                YorozuyaIvoryButton(
                    text = "开始录音",
                    icon = Icons.Rounded.Mic,
                    height = 42.dp,
                    containerColor = extColors.recording,
                    contentColor = Color(0xFFFFF9F5),
                    onClick = onOpenAudio,
                )
                YorozuyaIvoryButton(
                    text = "拍照解读",
                    icon = Icons.Rounded.PhotoCamera,
                    height = 42.dp,
                    onClick = onOpenVision,
                )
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
