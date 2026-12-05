package dev.yorozuya.app.ui

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yorozuya.app.core.data.prefs.UserPreferences
import dev.yorozuya.app.core.di.AppContainer
import dev.yorozuya.app.core.model.CaptureRecord
import dev.yorozuya.app.core.model.RecordStatus
import dev.yorozuya.app.core.model.RecordToolType
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.theme.LocalYorozuyaSpacing
import dev.yorozuya.app.core.theme.YorozuyaTheme
import dev.yorozuya.app.core.work.PendingAnalysisScheduler
import dev.yorozuya.app.tools.audio.AudioPlaybackBar
import dev.yorozuya.app.tools.audio.AudioToolScreen
import dev.yorozuya.app.tools.vision.VisionToolScreen
import dev.yorozuya.app.ui.adaptive.FoldableLayoutMode
import dev.yorozuya.app.ui.adaptive.layoutModeForWidth
import dev.yorozuya.app.ui.adaptive.rememberFoldablePosture
import dev.yorozuya.app.ui.detail.RecordDetailPane
import dev.yorozuya.app.ui.settings.SettingsScreen
import kotlinx.coroutines.launch

enum class ActiveSection(val label: String) {
    RECORDS("记录"),
    VISION("图文"),
    AUDIO("录音"),
    SETTINGS("设置"),
}

private enum class RecordFilter(val label: String) {
    ALL("全部"),
    VISION("图文"),
    AUDIO("录音"),
    PENDING("待处理"),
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
    val providers by container.repository.observeProviders().collectAsState(initial = emptyList())
    val presets by container.repository.observePromptPresets().collectAsState(initial = container.repository.getBuiltinPresets())
    val requestLogs by container.repository.observeRequestLogs().collectAsState(initial = emptyList())
    val posture = rememberFoldablePosture()
    val scope = rememberCoroutineScope()

    var activeSection by rememberSaveable { mutableStateOf(ActiveSection.RECORDS) }
    var selectedRecordId by rememberSaveable { mutableStateOf<String?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var recordFilter by rememberSaveable { mutableStateOf(RecordFilter.ALL) }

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
                        requestLogs = requestLogs,
                        aiClient = container.aiClient,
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

                val detailContent: @Composable (CaptureRecord, Boolean) -> Unit = { record, isExpanded ->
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
                        onDeleteRecord = { recId ->
                            scope.launch {
                                container.repository.softDeleteRecord(recId)
                                if (selectedRecordId == recId) selectedRecordId = null
                            }
                        },
                        audioPlaybackSlot = { rec ->
                            AudioPlaybackBar(record = rec, mediaRootDir = container.mediaRootDir)
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                when (layoutMode) {
                    FoldableLayoutMode.COMPACT -> {
                        CompactShell(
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
                            onCloseDetail = { selectedRecordId = null },
                            onOpenSection = {
                                if (it != ActiveSection.RECORDS) selectedRecordId = null
                                activeSection = it
                            },
                            visionContent = visionContent,
                            audioContent = audioContent,
                            settingsContent = settingsContent,
                            detailContent = { rec -> detailContent(rec, false) },
                            isTabletop = posture.isTabletop,
                        )
                    }

                    FoldableLayoutMode.MEDIUM -> {
                        Row(modifier = Modifier.fillMaxSize()) {
                            RecordListPane(
                                records = filteredRecords,
                                selectedRecordId = selectedRecord?.id,
                                searchQuery = searchQuery,
                                recordFilter = recordFilter,
                                providerCount = providers.size,
                                showSettingsButton = true,
                                isSettingsActive = activeSection == ActiveSection.SETTINGS,
                                showFloatingActions = true,
                                onSearchChange = { searchQuery = it },
                                onFilterChange = { recordFilter = it },
                                onSelectRecord = {
                                    selectedRecordId = it.id
                                    activeSection = ActiveSection.RECORDS
                                },
                                onOpenVision = { activeSection = ActiveSection.VISION },
                                onOpenAudio = { activeSection = ActiveSection.AUDIO },
                                onOpenSettings = {
                                    activeSection = if (activeSection == ActiveSection.SETTINGS) {
                                        ActiveSection.RECORDS
                                    } else {
                                        ActiveSection.SETTINGS
                                    }
                                },
                                modifier = Modifier
                                    .width(276.dp)
                                    .fillMaxHeight(),
                            )
                            VerticalDivider(color = extColors.hairline)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            ) {
                                MediumTopSectionBar(
                                    activeSection = activeSection,
                                    onSelect = { activeSection = it },
                                )
                                HorizontalDivider(color = extColors.hairline)
                                Box(modifier = Modifier.weight(1f)) {
                                    RightWorkspaceContent(
                                        activeSection = activeSection,
                                        selectedRecord = selectedRecord,
                                        isTabletop = posture.isTabletop,
                                        visionContent = visionContent,
                                        audioContent = audioContent,
                                        settingsContent = settingsContent,
                                        detailContent = { rec -> detailContent(rec, false) },
                                        onOpenVision = { activeSection = ActiveSection.VISION },
                                        onOpenAudio = { activeSection = ActiveSection.AUDIO },
                                        onOpenSettings = { activeSection = ActiveSection.SETTINGS },
                                    )
                                }
                            }
                        }
                    }

                    FoldableLayoutMode.EXPANDED -> {
                        Row(modifier = Modifier.fillMaxSize()) {
                            NavigationRail(
                                modifier = Modifier.width(64.dp),
                                containerColor = MaterialTheme.colorScheme.surface,
                            ) {
                                Spacer(Modifier.height(8.dp))
                                NavigationRailItem(
                                    selected = activeSection == ActiveSection.RECORDS,
                                    onClick = { activeSection = ActiveSection.RECORDS },
                                    icon = { Icon(Icons.Outlined.History, contentDescription = "记录") },
                                    label = { Text("记录", style = MaterialTheme.typography.labelSmall) },
                                )
                                NavigationRailItem(
                                    selected = activeSection == ActiveSection.VISION,
                                    onClick = { activeSection = ActiveSection.VISION },
                                    icon = { Icon(Icons.Outlined.PhotoCamera, contentDescription = "图文") },
                                    label = { Text("图文", style = MaterialTheme.typography.labelSmall) },
                                )
                                NavigationRailItem(
                                    selected = activeSection == ActiveSection.AUDIO,
                                    onClick = { activeSection = ActiveSection.AUDIO },
                                    icon = { Icon(Icons.Outlined.GraphicEq, contentDescription = "录音") },
                                    label = { Text("录音", style = MaterialTheme.typography.labelSmall) },
                                )
                                Spacer(Modifier.weight(1f))
                                NavigationRailItem(
                                    selected = activeSection == ActiveSection.SETTINGS,
                                    onClick = { activeSection = ActiveSection.SETTINGS },
                                    icon = { Icon(Icons.Outlined.Settings, contentDescription = "设置") },
                                    label = { Text("设置", style = MaterialTheme.typography.labelSmall) },
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                            VerticalDivider(color = extColors.hairline)
                            RecordListPane(
                                records = filteredRecords,
                                selectedRecordId = selectedRecord?.id,
                                searchQuery = searchQuery,
                                recordFilter = recordFilter,
                                providerCount = providers.size,
                                showSettingsButton = false,
                                showFloatingActions = false,
                                onSearchChange = { searchQuery = it },
                                onFilterChange = { recordFilter = it },
                                onSelectRecord = {
                                    selectedRecordId = it.id
                                    activeSection = ActiveSection.RECORDS
                                },
                                onOpenVision = { activeSection = ActiveSection.VISION },
                                onOpenAudio = { activeSection = ActiveSection.AUDIO },
                                onOpenSettings = { activeSection = ActiveSection.SETTINGS },
                                modifier = Modifier
                                    .width(272.dp)
                                    .fillMaxHeight(),
                            )
                            VerticalDivider(color = extColors.hairline)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            ) {
                                RightWorkspaceContent(
                                    activeSection = activeSection,
                                    selectedRecord = selectedRecord,
                                    isTabletop = posture.isTabletop,
                                    visionContent = visionContent,
                                    audioContent = audioContent,
                                    settingsContent = settingsContent,
                                    detailContent = { rec -> detailContent(rec, true) },
                                    onOpenVision = { activeSection = ActiveSection.VISION },
                                    onOpenAudio = { activeSection = ActiveSection.AUDIO },
                                    onOpenSettings = { activeSection = ActiveSection.SETTINGS },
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
private fun CompactShell(
    activeSection: ActiveSection,
    selectedRecord: CaptureRecord?,
    records: List<CaptureRecord>,
    searchQuery: String,
    recordFilter: RecordFilter,
    providerCount: Int,
    onSearchChange: (String) -> Unit,
    onFilterChange: (RecordFilter) -> Unit,
    onSelectRecord: (CaptureRecord) -> Unit,
    onCloseDetail: () -> Unit,
    onOpenSection: (ActiveSection) -> Unit,
    visionContent: @Composable () -> Unit,
    audioContent: @Composable () -> Unit,
    settingsContent: @Composable () -> Unit,
    detailContent: @Composable (CaptureRecord) -> Unit,
    isTabletop: Boolean,
) {
    when {
        activeSection == ActiveSection.SETTINGS -> {
            Column(modifier = Modifier.fillMaxSize()) {
                CompactSubHeader(title = "设置", onBack = { onOpenSection(ActiveSection.RECORDS) })
                settingsContent()
            }
        }
        activeSection == ActiveSection.VISION -> {
            Column(modifier = Modifier.fillMaxSize()) {
                CompactSubHeader(title = "拍照 / 图文解读", onBack = { onOpenSection(ActiveSection.RECORDS) })
                Box(modifier = Modifier.weight(1f)) { visionContent() }
            }
        }
        activeSection == ActiveSection.AUDIO -> {
            Column(modifier = Modifier.fillMaxSize()) {
                CompactSubHeader(
                    title = if (isTabletop) "长录音（半折桌面态）" else "长录音解读",
                    onBack = { onOpenSection(ActiveSection.RECORDS) },
                )
                Box(modifier = Modifier.weight(1f)) { audioContent() }
            }
        }
        selectedRecord != null -> {
            Column(modifier = Modifier.fillMaxSize()) {
                CompactSubHeader(title = selectedRecord.title, onBack = onCloseDetail)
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
                showSettingsButton = true,
                showFloatingActions = true,
                onSearchChange = onSearchChange,
                onFilterChange = onFilterChange,
                onSelectRecord = onSelectRecord,
                onOpenVision = { onOpenSection(ActiveSection.VISION) },
                onOpenAudio = { onOpenSection(ActiveSection.AUDIO) },
                onOpenSettings = { onOpenSection(ActiveSection.SETTINGS) },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun CompactSubHeader(
    title: String,
    onBack: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.defaultMinSize(48.dp, 48.dp),
        ) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    HorizontalDivider(color = extColors.hairline)
}

@Composable
private fun MediumTopSectionBar(
    activeSection: ActiveSection,
    onSelect: (ActiveSection) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActiveSection.entries.forEach { section ->
            FilterChip(
                selected = activeSection == section,
                onClick = { onSelect(section) },
                label = { Text(section.label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                modifier = Modifier.defaultMinSize(minHeight = 40.dp),
            )
        }
    }
}

@Composable
private fun RecordListPane(
    records: List<CaptureRecord>,
    selectedRecordId: String?,
    searchQuery: String,
    recordFilter: RecordFilter,
    providerCount: Int,
    showSettingsButton: Boolean,
    isSettingsActive: Boolean = false,
    showFloatingActions: Boolean,
    onSearchChange: (String) -> Unit,
    onFilterChange: (RecordFilter) -> Unit,
    onSelectRecord: (CaptureRecord) -> Unit,
    onOpenVision: () -> Unit,
    onOpenAudio: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalYorozuyaSpacing.current
    val extColors = LocalYorozuyaColors.current

    Box(modifier = modifier) {
        Column(
            modifier = Modifier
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
                Column {
                    Text(
                        text = "万事屋",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = if (providerCount > 0) "已配 $providerCount 个接口" else "未配置接口",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (providerCount > 0) extColors.success else extColors.brandWarm,
                    )
                }
                if (showSettingsButton) {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.defaultMinSize(48.dp, 48.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Settings,
                            contentDescription = "设置",
                            tint = if (isSettingsActive) extColors.brandWarm else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("搜索记录...", style = MaterialTheme.typography.bodySmall) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
            )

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
                        modifier = Modifier.defaultMinSize(minHeight = 40.dp),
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
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Text("还没有记录", style = MaterialTheme.typography.titleMedium, color = extColors.brandWarm)
                        Text(
                            text = "点下方开始录音或拍照，离线也会先存好",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(spacing.itemGap),
                ) {
                    items(records, key = { it.id }) { rec ->
                        val isSelected = rec.id == selectedRecordId
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectRecord(rec) },
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) extColors.highlightSurface else MaterialTheme.colorScheme.surface,
                            ),
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isSelected) extColors.brandWarm else extColors.hairline,
                            ),
                        ) {
                            Column(
                                modifier = Modifier.padding(spacing.cardPadding),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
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
                                    Text(
                                        text = statusBadgeText(rec.status),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusBadgeColor(rec.status),
                                    )
                                }
                                Text(
                                    text = buildString {
                                        append(if (rec.toolType == RecordToolType.AUDIO) "录音" else "图文")
                                        append(" · ${rec.mediaItems.size} 项")
                                        if (rec.marks.isNotEmpty()) append(" · ${rec.marks.size} 重点")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(84.dp)) }
                }
            }
        }

        if (showFloatingActions) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = spacing.screenPadding, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onOpenAudio,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = extColors.recording,
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 50.dp),
                ) {
                    Icon(Icons.Outlined.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("录音", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                }
                Button(
                    onClick = onOpenVision,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 50.dp),
                ) {
                    Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("拍照", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun RightWorkspaceContent(
    activeSection: ActiveSection,
    selectedRecord: CaptureRecord?,
    isTabletop: Boolean,
    visionContent: @Composable () -> Unit,
    audioContent: @Composable () -> Unit,
    settingsContent: @Composable () -> Unit,
    detailContent: @Composable (CaptureRecord) -> Unit,
    onOpenVision: () -> Unit,
    onOpenAudio: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    when (activeSection) {
        ActiveSection.SETTINGS -> settingsContent()
        ActiveSection.VISION -> visionContent()
        ActiveSection.AUDIO -> audioContent()
        ActiveSection.RECORDS -> {
            if (selectedRecord != null) {
                detailContent(selectedRecord)
            } else {
                EmptyWorkspaceWelcome(
                    isTabletop = isTabletop,
                    onOpenVision = onOpenVision,
                    onOpenAudio = onOpenAudio,
                    onOpenSettings = onOpenSettings,
                )
            }
        }
    }
}

@Composable
private fun EmptyWorkspaceWelcome(
    isTabletop: Boolean,
    onOpenVision: () -> Unit,
    onOpenAudio: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (isTabletop) "半折桌面模式" else "今天想查什么？",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "拍照看账单/药袋/合同/菜单，或随时开启后台长录音。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    Icon(Icons.Outlined.Mic, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("开始录音")
                }
                Button(
                    onClick = onOpenVision,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.Outlined.PhotoCamera, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("拍照解读")
                }
                Button(
                    onClick = onOpenSettings,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("设置")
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
    RecordStatus.ERROR -> "失败可重试"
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
