package dev.yorozuya.app.tools.vault

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import dev.yorozuya.app.core.ai.AiMediaAttachment
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.tools.pocket.AssistFieldSchema
import dev.yorozuya.app.tools.pocket.PersonalAddressCard
import dev.yorozuya.app.tools.pocket.PocketToolAiAssistCard
import dev.yorozuya.app.tools.pocket.PocketToolAiAssistEngine
import dev.yorozuya.app.tools.pocket.ToolAssistModelMode
import dev.yorozuya.app.tools.pocket.ToolAssistRuntime
import dev.yorozuya.app.tools.pocket.copyPocketText
import dev.yorozuya.app.tools.pocket.readCompressedJpegPages
import dev.yorozuya.app.tools.pocket.renderPdfPagesToBitmaps
import dev.yorozuya.app.ui.components.LightboxDetailField
import dev.yorozuya.app.ui.components.LightboxMediaItem
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaGhostIconButton
import dev.yorozuya.app.ui.components.YorozuyaImageLightbox
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaLabeledField
import dev.yorozuya.app.ui.components.YorozuyaMarkdown
import dev.yorozuya.app.ui.components.YorozuyaSegmentedBar
import dev.yorozuya.app.ui.components.YorozuyaSwitch
import dev.yorozuya.app.ui.components.YorozuyaTextField
import dev.yorozuya.app.ui.components.yorozuyaClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.min

/**
 * 「证件夹」工具主工作台（方向 C：三层压叠左右扇形微露可滑卡包 + 极简档案目录 + 3D 翻面详情）。
 */
@Composable
internal fun DocumentVaultPane(
    vaultStore: DocumentVaultStore,
    personalCard: PersonalAddressCard,
    onSavePersonalCard: (PersonalAddressCard) -> Unit,
    assistRuntime: ToolAssistRuntime? = null,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()
    val state by vaultStore.stateFlow.collectAsState()

    val activeItems = remember(state.items) { state.items.filter { it.deletedAt == null } }
    val cards = remember(activeItems) { activeItems.filter { it.kind == VaultItemKind.CARD } }
    val files = remember(activeItems) { activeItems.filter { it.kind == VaultItemKind.FILE } }
    val hasSamples = remember(activeItems) { activeItems.any { it.isSample } }

    var selectedItemId by remember { mutableStateOf<String?>(null) }
    val selectedItem = remember(activeItems, selectedItemId) {
        activeItems.firstOrNull { it.id == selectedItemId }
    }
    var cardIndex by remember { mutableIntStateOf(0) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showSecurityDialog by remember { mutableStateOf(false) }

    // 生物识别 / 系统锁屏保护态
    var unlocked by remember(state.biometricLockEnabled) { mutableStateOf(!state.biometricLockEnabled) }
    val credentialLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            unlocked = true
        }
    }

    fun requestSystemUnlock() {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        @Suppress("DEPRECATION")
        val intent = km?.createConfirmDeviceCredentialIntent("解锁证件夹", "请验证指纹、面容或锁屏密码")
        if (intent != null) {
            credentialLauncher.launch(intent)
        } else {
            unlocked = true
            Toast.makeText(context, "本机未设置锁屏密码，已直接解锁", Toast.LENGTH_SHORT).show()
        }
    }

    // 浏览证件夹时按开关动态施加 FLAG_SECURE 防截屏，离开后自动恢复
    DisposableEffect(state.flagSecureEnabled) {
        val activity = context.findVaultActivity()
        val window = activity?.window
        val hadSecure = ((window?.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_SECURE) != 0
        if (state.flagSecureEnabled) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (state.flagSecureEnabled && !hadSecure) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    BackHandler(enabled = selectedItem != null) {
        selectedItemId = null
    }

    if (state.biometricLockEnabled && !unlocked) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(extColors.cardSurface)
                    .border(1.dp, extColors.hairline, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Lock, null, tint = extColors.brandWarm, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text("证件夹已锁定", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            Spacer(Modifier.height(14.dp))
            YorozuyaIvoryButton(
                text = "验证解锁",
                height = 38.dp,
                onClick = { requestSystemUnlock() },
            )
        }
        return
    }

    if (selectedItem != null) {
        VaultItemDetailView(
            item = selectedItem,
            vaultStore = vaultStore,
            personalCard = personalCard,
            onSavePersonalCard = onSavePersonalCard,
            assistRuntime = assistRuntime,
            onBack = { selectedItemId = null },
            onDeleted = { selectedItemId = null },
        )
    } else {
        if (cards.isNotEmpty() && cardIndex >= cards.size) {
            cardIndex = 0
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // 极简顶操作条
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    YorozuyaGhostIconButton(
                        icon = Icons.Outlined.Lock,
                        contentDescription = "本机安全设置",
                        tint = if (state.biometricLockEnabled) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = { showSecurityDialog = true },
                    )
                    if (hasSamples) {
                        YorozuyaGhostButton(
                            text = "清空示例",
                            height = 30.dp,
                            onClick = {
                                scope.launch {
                                    vaultStore.clearSampleItems()
                                    Toast.makeText(context, "已清空示例数据", Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    }
                }
                YorozuyaIvoryButton(
                    text = "添加",
                    icon = Icons.Outlined.Add,
                    height = 34.dp,
                    onClick = { showAddDialog = true },
                )
            }

            // 上方：三层压叠左右扇形微露可滑卡包
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "证件卡",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (cards.isNotEmpty()) {
                        Text(
                            text = "${cardIndex + 1} / ${cards.size}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        )
                    }
                }

                if (cards.isEmpty()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(140.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .yorozuyaClickable(pressedScale = 0.98f) { showAddDialog = true },
                        shape = RoundedCornerShape(16.dp),
                        color = extColors.cardSurface,
                        border = BorderStroke(1.dp, extColors.hairline),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(Icons.Outlined.Add, null, tint = extColors.brandWarm, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.height(6.dp))
                            Text("添加第一张证件卡", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    StackedFannedCardDeck(
                        cards = cards,
                        vaultStore = vaultStore,
                        activeIndex = cardIndex,
                        onIndexChange = { cardIndex = it },
                        onOpenCard = { item -> selectedItemId = item.id },
                    )
                }
            }

            // 下方：极简档案目录列表
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "重要文件",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${files.size} 份",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                }

                if (files.isEmpty()) {
                    Text(
                        text = "暂无重要文件，点右上角「添加」录入合同或 PDF。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = extColors.hairline)
                        files.forEach { fileItem ->
                            VaultFileArchiveRow(
                                item = fileItem,
                                onClick = { selectedItemId = fileItem.id },
                                onQuickDownload = {
                                    scope.launch {
                                        vaultStore.exportOriginalsToDownloads(fileItem)
                                            .onSuccess { count ->
                                                Toast.makeText(context, "已导出 $count 份原件到 Downloads/Yorozuya", Toast.LENGTH_SHORT).show()
                                            }
                                            .onFailure { err ->
                                                Toast.makeText(context, err.message ?: "导出失败", Toast.LENGTH_SHORT).show()
                                            }
                                    }
                                },
                            )
                            HorizontalDivider(color = extColors.hairline.copy(alpha = 0.55f))
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddVaultItemDialog(
            assistRuntime = assistRuntime,
            onDismiss = { showAddDialog = false },
            onCreate = { kind, title, eyebrow, theme, expiry, uris ->
                scope.launch {
                    vaultStore.createItemFromUris(kind, title, eyebrow, theme, expiry, uris)
                        .onSuccess { created ->
                            showAddDialog = false
                            selectedItemId = created.id
                            Toast.makeText(context, "已离线存入本机证件夹", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { err ->
                            Toast.makeText(context, "保存失败：${err.message}", Toast.LENGTH_SHORT).show()
                        }
                }
            },
        )
    }

    if (showSecurityDialog) {
        VaultSecurityDialog(
            biometricEnabled = state.biometricLockEnabled,
            flagSecureEnabled = state.flagSecureEnabled,
            onDismiss = { showSecurityDialog = false },
            onSave = { bio, sec ->
                scope.launch {
                    vaultStore.setSecurityOptions(bio, sec)
                    showSecurityDialog = false
                    Toast.makeText(context, "已更新本机安全设置", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
}

/**
 * 三层压叠 + 左右扇形微露 + 实体抽塞洗牌回底的叠卡组件：
 * - 外层严格 clipToBounds，杜绝双栏/折叠屏下卡片越界盖到左侧边栏；
 * - 滑动切卡采用「抽出 → 中点换层 → 背面弹性塞回卡底」两段连续物理轨迹，无半透明脏影与硬切感。
 */
@Composable
private fun StackedFannedCardDeck(
    cards: List<VaultDocumentItem>,
    vaultStore: DocumentVaultStore,
    activeIndex: Int,
    onIndexChange: (Int) -> Unit,
    onOpenCard: (VaultDocumentItem) -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dragX = remember { Animatable(0f) }
    val tuckOffsetX = remember { Animatable(0f) }
    var tuckingCardId by remember { mutableStateOf<String?>(null) }
    var isSettling by remember { mutableStateOf(false) }

    val swipeThresholdPx = with(density) { 50.dp.toPx() }
    val maxDragPx = with(density) { 104.dp.toPx() }
    val peekOutPx = with(density) { 92.dp.toPx() }

    val n = cards.size
    val dragProgress = min(1f, abs(dragX.value) / with(density) { 96.dp.toPx() })

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clipToBounds(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(222.dp)
                .clipToBounds()
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .pointerInput(n, activeIndex, isSettling) {
                    if (n <= 1 || isSettling) return@pointerInput
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { _, dragAmount ->
                            scope.launch {
                                // 接近边界时增加阻尼，手感更像实体卡片
                                val resistance = if (abs(dragX.value) > swipeThresholdPx) 0.45f else 0.92f
                                val next = (dragX.value + dragAmount * resistance).coerceIn(-maxDragPx, maxDragPx)
                                dragX.snapTo(next)
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                dragX.animateTo(
                                    0f,
                                    spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
                                )
                            }
                        },
                        onDragEnd = {
                            val current = dragX.value
                            if (abs(current) > swipeThresholdPx) {
                                val dir = if (current < 0f) -1f else 1f
                                val outgoingId = cards[activeIndex].id
                                val nextIdx = if (dir < 0f) (activeIndex + 1) % n else (activeIndex - 1 + n) % n
                                isSettling = true
                                scope.launch {
                                    try {
                                        // 1. 顺势滑出到舒适峰值（不越出容器边界）
                                        dragX.animateTo(
                                            dir * peekOutPx,
                                            tween(durationMillis = 110, easing = FastOutSlowInEasing),
                                        )
                                        // 2. 中点换层：旧卡切到底层，按新槽位基准补偿偏移确保 0px 跳变
                                        val nextSlotOfOutgoing = (activeIndex - nextIdx + n) % n
                                        val backBaseX = when (nextSlotOfOutgoing) {
                                            1 -> with(density) { 12.dp.toPx() }
                                            else -> with(density) { -12.dp.toPx() }
                                        }
                                        tuckingCardId = outgoingId
                                        tuckOffsetX.snapTo(dir * peekOutPx - backBaseX)
                                        onIndexChange(nextIdx)
                                        dragX.snapTo(0f)
                                        // 3. 旧卡在新顶卡背面弹性滑回卡叠底部槽位
                                        tuckOffsetX.animateTo(
                                            0f,
                                            spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
                                        )
                                    } finally {
                                        tuckingCardId = null
                                        isSettling = false
                                    }
                                }
                            } else {
                                scope.launch {
                                    dragX.animateTo(
                                        0f,
                                        spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
                                    )
                                }
                            }
                        },
                    )
                },
        ) {
            // 从底到顶绘制（最多 3 层；若 4+ 张卡正在洗牌回底，则在最底层补绘正在塞回的旧卡）
            val visibleSlots = min(3, n)
            val visibleIndices = (0 until visibleSlots).map { (activeIndex + it) % n }.toSet()
            val extraTuckCard = tuckingCardId?.let { id ->
                cards.firstOrNull { it.id == id }?.takeIf { c -> cards.indexOf(c) !in visibleIndices }
            }
            if (extraTuckCard != null) {
                val extraBaseX = with(density) { -12.dp.toPx() }
                val extraBaseY = with(density) { 19.dp.toPx() }
                val extraProgress = (abs(tuckOffsetX.value) / peekOutPx).coerceIn(0f, 1f)
                VaultCardFace(
                    item = extraTuckCard,
                    vaultStore = vaultStore,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .graphicsLayer {
                            translationX = extraBaseX + tuckOffsetX.value
                            translationY = extraBaseY * (1f - extraProgress * 0.5f)
                            rotationZ = -2.0f + (tuckOffsetX.value / with(density) { 26.dp.toPx() }).coerceIn(-4.5f, 4.5f) * extraProgress
                            scaleX = 0.90f + 0.07f * extraProgress
                            scaleY = 0.90f + 0.07f * extraProgress
                            alpha = (0.88f + 0.12f * extraProgress) * extraProgress.coerceIn(0f, 1f)
                        },
                )
            }
            for (slot in (visibleSlots - 1) downTo 0) {
                val itemIdx = (activeIndex + slot) % n
                val card = cards[itemIdx]
                val isTucking = card.id == tuckingCardId

                val baseX = when (slot) {
                    0 -> 0f
                    1 -> with(density) { 12.dp.toPx() }
                    else -> with(density) { -12.dp.toPx() }
                }
                val baseY = when (slot) {
                    0 -> 0f
                    1 -> with(density) { 10.dp.toPx() }
                    else -> with(density) { 19.dp.toPx() }
                }
                val baseRot = when (slot) {
                    0 -> 0f
                    1 -> 2.0f
                    else -> -2.0f
                }
                val baseScale = when (slot) {
                    0 -> 1f
                    1 -> 0.95f
                    else -> 0.90f
                }
                val baseAlpha = when (slot) {
                    0 -> 1f
                    1 -> 0.96f
                    else -> 0.88f
                }

                val targetSlot = (slot - 1).coerceAtLeast(0)
                val targetX = when (targetSlot) {
                    0 -> 0f
                    1 -> with(density) { 12.dp.toPx() }
                    else -> with(density) { -12.dp.toPx() }
                }
                val targetY = when (targetSlot) {
                    0 -> 0f
                    1 -> with(density) { 10.dp.toPx() }
                    else -> with(density) { 19.dp.toPx() }
                }
                val targetRot = when (targetSlot) {
                    0 -> 0f
                    1 -> 2.0f
                    else -> -2.0f
                }
                val targetScale = when (targetSlot) {
                    0 -> 1f
                    1 -> 0.95f
                    else -> 0.90f
                }

                val tuckProgress = if (isTucking) (abs(tuckOffsetX.value) / peekOutPx).coerceIn(0f, 1f) else 0f

                val curX = when {
                    slot == 0 -> dragX.value
                    isTucking -> baseX + tuckOffsetX.value
                    else -> baseX + (targetX - baseX) * dragProgress
                }
                val curY = when {
                    slot == 0 -> abs(dragX.value) * 0.04f
                    isTucking -> baseY * (1f - tuckProgress * 0.5f)
                    else -> baseY + (targetY - baseY) * dragProgress
                }
                val curRot = when {
                    slot == 0 -> (dragX.value / with(density) { 26.dp.toPx() }).coerceIn(-4.5f, 4.5f)
                    isTucking -> baseRot + (tuckOffsetX.value / with(density) { 26.dp.toPx() }).coerceIn(-4.5f, 4.5f) * tuckProgress
                    else -> baseRot + (targetRot - baseRot) * dragProgress
                }
                val curScale = when {
                    slot == 0 -> 1f - dragProgress * 0.03f
                    isTucking -> baseScale + (0.97f - baseScale) * tuckProgress
                    else -> baseScale + (targetScale - baseScale) * dragProgress
                }
                val curAlpha = when {
                    slot == 0 -> 1f
                    isTucking -> baseAlpha + (1f - baseAlpha) * tuckProgress
                    else -> baseAlpha + (1f - baseAlpha) * dragProgress * 0.5f
                }

                VaultCardFace(
                    item = card,
                    vaultStore = vaultStore,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .graphicsLayer {
                            translationX = curX
                            translationY = curY
                            rotationZ = curRot
                            scaleX = curScale
                            scaleY = curScale
                            alpha = curAlpha
                        }
                        .then(
                            if (slot == 0) {
                                Modifier
                                    .clip(RoundedCornerShape(17.dp))
                                    .yorozuyaClickable(pressedScale = 0.985f, haptic = true) {
                                        onOpenCard(card)
                                    }
                            } else {
                                Modifier
                            },
                        ),
                )
            }
        }

        if (n > 1) {
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(n) { idx ->
                    val on = idx == activeIndex
                    Box(
                        modifier = Modifier
                            .height(5.dp)
                            .width(if (on) 18.dp else 5.dp)
                            .clip(CircleShape)
                            .background(if (on) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f))
                            .yorozuyaClickable {
                                if (!isSettling) onIndexChange(idx)
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun VaultFileArchiveRow(
    item: VaultDocumentItem,
    onClick: () -> Unit,
    onQuickDownload: () -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val isPdf = item.pages.any { it.mimeType.contains("pdf", ignoreCase = true) }
    val pageLabel = if (item.pages.isEmpty()) "示例" else "${item.pages.size}P"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .yorozuyaClickable(pressedScale = 0.99f) { onClick() }
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 微缩纸页叠影图标
        Box(
            modifier = Modifier.size(width = 34.dp, height = 42.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (item.pages.size > 1) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = 5f
                            translationY = -4f
                            rotationZ = 3f
                        }
                        .clip(RoundedCornerShape(5.dp))
                        .background(extColors.recessedSurface)
                        .border(1.dp, extColors.hairline, RoundedCornerShape(5.dp)),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(5.dp))
                    .background(extColors.cardSurface)
                    .border(1.dp, extColors.hairline, RoundedCornerShape(5.dp))
                    .padding(4.dp),
                contentAlignment = Alignment.BottomStart,
            ) {
                Text(
                    text = if (isPdf) "PDF" else "IMG",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 8.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = extColors.brandWarm,
                )
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOfNotNull(
                    item.expiryDate.takeIf { it.isNotBlank() }?.let { "$it 到期" },
                    item.subtitle.takeIf { it.isNotBlank() && item.expiryDate.isBlank() },
                    pageLabel,
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        YorozuyaGhostIconButton(
            icon = Icons.Outlined.ArrowDownward,
            contentDescription = "下载原件",
            onClick = onQuickDownload,
        )
    }
}

@Composable
private fun VaultItemDetailView(
    item: VaultDocumentItem,
    vaultStore: DocumentVaultStore,
    personalCard: PersonalAddressCard,
    onSavePersonalCard: (PersonalAddressCard) -> Unit,
    assistRuntime: ToolAssistRuntime?,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val vaultState by vaultStore.stateFlow.collectAsState()
    val busyMap by vaultStore.busyByItemId.collectAsState()
    val busyText = busyMap[item.id]
    val appContext = context.applicationContext
    var pageIndex by remember(item.id) { mutableIntStateOf(0) }
    var flipped by remember(item.id) { mutableStateOf(false) }
    var copiedKey by remember(item.id) { mutableStateOf<String?>(null) }
    var showSyncConfirm by remember(item.id) { mutableStateOf(false) }
    var confirmDelete by remember(item.id) { mutableStateOf(false) }
    var showEditDialog by remember(item.id) { mutableStateOf(false) }
    var showAiSkinDialog by remember(item.id) { mutableStateOf(false) }
    var qaQuestion by remember(item.id) { mutableStateOf("") }
    var lightboxStartIndex by remember(item.id) { mutableStateOf<Int?>(null) }

    val renderedPdfPages by produceState<Map<String, List<Bitmap>>>(
        initialValue = emptyMap(),
        item.id,
        item.pages,
    ) {
        val pdfPages = item.pages.filter { it.mimeType.contains("pdf", ignoreCase = true) }
        if (pdfPages.isEmpty()) {
            value = emptyMap()
        } else {
            value = withContext(Dispatchers.IO) {
                buildMap {
                    pdfPages.forEach { page ->
                        val file = vaultStore.resolvePageFile(page)
                        if (file.exists()) {
                            put(page.id, renderPdfPagesToBitmaps(context, Uri.fromFile(file), maxPages = 12))
                        }
                    }
                }
            }
        }
    }

    val lightboxItems = remember(item.id, item.pages, renderedPdfPages) {
        buildList {
            item.pages.forEach { page ->
                val f = vaultStore.resolvePageFile(page)
                if (!f.exists()) return@forEach
                if (page.mimeType.contains("pdf", ignoreCase = true)) {
                    val bitmaps = renderedPdfPages[page.id].orEmpty()
                    bitmaps.forEachIndexed { pdfIdx, bmp ->
                        add(
                            LightboxMediaItem(
                                model = bmp,
                                label = "${item.title} · PDF 第 ${pdfIdx + 1} 页",
                            ),
                        )
                    }
                } else {
                    add(
                        LightboxMediaItem(
                            model = f,
                            label = "${item.title} · ${page.label}",
                        ),
                    )
                }
            }
        }
    }

    val flipAngle by animateFloatAsState(
        targetValue = if (flipped) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "vaultCardFlip",
    )

    LaunchedEffect(copiedKey) {
        if (copiedKey != null) {
            delay(1300)
            copiedKey = null
        }
    }

    val syncPatches = remember(item.extractedFields) {
        DocumentVaultEngine.extractAddressCardPatches(item.extractedFields)
    }

    suspend fun extractOcrForItem(): String {
        if (assistRuntime == null) return ""
        val texts = mutableListOf<String>()
        item.pages.take(3).forEach { page ->
            val file = vaultStore.resolvePageFile(page)
            if (file.exists()) {
                val uri = Uri.fromFile(file)
                assistRuntime.onExtractLocalOcr(uri).onSuccess { t ->
                    if (t.isNotBlank()) texts += t.trim()
                }
            }
        }
        return texts.joinToString("\n---\n")
    }

    fun triggerAiExtract() {
        val rt = assistRuntime
        if (rt == null) {
            Toast.makeText(context, "AI 引擎未就绪", Toast.LENGTH_SHORT).show()
            return
        }
        vaultStore.launchItemTask(item.id, "AI 正在识别字段…") {
            val mode = PocketToolAiAssistEngine.resolveAssistMode(rt.config)
            val useLocalOcr = mode == ToolAssistModelMode.ON_DEVICE_LOCAL && !rt.config.toolAssistLocalVision
            var ocrText = ""
            val attachments = mutableListOf<AiMediaAttachment>()
            if (item.pages.isNotEmpty()) {
                if (useLocalOcr) {
                    ocrText = extractOcrForItem()
                } else {
                    withContext(Dispatchers.IO) {
                        item.pages.take(3).forEach { page ->
                            val f = vaultStore.resolvePageFile(page)
                            if (f.exists()) {
                                val pagesBytes = readCompressedJpegPages(appContext, Uri.fromFile(f), maxPdfPages = 3)
                                pagesBytes.forEachIndexed { idx, bytes ->
                                    if (attachments.size < 4) {
                                        attachments += AiMediaAttachment("image/jpeg", bytes, "${f.nameWithoutExtension}_${idx + 1}.jpg")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val (sys, user) = DocumentVaultEngine.buildExtractPrompts(item, ocrText)
            val res = rt.onAskAssistAi(sys, user, attachments)
            res.onSuccess { raw ->
                DocumentVaultEngine.parseExtractResponse(raw)
                    .onSuccess { extracted ->
                        vaultStore.applyAiExtraction(item.id, extracted)
                        Toast.makeText(appContext, "已提取 ${extracted.fields.size} 项字段", Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { err -> Toast.makeText(appContext, "解析失败：${err.message}", Toast.LENGTH_SHORT).show() }
            }.onFailure { err ->
                Toast.makeText(appContext, err.message ?: "AI 识别失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 顶栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                YorozuyaGhostIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回证件夹",
                    onClick = onBack,
                )
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                YorozuyaGhostButton(
                    text = "编辑",
                    height = 30.dp,
                    onClick = { showEditDialog = true },
                )
                YorozuyaGhostIconButton(
                    icon = Icons.Outlined.DeleteOutline,
                    contentDescription = "删除",
                    onClick = { confirmDelete = true },
                )
            }
        }

        // 证件卡样式：实时卡面预览 + 一行快捷换肤色点 & AI 定制入口
        if (item.kind == VaultItemKind.CARD) {
            VaultCardFace(
                item = item,
                vaultStore = vaultStore,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp),
            )
            VaultInlineStyleBar(
                item = item,
                onSelectTheme = { nextTheme ->
                    scope.launch {
                        vaultStore.updateItemSkin(
                            itemId = item.id,
                            cardTheme = nextTheme,
                            customSkin = null,
                        )
                    }
                },
                onOpenAiStudio = { showAiSkinDialog = true },
            )
        }

        // 原图 / PDF / 3D 翻面预览舞台
        val canFlipTwoSides = (item.pages.size == 2 && item.pages.none { it.mimeType.contains("pdf", ignoreCase = true) }) ||
            (item.isSample && item.kind == VaultItemKind.CARD)
        val showingBack = flipAngle > 90f
        val activePageIdx = when {
            item.pages.isEmpty() -> 0
            canFlipTwoSides -> if (showingBack) 1 else 0
            else -> pageIndex.coerceIn(0, item.pages.lastIndex)
        }
        val pageToShow = item.pages.getOrNull(activePageIdx)
        val isPdfStage = pageToShow?.mimeType?.contains("pdf", ignoreCase = true) == true
        val canOpenLightbox = lightboxItems.isNotEmpty()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .graphicsLayer {
                    rotationY = flipAngle
                    cameraDistance = 14f * density.density
                }
                .clip(RoundedCornerShape(16.dp))
                .yorozuyaClickable(pressedScale = 0.99f) {
                    when {
                        canFlipTwoSides -> flipped = !flipped
                        canOpenLightbox -> lightboxStartIndex = activePageIdx.coerceIn(0, lightboxItems.lastIndex)
                    }
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { if (showingBack) rotationY = 180f },
            ) {
                if (pageToShow != null && isPdfStage) {
                    val pdfBmp = renderedPdfPages[pageToShow.id]?.firstOrNull()
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(16.dp),
                        color = extColors.cardSurface,
                        border = BorderStroke(1.dp, extColors.hairline),
                    ) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            if (pdfBmp != null) {
                                Image(
                                    bitmap = pdfBmp.asImageBitmap(),
                                    contentDescription = pageToShow.label,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(10.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                )
                            } else {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.dp,
                                        color = extColors.brandWarm,
                                    )
                                    Text(
                                        text = "正在渲染 PDF 预览…",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                } else if (pageToShow != null) {
                    val file = vaultStore.resolvePageFile(pageToShow)
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(16.dp),
                        color = extColors.cardSurface,
                        border = BorderStroke(1.dp, extColors.hairline),
                    ) {
                        AsyncImage(
                            model = file,
                            contentDescription = pageToShow.label,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    VaultCardFace(
                        item = if (showingBack) {
                            item.copy(
                                eyebrow = "${item.eyebrow} · 背面",
                                title = item.extractedFields.firstOrNull { it.key == "addressJa" }?.value ?: item.title,
                                codeNumber = "本机私有存储",
                            )
                        } else {
                            item
                        },
                        vaultStore = vaultStore,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                if (canOpenLightbox) {
                    if (canFlipTwoSides) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xD6141210),
                            border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                                .size(32.dp)
                                .clip(CircleShape)
                                .yorozuyaClickable(pressedScale = 0.92f, haptic = true) {
                                    lightboxStartIndex = activePageIdx.coerceIn(0, lightboxItems.lastIndex)
                                },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.CenterFocusWeak,
                                    contentDescription = "查看大图",
                                    tint = Color(0xFFEFE9DE),
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xCC141210),
                            border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CenterFocusWeak,
                                    contentDescription = null,
                                    tint = extColors.brandWarm,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = if (isPdfStage) "查看 PDF (${lightboxItems.size} 页)" else "查看大图",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color(0xFFEFE9DE),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 页码 / 正反面控制栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val stageMetaLabel = when {
                item.pages.isEmpty() -> "示例"
                isPdfStage && lightboxItems.size > 1 -> "PDF · 共 ${lightboxItems.size} 页"
                isPdfStage -> "PDF"
                else -> "共 ${item.pages.size} 页"
            }
            Text(
                text = stageMetaLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (canFlipTwoSides) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    YorozuyaGhostButton(
                        text = if (flipped) "看正面" else "翻到背面",
                        height = 30.dp,
                        onClick = { flipped = !flipped },
                    )
                }
            } else if (item.pages.size > 2) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    YorozuyaGhostButton(
                        text = "上一页",
                        height = 28.dp,
                        enabled = pageIndex > 0,
                        onClick = { pageIndex = (pageIndex - 1).coerceAtLeast(0) },
                    )
                    Text(
                        text = "${pageIndex + 1}/${item.pages.size}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    )
                    YorozuyaGhostButton(
                        text = "下一页",
                        height = 28.dp,
                        enabled = pageIndex < item.pages.lastIndex,
                        onClick = { pageIndex = (pageIndex + 1).coerceAtMost(item.pages.lastIndex) },
                    )
                }
            }
        }

        // 主操作栏：下载原件 / 导出 PDF / AI 识别
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            YorozuyaIvoryButton(
                text = "下载原件",
                icon = Icons.Outlined.ArrowDownward,
                height = 38.dp,
                enabled = busyText == null,
                onClick = {
                    scope.launch {
                        vaultStore.exportOriginalsToDownloads(item)
                            .onSuccess { cnt ->
                                Toast.makeText(context, "已保存 $cnt 份原件到 Downloads/Yorozuya", Toast.LENGTH_SHORT).show()
                            }
                            .onFailure { err -> Toast.makeText(context, err.message ?: "导出失败", Toast.LENGTH_SHORT).show() }
                    }
                },
                modifier = Modifier.weight(1f),
            )
            YorozuyaGhostButton(
                text = "PDF",
                icon = Icons.Outlined.Share,
                height = 38.dp,
                enabled = busyText == null,
                onClick = {
                    scope.launch {
                        vaultStore.exportPdfToCache(item)
                            .onSuccess { pdfFile ->
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/pdf"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching { context.startActivity(Intent.createChooser(share, "分享或保存 PDF")) }
                            }
                            .onFailure { err -> Toast.makeText(context, err.message ?: "导出 PDF 失败", Toast.LENGTH_SHORT).show() }
                    }
                },
            )
            YorozuyaGhostButton(
                text = if (item.extractedFields.isEmpty()) "AI 识别" else "重识",
                icon = Icons.Outlined.AutoAwesome,
                height = 38.dp,
                textColor = extColors.brandWarm,
                borderColor = extColors.brandWarm.copy(alpha = 0.40f),
                enabled = busyText == null,
                onClick = { triggerAiExtract() },
            )
        }

        if (busyText != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = extColors.brandWarm)
                Text(busyText!!, style = MaterialTheme.typography.labelMedium, color = extColors.brandWarm)
            }
        }

        // 文件简介 / AI 摘要
        if (item.aiSummary.isNotBlank()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "文件简介",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = extColors.cardSurface,
                    border = BorderStroke(1.dp, extColors.hairline),
                ) {
                    YorozuyaMarkdown(
                        markdown = item.aiSummary,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }

        // 已提取字段列表 + 一键同步地址卡
        if (item.extractedFields.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "识别字段",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (syncPatches.isNotEmpty()) {
                        YorozuyaGhostButton(
                            text = "同步到地址卡",
                            height = 28.dp,
                            textColor = extColors.brandWarm,
                            borderColor = extColors.brandWarm.copy(alpha = 0.40f),
                            onClick = { showSyncConfirm = !showSyncConfirm },
                        )
                    }
                }

                AnimatedVisibility(visible = showSyncConfirm) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = extColors.brandWarm.copy(alpha = 0.10f),
                        border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.35f)),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "确认将以下 ${syncPatches.size} 项写入「地址 & 片假名卡」？",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = extColors.brandWarm,
                            )
                            syncPatches.forEach { (k, v) ->
                                Text("$k → $v", style = MaterialTheme.typography.bodySmall)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                YorozuyaGhostButton(text = "取消", height = 30.dp, onClick = { showSyncConfirm = false })
                                Spacer(Modifier.width(8.dp))
                                YorozuyaIvoryButton(
                                    text = "确认写入",
                                    height = 30.dp,
                                    onClick = {
                                        val next = personalCard.copy(
                                            nameKanji = syncPatches["nameKanji"] ?: personalCard.nameKanji,
                                            nameKatakana = syncPatches["nameKatakana"] ?: personalCard.nameKatakana,
                                            postalCode = syncPatches["postalCode"] ?: personalCard.postalCode,
                                            addressJa = syncPatches["addressJa"] ?: personalCard.addressJa,
                                            buildingJa = syncPatches["buildingJa"] ?: personalCard.buildingJa,
                                            phone = syncPatches["phone"] ?: personalCard.phone,
                                        )
                                        onSavePersonalCard(next)
                                        showSyncConfirm = false
                                        Toast.makeText(context, "已同步写入地址 & 片假名卡", Toast.LENGTH_SHORT).show()
                                    },
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = extColors.hairline)
                item.extractedFields.forEach { field ->
                    val isCopied = copiedKey == field.key
                    val isPlaceField = listOf("address", "地址", "酒店", "医院", "诊所", "住址", "location", "hotel").any { kw ->
                        field.key.contains(kw, ignoreCase = true) || field.label.contains(kw, ignoreCase = true)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .yorozuyaClickable {
                                copyPocketText(context, field.value, "已复制：${field.label}")
                                copiedKey = field.key
                            }
                            .padding(vertical = 10.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = field.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .widthIn(min = 72.dp, max = 108.dp)
                                .padding(top = 1.dp),
                        )
                        Spacer(Modifier.width(16.dp))
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Text(
                                text = field.value,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (isPlaceField && field.value.isNotBlank()) {
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Outlined.LocationOn,
                                    contentDescription = "在 Google Maps 查看",
                                    tint = extColors.brandWarm,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .yorozuyaClickable {
                                            val url = dev.yorozuya.app.core.places.PlaceRepository.buildGoogleMapsQueryUrl(field.value)
                                            runCatching {
                                                context.startActivity(
                                                    android.content.Intent(
                                                        android.content.Intent.ACTION_VIEW,
                                                        android.net.Uri.parse(url),
                                                    ),
                                                )
                                            }.onFailure {
                                                Toast.makeText(context, "未找到可用的地图应用", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = if (isCopied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                                contentDescription = "复制",
                                tint = if (isCopied) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    HorizontalDivider(color = extColors.hairline.copy(alpha = 0.55f))
                }
            }
        }

        // 文件类支持条款速问（多轮持久化保存）
        if (item.kind == VaultItemKind.FILE && assistRuntime != null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (item.qaHistory.isEmpty()) "条款速问" else "条款速问 · ${item.qaHistory.size} 条",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (item.qaHistory.isNotEmpty()) {
                        YorozuyaGhostButton(
                            text = "清空记录",
                            height = 26.dp,
                            onClick = {
                                scope.launch { vaultStore.clearQaHistory(item.id) }
                            },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    YorozuyaTextField(
                        value = qaQuestion,
                        onValueChange = { qaQuestion = it },
                        placeholder = "例如：解约要提前多久通知？",
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    YorozuyaIvoryButton(
                        text = "问 AI",
                        height = 38.dp,
                        enabled = busyText == null && qaQuestion.isNotBlank(),
                        onClick = {
                            val q = qaQuestion.trim()
                            vaultStore.launchItemTask(item.id, "正在查阅文件条款…") {
                                val mode = PocketToolAiAssistEngine.resolveAssistMode(assistRuntime.config)
                                val useLocalOcr = mode == ToolAssistModelMode.ON_DEVICE_LOCAL && !assistRuntime.config.toolAssistLocalVision
                                val ocr = extractOcrForItem()
                                val attachments = mutableListOf<AiMediaAttachment>()
                                if (!useLocalOcr && item.pages.isNotEmpty()) {
                                    withContext(Dispatchers.IO) {
                                        item.pages.take(3).forEach { page ->
                                            val f = vaultStore.resolvePageFile(page)
                                            if (f.exists()) {
                                                val pagesBytes = readCompressedJpegPages(appContext, Uri.fromFile(f), maxPdfPages = 3)
                                                pagesBytes.forEachIndexed { idx, bytes ->
                                                    if (attachments.size < 4) {
                                                        attachments += AiMediaAttachment(
                                                            mimeType = "image/jpeg",
                                                            bytes = bytes,
                                                            fileName = "${f.nameWithoutExtension}_qa_${idx + 1}.jpg",
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                if (ocr.isBlank() && attachments.isEmpty() && item.pages.isNotEmpty()) {
                                    Toast.makeText(appContext, "未能读取到该文件的文字或页面图片", Toast.LENGTH_SHORT).show()
                                    return@launchItemTask
                                }
                                val (sys, user) = DocumentVaultEngine.buildContractQaPrompts(item, q, ocr)
                                val res = assistRuntime.onAskAssistAi(sys, user, attachments)
                                res.onSuccess { ans ->
                                    vaultStore.appendQaEntry(item.id, q, ans)
                                    qaQuestion = ""
                                }.onFailure { err ->
                                    Toast.makeText(appContext, err.message ?: "追问失败", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    )
                }
                item.qaHistory.asReversed().forEach { entry ->
                    androidx.compose.runtime.key(entry.id) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = extColors.cardSurface,
                            border = BorderStroke(1.dp, extColors.hairline),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "问：${entry.question}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = extColors.brandWarm,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .yorozuyaClickable(pressedScale = 0.9f, haptic = true) {
                                                    copyPocketText(context, entry.answer, "已复制回答")
                                                }
                                                .padding(4.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.ContentCopy,
                                                contentDescription = "复制回答",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .yorozuyaClickable(pressedScale = 0.9f, haptic = true) {
                                                    scope.launch { vaultStore.deleteQaEntry(item.id, entry.id) }
                                                }
                                                .padding(4.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Close,
                                                contentDescription = "删除记录",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(color = extColors.hairline.copy(alpha = 0.6f))
                                YorozuyaMarkdown(
                                    markdown = entry.answer,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    lightboxStartIndex?.let { startIdx ->
        val detailFields = remember(item.id, item.extractedFields, item.expiryDate, item.pages.size) {
            buildList {
                if (item.expiryDate.isNotBlank()) {
                    add(LightboxDetailField("到期日", item.expiryDate))
                }
                item.extractedFields.forEach { f ->
                    add(LightboxDetailField(f.label, f.value))
                }
            }
        }
        YorozuyaImageLightbox(
            items = lightboxItems,
            initialIndex = startIdx,
            title = item.title,
            detailFields = detailFields,
            summaryText = item.aiSummary,
            onDownload = {
                scope.launch {
                    vaultStore.exportOriginalsToDownloads(item)
                        .onSuccess { cnt ->
                            Toast.makeText(context, "已保存 $cnt 份原件到 Downloads/Yorozuya", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { err ->
                            Toast.makeText(context, err.message ?: "导出失败", Toast.LENGTH_SHORT).show()
                        }
                }
            },
            onDismissRequest = { lightboxStartIndex = null },
        )
    }

    if (confirmDelete) {
        YorozuyaDialog(
            title = "删除「${item.title}」？",
            onDismissRequest = { confirmDelete = false },
            actions = {
                YorozuyaGhostButton(text = "取消", height = 36.dp, onClick = { confirmDelete = false })
                YorozuyaIvoryButton(
                    text = "删除",
                    height = 36.dp,
                    onClick = {
                        scope.launch {
                            vaultStore.deleteItem(item.id)
                            confirmDelete = false
                            onDeleted()
                            Toast.makeText(context, "已删除", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            },
        ) {
            Text(
                text = "确认从证件夹移除该条目？",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showEditDialog) {
        VaultEditItemDialog(
            item = item,
            vaultStore = vaultStore,
            assistRuntime = assistRuntime,
            onDismiss = { showEditDialog = false },
            onOpenAiStudio = { showAiSkinDialog = true },
            onSave = { kind, title, eyebrow, subtitle, codeNumber, expiryDate, cardTheme, customSkin ->
                scope.launch {
                    vaultStore.updateItemMeta(
                        itemId = item.id,
                        kind = kind,
                        title = title,
                        eyebrow = eyebrow,
                        subtitle = subtitle,
                        codeNumber = codeNumber,
                        expiryDate = expiryDate,
                        cardTheme = cardTheme,
                        customSkin = customSkin,
                    )
                    showEditDialog = false
                    Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    if (showAiSkinDialog) {
        VaultAiSkinStudioDialog(
            item = item,
            vaultStore = vaultStore,
            assistRuntime = assistRuntime,
            skinProviderId = vaultState.skinModelProviderId,
            skinModelOverride = vaultState.skinModelOverride,
            onSaveModelConfig = { pid, override ->
                scope.launch {
                    vaultStore.setSkinModelConfig(pid, override)
                }
            },
            onApplySkin = { custom ->
                scope.launch {
                    vaultStore.updateItemSkin(
                        itemId = item.id,
                        cardTheme = item.cardTheme,
                        customSkin = custom,
                        eyebrowOverride = custom.eyebrow,
                    )
                }
            },
            onResetBuiltin = {
                scope.launch {
                    val (suggestedTheme, _) = DocumentVaultEngine.suggestThemeAndEyebrow(
                        item.title,
                        item.pages.isNotEmpty(),
                    )
                    vaultStore.updateItemSkin(
                        itemId = item.id,
                        cardTheme = suggestedTheme,
                        customSkin = null,
                    )
                }
            },
            onDismiss = { showAiSkinDialog = false },
        )
    }
}

@Composable
private fun AddVaultItemDialog(
    assistRuntime: ToolAssistRuntime? = null,
    onDismiss: () -> Unit,
    onCreate: (
        kind: VaultItemKind,
        title: String,
        eyebrow: String,
        theme: VaultCardTheme,
        expiryDate: String,
        uris: List<Uri>,
    ) -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    var kind by remember { mutableStateOf(VaultItemKind.CARD) }
    var title by remember { mutableStateOf("") }
    var eyebrow by remember { mutableStateOf("") }
    var expiryDate by remember { mutableStateOf("") }
    var manualTheme by remember { mutableStateOf<VaultCardTheme?>(null) }
    var showThemePicker by remember { mutableStateOf(false) }
    var selectedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }

    val (autoTheme, autoEyebrow) = remember(title, selectedUris.size) {
        DocumentVaultEngine.suggestThemeAndEyebrow(title, selectedUris.isNotEmpty())
    }
    val effectiveTheme = manualTheme ?: autoTheme
    val effectiveEyebrow = eyebrow.ifBlank { autoEyebrow }

    val multiPhotoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20),
    ) { uris ->
        if (uris.isNotEmpty()) selectedUris = uris
    }
    val pdfPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) selectedUris = uris
    }

    YorozuyaDialog(
        title = "添加到证件夹",
        onDismissRequest = onDismiss,
        actions = {
            YorozuyaGhostButton(text = "取消", height = 36.dp, onClick = onDismiss)
            YorozuyaIvoryButton(
                text = "存入本机",
                height = 36.dp,
                enabled = title.isNotBlank() || selectedUris.isNotEmpty(),
                onClick = { onCreate(kind, title, effectiveEyebrow, effectiveTheme, expiryDate, selectedUris) },
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (assistRuntime != null) {
                val vaultAddFields = remember(kind, title, eyebrow, expiryDate) {
                    listOf(
                        AssistFieldSchema(
                            key = "kind",
                            label = "类别",
                            currentValue = kind.label,
                            hint = "证件卡或重要文件",
                            options = VaultItemKind.entries.map { it.label },
                        ),
                        AssistFieldSchema("title", "名称", title, "如：护照 / 在留卡 / 租房契约书"),
                        AssistFieldSchema("eyebrow", "眉标", eyebrow, "简短英文或日文眉标，如 PASSPORT · 旅券"),
                        AssistFieldSchema("expiryDate", "到期日", expiryDate, "统一格式 YYYY-MM-DD"),
                    )
                }
                PocketToolAiAssistCard(
                    toolTitle = "添加到证件夹",
                    fields = vaultAddFields,
                    runtime = assistRuntime,
                    placeholder = "粘贴证件/合同文字，或选一张证件照 / PDF 自动识别名称与到期日…",
                    sensitiveLocalHint = true,
                    showReviewButton = false,
                    onApplyPatches = { patches ->
                        patches["kind"]?.let { label ->
                            VaultItemKind.entries.firstOrNull { it.label == label }?.let { kind = it }
                        }
                        patches["title"]?.let { title = it }
                        patches["eyebrow"]?.let { eyebrow = it }
                        patches["expiryDate"]?.let { expiryDate = it }
                    },
                )
            }
            YorozuyaSegmentedBar(
                options = VaultItemKind.entries.map { it.label },
                selectedIndex = VaultItemKind.entries.indexOf(kind),
                onSelect = { idx -> kind = VaultItemKind.entries[idx] },
                modifier = Modifier.fillMaxWidth(),
            )
            YorozuyaLabeledField(
                label = "名称",
                value = title,
                onValueChange = { title = it },
                placeholder = if (kind == VaultItemKind.CARD) "例如：护照 / 在留卡 / 电子证件照" else "例如：租房契约书 / 在留资格 COE",
                singleLine = true,
            )
            YorozuyaLabeledField(
                label = "到期日（可选，YYYY-MM-DD）",
                value = expiryDate,
                onValueChange = { expiryDate = it },
                placeholder = "例如：2027-07-12",
                singleLine = true,
            )
            if (kind == VaultItemKind.CARD) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .yorozuyaClickable { showThemePicker = !showThemePicker },
                    shape = RoundedCornerShape(12.dp),
                    color = extColors.brandWarm.copy(alpha = 0.11f),
                    border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.36f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(vaultThemeSwatchColor(effectiveTheme))
                                    .border(1.dp, Color(0x55FFFFFF), CircleShape),
                            )
                            Text(
                                text = if (manualTheme == null) "自动适配 · ${effectiveTheme.label}" else effectiveTheme.label,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = extColors.brandWarm,
                            )
                        }
                        Text(
                            text = if (showThemePicker) "收起" else "换一个",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                if (showThemePicker) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        VaultCardTheme.entries.forEach { t ->
                            val selected = effectiveTheme == t
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(vaultThemeSwatchColor(t))
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else Color(0x33FFFFFF),
                                        shape = CircleShape,
                                    )
                                    .yorozuyaClickable { manualTheme = t },
                            )
                        }
                        if (manualTheme != null) {
                            YorozuyaGhostButton(
                                text = "自动",
                                height = 26.dp,
                                onClick = { manualTheme = null },
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                YorozuyaGhostButton(
                    text = "选照片 (可多选)",
                    icon = Icons.Outlined.PhotoLibrary,
                    height = 36.dp,
                    onClick = {
                        multiPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.weight(1f),
                )
                YorozuyaGhostButton(
                    text = "导入 PDF",
                    icon = Icons.Outlined.Description,
                    height = 36.dp,
                    onClick = { pdfPicker.launch(arrayOf("application/pdf", "image/*")) },
                    modifier = Modifier.weight(1f),
                )
            }
            if (selectedUris.isNotEmpty()) {
                Text(
                    text = "已选择 ${selectedUris.size} 个文件",
                    style = MaterialTheme.typography.labelSmall,
                    color = extColors.brandWarm,
                )
            }
        }
    }
}

@Composable
private fun VaultSecurityDialog(
    biometricEnabled: Boolean,
    flagSecureEnabled: Boolean,
    onDismiss: () -> Unit,
    onSave: (Boolean, Boolean) -> Unit,
) {
    var bio by remember(biometricEnabled) { mutableStateOf(biometricEnabled) }
    var sec by remember(flagSecureEnabled) { mutableStateOf(flagSecureEnabled) }
    YorozuyaDialog(
        title = "本机安全",
        onDismissRequest = onDismiss,
        actions = {
            YorozuyaGhostButton(text = "取消", height = 36.dp, onClick = onDismiss)
            YorozuyaIvoryButton(text = "保存", height = 36.dp, onClick = { onSave(bio, sec) })
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("进入时指纹 / 锁屏验证", style = MaterialTheme.typography.bodyMedium)
                YorozuyaSwitch(checked = bio, onCheckedChange = { bio = it })
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("浏览证件时防截屏", style = MaterialTheme.typography.bodyMedium)
                YorozuyaSwitch(checked = sec, onCheckedChange = { sec = it })
            }
        }
    }
}

private tailrec fun Context.findVaultActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findVaultActivity()
    else -> null
}
