package dev.yorozuya.app.tools.pocket

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.core.ai.ProviderModelCatalog
import dev.yorozuya.app.core.model.FollowUpMessage
import dev.yorozuya.app.core.model.FollowUpRole
import dev.yorozuya.app.core.model.ProviderProfile
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.ui.components.ProviderModelPickerDialog
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaLabeledField
import dev.yorozuya.app.ui.components.YorozuyaMarkdown
import dev.yorozuya.app.ui.components.YorozuyaSegmentedBar
import dev.yorozuya.app.ui.components.YorozuyaTextField
import dev.yorozuya.app.ui.components.yorozuyaClickable
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private enum class FxStudioTab(val label: String) {
    CALC("速算"),
    TREND("走势"),
    AI("AI 顾问"),
}

/**
 * 全新「汇率 & 走势」工作台（方案 A 三 Tab 极简架构）：
 * - 速算：去掉沉重消费税按钮，JPY / CNY / USD 三币种同屏直算 + 简洁键盘。
 * - 走势：混合双源自动同步，支持 JPY/CNY、USD/JPY、USD/CNY 的 1M–1Y 权威曲线与手势查点。
 * - AI 顾问：自动静默注入实时汇价、1Y 区间分位与当前算价金额，内置全 App 统一 Fetch 模型选择器。
 */
@Composable
internal fun FxStudioPane(
    config: PocketToolsConfig,
    fxRateRepository: FxRateRepository,
    providers: List<ProviderProfile>,
    modelCatalog: ProviderModelCatalog,
    onSetManualLock: (enabled: Boolean, jpyToCnyRate: Double?) -> Unit,
    onSaveFxAiModel: (providerId: String, modelOverride: String) -> Unit,
    onStreamAdvisor: suspend (
        providerIdOverride: String,
        modelOverride: String,
        systemPrompt: String,
        userPrompt: String,
        history: List<FollowUpMessage>,
        onDelta: (String) -> Unit,
    ) -> Result<String>,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()
    val snapshot by fxRateRepository.snapshotFlow.collectAsState(initial = FxMarketSnapshot())

    var activeTab by remember { mutableStateOf(FxStudioTab.CALC) }
    var activeCurrency by remember { mutableStateOf(FxCurrency.JPY) }
    var inputText by remember { mutableStateOf("5800") }
    var selectedPair by remember { mutableStateOf(FxPair.JPY_100_CNY) }
    var selectedRange by remember { mutableStateOf(FxRange.M3) }
    var syncing by remember { mutableStateOf(false) }
    var syncError by remember { mutableStateOf<String?>(null) }

    var showLockDialog by remember { mutableStateOf(false) }
    var showModelPicker by remember { mutableStateOf(false) }

    // AI 顾问独立多轮上下文（工具生命周期内保持）
    val advisorMessages = remember { mutableStateListOf<FxAdvisorMessage>() }
    var advisorInput by remember { mutableStateOf("") }
    var advisorStreaming by remember { mutableStateOf(false) }
    var showContextPreview by remember { mutableStateOf(false) }

    fun triggerSync(force: Boolean) {
        if (syncing) return
        syncing = true
        syncError = null
        scope.launch {
            val res = fxRateRepository.refreshIfStale(force = force)
            syncing = false
            res.onSuccess { snap ->
                if (force) {
                    Toast.makeText(
                        context,
                        String.format(Locale.US, "已同步：100¥ = %.3f 元 · USD/JPY %.2f", snap.jpy100ToCny, snap.usdToJpy),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }.onFailure { err ->
                syncError = err.message ?: "网络不可用"
                if (force) {
                    Toast.makeText(context, "刷新失败，已沿用本地缓存", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // 进入即按 TTL（盘中 15m / 历史 6h）自动静默校准，告别手动点刷
    LaunchedEffect(Unit) {
        triggerSync(force = false)
    }

    val (jpyToCny, usdToJpy, usdToCny) = remember(
        snapshot,
        config.jpyToCnyRate,
        config.fxManualLockEnabled,
        config.fxManualJpyToCnyRate,
    ) {
        FxMarketEngine.effectiveRates(
            snapshot = snapshot,
            fallbackJpyToCny = config.jpyToCnyRate,
            manualLockEnabled = config.fxManualLockEnabled,
            manualJpyToCny = config.fxManualJpyToCnyRate,
        )
    }

    val inputAmount = inputText.toDoubleOrNull() ?: 0.0
    val conversion = remember(activeCurrency, inputAmount, jpyToCny, usdToJpy, usdToCny) {
        FxMarketEngine.convertAll(activeCurrency, inputAmount, jpyToCny, usdToJpy, usdToCny)
    }

    val isStatusWarning = config.fxManualLockEnabled || !snapshot.hasLiveSpot || syncError != null
    val syncStatusText = remember(snapshot, syncing, syncError, config.fxManualLockEnabled, config.fxManualJpyToCnyRate) {
        when {
            syncing -> "正在自动同步最新汇率..."
            config.fxManualLockEnabled && config.fxManualJpyToCnyRate > 0.0 ->
                String.format(Locale.US, "手动锁汇 · 100¥ = %.3f 元", config.fxManualJpyToCnyRate * 100.0)
            snapshot.hasLiveSpot -> {
                val mins = ((System.currentTimeMillis() - snapshot.spotUpdatedAtMs) / 60_000L).coerceAtLeast(0L)
                val ago = when {
                    mins < 1L -> "刚刚自动同步"
                    mins < 60L -> "${mins} 分钟前自动同步"
                    mins < 24 * 60L -> "${mins / 60L} 小时前缓存"
                    else -> "${mins / (24 * 60L)} 天前缓存"
                }
                val src = snapshot.spotSource.ifBlank { "ECB / 盘中" }
                if (syncError != null) "离线缓存 · $ago" else "$ago · $src"
            }
            else -> "离线参考 · 联网后自动校准"
        }
    }

    val activeAiProvider = remember(providers, config.fxAiProviderId) {
        providers.firstOrNull { it.id == config.fxAiProviderId }
            ?: providers.firstOrNull { it.isDefault }
            ?: providers.firstOrNull()
    }
    val activeAiModelName = remember(activeAiProvider, config.fxAiModelOverride) {
        config.fxAiModelOverride.takeIf { it.isNotBlank() }
            ?: activeAiProvider?.defaultModel
            ?: "未配置接口"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶部安静的同步状态条（点击可校准/手动锁汇；右侧仅留刷新与锁汇两个轻图标）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .yorozuyaClickable(pressedScale = 0.98f, haptic = true) { showLockDialog = true }
                    .padding(vertical = 3.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (isStatusWarning) extColors.warning else extColors.success),
                )
                Text(
                    text = syncStatusText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isStatusWarning) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (isStatusWarning) extColors.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, extColors.hairline, CircleShape)
                        .yorozuyaClickable(enabled = !syncing, pressedScale = 0.92f, haptic = true) {
                            triggerSync(force = true)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (syncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 1.6.dp,
                            color = extColors.brandWarm,
                        )
                    } else {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = "刷新汇率",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(
                            if (config.fxManualLockEnabled) extColors.brandWarm.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surface,
                        )
                        .border(
                            1.dp,
                            if (config.fxManualLockEnabled) extColors.brandWarm.copy(alpha = 0.4f) else extColors.hairline,
                            CircleShape,
                        )
                        .yorozuyaClickable(pressedScale = 0.92f, haptic = true) { showLockDialog = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.Tune,
                        contentDescription = "校准与手动锁汇",
                        tint = if (config.fxManualLockEnabled) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        // 方案 A：顶部清晰 3 Tab 分段器（速算 / 走势 / AI 顾问）
        YorozuyaSegmentedBar(
            options = FxStudioTab.entries.map { it.label },
            selectedIndex = FxStudioTab.entries.indexOf(activeTab),
            onSelect = { idx -> activeTab = FxStudioTab.entries[idx] },
            modifier = Modifier.fillMaxWidth(),
        )

        // 手动锁汇或离线提醒（仅异常态出现一行细条，常态零打扰）
        if (config.fxManualLockEnabled && config.fxManualJpyToCnyRate > 0.0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(extColors.warning.copy(alpha = 0.10f))
                    .border(1.dp, extColors.warning.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = String.format(Locale.US, "已按手动锁定 100¥ = %.3f 元换算", config.fxManualJpyToCnyRate * 100.0),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "恢复自动",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = extColors.brandWarm,
                    modifier = Modifier.yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                        onSetManualLock(false, null)
                        triggerSync(force = false)
                    },
                )
            }
        }

        when (activeTab) {
            FxStudioTab.CALC -> FxQuickConvertTab(
                activeCurrency = activeCurrency,
                inputText = inputText,
                conversion = conversion,
                onSelectCurrency = { next ->
                    if (next != activeCurrency) {
                        activeCurrency = next
                        inputText = when (next) {
                            FxCurrency.JPY -> "5800"
                            FxCurrency.CNY -> "200"
                            FxCurrency.USD -> "50"
                        }
                    }
                },
                onInputChange = { inputText = it },
                onCopySummary = {
                    val txt = String.format(
                        Locale.US,
                        "¥%,.0f JPY ≈ ¥%.1f CNY / $%.2f USD（按 100¥=%.3f元）",
                        conversion.jpy,
                        conversion.cny,
                        conversion.usd,
                        conversion.jpyToCny * 100.0,
                    )
                    copyPocketText(context, txt, "已复制三币种换算结果")
                },
                onJumpAdvisor = { activeTab = FxStudioTab.AI },
                modifier = Modifier.weight(1f),
            )

            FxStudioTab.TREND -> FxTrendTab(
                snapshot = snapshot,
                selectedPair = selectedPair,
                selectedRange = selectedRange,
                jpy100ToCny = jpyToCny * 100.0,
                usdToJpy = usdToJpy,
                usdToCny = usdToCny,
                syncing = syncing,
                onSelectPair = { selectedPair = it },
                onSelectRange = { selectedRange = it },
                onRetrySync = { triggerSync(force = true) },
                modifier = Modifier.weight(1f),
            )

            FxStudioTab.AI -> FxAdvisorTab(
                snapshot = snapshot,
                conversion = conversion,
                config = config,
                activeProvider = activeAiProvider,
                activeModelName = activeAiModelName,
                messages = advisorMessages,
                inputText = advisorInput,
                streaming = advisorStreaming,
                showContextPreview = showContextPreview,
                onInputChange = { advisorInput = it },
                onToggleContextPreview = { showContextPreview = !showContextPreview },
                onOpenModelPicker = { showModelPicker = true },
                onClearMessages = { advisorMessages.clear() },
                onSendQuestion = { rawQuestion ->
                    val q = rawQuestion.trim()
                    if (q.isBlank() || advisorStreaming) return@FxAdvisorTab
                    val historySnapshot = advisorMessages.map { msg ->
                        FollowUpMessage(
                            id = msg.id,
                            analysisId = "fx_advisor",
                            role = if (msg.isUser) FollowUpRole.USER else FollowUpRole.ASSISTANT,
                            content = msg.text,
                            createdAt = "",
                        )
                    }
                    advisorMessages.add(FxAdvisorMessage("u_${System.currentTimeMillis()}", true, q))
                    val botId = "b_${System.currentTimeMillis() + 1}"
                    advisorMessages.add(FxAdvisorMessage(botId, false, ""))
                    advisorInput = ""
                    advisorStreaming = true

                    val sysPrompt = FxMarketEngine.buildAdvisorSystemPrompt(
                        snapshot = snapshot,
                        conversion = conversion,
                        manualLockEnabled = config.fxManualLockEnabled,
                        manualJpyToCny = config.fxManualJpyToCnyRate,
                    )
                    scope.launch {
                        val res = onStreamAdvisor(
                            config.fxAiProviderId,
                            config.fxAiModelOverride,
                            sysPrompt,
                            q,
                            historySnapshot,
                        ) { partial ->
                            val idx = advisorMessages.indexOfFirst { it.id == botId }
                            if (idx >= 0) {
                                advisorMessages[idx] = advisorMessages[idx].copy(text = partial)
                            }
                        }
                        advisorStreaming = false
                        res.onFailure { err ->
                            val idx = advisorMessages.indexOfFirst { it.id == botId }
                            if (idx >= 0) {
                                advisorMessages[idx] = advisorMessages[idx].copy(
                                    text = "请求失败：${err.message ?: "请检查网络或 AI 接口配置"}",
                                )
                            }
                        }
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (showLockDialog) {
        val current100 = if (config.fxManualLockEnabled && config.fxManualJpyToCnyRate > 0.0) {
            config.fxManualJpyToCnyRate * 100.0
        } else {
            jpyToCny * 100.0
        }
        var draft100 by remember(current100) { mutableStateOf(String.format(Locale.US, "%.3f", current100)) }

        YorozuyaDialog(
            title = "汇率校准与手动锁汇",
            subtitle = "默认采用混合双源自动同步（盘中即期 15 分钟静默校准 + ECB 1 年官方历史）。如需按固定换汇成本记账，可在此手动锁定。",
            onDismissRequest = { showLockDialog = false },
            actions = {
                if (config.fxManualLockEnabled) {
                    YorozuyaGhostButton(
                        text = "恢复自动",
                        height = 34.dp,
                        onClick = {
                            onSetManualLock(false, null)
                            showLockDialog = false
                            triggerSync(force = false)
                        },
                    )
                } else {
                    YorozuyaGhostButton(
                        text = "取消",
                        height = 34.dp,
                        onClick = { showLockDialog = false },
                    )
                }
                YorozuyaIvoryButton(
                    text = "锁定该汇率",
                    height = 34.dp,
                    onClick = {
                        val v100 = draft100.trim().toDoubleOrNull()
                        if (v100 != null && v100 in 1.5..12.0) {
                            onSetManualLock(true, v100 / 100.0)
                            showLockDialog = false
                            Toast.makeText(context, String.format(Locale.US, "已锁定 100¥ = %.3f 元", v100), Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "请输入 1.50 ~ 12.00 之间的百日元汇率", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            },
        ) {
            YorozuyaLabeledField(
                label = "100 日元等于多少人民币（例：4.200）",
                value = draft100,
                onValueChange = { draft100 = it },
                placeholder = "4.200",
                singleLine = true,
            )
        }
    }

    if (showModelPicker) {
        ProviderModelPickerDialog(
            title = "汇率 AI 顾问模型",
            providers = providers,
            modelCatalog = modelCatalog,
            initialProviderId = config.fxAiProviderId,
            initialModelOverride = config.fxAiModelOverride,
            allowFollowDefaultProvider = true,
            onDismiss = { showModelPicker = false },
            onConfirm = { pid, model ->
                onSaveFxAiModel(pid, model)
                Toast.makeText(
                    context,
                    if (model.isBlank()) "已切回接口默认模型" else "已切换为 $model",
                    Toast.LENGTH_SHORT,
                ).show()
            },
        )
    }
}

@Composable
private fun FxQuickConvertTab(
    activeCurrency: FxCurrency,
    inputText: String,
    conversion: FxConversionValues,
    onSelectCurrency: (FxCurrency) -> Unit,
    onInputChange: (String) -> Unit,
    onCopySummary: () -> Unit,
    onJumpAdvisor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current

    val presets = remember(activeCurrency) {
        when (activeCurrency) {
            FxCurrency.JPY -> listOf("1000" to "1千", "3000" to "3千", "5800" to "5.8千", "10000" to "1万", "50000" to "5万")
            FxCurrency.CNY -> listOf("50" to "¥50", "100" to "¥100", "200" to "¥200", "500" to "¥500", "1000" to "¥1千")
            FxCurrency.USD -> listOf("10" to "$10", "25" to "$25", "50" to "$50", "100" to "$100", "500" to "$500")
        }
    }

    val formattedActiveInput = remember(inputText) {
        if (inputText.contains('.')) {
            val parts = inputText.split('.', limit = 2)
            val intVal = parts[0].toLongOrNull() ?: 0L
            "${String.format(Locale.US, "%,d", intVal)}.${parts.getOrElse(1) { "" }}"
        } else {
            val intVal = inputText.toLongOrNull() ?: 0L
            String.format(Locale.US, "%,d", intVal)
        }
    }

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 单层细线三币种同屏换算表（零嵌套方框）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, extColors.hairline, RoundedCornerShape(16.dp)),
        ) {
            val rows = listOf(
                Triple(
                    FxCurrency.JPY,
                    String.format(Locale.US, "100 JPY = %.3f CNY", conversion.jpyToCny * 100.0),
                    if (activeCurrency == FxCurrency.JPY) formattedActiveInput else FxMarketEngine.formatValue(conversion.jpy.roundToInt().toDouble(), 0),
                ),
                Triple(
                    FxCurrency.CNY,
                    String.format(Locale.US, "1 CNY = %.2f JPY", 1.0 / conversion.jpyToCny),
                    if (activeCurrency == FxCurrency.CNY) formattedActiveInput else FxMarketEngine.formatValue(conversion.cny, 1),
                ),
                Triple(
                    FxCurrency.USD,
                    String.format(Locale.US, "1 USD = %.2f JPY", conversion.usdToJpy),
                    if (activeCurrency == FxCurrency.USD) formattedActiveInput else FxMarketEngine.formatValue(conversion.usd, 2),
                ),
            )
            rows.forEachIndexed { idx, (curr, rateSub, valueStr) ->
                if (idx > 0) HorizontalDivider(color = extColors.hairline)
                val selected = activeCurrency == curr
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (selected) extColors.brandWarm.copy(alpha = 0.09f) else Color.Transparent)
                        .yorozuyaClickable(pressedScale = 0.99f, haptic = true) { onSelectCurrency(curr) },
                ) {
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(vertical = 12.dp)
                                .width(3.dp)
                                .height(36.dp)
                                .clip(RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp))
                                .background(extColors.brandWarm),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = curr.code,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = curr.zhName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = rateSub,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                            )
                        }
                        Text(
                            text = valueStr,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 26.sp,
                            ),
                            color = if (selected) extColors.brandWarm else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // 5 格等宽快捷金额（永不截断）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            presets.forEach { (raw, label) ->
                val on = inputText == raw
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (on) extColors.brandWarm.copy(alpha = 0.11f) else MaterialTheme.colorScheme.surface)
                        .border(
                            1.dp,
                            if (on) extColors.brandWarm.copy(alpha = 0.36f) else extColors.hairline,
                            RoundedCornerShape(9.dp),
                        )
                        .yorozuyaClickable(pressedScale = 0.94f, haptic = true) { onInputChange(raw) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = if (on) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }

        // 无外框比例紧凑键盘
        val keyRows = listOf(
            listOf("7", "8", "9", "C"),
            listOf("4", "5", "6", "00"),
            listOf("1", "2", "3", "⌫"),
            listOf("0", ".", "000", "复制"),
        )
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            keyRows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    row.forEach { key ->
                        val isPrimary = key == "复制"
                        val isOp = key in setOf("C", "00", "000", "⌫")
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    when {
                                        isPrimary -> MaterialTheme.colorScheme.primary
                                        isOp -> extColors.recessedSurface
                                        else -> MaterialTheme.colorScheme.surface
                                    },
                                )
                                .border(
                                    1.dp,
                                    if (isPrimary) Color.Transparent else extColors.hairline,
                                    RoundedCornerShape(12.dp),
                                )
                                .yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                                    when (key) {
                                        "C" -> onInputChange("0")
                                        "⌫" -> onInputChange(inputText.dropLast(1).ifBlank { "0" })
                                        "复制" -> onCopySummary()
                                        "." -> if (!inputText.contains('.')) onInputChange("$inputText.")
                                        else -> {
                                            val base = if (inputText == "0") "" else inputText
                                            onInputChange((base + key).take(10).ifBlank { "0" })
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = key,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = if (key == "⌫" || isPrimary) FontFamily.Default else FontFamily.Monospace,
                                    fontWeight = if (isOp || isPrimary) FontWeight.Bold else FontWeight.SemiBold,
                                    fontSize = when {
                                        isPrimary -> 13.5.sp
                                        key == "⌫" -> 18.sp
                                        isOp -> 14.sp
                                        else -> 18.sp
                                    },
                                ),
                                color = when {
                                    isPrimary -> MaterialTheme.colorScheme.onPrimary
                                    isOp -> extColors.brandWarm
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                }
            }
        }

        // 底部单行细线轻引导
        HorizontalDivider(color = extColors.hairline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "点任意货币行即可切换输入",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            )
            Text(
                text = "问 AI：在这里换日元 OK 吗 →",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = extColors.brandWarm,
                modifier = Modifier.yorozuyaClickable(pressedScale = 0.96f, haptic = true) { onJumpAdvisor() },
            )
        }
    }
}

@Composable
private fun FxTrendTab(
    snapshot: FxMarketSnapshot,
    selectedPair: FxPair,
    selectedRange: FxRange,
    jpy100ToCny: Double,
    usdToJpy: Double,
    usdToCny: Double,
    syncing: Boolean,
    onSelectPair: (FxPair) -> Unit,
    onSelectRange: (FxRange) -> Unit,
    onRetrySync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val liveForPair = when (selectedPair) {
        FxPair.JPY_100_CNY -> jpy100ToCny
        FxPair.USD_JPY -> usdToJpy
        FxPair.USD_CNY -> usdToCny
    }
    val summary = remember(snapshot.history, selectedPair, selectedRange, liveForPair) {
        FxMarketEngine.summarizeRange(
            history = snapshot.history,
            pair = selectedPair,
            range = selectedRange,
            liveOverride = liveForPair.takeIf { it > 0.0 },
        )
    }

    var scrubbedIndex by remember(selectedPair, selectedRange, snapshot.history.size) {
        mutableStateOf<Int?>(null)
    }

    Column(
        modifier = modifier,
    ) {
        // 固定顶置无框下划线三币对切换条，避免滚动时被裁切半行
        Row(
            modifier = Modifier.fillMaxWidth(),
        ) {
            FxPair.entries.forEach { pair ->
                val selected = pair == selectedPair
                val pairRate = when (pair) {
                    FxPair.JPY_100_CNY -> jpy100ToCny
                    FxPair.USD_JPY -> usdToJpy
                    FxPair.USD_CNY -> usdToCny
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .yorozuyaClickable(pressedScale = 0.97f, haptic = true) { onSelectPair(pair) }
                        .padding(top = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = pair.shortLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        ),
                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = FxMarketEngine.formatRate(pairRate, pair.decimals),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = if (selected) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .height(2.dp)
                            .background(if (selected) extColors.brandWarm else Color.Transparent),
                    )
                }
            }
        }
        HorizontalDivider(color = extColors.hairline)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(top = 12.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {

        // 主汇价大字 + 涨跌幅 / 手势查点实时读数
        val activePoint = scrubbedIndex?.let { idx -> summary?.points?.getOrNull(idx) }
        val heroVal = activePoint?.value ?: summary?.current ?: liveForPair
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Column {
                Text(
                    text = if (activePoint != null) "${selectedPair.fullLabel} · ${activePoint.date}" else selectedPair.fullLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = FxMarketEngine.formatRate(heroVal, selectedPair.decimals),
                        style = MaterialTheme.typography.headlineLarge.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 32.sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = selectedPair.unit,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 5.dp),
                    )
                }
            }
            if (summary != null) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    val deltaPct = if (activePoint != null && activePoint.value > 0.0) {
                        ((summary.current - activePoint.value) / activePoint.value) * 100.0
                    } else {
                        summary.changePct
                    }
                    val deltaLabel = if (activePoint != null) {
                        String.format(Locale.US, "较当日 %+.2f%%", deltaPct)
                    } else {
                        String.format(Locale.US, "%+.1f%%（%s）", deltaPct, selectedRange.longLabel)
                    }
                    Text(
                        text = deltaLabel,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = if (deltaPct <= 0.0) extColors.success else MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = summary.positionHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 留白通栏曲线舞台（含安全内边距与触摸拖动查点）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, extColors.hairline, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (summary == null || summary.points.size < 2) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (syncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp,
                                color = extColors.brandWarm,
                            )
                            Text(
                                text = "正在从欧洲央行 (ECB) 拉取近 1 年历史曲线...",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                text = "暂无历史曲线缓存，联网后自动拉取 1M–1Y 数据",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            YorozuyaGhostButton(
                                text = "立即拉取",
                                icon = Icons.Outlined.Refresh,
                                height = 32.dp,
                                onClick = onRetrySync,
                            )
                        }
                    }
                }
            } else {
                FxInteractiveLineChart(
                    summary = summary,
                    scrubbedIndex = scrubbedIndex,
                    onScrubChange = { scrubbedIndex = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = summary.points.first().date,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                    Text(
                        text = "滑动曲线查看任意日期",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    )
                    Text(
                        text = summary.points.last().date,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                }
            }

            HorizontalDivider(color = extColors.hairline)

            // 1月 / 3月 / 6月 / 1年 切换行
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FxRange.entries.forEach { range ->
                    val on = range == selectedRange
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .yorozuyaClickable(pressedScale = 0.94f, haptic = true) { onSelectRange(range) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = range.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // 无框 3 列「最高 / 均值 / 最低」+ 极细区间分位条
        if (summary != null) {
            HorizontalDivider(color = extColors.hairline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
            ) {
                TrendStatColumn(
                    label = "${selectedRange.label}最高",
                    value = FxMarketEngine.formatRate(summary.max, selectedPair.decimals),
                    valueColor = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TrendStatColumn(
                    label = "${selectedRange.label}均值",
                    value = FxMarketEngine.formatRate(summary.avg, selectedPair.decimals),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                TrendStatColumn(
                    label = "${selectedRange.label}最低",
                    value = FxMarketEngine.formatRate(summary.min, selectedPair.decimals),
                    valueColor = extColors.success,
                    modifier = Modifier.weight(1f),
                )
            }
            HorizontalDivider(color = extColors.hairline)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "当前处于${selectedRange.longLabel}区间的第 ${summary.percentile}% 分位",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${FxMarketEngine.formatRate(summary.min, selectedPair.decimals)} — ${FxMarketEngine.formatRate(summary.max, selectedPair.decimals)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val fraction = (summary.percentile / 100f).coerceIn(0.03f, 0.97f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(extColors.recessedSurface),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(extColors.success, extColors.brandWarm, MaterialTheme.colorScheme.error),
                                ),
                            ),
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "历史曲线：欧洲央行 ECB 每日基准 (Frankfurter)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.68f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (summary != null && summary.points.isNotEmpty()) {
                    "${summary.points.size} 交易日"
                } else if (snapshot.history.isNotEmpty()) {
                    "${snapshot.history.size} 交易日"
                } else {
                    "待拉取"
                },
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.68f),
                maxLines = 1,
                softWrap = false,
            )
        }
        }
    }
}

@Composable
private fun TrendStatColumn(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
            ),
            color = valueColor,
        )
    }
}

@Composable
private fun FxInteractiveLineChart(
    summary: FxRangeSummary,
    scrubbedIndex: Int?,
    onScrubChange: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val lineColor = extColors.brandWarm
    val avgLineColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.30f)
    val dotFill = MaterialTheme.colorScheme.primary
    val highColor = MaterialTheme.colorScheme.error
    val lowColor = extColors.success

    val points = summary.points
    val span = (summary.max - summary.min).takeIf { it > 1e-6 } ?: 1.0

    Canvas(
        modifier = modifier
            .pointerInput(points) {
                detectTapGestures(
                    onPress = { offset ->
                        val padPx = 10.dp.toPx()
                        val usable = (size.width - padPx * 2).coerceAtLeast(1f)
                        val frac = ((offset.x - padPx) / usable).coerceIn(0f, 1f)
                        val idx = (frac * (points.lastIndex)).roundToInt().coerceIn(0, points.lastIndex)
                        onScrubChange(idx)
                        tryAwaitRelease()
                        onScrubChange(null)
                    },
                )
            }
            .pointerInput(points) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, _ ->
                        val padPx = 10.dp.toPx()
                        val usable = (size.width - padPx * 2).coerceAtLeast(1f)
                        val frac = ((change.position.x - padPx) / usable).coerceIn(0f, 1f)
                        val idx = (frac * (points.lastIndex)).roundToInt().coerceIn(0, points.lastIndex)
                        onScrubChange(idx)
                    },
                    onDragEnd = { onScrubChange(null) },
                    onDragCancel = { onScrubChange(null) },
                )
            },
    ) {
        val padX = 10.dp.toPx()
        val padY = 14.dp.toPx()
        val usableW = (size.width - padX * 2).coerceAtLeast(1f)
        val usableH = (size.height - padY * 2).coerceAtLeast(1f)

        fun mapX(index: Int): Float =
            padX + (index.toFloat() / points.lastIndex.coerceAtLeast(1)) * usableW

        fun mapY(v: Double): Float =
            padY + (1f - ((v - summary.min) / span).toFloat().coerceIn(0f, 1f)) * usableH

        // 均值虚线
        val avgY = mapY(summary.avg)
        drawLine(
            color = avgLineColor,
            start = Offset(padX, avgY),
            end = Offset(size.width - padX, avgY),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
        )

        val linePath = Path()
        val areaPath = Path()
        var maxIdx = 0
        var minIdx = 0
        points.forEachIndexed { idx, pt ->
            val x = mapX(idx)
            val y = mapY(pt.value)
            if (pt.value >= points[maxIdx].value) maxIdx = idx
            if (pt.value <= points[minIdx].value) minIdx = idx
            if (idx == 0) {
                linePath.moveTo(x, y)
                areaPath.moveTo(x, size.height - 4.dp.toPx())
                areaPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                areaPath.lineTo(x, y)
            }
        }
        areaPath.lineTo(mapX(points.lastIndex), size.height - 4.dp.toPx())
        areaPath.close()

        drawPath(
            path = areaPath,
            brush = Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.24f), Color.Transparent),
                startY = padY,
                endY = size.height,
            ),
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // 高低点与末端标记（左右已留 10dp 安全边距，绝不被裁切）
        drawCircle(
            color = highColor,
            radius = 3.dp.toPx(),
            center = Offset(mapX(maxIdx), mapY(points[maxIdx].value)),
        )
        drawCircle(
            color = lowColor,
            radius = 3.dp.toPx(),
            center = Offset(mapX(minIdx), mapY(points[minIdx].value)),
        )
        val endOffset = Offset(mapX(points.lastIndex), mapY(points.last().value))
        drawCircle(color = lineColor, radius = 5.dp.toPx(), center = endOffset)
        drawCircle(color = dotFill, radius = 3.dp.toPx(), center = endOffset)

        // 拖动查点准星
        if (scrubbedIndex != null && scrubbedIndex in points.indices) {
            val sx = mapX(scrubbedIndex)
            val sy = mapY(points[scrubbedIndex].value)
            drawLine(
                color = lineColor.copy(alpha = 0.7f),
                start = Offset(sx, 4.dp.toPx()),
                end = Offset(sx, size.height - 4.dp.toPx()),
                strokeWidth = 1.2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)),
            )
            drawCircle(color = lineColor, radius = 6.dp.toPx(), center = Offset(sx, sy))
            drawCircle(color = dotFill, radius = 3.5.dp.toPx(), center = Offset(sx, sy))
        }
    }
}

@Composable
private fun FxAdvisorTab(
    snapshot: FxMarketSnapshot,
    conversion: FxConversionValues,
    config: PocketToolsConfig,
    activeProvider: ProviderProfile?,
    activeModelName: String,
    messages: List<FxAdvisorMessage>,
    inputText: String,
    streaming: Boolean,
    showContextPreview: Boolean,
    onInputChange: (String) -> Unit,
    onToggleContextPreview: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onClearMessages: () -> Unit,
    onSendQuestion: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = LocalYorozuyaColors.current
    val chatScroll = rememberScrollState()

    LaunchedEffect(messages.size, messages.lastOrNull()?.text?.length) {
        chatScroll.animateScrollTo(chatScroll.maxValue)
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 顶栏：左侧点击切换 Provider/Fetch 模型，右侧折叠预览自动注入的实时行情上下文
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, extColors.hairline, RoundedCornerShape(999.dp))
                    .yorozuyaClickable(pressedScale = 0.95f, haptic = true) { onOpenModelPicker() }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = extColors.brandWarm,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = if (activeProvider != null) "${activeProvider.name} · $activeModelName ▾" else "选择 AI 模型 ▾",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .yorozuyaClickable(pressedScale = 0.95f, haptic = true) { onToggleContextPreview() }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(extColors.success),
                    )
                    Text(
                        text = if (showContextPreview) "收起上下文" else "已注入实时汇率",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = extColors.success,
                    )
                }
                if (messages.isNotEmpty() && !streaming) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "清空对话",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(18.dp)
                            .yorozuyaClickable(pressedScale = 0.9f, haptic = true) { onClearMessages() },
                    )
                }
            }
        }

        if (showContextPreview) {
            val y1 = remember(snapshot.history, conversion.jpyToCny) {
                FxMarketEngine.summarizeRange(snapshot.history, FxPair.JPY_100_CNY, FxRange.Y1, conversion.jpyToCny * 100.0)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, extColors.hairline, RoundedCornerShape(12.dp))
                    .padding(11.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = "每次提问会自动附带以下实时行情上下文：",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "• 现价：100¥ = %.3f 元 ｜ USD/JPY %.2f ｜ USD/CNY %.3f",
                        conversion.jpyToCny * 100.0,
                        conversion.usdToJpy,
                        conversion.usdToCny,
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (y1 != null) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "• 近 1 年位置：第 %d%% 分位（%.3f–%.3f，均 %.3f）",
                            y1.percentile,
                            y1.min,
                            y1.max,
                            y1.avg,
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = String.format(
                        Locale.US,
                        "• 当前换算：¥%,.0f JPY ≈ ¥%.1f CNY / $%.2f USD",
                        conversion.jpy,
                        conversion.cny,
                        conversion.usd,
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        HorizontalDivider(color = extColors.hairline)

        // 多轮对话流
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(chatScroll),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (messages.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, extColors.hairline, RoundedCornerShape(14.dp))
                        .padding(13.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = "已同步当前三币种汇价与近 1 年走势",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = extColors.success,
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "直接问我就行，例如报出街边或机场两替店牌价，问「按 4.38 在这里换日元 OK 吗」，我会按当前基准 100¥ = %.3f 元帮你算点差。",
                            conversion.jpyToCny * 100.0,
                        ),
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                messages.forEach { msg ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start,
                    ) {
                        if (msg.isUser) {
                            Box(
                                modifier = Modifier
                                    .widthIn(max = 320.dp)
                                    .clip(RoundedCornerShape(15.dp, 15.dp, 4.dp, 15.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                                    .padding(horizontal = 13.dp, vertical = 9.dp),
                            ) {
                                Text(
                                    text = msg.text,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        lineHeight = 20.sp,
                                    ),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .widthIn(max = 360.dp)
                                    .clip(RoundedCornerShape(15.dp, 15.dp, 15.dp, 4.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .border(1.dp, extColors.hairline, RoundedCornerShape(15.dp, 15.dp, 15.dp, 4.dp))
                                    .padding(horizontal = 13.dp, vertical = 10.dp),
                            ) {
                                if (msg.text.isBlank()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 1.8.dp,
                                            color = extColors.brandWarm,
                                        )
                                        Text(
                                            text = "正在结合实时汇率分析...",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                } else {
                                    YorozuyaMarkdown(markdown = msg.text, compact = true)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3 个高频提问快捷芯片
        val quickPrompts = listOf(
            "这边牌价 4.38，在这里换日元 OK 吗？" to "牌价 4.38 换日元 OK 吗？",
            "按现在汇率，适合先换 10 万日元吗？" to "现在适合换 10 万日元吗？",
            "在日本日常消费，刷 Visa/银联 还是用支付宝/微信划算？" to "刷卡还是支付宝？",
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            quickPrompts.forEach { (prompt, label) ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, extColors.hairline, RoundedCornerShape(999.dp))
                        .yorozuyaClickable(enabled = !streaming, pressedScale = 0.95f, haptic = true) {
                            onSendQuestion(prompt)
                        }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 底部单行输入与发送
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            YorozuyaTextField(
                value = inputText,
                onValueChange = onInputChange,
                placeholder = "问点什么或直接报牌价，如：4.38 换日元 OK 吗",
                modifier = Modifier.weight(1f),
                minHeight = 40.dp,
            )
            Box(
                modifier = Modifier
                    .height(40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(
                        if (!streaming && inputText.isNotBlank()) MaterialTheme.colorScheme.primary
                        else extColors.recessedSurface,
                    )
                    .yorozuyaClickable(
                        enabled = !streaming && inputText.isNotBlank(),
                        pressedScale = 0.94f,
                        haptic = true,
                    ) { onSendQuestion(inputText) }
                    .padding(horizontal = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.Send,
                    contentDescription = "发送",
                    tint = if (!streaming && inputText.isNotBlank()) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
