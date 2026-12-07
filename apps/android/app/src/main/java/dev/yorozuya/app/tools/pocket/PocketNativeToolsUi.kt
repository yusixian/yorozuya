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
import androidx.compose.material.icons.outlined.Stop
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
import dev.yorozuya.app.ui.components.YorozuyaSwitch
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
    assistRuntime: ToolAssistRuntime? = null,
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
                                    extraItems = checkedExtras.map { line ->
                                        FullScreenCardItem(
                                            labelJa = "補足・お願い",
                                            labelZh = "补充说明",
                                            value = line,
                                        )
                                    },
                                    speakText = activeCard.jaText,
                                    purposeJa = "食事・お願いの確認用です。",
                                    purposeZh = "用餐 / 沟通说明，请帮忙确认",
                                    showFieldLabels = config.showCardFieldLabels,
                                    allowToggleFieldLabels = checkedExtras.isNotEmpty(),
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (assistRuntime != null) {
                    val phraseFields = remember(title, ja, furi, zh) {
                        listOf(
                            AssistFieldSchema("zhTitle", "场景标题（中文）", title, "简短中文标题"),
                            AssistFieldSchema("jaText", "日文正文", ja, "自然礼貌的日文敬语"),
                            AssistFieldSchema("furigana", "假名读音", furi, "平假名读音，空格分节"),
                            AssistFieldSchema("zhExplain", "中文核对说明", zh, "方便自己一眼核对"),
                        )
                    }
                    PocketToolAiAssistCard(
                        toolTitle = "日文出示卡片（手写卡）",
                        fields = phraseFields,
                        runtime = assistRuntime,
                        placeholder = "描述场景，如：对坚果过敏、不要放香菜，请帮我写成礼貌日文…",
                        onApplyPatches = { patches ->
                            patches["zhTitle"]?.let { title = it }
                            patches["jaText"]?.let { ja = it }
                            patches["furigana"]?.let { furi = it }
                            patches["zhExplain"]?.let { zh = it }
                        },
                    )
                }
                YorozuyaLabeledField("场景标题（中文）", title, { title = it }, placeholder = "例如：免税袋不要拆封确认")
                YorozuyaLabeledField("日文正文（必填）", ja, { ja = it }, placeholder = "例：免税品は出国まで開封しないでくださいか？", singleLine = false, minHeight = 76.dp)
                YorozuyaLabeledField("假名读音（可选）", furi, { furi = it }, placeholder = "例：めんぜいひん は...")
                YorozuyaLabeledField("中文核对说明（可选）", zh, { zh = it }, placeholder = "方便自己一眼确认含义")
            }
        }
    }
}

/**
 * 2. 地址 & 片假名卡（纯本地保存、支持多人档案切换、同类多条/自定义字段、场景一键勾选与全屏亮屏）。
 */
private data class AddressDisplayRow(
    val key: String,
    val label: String,
    val labelJa: String,
    val tag: String,
    val value: String,
    val kind: AddressFieldKind? = null,
    val extraField: AddressProfileField? = null,
)

private fun AddressFieldKind.defaultJaLabel(): String = when (this) {
    AddressFieldKind.ADDRESS -> "ご住所"
    AddressFieldKind.PHONE -> "電話番号"
    AddressFieldKind.MEDICAL -> "医療・アレルギー"
    AddressFieldKind.CUSTOM -> "補足情報"
}

@Composable
internal fun PersonalAddressCardPane(
    profiles: List<AddressProfile>,
    onUpsertProfile: (AddressProfile) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onUpsertExtraField: (profileId: String, field: AddressProfileField) -> Unit,
    onDeleteExtraField: (profileId: String, fieldId: String) -> Unit,
    onShowFullScreen: (FullScreenCardPayload) -> Unit,
    assistRuntime: ToolAssistRuntime? = null,
    placeRepository: dev.yorozuya.app.core.places.PlaceRepository? = null,
    showFieldLabels: Boolean = true,
    onShowFieldLabelsChange: (Boolean) -> Unit = {},
    purposeJa: String = "配送・受取人情報です。",
    purposeZh: String = "寄件 / 快递：这是收件人信息",
    onPurposeChange: (String, String) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val extColors = LocalYorozuyaColors.current

    var activeProfileId by remember { mutableStateOf(AddressProfile.SELF_ID) }
    val activeProfile = remember(profiles, activeProfileId) {
        profiles.firstOrNull { it.id == activeProfileId } ?: profiles.first()
    }
    val card = activeProfile.card

    var editingProfile by remember { mutableStateOf(false) }
    var creatingProfile by remember { mutableStateOf(false) }
    var editingExtraField by remember { mutableStateOf<AddressProfileField?>(null) }
    var addingExtraField by remember { mutableStateOf(false) }
    var confirmDeleteProfile by remember { mutableStateOf(false) }
    var editingPurpose by remember { mutableStateOf(false) }

    val rows = remember(activeProfile) {
        buildList {
            add(AddressDisplayRow("name", "姓名（汉字 / 片假名）", "お名前（フリガナ）", "", "${card.nameKanji}\n${card.nameKatakana}".trim()))
            if (card.postalCode.isNotBlank() || activeProfile.isSelf) {
                add(AddressDisplayRow("postal", "邮编（〒）", "郵便番号", "", if (card.postalCode.isNotBlank()) "〒${card.postalCode}" else "", AddressFieldKind.ADDRESS))
            }
            add(AddressDisplayRow("address", "日文住址", "ご住所", if (activeProfile.extraFields.any { it.kind == AddressFieldKind.ADDRESS }) "默认" else "", card.addressJa, AddressFieldKind.ADDRESS))
            if (card.buildingJa.isNotBlank() || activeProfile.isSelf) {
                add(AddressDisplayRow("building", "建筑 / 房间号", "建物・部屋番号", "", card.buildingJa, AddressFieldKind.ADDRESS))
            }
            add(AddressDisplayRow("phone", "电话", "電話番号", if (activeProfile.extraFields.any { it.kind == AddressFieldKind.PHONE }) "默认" else "", card.phone, AddressFieldKind.PHONE))
            if (card.emergencyContact.isNotBlank() || activeProfile.isSelf) {
                add(AddressDisplayRow("emergency", "紧急联系人", "緊急連絡先", "", card.emergencyContact, AddressFieldKind.PHONE))
            }
            if (card.bloodAndAllergy.isNotBlank() || activeProfile.isSelf) {
                add(AddressDisplayRow("medical", "过敏史 / 血型", "アレルギー・血液型", "", card.bloodAndAllergy, AddressFieldKind.MEDICAL))
            }
            activeProfile.extraFields.forEach { ef ->
                add(
                    AddressDisplayRow(
                        key = "extra_${ef.id}",
                        label = ef.kind.label,
                        labelJa = ef.tag.trim().ifBlank { ef.kind.defaultJaLabel() },
                        tag = ef.tag,
                        value = ef.value,
                        kind = ef.kind,
                        extraField = ef,
                    ),
                )
            }
        }
    }

    var visibleFields by remember(activeProfile.id) {
        mutableStateOf(
            rows.filter { it.key in setOf("name", "postal", "address", "building") && it.value.isNotBlank() }
                .map { it.key }
                .toSet()
                .ifEmpty { rows.filter { it.value.isNotBlank() }.take(3).map { it.key }.toSet() },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 方向 A：顶部人物 / 地点档案切换条 + 新建按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            profiles.forEach { prof ->
                val selected = prof.id == activeProfile.id
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (selected) extColors.brandWarm.copy(alpha = 0.14f) else extColors.cardSurface)
                        .border(
                            1.dp,
                            if (selected) extColors.brandWarm.copy(alpha = 0.45f) else extColors.hairline,
                            RoundedCornerShape(999.dp),
                        )
                        .yorozuyaClickable(pressedScale = 0.96f, haptic = true) {
                            activeProfileId = prof.id
                        }
                        .padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (selected) extColors.brandWarm else extColors.recessedSurface),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = prof.avatarLabel.take(1).ifBlank { "他" },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = if (selected) Color(0xFF141311) else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = prof.name.ifBlank { if (prof.isSelf) "我" else "未命名" },
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        ),
                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(extColors.cardSurface)
                    .border(1.dp, extColors.hairline, RoundedCornerShape(999.dp))
                    .yorozuyaClickable(pressedScale = 0.94f, haptic = true) { creatingProfile = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "新建他人档案", tint = extColors.brandWarm, modifier = Modifier.size(16.dp))
            }
        }

        if (assistRuntime != null) {
            val addressFields = remember(activeProfile) {
                buildList {
                    add(AssistFieldSchema("nameKanji", "姓名（汉字 / 拼音）", card.nameKanji, "例：林 悠真"))
                    add(AssistFieldSchema("nameKatakana", "片假名姓名（フリガナ）", card.nameKatakana, "标准全角片假名，例：リン ユウマ"))
                    add(AssistFieldSchema("postalCode", "邮编（7位，不带〒）", card.postalCode, "例：155-0031"))
                    add(AssistFieldSchema("addressJa", "日文住址", card.addressJa, "都道府县市区町村番地"))
                    add(AssistFieldSchema("buildingJa", "建筑 / 房间号", card.buildingJa, "例：下北沢メゾン 302号室"))
                    add(AssistFieldSchema("phone", "日本手机号", card.phone, "例：080-0000-0123"))
                    add(AssistFieldSchema("emergencyContact", "紧急联系人", card.emergencyContact, "例：緊急連絡先：090-0000-0456（友人）"))
                    add(AssistFieldSchema("bloodAndAllergy", "过敏史 / 血型", card.bloodAndAllergy, "例：アレルギー：エビ・カニ / 血液型：O"))
                    activeProfile.extraFields.forEach { ef ->
                        add(AssistFieldSchema("extra_${ef.id}", "${ef.kind.label}${if (ef.tag.isNotBlank()) "（${ef.tag}）" else ""}", ef.value))
                    }
                }
            }
            PocketToolAiAssistCard(
                toolTitle = "地址 & 片假名卡 · ${activeProfile.name}",
                fields = addressFields,
                runtime = assistRuntime,
                placeholder = "粘贴一段中文/日文住址、公司信息、姓名或电话，或选一张名片/证件照…",
                sensitiveLocalHint = true,
                allowNewFields = true,
                onApplyPatches = {},
                onApplyAllProposals = { patches, newFields ->
                    val nextCard = card.copy(
                        nameKanji = patches["nameKanji"] ?: card.nameKanji,
                        nameKatakana = patches["nameKatakana"] ?: card.nameKatakana,
                        postalCode = (patches["postalCode"] ?: card.postalCode).removePrefix("〒").trim(),
                        addressJa = patches["addressJa"] ?: card.addressJa,
                        buildingJa = patches["buildingJa"] ?: card.buildingJa,
                        phone = patches["phone"] ?: card.phone,
                        emergencyContact = patches["emergencyContact"] ?: card.emergencyContact,
                        bloodAndAllergy = patches["bloodAndAllergy"] ?: card.bloodAndAllergy,
                    )
                    val updatedExtras = activeProfile.extraFields.map { ef ->
                        val updated = patches["extra_${ef.id}"]
                        if (updated != null) ef.copy(value = updated) else ef
                    }
                    val addedExtras = PocketToolAiAssistEngine.toAddressExtraFields(newFields)
                    onUpsertProfile(
                        activeProfile.copy(
                            card = nextCard,
                            extraFields = updatedExtras + addedExtras,
                        ),
                    )
                    if (addedExtras.isNotEmpty()) {
                        visibleFields = visibleFields + addedExtras.map { "extra_${it.id}" }
                    }
                },
                secondaryApplyActions = listOf(
                    AssistApplyAction("建为新角色") { selected ->
                        val newId = "prof_${System.currentTimeMillis()}"
                        val created = PocketToolAiAssistEngine.buildNewAddressProfileFromPatches(selected, newId)
                        onUpsertProfile(created)
                        activeProfileId = newId
                        Toast.makeText(context, "已新建「${created.name}」档案", Toast.LENGTH_SHORT).show()
                    },
                    AssistApplyAction("追加为扩展字段") { selected ->
                        val appended = PocketToolAiAssistEngine.buildAppendedExtraFieldsFromPatches(selected)
                        if (appended.isNotEmpty()) {
                            onUpsertProfile(
                                activeProfile.copy(extraFields = activeProfile.extraFields + appended),
                            )
                            visibleFields = visibleFields + appended.map { "extra_${it.id}" }
                            Toast.makeText(context, "已追加 ${appended.size} 项扩展字段", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "没有可追加的新字段", Toast.LENGTH_SHORT).show()
                        }
                    },
                ),
            )
        }

        // 快捷场景勾选预设（打车只亮住址 / 寄件填表 / 就医全览）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val taxiSet = rows.filter { it.kind == AddressFieldKind.ADDRESS && it.value.isNotBlank() }.map { it.key }.toSet()
            val deliverySet = rows.filter {
                (it.key == "name" || it.kind == AddressFieldKind.ADDRESS || it.kind == AddressFieldKind.PHONE) && it.value.isNotBlank()
            }.map { it.key }.toSet()
            val clinicSet = rows.filter { it.value.isNotBlank() }.map { it.key }.toSet()
            YorozuyaChoiceChip(
                label = "打车只亮住址",
                selected = visibleFields == taxiSet && taxiSet.isNotEmpty(),
                onClick = {
                    visibleFields = taxiSet
                    onShowFieldLabelsChange(false)
                    onPurposeChange("この住所までお願いします。", "打车：请送我到这个地址")
                },
            )
            YorozuyaChoiceChip(
                label = "寄件/网购填表",
                selected = visibleFields == deliverySet && deliverySet.isNotEmpty(),
                onClick = {
                    visibleFields = deliverySet
                    onShowFieldLabelsChange(true)
                    onPurposeChange("配送・受取人情報です。", "寄件 / 快递：这是收件人信息")
                },
            )
            YorozuyaChoiceChip(
                label = "全部字段",
                selected = visibleFields == clinicSet && clinicSet.isNotEmpty(),
                onClick = {
                    visibleFields = clinicSet
                    onShowFieldLabelsChange(true)
                    onPurposeChange("受付・記入用の本人情報です。", "诊所 / 柜台：挂号或填表用本人信息")
                },
            )
        }

        // 出示卡用途说明预览 + 显示字段名开关
        YorozuyaCard(padding = 10.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .yorozuyaClickable(pressedScale = 0.99f, haptic = true) { editingPurpose = true }
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "卡片用途一句话说明",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = extColors.brandWarm,
                    )
                    Text(
                        text = purposeJa.ifBlank { "已隐藏用途说明（点此设置预设或自定义）" },
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (purposeJa.isNotBlank()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = if (purposeJa.isNotBlank()) "预设 / 改" else "启用",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = extColors.brandWarm,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            HorizontalDivider(color = extColors.hairline, modifier = Modifier.padding(vertical = 8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "出示时显示字段名（項目名）",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "开启后每项上方打印日文标签，亮屏后也可随时切换",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                YorozuyaSwitch(
                    checked = showFieldLabels,
                    onCheckedChange = onShowFieldLabelsChange,
                )
            }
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
                onClick = { editingProfile = true },
                modifier = Modifier.weight(0.8f),
            )
            YorozuyaGhostButton(
                text = "复制已勾",
                icon = Icons.Outlined.ContentCopy,
                height = 38.dp,
                enabled = visibleFields.isNotEmpty(),
                onClick = {
                    val text = rows.filter { it.key in visibleFields && it.value.isNotBlank() }
                        .joinToString("\n") { it.value }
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
                    val chosen = rows.filter { it.key in visibleFields && it.value.isNotBlank() }
                    val mainText = chosen.joinToString("\n") { it.value }
                    onShowFullScreen(
                        FullScreenCardPayload(
                            eyebrow = "${activeProfile.name} · ADDRESS & CONTACT",
                            badge = "仅展示本次勾选的 ${chosen.size} 项",
                            primaryJa = mainText,
                            furigana = "",
                            secondaryZh = "如需核对，请对照上方片假名与邮编",
                            items = chosen.map { row ->
                                FullScreenCardItem(
                                    labelJa = row.labelJa,
                                    labelZh = row.label,
                                    value = row.value,
                                )
                            },
                            speakText = card.addressJa.ifBlank { chosen.firstOrNull()?.value.orEmpty() },
                            purposeJa = purposeJa,
                            purposeZh = purposeZh,
                            showFieldLabels = showFieldLabels,
                            allowToggleFieldLabels = true,
                            allowEditPurpose = true,
                        ),
                    )
                },
                modifier = Modifier.weight(1.1f),
            )
        }

        YorozuyaCard(padding = 10.dp) {
            rows.forEachIndexed { idx, row ->
                if (idx > 0) HorizontalDivider(color = extColors.hairline)
                val checked = row.key in visibleFields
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
                            visibleFields = if (checked) visibleFields - row.key else visibleFields + row.key
                        },
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (row.extraField != null) {
                                    Modifier.yorozuyaClickable { editingExtraField = row.extraField }
                                } else {
                                    Modifier
                                },
                            ),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = row.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (row.tag.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(extColors.brandWarm.copy(alpha = 0.14f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = row.tag,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                        color = extColors.brandWarm,
                                    )
                                }
                            }
                        }
                        Text(
                            text = row.value.ifBlank { "未填写" },
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (row.value.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (row.value.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(extColors.recessedSurface)
                                .border(1.dp, extColors.hairline, RoundedCornerShape(8.dp))
                                .yorozuyaClickable(pressedScale = 0.93f, haptic = true) {
                                    copyPocketText(context, row.value, "已复制：${row.label}")
                                }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Outlined.ContentCopy, "复制", tint = extColors.brandWarm, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }

        // 添加同类型多条 / 自定义字段入口
        YorozuyaGhostButton(
            text = "为「${activeProfile.name}」添加住址 / 电话 / 自定义字段",
            icon = Icons.Outlined.Add,
            height = 38.dp,
            onClick = { addingExtraField = true },
            modifier = Modifier.fillMaxWidth(),
        )
    }

    // 编辑当前档案弹窗
    if (editingPurpose) {
        ShowCardPurposeEditorDialog(
            initialJa = purposeJa,
            initialZh = purposeZh,
            onDismiss = { editingPurpose = false },
            onSave = { nextJa, nextZh ->
                onPurposeChange(nextJa, nextZh)
                editingPurpose = false
            },
        )
    }

    if (editingProfile) {
        var profileName by remember(activeProfile) { mutableStateOf(activeProfile.name) }
        var relation by remember(activeProfile) { mutableStateOf(activeProfile.relation) }
        var nameKanji by remember(activeProfile) { mutableStateOf(card.nameKanji) }
        var nameKatakana by remember(activeProfile) { mutableStateOf(card.nameKatakana) }
        var postal by remember(activeProfile) { mutableStateOf(card.postalCode) }
        var address by remember(activeProfile) { mutableStateOf(card.addressJa) }
        var building by remember(activeProfile) { mutableStateOf(card.buildingJa) }
        var phone by remember(activeProfile) { mutableStateOf(card.phone) }
        var emergency by remember(activeProfile) { mutableStateOf(card.emergencyContact) }
        var medical by remember(activeProfile) { mutableStateOf(card.bloodAndAllergy) }

        YorozuyaDialog(
            title = if (activeProfile.isSelf) "编辑本人地址 & 片假名卡" else "编辑「${activeProfile.name}」",
            onDismissRequest = { editingProfile = false },
            actions = {
                if (!activeProfile.isSelf) {
                    YorozuyaGhostButton(
                        text = "删除",
                        height = 36.dp,
                        textColor = MaterialTheme.colorScheme.error,
                        onClick = {
                            editingProfile = false
                            confirmDeleteProfile = true
                        },
                    )
                }
                YorozuyaGhostButton(text = "取消", height = 36.dp, onClick = { editingProfile = false })
                YorozuyaIvoryButton(
                    text = "保存",
                    height = 36.dp,
                    onClick = {
                        val updatedCard = PersonalAddressCard(
                            nameKanji = nameKanji.trim(),
                            nameKatakana = nameKatakana.trim(),
                            postalCode = postal.trim(),
                            addressJa = address.trim(),
                            buildingJa = building.trim(),
                            phone = phone.trim(),
                            emergencyContact = emergency.trim(),
                            bloodAndAllergy = medical.trim(),
                        )
                        val nextName = profileName.trim().ifBlank {
                            updatedCard.nameKanji.substringBefore("（").substringBefore("(").trim().ifBlank { activeProfile.name }
                        }
                        onUpsertProfile(
                            activeProfile.copy(
                                name = nextName,
                                relation = relation.trim(),
                                card = updatedCard,
                            ),
                        )
                        editingProfile = false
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
                if (assistRuntime != null) {
                    val editFields = remember(
                        activeProfile.isSelf,
                        profileName,
                        relation,
                        nameKanji,
                        nameKatakana,
                        postal,
                        address,
                        building,
                        phone,
                        emergency,
                        medical,
                    ) {
                        buildList {
                            if (!activeProfile.isSelf) {
                                add(AssistFieldSchema("profileName", "档案简称", profileName, "例：公司 / 伴侣 / 房东"))
                                add(AssistFieldSchema("relation", "关系说明", relation, "例：家人 / 朋友 / 公司 / 房东"))
                            }
                            add(AssistFieldSchema("nameKanji", "姓名（汉字/拼音）", nameKanji, "例：林 悠真"))
                            add(AssistFieldSchema("nameKatakana", "片假名姓名（フリガナ）", nameKatakana, "标准全角片假名"))
                            add(AssistFieldSchema("postalCode", "邮编（7位，不带〒）", postal, "例：155-0031"))
                            add(AssistFieldSchema("addressJa", "日文住址", address, "都道府县市区町村番地"))
                            add(AssistFieldSchema("buildingJa", "建筑名与房间号", building, "例：下北沢メゾン 302号室"))
                            add(AssistFieldSchema("phone", "日本电话", phone, "例：080-0000-0123"))
                            add(AssistFieldSchema("emergencyContact", "紧急联系人", emergency))
                            add(AssistFieldSchema("bloodAndAllergy", "过敏史 / 血型备注", medical))
                        }
                    }
                    PocketToolAiAssistCard(
                        toolTitle = "编辑档案 · ${activeProfile.name}",
                        fields = editFields,
                        runtime = assistRuntime,
                        placeholder = "粘贴一段中文/日文资料，或选一张证件/名片照片自动补全…",
                        sensitiveLocalHint = true,
                        onApplyPatches = { patches ->
                            patches["profileName"]?.let { profileName = it }
                            patches["relation"]?.let { relation = it }
                            patches["nameKanji"]?.let { nameKanji = it }
                            patches["nameKatakana"]?.let { nameKatakana = it }
                            patches["postalCode"]?.let { postal = it.removePrefix("〒").trim() }
                            patches["addressJa"]?.let { address = it }
                            patches["buildingJa"]?.let { building = it }
                            patches["phone"]?.let { phone = it }
                            patches["emergencyContact"]?.let { emergency = it }
                            patches["bloodAndAllergy"]?.let { medical = it }
                        },
                    )
                }
                if (placeRepository != null) {
                    PlacesAddressAutocompleteBox(
                        placeRepository = placeRepository,
                        onPickPlace = { place ->
                            val cleanAddr = place.address
                                .removePrefix("日本、")
                                .removePrefix("日本 ")
                                .trim()
                            val postMatch = Regex("〒?(\\d{3}-\\d{4})").find(cleanAddr)
                            if (postMatch != null) {
                                postal = postMatch.groupValues[1]
                                address = cleanAddr.replace(postMatch.value, "").trim()
                            } else if (cleanAddr.isNotBlank()) {
                                address = cleanAddr
                            }
                            if (nameKanji.isBlank()) {
                                nameKanji = place.name
                            }
                            if (!place.phoneNumber.isNullOrBlank() && phone.isBlank()) {
                                phone = place.phoneNumber
                            }
                            Toast.makeText(context, "已从 Places 回填地址", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
                if (!activeProfile.isSelf) {
                    YorozuyaLabeledField("档案简称（顶部标签显示）", profileName, { profileName = it }, placeholder = "例：伴侣 / 佐藤 / 公司")
                    YorozuyaLabeledField("关系说明（可选）", relation, { relation = it }, placeholder = "例：家人 / 紧急联系人 / 房东")
                }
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

    // 新建他人 / 地点档案弹窗
    if (creatingProfile) {
        val relationPresets = listOf("家" to "家人", "友" to "朋友", "司" to "公司", "房" to "房东", "他" to "其他")
        var relIdx by remember { mutableIntStateOf(0) }
        var name by remember { mutableStateOf("") }
        var kana by remember { mutableStateOf("") }
        var postal by remember { mutableStateOf("") }
        var addr by remember { mutableStateOf("") }
        var building by remember { mutableStateOf("") }
        var phone by remember { mutableStateOf("") }
        var draftExtraFields by remember { mutableStateOf<List<AddressProfileField>>(emptyList()) }

        YorozuyaDialog(
            title = "新建他人 / 地点档案",
            onDismissRequest = { creatingProfile = false },
            actions = {
                YorozuyaGhostButton(text = "取消", height = 36.dp, onClick = { creatingProfile = false })
                YorozuyaIvoryButton(
                    text = "创建",
                    height = 36.dp,
                    enabled = name.isNotBlank() || addr.isNotBlank() || phone.isNotBlank() || draftExtraFields.isNotEmpty(),
                    onClick = {
                        val (av, relLabel) = relationPresets[relIdx]
                        val cleanName = name.trim().ifBlank { relLabel }
                        val newId = "prof_${System.currentTimeMillis()}"
                        val created = AddressProfile(
                            id = newId,
                            name = cleanName.take(8),
                            avatarLabel = av,
                            relation = relLabel,
                            isSelf = false,
                            card = PersonalAddressCard(
                                nameKanji = cleanName,
                                nameKatakana = kana.trim(),
                                postalCode = postal.trim().removePrefix("〒"),
                                addressJa = addr.trim(),
                                buildingJa = building.trim(),
                                phone = phone.trim(),
                                emergencyContact = "",
                                bloodAndAllergy = "",
                            ),
                            extraFields = draftExtraFields,
                        )
                        onUpsertProfile(created)
                        activeProfileId = newId
                        creatingProfile = false
                        Toast.makeText(context, "已创建「$cleanName」档案", Toast.LENGTH_SHORT).show()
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
                if (assistRuntime != null) {
                    val createFields = remember(relIdx, name, kana, postal, addr, building, phone) {
                        listOf(
                            AssistFieldSchema("relation", "分类", relationPresets[relIdx].second, "根据内容判断属于家人/朋友/公司/房东/其他", relationPresets.map { it.second }),
                            AssistFieldSchema("name", "姓名或地点名", name, "例：佐藤 健太 / 公司名 / 伴侣"),
                            AssistFieldSchema("kana", "片假名（可选）", kana, "标准全角片假名"),
                            AssistFieldSchema("postal", "邮编（7位，不带〒）", postal, "例：107-0062"),
                            AssistFieldSchema("addr", "日文住址", addr, "都道府县市区町村番地"),
                            AssistFieldSchema("building", "建筑 / 房间号", building, "例：PMO 渋谷II 7階"),
                            AssistFieldSchema("phone", "电话", phone, "例：090-0000-0456"),
                        )
                    }
                    PocketToolAiAssistCard(
                        toolTitle = "新建他人 / 地点档案",
                        fields = createFields,
                        runtime = assistRuntime,
                        placeholder = "粘贴一段公司/房东/朋友资料，或选一张名片照片自动填好…",
                        sensitiveLocalHint = true,
                        allowNewFields = true,
                        showReviewButton = false,
                        onApplyPatches = {},
                        onApplyAllProposals = { patches, newFields ->
                            patches["relation"]?.let { relVal ->
                                val idx = relationPresets.indexOfFirst { it.second == relVal }
                                if (idx >= 0) relIdx = idx
                            }
                            patches["name"]?.let { name = it }
                            patches["kana"]?.let { kana = it }
                            patches["postal"]?.let { postal = it.removePrefix("〒").trim() }
                            patches["addr"]?.let { addr = it }
                            patches["building"]?.let { building = it }
                            patches["phone"]?.let { phone = it }
                            if (newFields.isNotEmpty()) {
                                draftExtraFields = draftExtraFields + PocketToolAiAssistEngine.toAddressExtraFields(newFields)
                            }
                        },
                    )
                }
                YorozuyaSegmentedBar(
                    options = relationPresets.map { it.second },
                    selectedIndex = relIdx,
                    onSelect = { relIdx = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                YorozuyaLabeledField("姓名或地点名", name, { name = it }, placeholder = "例：佐藤 健太 / 公司 / 伴侣")
                YorozuyaLabeledField("片假名（可选）", kana, { kana = it }, placeholder = "例：サトウ ケンタ")
                YorozuyaLabeledField("邮编（可选）", postal, { postal = it }, placeholder = "例：107-0062")
                YorozuyaLabeledField("日文住址（可选）", addr, { addr = it }, placeholder = "例：東京都港区南青山3-1-2")
                YorozuyaLabeledField("建筑 / 房间号（可选）", building, { building = it }, placeholder = "例：青山ビル 5階")
                YorozuyaLabeledField("电话（可选）", phone, { phone = it }, placeholder = "例：090-0000-0456")
                if (draftExtraFields.isNotEmpty()) {
                    Text(
                        text = "已附带 ${draftExtraFields.size} 项补充字段：${draftExtraFields.joinToString("、") { it.tag.ifBlank { it.kind.label } }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = extColors.brandWarm,
                    )
                }
            }
        }
    }

    // 新增 / 编辑扩展字段弹窗
    val targetExtra = editingExtraField
    if (addingExtraField || targetExtra != null) {
        var kind by remember(targetExtra, addingExtraField) { mutableStateOf(targetExtra?.kind ?: AddressFieldKind.ADDRESS) }
        var tag by remember(targetExtra, addingExtraField) { mutableStateOf(targetExtra?.tag.orEmpty()) }
        var value by remember(targetExtra, addingExtraField) { mutableStateOf(targetExtra?.value.orEmpty()) }

        YorozuyaDialog(
            title = if (targetExtra == null) "为「${activeProfile.name}」添加字段" else "编辑扩展字段",
            onDismissRequest = {
                addingExtraField = false
                editingExtraField = null
            },
            actions = {
                if (targetExtra != null) {
                    YorozuyaGhostButton(
                        text = "删除",
                        height = 36.dp,
                        textColor = MaterialTheme.colorScheme.error,
                        onClick = {
                            onDeleteExtraField(activeProfile.id, targetExtra.id)
                            visibleFields = visibleFields - "extra_${targetExtra.id}"
                            editingExtraField = null
                            Toast.makeText(context, "已删除字段", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
                YorozuyaGhostButton(
                    text = "取消",
                    height = 36.dp,
                    onClick = {
                        addingExtraField = false
                        editingExtraField = null
                    },
                )
                YorozuyaIvoryButton(
                    text = "保存",
                    height = 36.dp,
                    enabled = value.isNotBlank(),
                    onClick = {
                        val field = AddressProfileField(
                            id = targetExtra?.id ?: "fld_${System.currentTimeMillis()}",
                            kind = kind,
                            tag = tag.trim(),
                            value = value.trim(),
                        )
                        onUpsertExtraField(activeProfile.id, field)
                        visibleFields = visibleFields + "extra_${field.id}"
                        addingExtraField = false
                        editingExtraField = null
                        Toast.makeText(context, "已保存字段", Toast.LENGTH_SHORT).show()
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
                if (assistRuntime != null) {
                    val extraAssistFields = remember(kind, tag, value) {
                        listOf(
                            AssistFieldSchema(
                                key = "kind",
                                label = "字段类别",
                                currentValue = kind.label,
                                hint = "自动判断归类",
                                options = AddressFieldKind.entries.map { it.label },
                            ),
                            AssistFieldSchema("tag", "小标签", tag, "2-6字简短标签，如公司/总机/门禁/邮箱"),
                            AssistFieldSchema("value", "内容", value, "整理规范后的字段正文"),
                        )
                    }
                    PocketToolAiAssistCard(
                        toolTitle = "地址卡扩展字段",
                        fields = extraAssistFields,
                        runtime = assistRuntime,
                        placeholder = "粘贴一段地址、电话、门禁或备注，AI 自动归类并填好…",
                        sensitiveLocalHint = true,
                        showReviewButton = false,
                        onApplyPatches = { patches ->
                            patches["kind"]?.let { label ->
                                AddressFieldKind.entries.firstOrNull { it.label == label }?.let { kind = it }
                            }
                            patches["tag"]?.let { tag = it }
                            patches["value"]?.let { value = it }
                        },
                    )
                }
                YorozuyaSegmentedBar(
                    options = AddressFieldKind.entries.map { it.label },
                    selectedIndex = AddressFieldKind.entries.indexOf(kind),
                    onSelect = { idx -> kind = AddressFieldKind.entries[idx] },
                    modifier = Modifier.fillMaxWidth(),
                )
                YorozuyaLabeledField(
                    label = "小标签（可选）",
                    value = tag,
                    onValueChange = { tag = it },
                    placeholder = when (kind) {
                        AddressFieldKind.ADDRESS -> "例：公司 / 老家 / 邮局留置"
                        AddressFieldKind.PHONE -> "例：国内手机 / 公司总机 / 房东"
                        AddressFieldKind.MEDICAL -> "例：常备药 / 既往史 / 保险证号"
                        AddressFieldKind.CUSTOM -> "例：快递柜 / 门禁密码 / 邮箱"
                    },
                )
                YorozuyaLabeledField(
                    label = "内容",
                    value = value,
                    onValueChange = { value = it },
                    placeholder = "输入需要随时复制或亮屏展示的信息",
                    singleLine = false,
                    minHeight = 68.dp,
                )
            }
        }
    }

    if (confirmDeleteProfile && !activeProfile.isSelf) {
        YorozuyaDialog(
            title = "删除「${activeProfile.name}」档案？",
            onDismissRequest = { confirmDeleteProfile = false },
            actions = {
                YorozuyaGhostButton(text = "取消", height = 36.dp, onClick = { confirmDeleteProfile = false })
                YorozuyaIvoryButton(
                    text = "删除",
                    height = 36.dp,
                    onClick = {
                        onDeleteProfile(activeProfile.id)
                        activeProfileId = AddressProfile.SELF_ID
                        confirmDeleteProfile = false
                        Toast.makeText(context, "已删除该档案", Toast.LENGTH_SHORT).show()
                    },
                )
            },
        ) {
            Text(
                text = "删除后该联系人的地址与扩展字段将从本机移除。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
                        val selfName = buildString {
                            append(personalCard.nameKanji.trim())
                            if (personalCard.nameKatakana.isNotBlank()) {
                                if (isNotEmpty()) append("（")
                                append(personalCard.nameKatakana.trim())
                                if (personalCard.nameKanji.isNotBlank()) append("）")
                            }
                        }.trim()
                        val selfAddress = listOfNotNull(
                            personalCard.postalCode.trim().takeIf { it.isNotBlank() }?.let { "〒$it" },
                            personalCard.addressJa.trim().takeIf { it.isNotBlank() },
                            personalCard.buildingJa.trim().takeIf { it.isNotBlank() },
                        ).joinToString(" ")
                        val cleanEmergency = personalCard.emergencyContact
                            .trim()
                            .removePrefix("緊急連絡先：")
                            .removePrefix("緊急連絡先:")
                            .trim()

                        onShowFullScreen(
                            FullScreenCardPayload(
                                eyebrow = "EMERGENCY HELP · 緊急のお願い",
                                badge = card.zhTitle,
                                primaryJa = card.jaText,
                                furigana = card.furigana,
                                secondaryZh = card.zhExplain,
                                extraItems = listOfNotNull(
                                    selfName.takeIf { it.isNotBlank() }?.let {
                                        FullScreenCardItem(
                                            labelJa = "お名前（フリガナ）",
                                            labelZh = "本人姓名",
                                            value = it,
                                        )
                                    },
                                    personalCard.phone.trim().takeIf { it.isNotBlank() }?.let {
                                        FullScreenCardItem(
                                            labelJa = "電話番号",
                                            labelZh = "本人电话",
                                            value = it,
                                        )
                                    },
                                    selfAddress.takeIf { it.isNotBlank() }?.let {
                                        FullScreenCardItem(
                                            labelJa = "ご住所",
                                            labelZh = "本人住址",
                                            value = it,
                                        )
                                    },
                                    personalCard.bloodAndAllergy.trim().takeIf { it.isNotBlank() }?.let {
                                        FullScreenCardItem(
                                            labelJa = "血液型・アレルギー",
                                            labelZh = "血型与过敏",
                                            value = it,
                                        )
                                    },
                                    cleanEmergency.takeIf { it.isNotBlank() }?.let {
                                        FullScreenCardItem(
                                            labelJa = "緊急連絡先",
                                            labelZh = "紧急联系人",
                                            value = it,
                                        )
                                    },
                                ),
                                speakText = card.jaText,
                                purposeJa = "緊急のお願い・連絡先です。",
                                purposeZh = "紧急求助与本人医疗联系信息",
                                showFieldLabels = true,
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

@Composable
private fun PlacesAddressAutocompleteBox(
    placeRepository: dev.yorozuya.app.core.places.PlaceRepository,
    onPickPlace: (dev.yorozuya.app.core.places.PlaceSummary) -> Unit,
) {
    val extColors = LocalYorozuyaColors.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf<List<dev.yorozuya.app.core.places.PlaceAutocompleteItem>>(emptyList()) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = extColors.recessedSurface,
        border = BorderStroke(1.dp, extColors.hairline),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Google Places 地址快捷搜索补全",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = extColors.brandWarm,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                YorozuyaTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "输入店名、诊所或邮编，如：世田谷区役所",
                    modifier = Modifier.weight(1f),
                )
                YorozuyaGhostButton(
                    text = if (searching) "搜索中" else "搜地址",
                    height = 38.dp,
                    enabled = !searching && query.trim().length >= 2,
                    onClick = {
                        scope.launch {
                            searching = true
                            suggestions = placeRepository.autocomplete(query)
                            searching = false
                        }
                    },
                )
            }
            suggestions.take(4).forEach { item ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(extColors.cardSurface)
                        .yorozuyaClickable {
                            scope.launch {
                                val detail = if (!item.placeId.startsWith("osm:")) {
                                    placeRepository.getPlaceDetails(item.placeId).getOrNull()
                                } else {
                                    null
                                }
                                val picked = detail ?: dev.yorozuya.app.core.places.PlaceSummary(
                                    placeId = item.placeId,
                                    name = item.primaryText,
                                    address = item.secondaryText.ifBlank { item.fullText },
                                    source = item.source,
                                )
                                onPickPlace(picked)
                                suggestions = emptyList()
                                query = ""
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = item.primaryText,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (item.secondaryText.isNotBlank()) {
                        Text(
                            text = item.secondaryText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
