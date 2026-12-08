package dev.yorozuya.app.tools.pocket

import kotlinx.serialization.Serializable

/**
 * 便携小工具统一 ID 常量（同时涵盖 7 个离线原生工具、4 个快拍/同传直达与内置示范自定义工具）。
 */
object PocketToolIds {
    const val FACE_TO_FACE = "face_to_face"
    const val ASK_YOROZUYA = "ask_yorozuya"
    const val NEARBY_PLACES = "nearby_places"
    const val PHRASE_CARD = "phrase_card"
    const val ADDRESS_CARD = "address_card"
    const val DOCUMENT_VAULT = "document_vault"
    const val TAX_FX = "tax_fx"
    const val ERA_CONVERTER = "era_converter"
    const val GOJUON = "gojuon"
    const val UNIT_SIZE = "unit_size"
    const val EMERGENCY = "emergency"

    // 原首页快拍 / 同传快捷项（统一并入工具池平权管理，支持自由置顶或隐藏）
    const val QUICK_AUDIO = "quick_audio"
    const val QUICK_DOC = "quick_doc"
    const val QUICK_MED = "quick_med"
    const val QUICK_RENT = "quick_rent"

    // 内置示范双轨自定义工具（开箱即用，也可二次让 AI 魔改或移除）
    const val BUILTIN_AI_TRASH_SORT = "builtin_ai_trash_sort"
    const val BUILTIN_APP_RENT_CALC = "builtin_app_rent_calc"

    val defaultEnabledOrder: List<String> = listOf(
        PHRASE_CARD,
        TAX_FX,
        QUICK_AUDIO,
        FACE_TO_FACE,
        ASK_YOROZUYA,
        NEARBY_PLACES,
        ADDRESS_CARD,
        DOCUMENT_VAULT,
        ERA_CONVERTER,
        GOJUON,
        UNIT_SIZE,
        EMERGENCY,
        BUILTIN_AI_TRASH_SORT,
        BUILTIN_APP_RENT_CALC,
        QUICK_DOC,
        QUICK_MED,
        QUICK_RENT,
    )
}

enum class BuiltinToolGroup(val label: String) {
    OFFLINE_NATIVE("外出离线工具"),
    CUSTOM_AI("AI 自制与扩展"),
    QUICK_PRESET("快拍与同传直达"),
}

data class PocketToolDescriptor(
    val id: String,
    val title: String,
    val shortTitle: String,
    val subtitle: String,
    val badge: String,
    val iconKey: String,
    val group: BuiltinToolGroup,
    val isCustom: Boolean = false,
    val customKind: CustomToolKind? = null,
)

@Serializable
data class PersonalAddressCard(
    val nameKanji: String = "林 悠真（示例）",
    val nameKatakana: String = "リン ユウマ",
    val postalCode: String = "155-0031",
    val addressJa: String = "東京都世田谷区北沢2-14-8",
    val buildingJa: String = "下北沢メゾン 302号室",
    val phone: String = "080-0000-0123",
    val emergencyContact: String = "緊急連絡先：090-0000-0456（友人）",
    val bloodAndAllergy: String = "アレルギー：エビ・カニ / 血液型：A",
)

@Serializable
enum class AddressFieldKind(val label: String) {
    ADDRESS("日文住址"),
    PHONE("电话"),
    MEDICAL("医疗 / 过敏"),
    CUSTOM("自定义"),
}

@Serializable
data class AddressProfileField(
    val id: String,
    val kind: AddressFieldKind = AddressFieldKind.CUSTOM,
    val tag: String = "",
    val value: String,
)

@Serializable
data class AddressProfile(
    val id: String,
    val name: String,
    val avatarLabel: String = "他",
    val relation: String = "",
    val isSelf: Boolean = false,
    val card: PersonalAddressCard = PersonalAddressCard(),
    val extraFields: List<AddressProfileField> = emptyList(),
) {
    companion object {
        const val SELF_ID = "self"
    }
}

@Serializable
data class PhraseCardItem(
    val id: String,
    val category: String,
    val zhTitle: String,
    val jaText: String,
    val furigana: String = "",
    val zhExplain: String = "",
    val extraOptions: List<String> = emptyList(),
    val pinned: Boolean = false,
    val isCustom: Boolean = false,
)

@Serializable
enum class CustomToolKind(val label: String, val badge: String) {
    DECLARATIVE_FORM("声明式原生表单", "AI 表单"),
    HTML_MICRO_APP("离线互动工具", "互动小工具"),
}

@Serializable
enum class FormFieldType(val label: String) {
    TEXT("单行文本"),
    MULTILINE("多行文本"),
    CHOICE("单选胶囊"),
    SWITCH("开关"),
    NUMBER("数字"),
}

@Serializable
enum class FormOutputMode(val label: String) {
    MARKDOWN("解读卡片"),
    SHOW_CARD("和纸出示卡"),
}

@Serializable
data class DeclarativeFormField(
    val key: String,
    val label: String,
    val type: FormFieldType = FormFieldType.TEXT,
    val placeholder: String = "",
    val defaultValue: String = "",
    val options: List<String> = emptyList(),
)

@Serializable
data class DeclarativeFormSpec(
    val systemPrompt: String,
    val outputMode: FormOutputMode = FormOutputMode.MARKDOWN,
    val allowImage: Boolean = false,
    val submitLabel: String = "生成结果",
    val fields: List<DeclarativeFormField> = emptyList(),
)

@Serializable
data class CustomPocketTool(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: CustomToolKind,
    val iconKey: String = "sparkles",
    val builtinTemplate: Boolean = false,
    val allowNetwork: Boolean = false,
    val formSpec: DeclarativeFormSpec? = null,
    val htmlContent: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

@Serializable
enum class ToolAssistModelMode(val label: String) {
    ON_DEVICE_LOCAL("端侧 / 本地模型"),
    SAVED_PROVIDER("已配接口"),
}

@Serializable
data class PocketToolsConfig(
    val version: Int = 1,
    val showHomeShelf: Boolean = true,
    val showScreenLensOnHome: Boolean = true,
    val enabledToolIds: List<String> = PocketToolIds.defaultEnabledOrder,
    val jpyToCnyRate: Double = 0.045,
    val fxManualLockEnabled: Boolean = false,
    val fxManualJpyToCnyRate: Double = 0.0,
    val fxSpotSource: String = FxSpotSourcePreference.AUTO.id,
    val fxHistorySource: String = FxHistorySourcePreference.ECB.id,
    val fxAiProviderId: String = "",
    val fxAiModelOverride: String = "",
    val toolAssistMode: String = ToolAssistModelMode.SAVED_PROVIDER.name,
    val toolAssistLocalBaseUrl: String = "http://127.0.0.1:11434/v1",
    val toolAssistLocalModel: String = "qwen2.5:3b",
    val toolAssistLocalVision: Boolean = false,
    val toolAssistProviderId: String = "",
    val toolAssistModelOverride: String = "",
    val sidebarWidthDp: Int = 252,
    val sidebarCollapsedRail: Boolean = false,
    val savedBirthYear: Int = 1998,
    val personalCard: PersonalAddressCard = PersonalAddressCard(),
    val addressProfiles: List<AddressProfile> = emptyList(),
    val customPhraseCards: List<PhraseCardItem> = emptyList(),
    val customTools: List<CustomPocketTool> = emptyList(),
    val dismissedBuiltinCustomIds: List<String> = emptyList(),
    val seededPlacesToolsV1: Boolean = false,
    val seededF2fToolV2: Boolean = false,
    val showCardFieldLabels: Boolean = true,
    val showCardLabelLang: String = "ja",
    val addressShowCardPurposeJa: String = "配送・受取人情報です。",
    val addressShowCardPurposeZh: String = "寄件 / 快递：这是收件人信息",
) {
    /**
     * 规范化后的多人地址档案列表：
     * - 首位固定为「本人（我）」，且基础 8 字段始终与 [personalCard] 保持同步（兼容老数据、应急卡与证件夹同步）；
     * - 后续为所有他人/家人/朋友/公司/房东等扩展档案。
     */
    fun resolvedAddressProfiles(): List<AddressProfile> {
        val storedSelf = addressProfiles.firstOrNull { it.isSelf || it.id == AddressProfile.SELF_ID }
        val selfName = personalCard.nameKanji
            .substringBefore("（")
            .substringBefore("(")
            .trim()
            .ifBlank { "我" }
        val selfProfile = AddressProfile(
            id = AddressProfile.SELF_ID,
            name = storedSelf?.name?.takeIf { it.isNotBlank() } ?: selfName,
            avatarLabel = "我",
            relation = "本人",
            isSelf = true,
            card = personalCard,
            extraFields = storedSelf?.extraFields.orEmpty(),
        )
        val others = addressProfiles.filterNot { it.isSelf || it.id == AddressProfile.SELF_ID }
        return listOf(selfProfile) + others
    }
}

/**
 * 全屏出示卡内的结构化条目（支持按日文/日中双语显隐字段名）。
 */
@Serializable
data class FullScreenCardItem(
    val labelJa: String,
    val labelZh: String = "",
    val value: String,
)

/**
 * 全屏出示卡「一句话用途说明（ひとこと）」常用预设。
 */
data class ShowCardPurposePreset(
    val id: String,
    val ja: String,
    val zh: String,
)

object ShowCardPurposeCatalog {
    val presets: List<ShowCardPurposePreset> = listOf(
        ShowCardPurposePreset("taxi", "この住所までお願いします。", "打车：请送我到这个地址"),
        ShowCardPurposePreset("delivery", "配送・受取人情報です。", "寄件 / 快递：这是收件人信息"),
        ShowCardPurposePreset("clinic", "受付・記入用の本人情報です。", "诊所 / 柜台：挂号或填表用本人信息"),
        ShowCardPurposePreset("hotel", "チェックイン用の本人情報です。", "酒店 / 民宿：办理入住用本人信息"),
        ShowCardPurposePreset("phrase", "食事・お願いの確認用です。", "用餐 / 沟通说明，请帮忙确认"),
        ShowCardPurposePreset("emergency", "緊急のお願い・連絡先です。", "紧急求助与本人医疗联系信息"),
        ShowCardPurposePreset("form", "問診・受付用の事前情報です。", "诊所预检 / 填表用信息"),
    )

    fun zhForJa(ja: String): String = presets.firstOrNull { it.ja == ja.trim() }?.zh.orEmpty()
}

/**
 * 统一的高对比和纸全屏亮屏卡片模型：
 * 供「日文出示卡」「个人地址卡」「应急求助卡」「声明式表单出示卡」与沙箱 JS Bridge 共同复用。
 */
data class FullScreenCardPayload(
    val eyebrow: String,
    val badge: String,
    val primaryJa: String,
    val furigana: String = "",
    val secondaryZh: String = "",
    val items: List<FullScreenCardItem> = emptyList(),
    val extraItems: List<FullScreenCardItem> = emptyList(),
    val extraCheckedLines: List<String> = emptyList(),
    val speakText: String = primaryJa,
    val purposeJa: String = "",
    val purposeZh: String = "",
    val showFieldLabels: Boolean = true,
    val allowToggleFieldLabels: Boolean = true,
    val allowEditPurpose: Boolean = true,
)
