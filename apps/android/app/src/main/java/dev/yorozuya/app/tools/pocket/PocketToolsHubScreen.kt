package dev.yorozuya.app.tools.pocket

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuOpen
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import dev.yorozuya.app.core.ai.AiMediaAttachment
import dev.yorozuya.app.core.ai.ProviderModelCatalog
import dev.yorozuya.app.core.model.FollowUpMessage
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.speech.JapaneseTtsPlayer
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
    fxRateRepository: FxRateRepository,
    providers: List<ProviderProfile>,
    modelCatalog: ProviderModelCatalog,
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
    onStreamFxAdvisor: suspend (
        providerIdOverride: String,
        modelOverride: String,
        systemPrompt: String,
        userPrompt: String,
        history: List<FollowUpMessage>,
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

    LaunchedEffect(selectedToolId) {
        JapaneseTtsPlayer.stop()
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
                        Text(
                            text = desc.title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    val isPinnedTop = config.enabledToolIds.take(3).contains(desc.id)
                    YorozuyaGhostButton(
                        text = if (isPinnedTop) "已置顶" else "置顶首页",
                        icon = Icons.Outlined.PushPin,
                        height = 30.dp,
                        textColor = if (isPinnedTop) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                        borderColor = if (isPinnedTop) extColors.brandWarm.copy(alpha = 0.4f) else extColors.hairline,
                        onClick = {
                            scope.launch {
                                configStore.pinToolToTop(desc.id)
                                Toast.makeText(context, "已置顶「${desc.shortTitle}」", Toast.LENGTH_SHORT).show()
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

                        PocketToolIds.TAX_FX -> FxStudioPane(
                            config = config,
                            fxRateRepository = fxRateRepository,
                            providers = providers,
                            modelCatalog = modelCatalog,
                            onSetManualLock = { enabled, rate ->
                                scope.launch { configStore.setFxManualLock(enabled, rate) }
                            },
                            onSaveFxAiModel = { pid, model ->
                                scope.launch { configStore.setFxAiModelConfig(pid, model) }
                            },
                            onStreamAdvisor = onStreamFxAdvisor,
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
                                            copyPocketText(context, configStore.exportCustomToolJson(t), "已复制工具配置")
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
            val density = LocalDensity.current
            val haptic = LocalHapticFeedback.current
            val railWidthDp = 56f
            val minExpandedWidthDp = 188f
            val defaultExpandedWidthDp = 252f
            val maxExpandedWidthDp = (maxWidth.value * 0.48f).coerceIn(minExpandedWidthDp, 320f)
            val snapThresholdDp = 140f
            val railSwitchDp = 96f

            val persistedExpandedDp = config.sidebarWidthDp.toFloat().coerceIn(minExpandedWidthDp, maxExpandedWidthDp)
            var isDraggingDivider by remember { mutableStateOf(false) }
            var dragCurrentWidthDp by remember { mutableFloatStateOf(persistedExpandedDp) }
            var lastBelowThreshold by remember { mutableStateOf(config.sidebarCollapsedRail) }
            var splitRootLeftPx by remember { mutableFloatStateOf(0f) }
            var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

            val targetWidthDp = when {
                isDraggingDivider -> dragCurrentWidthDp
                config.sidebarCollapsedRail -> railWidthDp
                else -> persistedExpandedDp
            }
            val animatedWidthDp by animateFloatAsState(
                targetValue = targetWidthDp,
                animationSpec = if (isDraggingDivider) {
                    snap()
                } else {
                    spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
                },
                label = "toolboxSidebarWidth",
            )

            val showRail = (!isDraggingDivider && config.sidebarCollapsedRail) ||
                (isDraggingDivider && dragCurrentWidthDp <= railSwitchDp)
            val catalogAlpha = if (isDraggingDivider && dragCurrentWidthDp < snapThresholdDp) {
                ((dragCurrentWidthDp - railSwitchDp) / (snapThresholdDp - railSwitchDp)).coerceIn(0.25f, 1f)
            } else {
                1f
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords ->
                        splitRootLeftPx = coords.positionInRoot().x
                    },
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    // 左栏：支持无级拖拽调宽（188-320dp）与磁吸收起为 56dp 图标 Rail
                    Box(
                        modifier = Modifier
                            .width(animatedWidthDp.dp)
                            .fillMaxHeight()
                            .clipToBounds(),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        if (showRail) {
                            PocketToolsIconRail(
                                enabledDescriptors = enabledDescriptors,
                                activeToolId = activeToolId,
                                screenLensActive = screenLensActive,
                                onExpandSidebar = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch {
                                        configStore.setSidebarLayout(
                                            widthDp = persistedExpandedDp.roundToInt(),
                                            collapsedRail = false,
                                        )
                                    }
                                },
                                onOpenScreenLens = onOpenScreenLens,
                                onClickTool = ::handleToolClick,
                                onOpenCreator = { showCreatorDialog = true },
                                onOpenManager = { showManagerDialog = true },
                                modifier = Modifier
                                    .width(railWidthDp.dp)
                                    .fillMaxHeight(),
                            )
                        } else {
                            PocketToolsCatalogPane(
                                enabledDescriptors = enabledDescriptors,
                                activeToolId = activeToolId,
                                screenLensActive = screenLensActive,
                                onOpenScreenLens = onOpenScreenLens,
                                onClickTool = ::handleToolClick,
                                onOpenCreator = { showCreatorDialog = true },
                                onOpenManager = { showManagerDialog = true },
                                onCollapseToRail = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch {
                                        configStore.setSidebarLayout(
                                            widthDp = persistedExpandedDp.roundToInt(),
                                            collapsedRail = true,
                                        )
                                    }
                                },
                                compactGrid = false,
                                modifier = Modifier
                                    .requiredWidth(maxOf(animatedWidthDp, minExpandedWidthDp).dp)
                                    .fillMaxHeight()
                                    .graphicsLayer { alpha = catalogAlpha },
                            )
                        }
                    }

                    val seamLineColor by animateColorAsState(
                        targetValue = if (isDraggingDivider) extColors.brandWarm.copy(alpha = 0.45f) else extColors.hairline,
                        animationSpec = tween(140),
                        label = "toolboxSeamLine",
                    )
                    VerticalDivider(color = seamLineColor)

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        if (activeDescriptor != null) {
                            activeToolBody(activeDescriptor)
                        } else {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("选择左侧工具或新建小工具", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                // 24dp 宽热区隐形拖拽抓手（视觉仅 3x36dp 竖药丸，拖动时暖琥珀高亮并触发轻震动；双击复位默认宽度）
                val pillWidth by animateDpAsState(
                    targetValue = if (isDraggingDivider) 4.dp else 3.dp,
                    animationSpec = tween(140),
                    label = "seamPillW",
                )
                val pillHeight by animateDpAsState(
                    targetValue = if (isDraggingDivider) 50.dp else 36.dp,
                    animationSpec = tween(140),
                    label = "seamPillH",
                )
                val pillColor by animateColorAsState(
                    targetValue = if (isDraggingDivider) {
                        extColors.brandWarm
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = if (extColors.isDark) 0.22f else 0.18f)
                    },
                    animationSpec = tween(140),
                    label = "seamPillColor",
                )

                Box(
                    modifier = Modifier
                        .offset(x = (animatedWidthDp - 12f).dp)
                        .width(24.dp)
                        .fillMaxHeight()
                        .onGloballyPositioned { handleCoords = it }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    scope.launch {
                                        configStore.setSidebarLayout(
                                            widthDp = defaultExpandedWidthDp.roundToInt(),
                                            collapsedRail = false,
                                        )
                                    }
                                },
                            )
                        }
                        .pointerInput(maxExpandedWidthDp, persistedExpandedDp, config.sidebarCollapsedRail) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    isDraggingDivider = true
                                    dragCurrentWidthDp = if (config.sidebarCollapsedRail) railWidthDp else persistedExpandedDp
                                    lastBelowThreshold = dragCurrentWidthDp < snapThresholdDp
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                },
                                onHorizontalDrag = { change, _ ->
                                    change.consume()
                                    val coords = handleCoords ?: return@detectHorizontalDragGestures
                                    val rootX = coords.localToRoot(change.position).x
                                    val rawDp = with(density) { (rootX - splitRootLeftPx).toDp().value }
                                    val clamped = rawDp.coerceIn(railWidthDp, maxExpandedWidthDp)
                                    dragCurrentWidthDp = clamped
                                    val nowBelow = clamped < snapThresholdDp
                                    if (nowBelow != lastBelowThreshold) {
                                        lastBelowThreshold = nowBelow
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                },
                                onDragEnd = {
                                    val collapse = dragCurrentWidthDp < snapThresholdDp
                                    val nextWidth = if (collapse) {
                                        persistedExpandedDp.roundToInt()
                                    } else {
                                        dragCurrentWidthDp.coerceIn(minExpandedWidthDp, maxExpandedWidthDp).roundToInt()
                                    }
                                    isDraggingDivider = false
                                    scope.launch {
                                        configStore.setSidebarLayout(
                                            widthDp = nextWidth,
                                            collapsedRail = collapse,
                                        )
                                    }
                                },
                                onDragCancel = {
                                    isDraggingDivider = false
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(pillWidth)
                            .height(pillHeight)
                            .clip(RoundedCornerShape(999.dp))
                            .background(pillColor),
                    )
                }

                // 拖拽中实时宽度 / 磁吸收起提示徽标
                AnimatedVisibility(
                    visible = isDraggingDivider,
                    enter = fadeIn(tween(110)),
                    exit = fadeOut(tween(110)),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = (animatedWidthDp + 14f).dp),
                ) {
                    val willCollapse = dragCurrentWidthDp < snapThresholdDp
                    val badgeText = when {
                        willCollapse && config.sidebarCollapsedRail -> "继续右拖展开"
                        willCollapse -> "松手切为图标 Rail"
                        else -> "${dragCurrentWidthDp.roundToInt()} dp"
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (willCollapse) extColors.brandWarm else extColors.cardSurface,
                        border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.5f)),
                        shadowElevation = 6.dp,
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = if (willCollapse) {
                                if (extColors.isDark) Color(0xFF161412) else Color(0xFFFAF7F2)
                            } else {
                                extColors.brandWarm
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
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
                    onCollapseToRail = null,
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
    onCollapseToRail: (() -> Unit)?,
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
        // 顶栏标题 + 管理按钮 + 宽屏一键收起为图标 Rail
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "工具箱",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                YorozuyaGhostIconButton(
                    icon = Icons.Outlined.Tune,
                    contentDescription = "管理工具开关与首页快捷位",
                    onClick = onOpenManager,
                    size = 32.dp,
                )
                if (onCollapseToRail != null) {
                    YorozuyaGhostIconButton(
                        icon = Icons.AutoMirrored.Outlined.MenuOpen,
                        contentDescription = "收起为图标 Rail",
                        onClick = onCollapseToRail,
                        size = 32.dp,
                    )
                }
            }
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
                        text = "屏幕翻译",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    )
                    Text(
                        text = if (screenLensActive) "已开启" else "悬浮球译屏",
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
            text = "AI 自制小工具",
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

/**
 * 收起态 56dp 超窄图标 Rail（方案 B）：
 * 保留单手盲切工具与一键唤起屏幕翻译能力，同时把 624dp+ 宽阔空间让给右侧工作台；
 * 点击顶部展开钮或拖动中缝向右即可恢复完整目录侧栏。
 */
@Composable
private fun PocketToolsIconRail(
    enabledDescriptors: List<PocketToolDescriptor>,
    activeToolId: String?,
    screenLensActive: Boolean,
    onExpandSidebar: () -> Unit,
    onOpenScreenLens: () -> Unit,
    onClickTool: (PocketToolDescriptor) -> Unit,
    onOpenCreator: () -> Unit,
    onOpenManager: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // 顶部一键展开完整侧栏按钮
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(extColors.brandWarm.copy(alpha = 0.14f))
                .border(1.dp, extColors.brandWarm.copy(alpha = 0.36f), RoundedCornerShape(10.dp))
                .yorozuyaClickable(pressedScale = 0.94f, haptic = true, onClick = onExpandSidebar),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "展开工具箱侧栏",
                tint = extColors.brandWarm,
                modifier = Modifier.size(19.dp),
            )
        }

        HorizontalDivider(
            modifier = Modifier
                .width(24.dp)
                .padding(vertical = 2.dp),
            color = extColors.hairline,
        )

        // 屏幕翻译快捷入口
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (screenLensActive) extColors.success.copy(alpha = 0.16f) else extColors.cardSurface,
                )
                .border(
                    1.dp,
                    if (screenLensActive) extColors.success.copy(alpha = 0.42f) else extColors.hairline,
                    RoundedCornerShape(10.dp),
                )
                .yorozuyaClickable(pressedScale = 0.94f, haptic = true, onClick = onOpenScreenLens),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.CenterFocusWeak,
                contentDescription = "屏幕翻译",
                tint = if (screenLensActive) extColors.success else extColors.brandWarm,
                modifier = Modifier.size(18.dp),
            )
        }

        // + AI 自制小工具
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.primary)
                .yorozuyaClickable(pressedScale = 0.94f, haptic = true, onClick = onOpenCreator),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Add,
                contentDescription = "AI 自制小工具",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(18.dp),
            )
        }

        // 分组工具图标列表（选中项带左侧 2.5dp 暖琥珀竖标）
        BuiltinToolGroup.entries.forEach { grp ->
            val items = enabledDescriptors.filter { it.group == grp }
            if (items.isNotEmpty()) {
                HorizontalDivider(
                    modifier = Modifier
                        .width(24.dp)
                        .padding(vertical = 2.dp),
                    color = extColors.hairline,
                )
                items.forEach { desc ->
                    val selected = desc.id == activeToolId
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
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
                                .background(
                                    if (selected) extColors.brandWarm.copy(alpha = 0.14f) else Color.Transparent,
                                )
                                .border(
                                    1.dp,
                                    if (selected) extColors.brandWarm.copy(alpha = 0.36f) else Color.Transparent,
                                    RoundedCornerShape(10.dp),
                                )
                                .yorozuyaClickable(pressedScale = 0.94f, haptic = true) { onClickTool(desc) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = pocketToolIcon(desc.iconKey),
                                contentDescription = desc.title,
                                tint = if (selected) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier
                .width(24.dp)
                .padding(vertical = 2.dp),
            color = extColors.hairline,
        )

        // 底部工具管理入口
        YorozuyaGhostIconButton(
            icon = Icons.Outlined.Tune,
            contentDescription = "管理工具开关与首页快捷位",
            onClick = onOpenManager,
            size = 34.dp,
        )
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
        title = "管理小工具",
        subtitle = "排序前 3 项会置顶到首页快捷位",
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
                    Text("首页快捷位", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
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
                    Text("首页显示屏幕翻译", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                    YorozuyaSwitch(
                        checked = config.showScreenLensOnHome,
                        onCheckedChange = { scope.launch { configStore.setShowScreenLensOnHome(it) } },
                    )
                }
            }

            YorozuyaSectionLabel("工具开关与排序")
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
