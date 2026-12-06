package dev.yorozuya.app.tools.pocket

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.core.ai.AiMediaAttachment
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.tools.vision.ImagePreprocessor
import dev.yorozuya.app.ui.components.YorozuyaCard
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaGhostIconButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaSectionLabel
import dev.yorozuya.app.ui.components.YorozuyaSwitch
import dev.yorozuya.app.ui.components.yorozuyaClickable
import kotlinx.coroutines.launch

/**
 * 独立「工具」主 Tab 工作台（A + B 混搭架构大本营）：
 * - 折叠屏宽屏（>= 600dp）：左 268dp 工具目录（屏幕翻译重卡 + 分类工具列表 + AI 造工具）+ 右实时工作台。
 * - 手机窄屏 / 小窗（< 600dp）：主界面为清爽卡片网格，点击进入工具二级页并支持系统返回手势退回网格。
 */
@Composable
fun PocketToolsHubScreen(
    config: PocketToolsConfig,
    configStore: PocketToolConfigStore,
    imagePreprocessor: ImagePreprocessor,
    hasAiProvider: Boolean,
    screenLensActive: Boolean,
    initialToolId: String?,
    resetToolSignal: Int = 0,
    onConsumeInitialTool: () -> Unit,
    onOpenScreenLens: () -> Unit,
    onQuickJumpAudio: () -> Unit,
    onQuickJumpVision: (String?) -> Unit,
    onStreamAi: suspend (
        systemPrompt: String,
        userPrompt: String,
        attachments: List<AiMediaAttachment>,
        onDelta: (String) -> Unit,
    ) -> Result<String>,
    onAskAiSimple: suspend (
        systemPrompt: String,
        userPrompt: String,
        attachments: List<AiMediaAttachment>,
    ) -> Result<String>,
    onSaveToRecords: suspend (title: String, markdown: String) -> Result<String>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()
    val speakJa = rememberJapaneseTts()

    val enabledDescriptors = remember(config) { PocketToolRegistry.enabledDescriptorsInOrder(config) }
    val selectableDescriptors = remember(enabledDescriptors) {
        enabledDescriptors.filterNot { it.group == BuiltinToolGroup.QUICK_PRESET }
    }

    var selectedToolId by remember { mutableStateOf<String?>(null) }
    var fullScreenPayload by remember { mutableStateOf<FullScreenCardPayload?>(null) }
    var showManagerDialog by remember { mutableStateOf(false) }
    var showCreatorDialog by remember { mutableStateOf(false) }
    var iteratingPair by remember { mutableStateOf<Pair<CustomPocketTool, String?>?>(null) }

    LaunchedEffect(initialToolId) {
        if (!initialToolId.isNullOrBlank()) {
            selectedToolId = initialToolId
            onConsumeInitialTool()
        }
    }

    LaunchedEffect(resetToolSignal) {
        if (resetToolSignal > 0) {
            selectedToolId = null
        }
    }

    fun handleToolClick(desc: PocketToolDescriptor) {
        when (desc.id) {
            PocketToolIds.QUICK_AUDIO -> onQuickJumpAudio()
            PocketToolIds.QUICK_DOC -> onQuickJumpVision("公文")
            PocketToolIds.QUICK_MED -> onQuickJumpVision("医嘱")
            PocketToolIds.QUICK_RENT -> onQuickJumpVision("租房")
            else -> selectedToolId = desc.id
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val isWide = maxWidth >= 600.dp
        val activeToolId = selectedToolId?.takeIf { id ->
            selectableDescriptors.any { it.id == id }
        } ?: if (isWide) selectableDescriptors.firstOrNull()?.id else null
        val activeDescriptor = remember(activeToolId, selectableDescriptors) {
            selectableDescriptors.firstOrNull { it.id == activeToolId }
        }

        // 窄屏进入具体小工具二级页时，优先响应系统返回手势退回工具箱网格
        BackHandler(enabled = !isWide && selectedToolId != null) {
            selectedToolId = null
        }

        val activeToolBody: @Composable (PocketToolDescriptor) -> Unit = { desc ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(extColors.detailCanvas),
            ) {
                // 工具内容头栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .padding(horizontal = if (isWide) 16.dp else 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!isWide) {
                            IconButton(onClick = { selectedToolId = null }) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回工具箱")
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(extColors.brandWarm.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(pocketToolIcon(desc.iconKey), null, tint = extColors.brandWarm, modifier = Modifier.size(16.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = desc.title,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = desc.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    val isPinnedTop = config.enabledToolIds.take(3).contains(desc.id)
                    YorozuyaGhostButton(
                        text = if (isPinnedTop) "已置顶首页" else "置顶首页",
                        icon = Icons.Outlined.PushPin,
                        height = 30.dp,
                        textColor = if (isPinnedTop) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                        borderColor = if (isPinnedTop) extColors.brandWarm.copy(alpha = 0.4f) else extColors.hairline,
                        onClick = {
                            scope.launch {
                                configStore.pinToolToTop(desc.id)
                                Toast.makeText(context, "已将「${desc.shortTitle}」置顶到首页快捷位 #1", Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                }
                HorizontalDivider(color = extColors.hairline)

                Box(modifier = Modifier.weight(1f)) {
                    when (desc.id) {
                        PocketToolIds.PHRASE_CARD -> PhraseCardToolPane(
                            config = config,
                            onSpeak = speakJa,
                            onShowFullScreen = { fullScreenPayload = it },
                            onSaveCustomPhrase = { item -> scope.launch { configStore.upsertPhraseCard(item) } },
                            onDeleteCustomPhrase = { id -> scope.launch { configStore.deletePhraseCard(id) } },
                            onAskAiSimple = { sys, user -> onAskAiSimple(sys, user, emptyList()) },
                        )

                        PocketToolIds.ADDRESS_CARD -> PersonalAddressCardPane(
                            card = config.personalCard,
                            onSaveCard = { card -> scope.launch { configStore.savePersonalCard(card) } },
                            onShowFullScreen = { fullScreenPayload = it },
                        )

                        PocketToolIds.TAX_FX -> TaxFxToolPane(
                            jpyToCnyRate = config.jpyToCnyRate,
                            onUpdateRate = { rate -> scope.launch { configStore.setExchangeRate(rate) } },
                            onRefreshLiveRate = { configStore.fetchLiveJpyToCnyRate() },
                        )

                        PocketToolIds.ERA_CONVERTER -> JapaneseEraToolPane(
                            savedBirthYear = config.savedBirthYear,
                            onUpdateBirthYear = { yr -> scope.launch { configStore.setSavedBirthYear(yr) } },
                        )

                        PocketToolIds.GOJUON -> GojuonToolPane(onSpeak = speakJa)

                        PocketToolIds.UNIT_SIZE -> UnitSizeToolPane()

                        PocketToolIds.EMERGENCY -> EmergencyCardToolPane(
                            personalCard = config.personalCard,
                            onShowFullScreen = { fullScreenPayload = it },
                        )

                        else -> {
                            val customTool = config.customTools.firstOrNull { it.id == desc.id }
                            if (customTool != null) {
                                when (customTool.kind) {
                                    CustomToolKind.DECLARATIVE_FORM -> DeclarativeFormToolPane(
                                        tool = customTool,
                                        configStore = configStore,
                                        imagePreprocessor = imagePreprocessor,
                                        onStreamAi = onStreamAi,
                                        onSaveToRecords = onSaveToRecords,
                                        onShowFullScreen = { fullScreenPayload = it },
                                        onExportJson = { t ->
                                            copyPocketText(context, configStore.exportCustomToolJson(t), "已复制工具 JSON，可分享或导入")
                                        },
                                        onRequestIterate = { t, hint -> iteratingPair = t to hint },
                                        onDeleteTool = { id ->
                                            scope.launch {
                                                configStore.deleteCustomTool(id)
                                                if (selectedToolId == id) selectedToolId = null
                                            }
                                        },
                                    )

                                    CustomToolKind.HTML_MICRO_APP -> SandboxedMicroAppPane(
                                        tool = customTool,
                                        configStore = configStore,
                                        imagePreprocessor = imagePreprocessor,
                                        onAskAiSimple = onAskAiSimple,
                                        onSpeak = speakJa,
                                        onSaveToRecords = onSaveToRecords,
                                        onShowFullScreen = { fullScreenPayload = it },
                                        onToggleAllowNetwork = { allow ->
                                            scope.launch { configStore.setToolAllowNetwork(customTool.id, allow) }
                                        },
                                        onExportJson = { t ->
                                            copyPocketText(context, configStore.exportCustomToolJson(t), "已复制微应用 JSON")
                                        },
                                        onRequestIterate = { t, hint -> iteratingPair = t to hint },
                                        onDeleteTool = { id ->
                                            scope.launch {
                                                configStore.deleteCustomTool(id)
                                                if (selectedToolId == id) selectedToolId = null
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (isWide) {
            Row(modifier = Modifier.fillMaxSize()) {
                // 左栏 268dp：工具目录大本营
                PocketToolsCatalogPane(
                    enabledDescriptors = enabledDescriptors,
                    activeToolId = activeToolId,
                    screenLensActive = screenLensActive,
                    onOpenScreenLens = onOpenScreenLens,
                    onClickTool = ::handleToolClick,
                    onOpenCreator = { showCreatorDialog = true },
                    onOpenManager = { showManagerDialog = true },
                    compactGrid = false,
                    modifier = Modifier
                        .width(268.dp)
                        .fillMaxHeight(),
                )
                VerticalDivider(color = extColors.hairline)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    if (activeDescriptor != null) {
                        activeToolBody(activeDescriptor)
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("请选择左侧便携工具或新建一个 AI 小工具", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        } else {
            if (activeDescriptor != null) {
                activeToolBody(activeDescriptor)
            } else {
                PocketToolsCatalogPane(
                    enabledDescriptors = enabledDescriptors,
                    activeToolId = null,
                    screenLensActive = screenLensActive,
                    onOpenScreenLens = onOpenScreenLens,
                    onClickTool = ::handleToolClick,
                    onOpenCreator = { showCreatorDialog = true },
                    onOpenManager = { showManagerDialog = true },
                    compactGrid = true,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    // 全屏高对比和纸亮屏弹窗
    fullScreenPayload?.let { payload ->
        FullScreenShowCardOverlay(
            payload = payload,
            onSpeak = speakJa,
            onDismiss = { fullScreenPayload = null },
        )
    }

    // 工具管理与首页快捷位开关弹窗
    if (showManagerDialog) {
        PocketToolManagerDialog(
            config = config,
            configStore = configStore,
            onDismiss = { showManagerDialog = false },
        )
    }

    // AI 一键自制小工具弹窗
    if (showCreatorDialog) {
        PocketToolAiCreatorDialog(
            hasAiProvider = hasAiProvider,
            onDismiss = { showCreatorDialog = false },
            onGenerateViaAi = { sys, user -> onAskAiSimple(sys, user, emptyList()) },
            onImportJson = { raw -> configStore.importCustomToolJson(raw) },
            onCreated = { tool ->
                scope.launch {
                    configStore.upsertCustomTool(tool)
                    showCreatorDialog = false
                    selectedToolId = tool.id
                }
            },
        )
    }

    // AI 迭代修改 / 自动修报错弹窗
    iteratingPair?.let { (tool, initialHint) ->
        PocketToolIterateDialog(
            tool = tool,
            initialInstruction = initialHint,
            onDismiss = { iteratingPair = null },
            onGenerateViaAi = { sys, user -> onAskAiSimple(sys, user, emptyList()) },
            onUpdated = { updated ->
                scope.launch {
                    configStore.upsertCustomTool(updated)
                    iteratingPair = null
                }
            },
        )
    }
}

@Composable
private fun PocketToolsCatalogPane(
    enabledDescriptors: List<PocketToolDescriptor>,
    activeToolId: String?,
    screenLensActive: Boolean,
    onOpenScreenLens: () -> Unit,
    onClickTool: (PocketToolDescriptor) -> Unit,
    onOpenCreator: () -> Unit,
    onOpenManager: () -> Unit,
    compactGrid: Boolean,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶栏标题 + 管理按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "万事屋工具箱",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
                Text(
                    text = "离线秒开 · 按需开关 · AI 可自制",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            YorozuyaGhostIconButton(
                icon = Icons.Outlined.Tune,
                contentDescription = "管理工具开关与首页快捷位",
                onClick = onOpenManager,
                size = 32.dp,
            )
        }

        // 重磅工具主卡：屏幕翻译（悬浮球）
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(15.dp))
                .yorozuyaClickable(pressedScale = 0.98f, haptic = true, onClick = onOpenScreenLens),
            shape = RoundedCornerShape(15.dp),
            color = Color.Transparent,
            border = BorderStroke(
                1.dp,
                if (screenLensActive) extColors.success.copy(alpha = 0.45f) else extColors.brandWarm.copy(alpha = 0.36f),
            ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                (if (screenLensActive) extColors.success else extColors.brandWarm).copy(alpha = 0.14f),
                                extColors.cardSurface,
                            ),
                        ),
                    )
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (screenLensActive) extColors.success.copy(alpha = 0.2f) else extColors.brandWarm.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CenterFocusWeak,
                        contentDescription = null,
                        tint = if (screenLensActive) extColors.success else extColors.brandWarm,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "屏幕翻译（悬浮球）",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    )
                    Text(
                        text = if (screenLensActive) "浮球已开启 · 点此调整本地优先与设置" else "本地优先 · 圈选 / 全屏双语 / 取字",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // + AI 一键自制小工具 CTA
        YorozuyaIvoryButton(
            text = "AI 一键自制小工具",
            icon = Icons.Outlined.Add,
            height = 38.dp,
            onClick = onOpenCreator,
            modifier = Modifier.fillMaxWidth(),
        )

        // 按分组渲染已启用工具
        BuiltinToolGroup.entries.forEach { grp ->
            val items = enabledDescriptors.filter { it.group == grp }
            if (items.isNotEmpty()) {
                YorozuyaSectionLabel("${grp.label}（${items.size}）")
                if (compactGrid) {
                    items.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEach { desc ->
                                PocketCompactTile(
                                    desc = desc,
                                    onClick = { onClickTool(desc) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items.forEach { desc ->
                            val selected = desc.id == activeToolId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(if (selected) extColors.brandWarm.copy(alpha = 0.14f) else Color.Transparent)
                                    .border(
                                        1.dp,
                                        if (selected) extColors.brandWarm.copy(alpha = 0.36f) else Color.Transparent,
                                        RoundedCornerShape(11.dp),
                                    )
                                    .yorozuyaClickable(pressedScale = 0.985f, haptic = true) { onClickTool(desc) }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) extColors.brandWarm.copy(alpha = 0.2f) else extColors.recessedSurface),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = pocketToolIcon(desc.iconKey),
                                        contentDescription = null,
                                        tint = if (selected) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = desc.title,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = desc.badge,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = if (desc.isCustom) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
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

@Composable
private fun PocketCompactTile(
    desc: PocketToolDescriptor,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(extColors.cardSurface)
            .border(1.dp, extColors.hairline, RoundedCornerShape(14.dp))
            .yorozuyaClickable(pressedScale = 0.97f, haptic = true, onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(extColors.brandWarm.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(pocketToolIcon(desc.iconKey), null, tint = extColors.brandWarm, modifier = Modifier.size(16.dp))
            }
            Text(
                text = desc.badge,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                color = if (desc.isCustom) extColors.brandWarm else extColors.success,
            )
        }
        Text(
            text = desc.title,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = desc.subtitle,
            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 15.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 便携小工具管理弹窗（在「工具」Tab 与「设置」共用，管理首页展示开关、启用/停用、排序）。
 */
@Composable
fun PocketToolManagerDialog(
    config: PocketToolsConfig,
    configStore: PocketToolConfigStore,
    onDismiss: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()
    val all = remember(config) { PocketToolRegistry.allDescriptors(config) }
    val enabledSet = remember(config.enabledToolIds) { config.enabledToolIds.toSet() }
    val ordered = remember(all, config.enabledToolIds) {
        val byId = all.associateBy { it.id }
        val enabledPart = config.enabledToolIds.mapNotNull { byId[it] }
        val disabledPart = all.filter { it.id !in enabledSet }
        enabledPart + disabledPart
    }

    YorozuyaDialog(
        title = "便携小工具与首页快捷位",
        subtitle = "开启超过 4 项时，首页 2×2 自动置顶前 3 项 +「全部工具」收口",
        onDismissRequest = onDismiss,
        actions = {
            if (config.dismissedBuiltinCustomIds.isNotEmpty()) {
                YorozuyaGhostButton(
                    text = "恢复示范工具",
                    height = 36.dp,
                    onClick = { scope.launch { configStore.restoreBuiltinCustomTemplates() } },
                )
            }
            YorozuyaIvoryButton("完成", height = 36.dp, onClick = onDismiss)
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            YorozuyaCard(padding = 12.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("在「记录」首页显示 2×2 快捷位", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                        Text("关闭后「记录」首页只保留纯净列表", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    YorozuyaSwitch(
                        checked = config.showHomeShelf,
                        onCheckedChange = { scope.launch { configStore.setShowHomeShelf(it) } },
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = extColors.hairline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("在「记录」首页保留「屏幕翻译」条", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                        Text("关闭后仍可从「工具」Tab 或下拉磁贴启动", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    YorozuyaSwitch(
                        checked = config.showScreenLensOnHome,
                        onCheckedChange = { scope.launch { configStore.setShowScreenLensOnHome(it) } },
                    )
                }
            }

            YorozuyaSectionLabel("工具开关与首页置顶顺序（前 3 项自动上首页）")
            YorozuyaCard(padding = 8.dp) {
                ordered.forEachIndexed { idx, desc ->
                    if (idx > 0) HorizontalDivider(color = extColors.hairline)
                    val isEnabled = desc.id in enabledSet
                    val enabledRank = config.enabledToolIds.indexOf(desc.id)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(pocketToolIcon(desc.iconKey), null, tint = if (isEnabled) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(desc.title, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (enabledRank in 0..2 && config.showHomeShelf) {
                                    Text(
                                        text = "首页 #${enabledRank + 1}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                        color = extColors.brandWarm,
                                    )
                                }
                            }
                            Text(desc.badge, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (isEnabled) {
                            YorozuyaGhostIconButton(
                                icon = Icons.Outlined.ArrowUpward,
                                contentDescription = "上移",
                                onClick = { scope.launch { configStore.moveEnabledTool(desc.id, -1) } },
                                size = 26.dp,
                            )
                            YorozuyaGhostIconButton(
                                icon = Icons.Outlined.ArrowDownward,
                                contentDescription = "下移",
                                onClick = { scope.launch { configStore.moveEnabledTool(desc.id, 1) } },
                                size = 26.dp,
                            )
                        }
                        YorozuyaSwitch(
                            checked = isEnabled,
                            onCheckedChange = { checked -> scope.launch { configStore.toggleToolEnabled(desc.id, checked) } },
                        )
                    }
                }
            }
        }
    }
}
