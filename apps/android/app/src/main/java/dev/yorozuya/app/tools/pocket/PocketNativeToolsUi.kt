package dev.yorozuya.app.tools.pocket

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.core.speech.JapaneseTtsPlayer
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.ui.components.YorozuyaCard
import dev.yorozuya.app.ui.components.YorozuyaCheckbox
import dev.yorozuya.app.ui.components.YorozuyaChoiceChip
import dev.yorozuya.app.ui.components.YorozuyaDialog
import dev.yorozuya.app.ui.components.YorozuyaGhostButton
import dev.yorozuya.app.ui.components.YorozuyaIvoryButton
import dev.yorozuya.app.ui.components.YorozuyaLabeledField
import dev.yorozuya.app.ui.components.YorozuyaSectionLabel
import dev.yorozuya.app.ui.components.YorozuyaSegmentedBar
import dev.yorozuya.app.ui.components.YorozuyaTextField
import dev.yorozuya.app.ui.components.yorozuyaClickable
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 1. 日文出示卡片（点餐忌口 / 诊所 / 区役所 / 便利店 / 交通 / 自定义 + AI 临时造敬语卡 + 和纸全屏亮屏）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhraseCardToolPane(
    config: PocketToolsConfig,
    onSpeak: (String, Boolean) -> Unit,
    onShowFullScreen: (FullScreenCardPayload) -> Unit,
    onSaveCustomPhrase: (PhraseCardItem) -> Unit,
    onDeleteCustomPhrase: (String) -> Unit,
    onAskAiSimple: suspend (systemPrompt: String, userPrompt: String) -> Result<String>,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current
    val scope = rememberCoroutineScope()

    val allCards = remember(config.customPhraseCards) {
        config.customPhraseCards + BuiltinPhraseCatalog.builtinPhrases
    }
    var selectedCategory by remember { mutableStateOf(BuiltinPhraseCatalog.categories.first()) }
    val filtered = remember(allCards, selectedCategory) {
        if (selectedCategory == "自定义") allCards.filter { it.isCustom }
        else allCards.filter { it.category == selectedCategory }
    }
    var selectedCardId by remember(selectedCategory, filtered) {
        mutableStateOf(filtered.firstOrNull()?.id ?: allCards.first().id)
    }
    val activeCard = remember(allCards, selectedCardId, filtered) {
        filtered.firstOrNull { it.id == selectedCardId } ?: filtered.firstOrNull() ?: allCards.first()
    }
    var checkedExtras by remember(activeCard.id) { mutableStateOf<Set<String>>(emptySet()) }

    var aiPromptInput by remember { mutableStateOf("") }
    var aiGenerating by remember { mutableStateOf(false) }
    var editingManualCard by remember { mutableStateOf<PhraseCardItem?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 分类胶囊 + 离线手动新建按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BuiltinPhraseCatalog.categories.forEach { cat ->
                    val count = if (cat == "自定义") config.customPhraseCards.size else BuiltinPhraseCatalog.builtinPhrases.count { it.category == cat }
                    YorozuyaChoiceChip(
                        label = if (cat == "自定义" && count > 0) "$cat ($count)" else cat,
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                    )
                }
            }
            YorozuyaGhostButton(
                text = "手写卡",
                icon = Icons.Outlined.Add,
                height = 30.dp,
                onClick = {
                    editingManualCard = PhraseCardItem(
                        id = "manual_${System.currentTimeMillis()}",
                        category = "自定义",
                        zhTitle = "",
                        jaText = "",
                        isCustom = true,
                    )
                },
            )
        }

        // 高对比和纸预览卡
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFFF6F1E7),
            border = BorderStroke(1.dp, Color(0x26191512)),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${activeCard.category} · 高对比和纸卡",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color(0xFF8C5B32),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0x18191512))
                                .yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                                    copyPocketText(context, activeCard.jaText, "已复制日文句子")
                                }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, null, tint = Color(0xFF4A4036), modifier = Modifier.size(12.dp))
                            Text("复制", style = MaterialTheme.typography.labelSmall, color = Color(0xFF4A4036))
                        }
                        if (activeCard.isCustom) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0x18191512))
                                    .yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                                        editingManualCard = activeCard
                                    }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(Icons.Outlined.Edit, null, tint = Color(0xFF4A4036), modifier = Modifier.size(12.dp))
                                Text("改", style = MaterialTheme.typography.labelSmall, color = Color(0xFF4A4036))
                            }
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0x18191512))
                                    .yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                                        onDeleteCustomPhrase(activeCard.id)
                                        Toast.makeText(context, "已删除自定义出示卡", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, null, tint = Color(0xFF6B5E50), modifier = Modifier.size(12.dp))
                                Text("删", style = MaterialTheme.typography.labelSmall, color = Color(0xFF6B5E50))
                            }
                        }
                    }
                }
                if (activeCard.furigana.isNotBlank()) {
                    Text(
                        text = activeCard.furigana,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF7D6E5F),
                    )
                }
                Text(
                    text = activeCard.jaText,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 21.sp,
                        lineHeight = 31.sp,
                        fontWeight = FontWeight.ExtraBold,
                    ),
                    color = Color(0xFF191512),
                )
                if (activeCard.zhExplain.isNotBlank()) {
                    HorizontalDivider(color = Color(0x1E191512))
                    Text(
                        text = activeCard.zhExplain,
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                        color = Color(0xFF4A4036),
                    )
                }
                if (activeCard.extraOptions.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        activeCard.extraOptions.forEach { opt ->
                            val on = opt in checkedExtras
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (on) Color(0xFF191512) else Color(0xFFEBE2D1))
                                    .yorozuyaClickable(pressedScale = 0.95f, haptic = true) {
                                        checkedExtras = if (on) checkedExtras - opt else checkedExtras + opt
                                    }
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = (if (on) "✓ " else "+ ") + opt,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (on) Color(0xFFF6F1E7) else Color(0xFF4A4036),
                                )
                            }
                        }
                    }
                }
                val phraseTtsState by JapaneseTtsPlayer.playbackState.collectAsState()
                val isSpeakingPhrase = phraseTtsState.isSpeaking && phraseTtsState.activeText == activeCard.jaText.trim()
                LaunchedEffect(activeCard.id) {
                    JapaneseTtsPlayer.stop()
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    YorozuyaGhostButton(
                        text = if (isSpeakingPhrase) "停止朗读" else "慢速朗读",
                        icon = if (isSpeakingPhrase) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp,
                        height = 38.dp,
                        textColor = if (isSpeakingPhrase) Color(0xFFB84A39) else Color(0xFF191512),
                        borderColor = if (isSpeakingPhrase) Color(0x88B84A39) else Color(0x33191512),
                        onClick = {
                            if (isSpeakingPhrase) JapaneseTtsPlayer.stop()
                            else onSpeak(activeCard.jaText, true)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    YorozuyaIvoryButton(
                        text = "全屏亮给对方看",
                        icon = Icons.Outlined.Fullscreen,
                        height = 38.dp,
                        containerColor = Color(0xFF191512),
                        contentColor = Color(0xFFF6F1E7),
                        onClick = {
                            onShowFullScreen(
                                FullScreenCardPayload(
                                    eyebrow = "PLEASE READ · お願い",
                                    badge = activeCard.zhTitle,
                                    primaryJa = activeCard.jaText,
                                    furigana = activeCard.furigana,
                                    secondaryZh = activeCard.zhExplain,
                                    extraCheckedLines = checkedExtras.toList(),
                                    speakText = activeCard.jaText,
                                ),
                            )
                        },
                        modifier = Modifier.weight(1.35f),
                    )
                }
            }
        }

        // 同分类句子列表
        if (filtered.isEmpty()) {
            YorozuyaCard(padding = 14.dp) {
                Text(
                    text = "还没有自定义出示卡，直接在下方输入中文让 AI 帮你写一张敬语卡片吧。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            YorozuyaSectionLabel("切换场景短句（${filtered.size}）")
            YorozuyaCard(padding = 8.dp) {
                filtered.forEachIndexed { idx, item ->
                    if (idx > 0) HorizontalDivider(color = extColors.hairline)
                    val selected = item.id == activeCard.id
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) extColors.brandWarm.copy(alpha = 0.12f) else Color.Transparent)
                            .yorozuyaClickable(pressedScale = 0.985f, haptic = true) { selectedCardId = item.id }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = item.zhTitle,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = if (selected) extColors.brandWarm else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = item.jaText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // AI 临时生成敬语出示卡
        YorozuyaSectionLabel("AI 临时生成敬语出示卡")
        YorozuyaCard(padding = 12.dp) {
            YorozuyaTextField(
                value = aiPromptInput,
                onValueChange = { aiPromptInput = it },
                placeholder = "输入你想表达的意思，如：请问免税商品可以直接拆封吗？",
                singleLine = false,
                minHeight = 68.dp,
            )
            Spacer(Modifier.height(8.dp))
            YorozuyaIvoryButton(
                text = if (aiGenerating) "小海獭撰写敬语中..." else "生成并收藏出示卡",
                icon = Icons.Outlined.AutoAwesome,
                enabled = !aiGenerating && aiPromptInput.isNotBlank(),
                height = 38.dp,
                onClick = {
                    val req = aiPromptInput.trim()
                    aiGenerating = true
                    scope.launch {
                        val sys = """
                            你是日本生活礼貌日语卡片助手。把用户的中文诉求转成适合直接亮手机给日本店员/医生/窗口人员看的地道敬语卡片。
                            严格按以下 3 行格式输出，不要其他说明：
                            JA: <自然礼貌的日语正文>
                            FURI: <全假名读音>
                            ZH: <简短中文核对>
                        """.trimIndent()
                        val res = onAskAiSimple(sys, req)
                        aiGenerating = false
                        res.onSuccess { text ->
                            val lines = text.lines()
                            val ja = lines.firstOrNull { it.startsWith("JA:", true) }?.substringAfter(":")?.trim().orEmpty()
                                .ifBlank { text.trim() }
                            val furi = lines.firstOrNull { it.startsWith("FURI:", true) }?.substringAfter(":")?.trim().orEmpty()
                            val zh = lines.firstOrNull { it.startsWith("ZH:", true) }?.substringAfter(":")?.trim().orEmpty()
                                .ifBlank { req }
                            val newCard = PhraseCardItem(
                                id = "custom_${System.currentTimeMillis()}",
                                category = "自定义",
                                zhTitle = req.take(16),
                                jaText = ja,
                                furigana = furi,
                                zhExplain = zh,
                                isCustom = true,
                            )
                            onSaveCustomPhrase(newCard)
                            selectedCategory = "自定义"
                            selectedCardId = newCard.id
                            aiPromptInput = ""
                            Toast.makeText(context, "已生成并保存到「自定义」出示卡", Toast.LENGTH_SHORT).show()
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "生成失败，请先配置 AI 接口", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    editingManualCard?.let { draftCard ->
        var title by remember(draftCard.id) { mutableStateOf(draftCard.zhTitle) }
        var ja by remember(draftCard.id) { mutableStateOf(draftCard.jaText) }
        var furi by remember(draftCard.id) { mutableStateOf(draftCard.furigana) }
        var zh by remember(draftCard.id) { mutableStateOf(draftCard.zhExplain) }

        YorozuyaDialog(
            title = if (draftCard.jaText.isBlank()) "新建日文出示卡" else "编辑出示卡",
            onDismissRequest = { editingManualCard = null },
            actions = {
                YorozuyaGhostButton("取消", height = 36.dp, onClick = { editingManualCard = null })
                YorozuyaIvoryButton(
                    text = "保存卡片",
                    height = 36.dp,
                    enabled = ja.isNotBlank(),
                    onClick = {
                        val saved = draftCard.copy(
                            category = "自定义",
                            zhTitle = title.trim().ifBlank { ja.trim().take(12) },
                            jaText = ja.trim(),
                            furigana = furi.trim(),
                            zhExplain = zh.trim(),
                            isCustom = true,
                        )
                        onSaveCustomPhrase(saved)
                        selectedCategory = "自定义"
                        selectedCardId = saved.id
                        editingManualCard = null
                        Toast.makeText(context, "已保存自定义出示卡", Toast.LENGTH_SHORT).show()
                    },
                )
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                YorozuyaLabeledField("场景标题（中文）", title, { title = it }, placeholder = "例如：免税袋不要拆封确认")
                YorozuyaLabeledField("日文正文（必填）", ja, { ja = it }, placeholder = "例：免税品は出国まで開封しないでくださいか？", singleLine = false, minHeight = 76.dp)
                YorozuyaLabeledField("假名读音（可选）", furi, { furi = it }, placeholder = "例：めんぜいひん は...")
                YorozuyaLabeledField("中文核对说明（可选）", zh, { zh = it }, placeholder = "方便自己一眼确认含义")
            }
        }
    }
}

/**
 * 2. 个人地址 & 片假名卡（纯本地保存、绝不自动发给 AI，支持场景一键勾选、合并复制与全屏亮屏）。
 */
@Composable
internal fun PersonalAddressCardPane(
    card: PersonalAddressCard,
    onSaveCard: (PersonalAddressCard) -> Unit,
    onShowFullScreen: (FullScreenCardPayload) -> Unit,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current

    var editing by remember { mutableStateOf(false) }
    var visibleFields by remember {
        mutableStateOf(setOf("name", "postal", "address", "building"))
    }

    val rows = listOf(
        Triple("name", "姓名（汉字 / 片假名）", "${card.nameKanji}\n${card.nameKatakana}".trim()),
        Triple("postal", "邮编（〒）", "〒${card.postalCode}"),
        Triple("address", "日文住址", card.addressJa),
        Triple("building", "建筑 / 房间号", card.buildingJa),
        Triple("phone", "日本手机号", card.phone),
        Triple("emergency", "紧急联系人", card.emergencyContact),
        Triple("medical", "过敏史 / 血型", card.bloodAndAllergy),
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 快捷场景勾选预设（打车只亮住址 / 寄件填表 / 就医全览）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val taxiSet = setOf("postal", "address", "building")
            val deliverySet = setOf("name", "postal", "address", "building", "phone")
            val clinicSet = setOf("name", "postal", "address", "building", "phone", "emergency", "medical")
            YorozuyaChoiceChip(label = "打车只亮住址", selected = visibleFields == taxiSet, onClick = { visibleFields = taxiSet })
            YorozuyaChoiceChip(label = "寄件/网购填表", selected = visibleFields == deliverySet, onClick = { visibleFields = deliverySet })
            YorozuyaChoiceChip(label = "就医全览", selected = visibleFields == clinicSet, onClick = { visibleFields = clinicSet })
        }

        // 操作栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            YorozuyaGhostButton(
                text = "编辑",
                icon = Icons.Outlined.Edit,
                height = 38.dp,
                onClick = { editing = true },
                modifier = Modifier.weight(0.8f),
            )
            YorozuyaGhostButton(
                text = "复制已勾",
                icon = Icons.Outlined.ContentCopy,
                height = 38.dp,
                enabled = visibleFields.isNotEmpty(),
                onClick = {
                    val text = rows.filter { it.first in visibleFields && it.third.isNotBlank() }
                        .joinToString("\n") { it.third }
                    copyPocketText(context, text, "已复制勾选的 ${visibleFields.size} 项信息")
                },
                modifier = Modifier.weight(1f),
            )
            YorozuyaIvoryButton(
                text = "全屏出示",
                icon = Icons.Outlined.Fullscreen,
                height = 38.dp,
                enabled = visibleFields.isNotEmpty(),
                onClick = {
                    val chosen = rows.filter { it.first in visibleFields && it.third.isNotBlank() }
                    val mainText = chosen.joinToString("\n") { it.third }
                    onShowFullScreen(
                        FullScreenCardPayload(
                            eyebrow = "ADDRESS & CONTACT · ご案内",
                            badge = "仅展示本次勾选的 ${chosen.size} 项",
                            primaryJa = mainText,
                            furigana = "",
                            secondaryZh = "如需核对，请对照上方片假名与邮编",
                            speakText = card.addressJa,
                        ),
                    )
                },
                modifier = Modifier.weight(1.1f),
            )
        }

        YorozuyaCard(padding = 10.dp) {
            rows.forEachIndexed { idx, (key, label, value) ->
                if (idx > 0) HorizontalDivider(color = extColors.hairline)
                val checked = key in visibleFields
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    YorozuyaCheckbox(
                        checked = checked,
                        onCheckedChange = {
                            visibleFields = if (checked) visibleFields - key else visibleFields + key
                        },
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = value.ifBlank { "未填写" },
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (value.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (value.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(extColors.recessedSurface)
                                .border(1.dp, extColors.hairline, RoundedCornerShape(8.dp))
                                .yorozuyaClickable(pressedScale = 0.93f, haptic = true) {
                                    copyPocketText(context, value, "已复制：$label")
                                }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, "复制", tint = extColors.brandWarm, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
    }

    if (editing) {
        var nameKanji by remember(card) { mutableStateOf(card.nameKanji) }
        var nameKatakana by remember(card) { mutableStateOf(card.nameKatakana) }
        var postal by remember(card) { mutableStateOf(card.postalCode) }
        var address by remember(card) { mutableStateOf(card.addressJa) }
        var building by remember(card) { mutableStateOf(card.buildingJa) }
        var phone by remember(card) { mutableStateOf(card.phone) }
        var emergency by remember(card) { mutableStateOf(card.emergencyContact) }
        var medical by remember(card) { mutableStateOf(card.bloodAndAllergy) }

        YorozuyaDialog(
            title = "编辑个人地址 & 片假名卡",
            onDismissRequest = { editing = false },
            actions = {
                YorozuyaGhostButton(text = "取消", height = 36.dp, onClick = { editing = false })
                YorozuyaIvoryButton(
                    text = "保存",
                    height = 36.dp,
                    onClick = {
                        onSaveCard(
                            PersonalAddressCard(
                                nameKanji = nameKanji.trim(),
                                nameKatakana = nameKatakana.trim(),
                                postalCode = postal.trim(),
                                addressJa = address.trim(),
                                buildingJa = building.trim(),
                                phone = phone.trim(),
                                emergencyContact = emergency.trim(),
                                bloodAndAllergy = medical.trim(),
                            ),
                        )
                        editing = false
                        Toast.makeText(context, "已保存到本机", Toast.LENGTH_SHORT).show()
                    },
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                YorozuyaLabeledField("姓名（汉字/拼音）", nameKanji, { nameKanji = it }, placeholder = "例：林 悠真")
                YorozuyaLabeledField("片假名姓名（フリガナ）", nameKatakana, { nameKatakana = it }, placeholder = "例：リン ユウマ")
                YorozuyaLabeledField("邮编", postal, { postal = it }, placeholder = "例：155-0031")
                YorozuyaLabeledField("日文住址（都道府县市区町村番地）", address, { address = it }, placeholder = "例：東京都世田谷区北沢2-14-8")
                YorozuyaLabeledField("建筑名与房间号", building, { building = it }, placeholder = "例：下北沢メゾン 302号室")
                YorozuyaLabeledField("日本电话", phone, { phone = it }, placeholder = "例：080-0000-0123")
                YorozuyaLabeledField("紧急联系人", emergency, { emergency = it })
                YorozuyaLabeledField("过敏史 / 血型备注", medical, { medical = it })
            }
        }
    }
}

/**
 * 3. 日本税率（8% 外带 / 10% 堂食 / Tax-Free 免税）& 汇率速算。
 */
@Composable
internal fun TaxFxToolPane(
    jpyToCnyRate: Double,
    onUpdateRate: (Double) -> Unit,
    onRefreshLiveRate: suspend () -> Result<Double>,
) {
    val extColors = LocalYorozuyaColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var amountText by remember { mutableStateOf("5800") }
    var mode by remember { mutableStateOf(TaxCalcMode.DINE_IN_10) }
    var reverseCnyToJpy by remember { mutableStateOf(false) }
    var editingRate by remember { mutableStateOf(false) }
    var refreshingRate by remember { mutableStateOf(false) }

    val amount = amountText.toDoubleOrNull() ?: 0.0
    val result = remember(amount, mode, jpyToCnyRate) {
        TaxFxEngine.calculate(amount, mode, jpyToCnyRate)
    }
    val convertedJpyFromCny = remember(amount, jpyToCnyRate) {
        TaxFxEngine.cnyToJpy(amount, jpyToCnyRate)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 金额输入显示卡
        YorozuyaCard(padding = 14.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(extColors.recessedSurface)
                        .border(1.dp, extColors.hairline, RoundedCornerShape(999.dp))
                        .yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                            reverseCnyToJpy = !reverseCnyToJpy
                            amountText = if (reverseCnyToJpy) "200" else "5800"
                        }
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Outlined.SwapHoriz, null, tint = extColors.brandWarm, modifier = Modifier.size(13.dp))
                    Text(
                        text = if (reverseCnyToJpy) "人民币 → 日元" else "日元标价 (JPY)",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(extColors.recessedSurface)
                            .border(1.dp, extColors.hairline, RoundedCornerShape(999.dp))
                            .yorozuyaClickable(pressedScale = 0.94f, haptic = true) { editingRate = true }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = String.format(Locale.US, "100¥≈%.2f元", jpyToCnyRate * 100),
                            style = MaterialTheme.typography.labelSmall,
                            color = extColors.brandWarm,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(extColors.brandWarm.copy(alpha = 0.14f))
                            .yorozuyaClickable(enabled = !refreshingRate, pressedScale = 0.93f, haptic = true) {
                                refreshingRate = true
                                scope.launch {
                                    val r = onRefreshLiveRate()
                                    refreshingRate = false
                                    r.onSuccess { rate ->
                                        Toast.makeText(
                                            context,
                                            String.format(Locale.US, "已更新实时汇率：100¥ ≈ %.2f元", rate * 100),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }.onFailure { err ->
                                        Toast.makeText(context, "刷新失败（离线可手动改）：${err.message}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Icon(Icons.Outlined.Refresh, null, tint = extColors.brandWarm, modifier = Modifier.size(12.dp))
                            Text(
                                text = if (refreshingRate) "刷新中" else "实时",
                                style = MaterialTheme.typography.labelSmall,
                                color = extColors.brandWarm,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (reverseCnyToJpy) {
                    "CNY ¥ ${String.format(Locale.US, "%,.0f", amount)}"
                } else {
                    "JPY ¥ ${String.format(Locale.US, "%,.0f", amount)}"
                },
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 30.sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(10.dp))
            if (!reverseCnyToJpy) {
                YorozuyaSegmentedBar(
                    options = TaxCalcMode.entries.map { it.shortLabel },
                    selectedIndex = TaxCalcMode.entries.indexOf(mode),
                    onSelect = { idx -> mode = TaxCalcMode.entries[idx] },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(extColors.brandWarm.copy(alpha = 0.12f))
                            .border(1.dp, extColors.brandWarm.copy(alpha = 0.34f), RoundedCornerShape(12.dp))
                            .padding(12.dp),
                    ) {
                        Text(result.primaryLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = "¥ ${String.format(Locale.US, "%,.0f", result.finalJpy)}",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = extColors.brandWarm,
                        )
                        Text(result.deltaLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(extColors.recessedSurface)
                            .border(1.dp, extColors.hairline, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                    ) {
                        Text("约合人民币 (CNY)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = String.format(Locale.US, "≈ ¥ %.1f", result.finalCny),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "按 ${String.format(Locale.US, "%.4f", jpyToCnyRate)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(extColors.brandWarm.copy(alpha = 0.12f))
                        .border(1.dp, extColors.brandWarm.copy(alpha = 0.34f), RoundedCornerShape(12.dp))
                        .padding(14.dp),
                ) {
                    Text("约合日元预算 (JPY)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = "≈ ¥ ${String.format(Locale.US, "%,.0f", convertedJpyFromCny)}",
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = extColors.brandWarm,
                    )
                    Text(
                        text = "含 10% 税商品约未税 ¥${String.format(Locale.US, "%,.0f", convertedJpyFromCny / 1.10)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 常用金额快选
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val presets = if (reverseCnyToJpy) {
                listOf("50", "100", "200", "500", "1000", "3000")
            } else {
                listOf("500", "1000", "3000", "5000", "10000", "25000")
            }
            presets.forEach { preset ->
                YorozuyaChoiceChip(
                    label = "¥$preset",
                    selected = amountText == preset,
                    onClick = { amountText = preset },
                )
            }
        }

        // 离线数字键盘
        val rows = listOf(
            listOf("7", "8", "9", "C"),
            listOf("4", "5", "6", "00"),
            listOf("1", "2", "3", "⌫"),
            listOf("0", "000", "复制", "免税门槛"),
        )
        YorozuyaCard(padding = 10.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        row.forEach { key ->
                            val isAction = key in setOf("C", "00", "000", "⌫", "复制", "免税门槛")
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isAction) extColors.brandWarm.copy(alpha = 0.11f) else extColors.recessedSurface)
                                    .border(
                                        1.dp,
                                        if (isAction) extColors.brandWarm.copy(alpha = 0.25f) else extColors.hairline,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                                        when (key) {
                                            "C" -> amountText = "0"
                                            "⌫" -> amountText = amountText.dropLast(1).ifBlank { "0" }
                                            "复制" -> {
                                                val txt = if (reverseCnyToJpy) {
                                                    "人民币 ¥${amount.roundToInt()} ≈ 日元 ¥${convertedJpyFromCny.roundToInt()}"
                                                } else {
                                                    "¥${result.finalJpy.roundToInt()}（约人民币 ¥${String.format(Locale.US, "%.1f", result.finalCny)}）"
                                                }
                                                copyPocketText(context, txt)
                                            }
                                            "免税门槛" -> {
                                                reverseCnyToJpy = false
                                                amountText = "5500"
                                                mode = TaxCalcMode.TAX_FREE_FROM_10
                                                Toast.makeText(context, "日本免税门槛：未税满 ¥5,000（含税 ¥5,500）", Toast.LENGTH_SHORT).show()
                                            }
                                            else -> {
                                                val base = if (amountText == "0") "" else amountText
                                                val next = (base + key).take(9)
                                                amountText = next.ifBlank { "0" }
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = key,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = if (key.length > 2) 11.5.sp else 15.sp,
                                    ),
                                    color = if (isAction) extColors.brandWarm else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (editingRate) {
        var draft by remember(jpyToCnyRate) { mutableStateOf(String.format(Locale.US, "%.4f", jpyToCnyRate)) }
        YorozuyaDialog(
            title = "设置日元换算汇率",
            subtitle = "例如 1 日元 = 0.0470 人民币（即 100 日元 ≈ 4.7 元）",
            onDismissRequest = { editingRate = false },
            actions = {
                YorozuyaGhostButton("取消", height = 36.dp, onClick = { editingRate = false })
                YorozuyaIvoryButton(
                    text = "保存",
                    height = 36.dp,
                    onClick = {
                        val parsed = draft.trim().toDoubleOrNull()
                        if (parsed != null && parsed in 0.005..1.0) {
                            onUpdateRate(parsed)
                            editingRate = false
                        } else {
                            Toast.makeText(context, "请输入 0.005 ~ 1.0 之间的有效汇率", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            },
        ) {
            YorozuyaLabeledField("1 JPY 等于多少 CNY", draft, { draft = it }, placeholder = "0.0470")
        }
    }
}

/**
 * 4. 和历 · 西历填表换算（置顶记住「我的出生和历」+ 双向速查）。
 */
@Composable
internal fun JapaneseEraToolPane(
    savedBirthYear: Int,
    onUpdateBirthYear: (Int) -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val context = LocalContext.current
    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR).coerceAtLeast(2026) }
    var selectedYear by remember(savedBirthYear) { mutableIntStateOf(savedBirthYear) }
    var editingBirth by remember { mutableStateOf(false) }

    val myBirthConv = remember(savedBirthYear, currentYear) {
        JapaneseEraEngine.fromGregorian(savedBirthYear, currentYear)
    }
    val activeConv = remember(selectedYear, currentYear) {
        JapaneseEraEngine.fromGregorian(selectedYear, currentYear)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 我的出生和历置顶卡
        YorozuyaCard(padding = 14.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.PushPin, null, tint = extColors.brandWarm, modifier = Modifier.size(15.dp))
                    Text("我的出生和历（填表直接抄）", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
                }
                YorozuyaGhostButton("修改年份", height = 30.dp, onClick = { editingBirth = true })
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(extColors.brandWarm.copy(alpha = 0.12f))
                    .border(1.dp, extColors.brandWarm.copy(alpha = 0.34f), RoundedCornerShape(12.dp))
                    .yorozuyaClickable(pressedScale = 0.98f, haptic = true) {
                        copyPocketText(context, "${myBirthConv.displayLabel}（${savedBirthYear}年）")
                    }
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = myBirthConv.displayLabel,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = extColors.brandWarm,
                    )
                    Text(
                        text = "公历 ${savedBirthYear} 年 · ${currentYear} 年满 ${myBirthConv.age ?: "-"} 岁",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(Icons.Outlined.ContentCopy, "复制", tint = extColors.brandWarm, modifier = Modifier.size(16.dp))
            }
        }

        // 任意年份双向换算（支持直接输入任意公历年 或 直接选年号+和历年反查西历）
        var eraDir by remember { mutableIntStateOf(0) } // 0: 西历 -> 和历, 1: 和历 -> 西历
        var westInput by remember(selectedYear) { mutableStateOf(selectedYear.toString()) }
        var pickEra by remember { mutableStateOf(JapaneseEra.HEISEI) }
        var eraYearInput by remember { mutableStateOf("10") }
        val eraParsedYear = eraYearInput.toIntOrNull()
        val eraToWestResult = remember(pickEra, eraParsedYear, currentYear) {
            val gYear = eraParsedYear?.let { JapaneseEraEngine.toGregorian(pickEra, it) }
            gYear?.let { JapaneseEraEngine.fromGregorian(it, currentYear) }
        }

        YorozuyaSectionLabel("任意年份双向换算")
        YorozuyaCard(padding = 14.dp) {
            YorozuyaSegmentedBar(
                options = listOf("西历 → 和历", "和历 → 西历"),
                selectedIndex = eraDir,
                onSelect = { eraDir = it },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))

            if (eraDir == 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    YorozuyaTextField(
                        value = westInput,
                        onValueChange = { raw ->
                            val digits = raw.filter(Char::isDigit).take(4)
                            westInput = digits
                            val yr = digits.toIntOrNull()
                            if (yr != null && yr in 1912..2050) selectedYear = yr
                        },
                        placeholder = "输入4位西历年，如 1993",
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    YorozuyaGhostButton("-1", height = 38.dp, onClick = { selectedYear = (selectedYear - 1).coerceAtLeast(1912) })
                    YorozuyaGhostButton("+1", height = 38.dp, onClick = { selectedYear = (selectedYear + 1).coerceAtMost(2040) })
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(extColors.recessedSurface)
                        .yorozuyaClickable(pressedScale = 0.98f, haptic = true) {
                            copyPocketText(context, "${activeConv.displayLabel}（${activeConv.gregorianYear}年）")
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = activeConv.displayLabel,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "西历 ${activeConv.gregorianYear} 年" + (activeConv.age?.let { " · 距今年 $it 年/岁" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.Outlined.ContentCopy, "复制", tint = extColors.brandWarm, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(currentYear, 2025, 2020, 2019, 2005, 2000, 1998, 1995, 1990, 1989, 1985, 1975).distinct().forEach { yr ->
                        YorozuyaChoiceChip(
                            label = "$yr",
                            selected = selectedYear == yr,
                            onClick = { selectedYear = yr },
                        )
                    }
                }
            } else {
                YorozuyaSegmentedBar(
                    options = JapaneseEra.entries.map { it.label },
                    selectedIndex = JapaneseEra.entries.indexOf(pickEra),
                    onSelect = { idx ->
                        pickEra = JapaneseEra.entries[idx]
                        val maxY = JapaneseEraEngine.maxEraYear(pickEra, currentYear)
                        if ((eraYearInput.toIntOrNull() ?: 1) > maxY) eraYearInput = "1"
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                val maxY = JapaneseEraEngine.maxEraYear(pickEra, currentYear)
                YorozuyaTextField(
                    value = eraYearInput,
                    onValueChange = { raw -> eraYearInput = raw.filter(Char::isDigit).take(2) },
                    placeholder = "输入${pickEra.label}年数（1 ~ $maxY）",
                    singleLine = true,
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(extColors.recessedSurface)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    if (eraToWestResult != null) {
                        Column {
                            Text(
                                text = "西历 ${eraToWestResult.gregorianYear} 年",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = extColors.brandWarm,
                            )
                            Text(
                                text = "${eraToWestResult.displayLabel}" + (eraToWestResult.age?.let { " · ${currentYear}年满 $it 岁" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        Text(
                            text = "${pickEra.label}有效范围：1 ~ $maxY 年（${pickEra.startYear} ~ ${pickEra.endYear ?: (currentYear + 10)}）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // 常见节点速查表
        YorozuyaSectionLabel("日本填表常用对照")
        YorozuyaCard(padding = 12.dp) {
            val milestones = listOf(
                currentYear to "今年",
                2019 to "令和元年（5月起）",
                2000 to "千禧年",
                1995 to "常见出生年",
                1989 to "平成元年 / 昭和64年",
                1970 to "昭和中后期",
            )
            milestones.forEachIndexed { idx, (yr, note) ->
                if (idx > 0) HorizontalDivider(color = extColors.hairline)
                val conv = JapaneseEraEngine.fromGregorian(yr, currentYear)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(conv.displayLabel, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                        Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        text = "${yr}年" + (conv.age?.let { if (it > 0) " · ${it}岁" else "" } ?: ""),
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                        color = extColors.brandWarm,
                    )
                }
            }
        }
    }

    if (editingBirth) {
        var draft by remember(savedBirthYear) { mutableStateOf(savedBirthYear.toString()) }
        YorozuyaDialog(
            title = "设置出生年份",
            onDismissRequest = { editingBirth = false },
            actions = {
                YorozuyaGhostButton("取消", height = 36.dp, onClick = { editingBirth = false })
                YorozuyaIvoryButton(
                    text = "保存",
                    height = 36.dp,
                    onClick = {
                        val yr = draft.trim().toIntOrNull()
                        if (yr != null && yr in 1920..currentYear) {
                            onUpdateBirthYear(yr)
                            selectedYear = yr
                            editingBirth = false
                        } else {
                            Toast.makeText(context, "请输入 1920 ~ $currentYear 之间的年份", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            },
        ) {
            YorozuyaLabeledField("公历出生年份", draft, { draft = it }, placeholder = "例如：1998")
        }
    }
}

/**
 * 5. 五十音速查（清音 / 浊音半浊音 / 拗音 + 易混字对比 + 点按发声）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GojuonToolPane(
    onSpeak: (String, Boolean) -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    var group by remember { mutableStateOf(KanaGroup.SEION) }
    var lookupInput by remember { mutableStateOf("") }
    val cells = remember(group) {
        when (group) {
            KanaGroup.SEION -> GojuonCatalog.seion
            KanaGroup.DAKUON -> GojuonCatalog.dakuon
            KanaGroup.YOON -> GojuonCatalog.yoon
        }
    }
    val columns = if (group == KanaGroup.YOON) 3 else 5
    var selected by remember { mutableStateOf(GojuonCatalog.seion.filterNotNull().first()) }
    val searchHits = remember(lookupInput) { GojuonCatalog.search(lookupInput) }
    val breakdown = remember(lookupInput) { GojuonCatalog.transliterateKana(lookupInput) }
    val matchedHiraSet = remember(searchHits) { searchHits.map { it.second.hira }.toSet() }

    // 切换分组后若当前选中假名不在该组，选中该组首个假名（避免搜索自动跳转时覆盖）
    LaunchedEffect(group) {
        val valid = cells.filterNotNull()
        if (valid.none { it.hira == selected.hira }) {
            selected = valid.first()
        }
    }

    // 跨清音/浊音/拗音精确命中单个假名（如 tsu / sho / ツ）时自动切组并选中
    LaunchedEffect(lookupInput) {
        val q = lookupInput.trim()
        if (q.isNotEmpty() && searchHits.isNotEmpty()) {
            val first = searchHits.first()
            val isExact = first.second.roma.equals(q, ignoreCase = true) ||
                first.second.hira == q ||
                first.second.kata == q ||
                searchHits.size == 1
            if (isExact) {
                group = first.first
                selected = first.second
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 跨全表搜索（罗马音 / 平片假名）与片假名外来语拆音朗读
        YorozuyaCard(padding = 12.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                YorozuyaTextField(
                    value = lookupInput,
                    onValueChange = { lookupInput = it },
                    placeholder = "搜罗马音(tsu)或假名词(カフェラテ)",
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                if (lookupInput.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(extColors.recessedSurface)
                            .border(1.dp, extColors.hairline, RoundedCornerShape(9.dp))
                            .yorozuyaClickable(pressedScale = 0.92f, haptic = true) { lookupInput = "" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "清空",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (searchHits.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    searchHits.take(12).forEach { (hitGroup, cell) ->
                        val isActive = selected.hira == cell.hira
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (isActive) extColors.brandWarm.copy(alpha = 0.18f) else extColors.recessedSurface)
                                .border(
                                    1.dp,
                                    if (isActive) extColors.brandWarm.copy(alpha = 0.65f) else extColors.hairline,
                                    RoundedCornerShape(9.dp),
                                )
                                .yorozuyaClickable(pressedScale = 0.94f, haptic = true) {
                                    group = hitGroup
                                    selected = cell
                                    onSpeak(cell.hira, false)
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(cell.hira, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                            Text(cell.kata, style = MaterialTheme.typography.labelMedium, color = extColors.brandWarm)
                            Text(
                                cell.roma,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else if (breakdown.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = breakdown.joinToString(" ") { it.second },
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = extColors.brandWarm,
                        modifier = Modifier.weight(1f),
                    )
                    val gojuonTtsState by JapaneseTtsPlayer.playbackState.collectAsState()
                    val isSpeakingWord = gojuonTtsState.isSpeaking && gojuonTtsState.activeText == lookupInput.trim()
                    YorozuyaGhostButton(
                        text = if (isSpeakingWord) "停止" else "朗读整词",
                        icon = if (isSpeakingWord) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp,
                        height = 30.dp,
                        onClick = {
                            if (isSpeakingWord) JapaneseTtsPlayer.stop()
                            else onSpeak(lookupInput.trim(), true)
                        },
                    )
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    breakdown.forEach { (kana, roma) ->
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(extColors.recessedSurface)
                                .border(1.dp, extColors.hairline, RoundedCornerShape(8.dp))
                                .yorozuyaClickable(pressedScale = 0.94f, haptic = true) { onSpeak(kana, false) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(kana, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
                            Text(roma, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontSize = 10.sp), color = extColors.brandWarm)
                        }
                    }
                }
            } else if (lookupInput.trim().isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "无匹配假名",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        YorozuyaSegmentedBar(
            options = KanaGroup.entries.map { it.label },
            selectedIndex = KanaGroup.entries.indexOf(group),
            onSelect = { idx -> group = KanaGroup.entries[idx] },
            modifier = Modifier.fillMaxWidth(),
        )

        // 当前选中假名详情 + 易混字提示 + 发音
        YorozuyaCard(padding = 14.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = selected.hira,
                        style = MaterialTheme.typography.headlineLarge.copy(fontSize = 36.sp, fontWeight = FontWeight.ExtraBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "片假名 ${selected.kata}  ·  ${selected.roma}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = extColors.brandWarm,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (selected.tip.isNotBlank()) {
                            Text(
                                text = selected.tip,
                                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                val kanaTtsState by JapaneseTtsPlayer.playbackState.collectAsState()
                val isSpeakingKana = kanaTtsState.isSpeaking && kanaTtsState.activeText == selected.hira
                YorozuyaIvoryButton(
                    text = if (isSpeakingKana) "停止" else "发音",
                    icon = if (isSpeakingKana) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp,
                    height = 36.dp,
                    onClick = {
                        if (isSpeakingKana) JapaneseTtsPlayer.stop()
                        else onSpeak(selected.hira, false)
                    },
                )
            }
        }

        // 假名矩阵
        val rows = remember(cells, columns) { cells.chunked(columns) }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (i in 0 until columns) {
                        val cell = row.getOrNull(i)
                        if (cell == null) {
                            Spacer(Modifier.weight(1f))
                        } else {
                            val isOn = cell.hira == selected.hira || cell.hira in matchedHiraSet
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(if (isOn) extColors.brandWarm.copy(alpha = 0.16f) else extColors.cardSurface)
                                    .border(
                                        1.dp,
                                        if (isOn) extColors.brandWarm.copy(alpha = 0.55f) else extColors.hairline,
                                        RoundedCornerShape(11.dp),
                                    )
                                    .yorozuyaClickable(pressedScale = 0.93f, haptic = true) {
                                        selected = cell
                                        onSpeak(cell.hira, false)
                                    }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(1.dp),
                            ) {
                                Text(
                                    text = cell.hira,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = cell.kata,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = extColors.brandWarm,
                                )
                                Text(
                                    text = cell.roma,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 6. 日本生活换算：租房看房 坪 / 畳 ↔ ㎡ 实时算 + 日本鞋服尺码对照。
 */
@Composable
internal fun UnitSizeToolPane() {
    val extColors = LocalYorozuyaColors.current
    var areaInput by remember { mutableStateOf("25") }
    var areaMode by remember { mutableIntStateOf(0) } // 0: ㎡ -> 坪/畳, 1: 畳 -> ㎡/坪, 2: 坪 -> ㎡/畳
    val areaVal = areaInput.toDoubleOrNull() ?: 0.0

    val sqm = when (areaMode) {
        0 -> areaVal
        1 -> UnitSizeEngine.sqmFromTatami(areaVal)
        else -> UnitSizeEngine.sqmFromTsubo(areaVal)
    }
    val tatami = UnitSizeEngine.tatamiFromSqm(sqm)
    val tsubo = UnitSizeEngine.tsuboFromSqm(sqm)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        YorozuyaSectionLabel("日本租房面积换算（1 畳 ≈ 1.62㎡ · 1 坪 ≈ 3.31㎡）")
        YorozuyaCard(padding = 14.dp) {
            YorozuyaSegmentedBar(
                options = listOf("输入 ㎡", "输入 畳(帖)", "输入 坪"),
                selectedIndex = areaMode,
                onSelect = { areaMode = it },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            YorozuyaTextField(
                value = areaInput,
                onValueChange = { areaInput = it.filter { ch -> ch.isDigit() || ch == '.' }.take(8) },
                placeholder = "输入面积数字",
                singleLine = true,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("6" to 1, "8" to 1, "10" to 1, "20" to 0, "25" to 0, "40" to 0).forEach { (v, m) ->
                    val lbl = if (m == 1) "${v} 畳" else "${v} ㎡"
                    YorozuyaChoiceChip(
                        label = lbl,
                        selected = areaInput == v && areaMode == m,
                        onClick = {
                            areaMode = m
                            areaInput = v
                        },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricMiniBox("平方米 (㎡)", String.format(Locale.US, "%.1f ㎡", sqm), true, Modifier.weight(1f))
                MetricMiniBox("榻榻米 (畳)", String.format(Locale.US, "%.1f 畳", tatami), false, Modifier.weight(1f))
                MetricMiniBox("日式坪 (坪)", String.format(Locale.US, "%.1f 坪", tsubo), false, Modifier.weight(1f))
            }
        }

        YorozuyaSectionLabel("日本鞋码对照（JP cm ↔ 中国/欧码 ↔ 美码）")
        YorozuyaCard(padding = 10.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            ) {
                Text("日本 (cm)", style = MaterialTheme.typography.labelSmall, color = extColors.brandWarm, modifier = Modifier.weight(1f))
                Text("中国 / EU", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text("US 男 / 女", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            }
            UnitSizeEngine.shoeSizes.forEach { r ->
                HorizontalDivider(color = extColors.hairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 7.dp),
                ) {
                    Text(r.jpCm, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
                    Text(r.cnEur, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.weight(1f))
                    Text("${r.usMen} / ${r.usWomen}", style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                }
            }
        }

        YorozuyaSectionLabel("服装尺码参考（日版偏修身）")
        YorozuyaCard(padding = 10.dp) {
            UnitSizeEngine.clothingSizes.forEachIndexed { idx, r ->
                if (idx > 0) HorizontalDivider(color = extColors.hairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(r.jp, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = extColors.brandWarm, modifier = Modifier.weight(0.9f))
                    Text(r.cnRef, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1.2f))
                    Text(r.heightCm, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun MetricMiniBox(label: String, value: String, highlight: Boolean, modifier: Modifier = Modifier) {
    val extColors = LocalYorozuyaColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (highlight) extColors.brandWarm.copy(alpha = 0.12f) else extColors.recessedSurface)
            .border(1.dp, if (highlight) extColors.brandWarm.copy(alpha = 0.35f) else extColors.hairline, RoundedCornerShape(11.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
            color = if (highlight) extColors.brandWarm else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * 7. 应急求助卡（110 / 119 / #7119 / #9110 一键预填拨号 + 断网可用全屏大字求助卡）。
 */
@Composable
internal fun EmergencyCardToolPane(
    personalCard: PersonalAddressCard,
    onShowFullScreen: (FullScreenCardPayload) -> Unit,
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        YorozuyaSectionLabel("断网大字求助出示卡（亮给路人/工作人员看）")
        BuiltinPhraseCatalog.emergencyHelpCards.forEach { card ->
            YorozuyaCard(padding = 13.dp) {
                Text(card.zhTitle, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = extColors.recording)
                Spacer(Modifier.height(4.dp))
                Text(card.jaText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(8.dp))
                YorozuyaIvoryButton(
                    text = "全屏大字求助（附个人应急备注）",
                    icon = Icons.Outlined.Fullscreen,
                    height = 38.dp,
                    onClick = {
                        onShowFullScreen(
                            FullScreenCardPayload(
                                eyebrow = "EMERGENCY HELP · 緊急のお願い",
                                badge = card.zhTitle,
                                primaryJa = card.jaText,
                                furigana = card.furigana,
                                secondaryZh = card.zhExplain,
                                extraCheckedLines = listOfNotNull(
                                    personalCard.bloodAndAllergy.takeIf { it.isNotBlank() },
                                    personalCard.emergencyContact.takeIf { it.isNotBlank() },
                                ),
                                speakText = card.jaText,
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        YorozuyaSectionLabel("日本应急电话")
        YorozuyaCard(padding = 10.dp) {
            BuiltinPhraseCatalog.emergencyNumbers.forEachIndexed { idx, item ->
                if (idx > 0) HorizontalDivider(color = extColors.hairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .yorozuyaClickable(pressedScale = 0.98f, haptic = true) {
                            val dial = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(item.number)}"))
                            runCatching { context.startActivity(dial) }
                        }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (item.urgent) extColors.recording.copy(alpha = 0.16f) else extColors.brandWarm.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = item.number,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.ExtraBold,
                            ),
                            color = if (item.urgent) extColors.recording else extColors.brandWarm,
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                        Text(item.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Outlined.Call, "打开拨号盘", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
