package dev.yorozuya.app.tools.lens

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.screenLensDataStore by preferencesDataStore(name = "screen_lens_prefs")

enum class CapturePreference(val label: String) {
    AUTO_HYBRID("自动互补"),
    ACCESSIBILITY_ONLY("仅无障碍"),
    PROJECTION_ONLY("仅屏幕共享"),
}

enum class LensTranslationMode(val label: String, val shortLabel: String, val summary: String) {
    LOCAL_FIRST_THEN_AI(
        label = "本地优先 + AI",
        shortLabel = "本地优先",
        summary = "先用端侧离线包秒出大意（断网可用），再由 AI 轻模型流式润色与注音。",
    ),
    LOCAL_ONLY(
        label = "仅本地离线",
        shortLabel = "仅离线",
        summary = "全程在手机本地完成识字与翻译，零联网延迟、不消耗任何 API 额度。",
    ),
    AI_STREAM(
        label = "仅 AI 流式",
        shortLabel = "仅 AI",
        summary = "跳过离线机翻，直接由所选 BYOK 接口的快速模型流式输出地道译文。",
    ),
    LOCAL_OCR_ONLY(
        label = "仅提取原文",
        shortLabel = "仅取字",
        summary = "仅直读或离线 OCR 提取屏幕文字，适合快速复制与查词。",
    ),
}

enum class LensQuickAction(val label: String) {
    RADIAL_MENU("展开轮盘"),
    FULL_SCREEN_TRANSLATE("全屏双语"),
    FREEZE_CROP("冻结框选"),
    WORD_PICKER("屏幕取字"),
    QUICK_SETTINGS("快捷设置"),
}

enum class LensFontSize(val label: String, val sp: Float) {
    SMALL("紧凑", 13f),
    MEDIUM("标准", 14.5f),
    LARGE("放大", 16.5f),
}

enum class LensDockOpacity(val label: String, val alpha: Float) {
    SOFT("轻柔", 0.52f),
    MEDIUM("适中", 0.78f),
    BOLD("醒目", 0.96f),
}

enum class LensCardOpacity(val label: String, val alpha: Float) {
    FROSTED("柔和透底", 0.92f),
    SOLID("高对比实底", 0.98f),
}

enum class LensReadingMode(val label: String, val shortLabel: String, val summary: String) {
    NORMAL(
        label = "正常模式",
        shortLabel = "正常",
        summary = "原位极简速读，松手直接显示干净译文，按住可瞬间透视原图。",
    ),
    LEARNING(
        label = "学习模式",
        shortLabel = "学习",
        summary = "逐句双语对照（日文原句 + 中文译句）+ 点词即读暖琥珀假名词片与整段朗读。",
    ),
}

enum class LensResultStyle(val label: String, val shortLabel: String) {
    IN_PLACE("原位贴译", "原位"),
    FLOATING_BESIDE("旁侧对照", "旁侧"),
}

data class ScreenLensConfig(
    val capturePreference: CapturePreference = CapturePreference.AUTO_HYBRID,
    val translationMode: LensTranslationMode = LensTranslationMode.LOCAL_FIRST_THEN_AI,
    val readingMode: LensReadingMode = LensReadingMode.NORMAL,
    val resultStyle: LensResultStyle = LensResultStyle.IN_PLACE,
    val sourceLanguage: String = "auto",
    val targetLanguage: String = "zh-Hans",
    val providerIdOverride: String = "",
    val fastModelOverride: String = "",
    val edgeAutoHide: Boolean = true,
    val autoHideDelaySeconds: Int = 2,
    val dockOpacity: LensDockOpacity = LensDockOpacity.MEDIUM,
    val hapticFeedback: Boolean = true,
    val resultFontSize: LensFontSize = LensFontSize.MEDIUM,
    val cardOpacity: LensCardOpacity = LensCardOpacity.FROSTED,
    val expandOriginalByDefault: Boolean = false,
    val showFuriganaHint: Boolean = true,
    val avoidFoldHinge: Boolean = true,
    val hideOnSensitiveApps: Boolean = true,
    val dockOnRight: Boolean = true,
    val dockYFractionOuter: Float = 0.42f,
    val dockYFractionInner: Float = 0.46f,
    val tapAction: LensQuickAction = LensQuickAction.RADIAL_MENU,
    val doubleTapAction: LensQuickAction = LensQuickAction.FULL_SCREEN_TRANSLATE,
    val longPressAction: LensQuickAction = LensQuickAction.FREEZE_CROP,
)

class ScreenLensPreferencesRepository(private val context: Context) {

    private object Keys {
        val CAPTURE_PREF = stringPreferencesKey("capture_preference")
        val TRANS_MODE = stringPreferencesKey("translation_mode")
        val READING_MODE = stringPreferencesKey("reading_mode")
        val RESULT_STYLE = stringPreferencesKey("result_style")
        val SOURCE_LANG = stringPreferencesKey("source_lang")
        val TARGET_LANG = stringPreferencesKey("target_lang")
        val PROVIDER_ID = stringPreferencesKey("provider_id_override")
        val FAST_MODEL = stringPreferencesKey("fast_model_override")
        val EDGE_AUTO_HIDE = booleanPreferencesKey("edge_auto_hide")
        val AUTO_HIDE_DELAY_SEC = intPreferencesKey("auto_hide_delay_sec")
        val DOCK_OPACITY = stringPreferencesKey("dock_opacity")
        val HAPTIC = booleanPreferencesKey("haptic_feedback")
        val RESULT_FONT_SIZE = stringPreferencesKey("result_font_size")
        val CARD_OPACITY = stringPreferencesKey("card_opacity")
        val EXPAND_ORIG = booleanPreferencesKey("expand_original_default")
        val SHOW_FURIGANA = booleanPreferencesKey("show_furigana_hint")
        val AVOID_HINGE = booleanPreferencesKey("avoid_fold_hinge")
        val HIDE_SENSITIVE = booleanPreferencesKey("hide_on_sensitive_apps")
        val DOCK_ON_RIGHT = booleanPreferencesKey("dock_on_right")
        val DOCK_Y_OUTER = floatPreferencesKey("dock_y_fraction_outer")
        val DOCK_Y_INNER = floatPreferencesKey("dock_y_fraction_inner")
        val TAP_ACTION = stringPreferencesKey("tap_action")
        val DOUBLE_TAP_ACTION = stringPreferencesKey("double_tap_action")
        val LONG_PRESS_ACTION = stringPreferencesKey("long_press_action")
    }

    private fun parseMode(raw: String?): LensTranslationMode {
        if (raw == "OFFLINE_OCR_THEN_AI") return LensTranslationMode.LOCAL_FIRST_THEN_AI
        return runCatching {
            LensTranslationMode.valueOf(raw ?: LensTranslationMode.LOCAL_FIRST_THEN_AI.name)
        }.getOrDefault(LensTranslationMode.LOCAL_FIRST_THEN_AI)
    }

    val configFlow: Flow<ScreenLensConfig> = context.screenLensDataStore.data.map { p ->
        ScreenLensConfig(
            capturePreference = runCatching {
                CapturePreference.valueOf(p[Keys.CAPTURE_PREF] ?: CapturePreference.AUTO_HYBRID.name)
            }.getOrDefault(CapturePreference.AUTO_HYBRID),
            translationMode = parseMode(p[Keys.TRANS_MODE]),
            readingMode = runCatching {
                LensReadingMode.valueOf(p[Keys.READING_MODE] ?: LensReadingMode.NORMAL.name)
            }.getOrDefault(LensReadingMode.NORMAL),
            resultStyle = runCatching {
                LensResultStyle.valueOf(p[Keys.RESULT_STYLE] ?: LensResultStyle.IN_PLACE.name)
            }.getOrDefault(LensResultStyle.IN_PLACE),
            sourceLanguage = p[Keys.SOURCE_LANG] ?: "auto",
            targetLanguage = p[Keys.TARGET_LANG] ?: "zh-Hans",
            providerIdOverride = p[Keys.PROVIDER_ID].orEmpty(),
            fastModelOverride = p[Keys.FAST_MODEL].orEmpty(),
            edgeAutoHide = p[Keys.EDGE_AUTO_HIDE] ?: true,
            autoHideDelaySeconds = (p[Keys.AUTO_HIDE_DELAY_SEC] ?: 2).coerceIn(1, 5),
            dockOpacity = runCatching {
                LensDockOpacity.valueOf(p[Keys.DOCK_OPACITY] ?: LensDockOpacity.MEDIUM.name)
            }.getOrDefault(LensDockOpacity.MEDIUM),
            hapticFeedback = p[Keys.HAPTIC] ?: true,
            resultFontSize = runCatching {
                LensFontSize.valueOf(p[Keys.RESULT_FONT_SIZE] ?: LensFontSize.MEDIUM.name)
            }.getOrDefault(LensFontSize.MEDIUM),
            cardOpacity = runCatching {
                LensCardOpacity.valueOf(p[Keys.CARD_OPACITY] ?: LensCardOpacity.FROSTED.name)
            }.getOrDefault(LensCardOpacity.FROSTED),
            expandOriginalByDefault = p[Keys.EXPAND_ORIG] ?: false,
            showFuriganaHint = p[Keys.SHOW_FURIGANA] ?: true,
            avoidFoldHinge = p[Keys.AVOID_HINGE] ?: true,
            hideOnSensitiveApps = p[Keys.HIDE_SENSITIVE] ?: true,
            dockOnRight = p[Keys.DOCK_ON_RIGHT] ?: true,
            dockYFractionOuter = (p[Keys.DOCK_Y_OUTER] ?: 0.42f).coerceIn(0.10f, 0.88f),
            dockYFractionInner = (p[Keys.DOCK_Y_INNER] ?: 0.46f).coerceIn(0.10f, 0.88f),
            tapAction = runCatching {
                LensQuickAction.valueOf(p[Keys.TAP_ACTION] ?: LensQuickAction.RADIAL_MENU.name)
            }.getOrDefault(LensQuickAction.RADIAL_MENU),
            doubleTapAction = runCatching {
                LensQuickAction.valueOf(p[Keys.DOUBLE_TAP_ACTION] ?: LensQuickAction.FULL_SCREEN_TRANSLATE.name)
            }.getOrDefault(LensQuickAction.FULL_SCREEN_TRANSLATE),
            longPressAction = runCatching {
                LensQuickAction.valueOf(p[Keys.LONG_PRESS_ACTION] ?: LensQuickAction.FREEZE_CROP.name)
            }.getOrDefault(LensQuickAction.FREEZE_CROP),
        )
    }

    suspend fun update(transform: (ScreenLensConfig) -> ScreenLensConfig) {
        context.screenLensDataStore.edit { p ->
            val current = ScreenLensConfig(
                capturePreference = runCatching {
                    CapturePreference.valueOf(p[Keys.CAPTURE_PREF] ?: CapturePreference.AUTO_HYBRID.name)
                }.getOrDefault(CapturePreference.AUTO_HYBRID),
                translationMode = parseMode(p[Keys.TRANS_MODE]),
                sourceLanguage = p[Keys.SOURCE_LANG] ?: "auto",
                targetLanguage = p[Keys.TARGET_LANG] ?: "zh-Hans",
                providerIdOverride = p[Keys.PROVIDER_ID].orEmpty(),
                fastModelOverride = p[Keys.FAST_MODEL].orEmpty(),
                edgeAutoHide = p[Keys.EDGE_AUTO_HIDE] ?: true,
                autoHideDelaySeconds = (p[Keys.AUTO_HIDE_DELAY_SEC] ?: 2).coerceIn(1, 5),
                dockOpacity = runCatching {
                    LensDockOpacity.valueOf(p[Keys.DOCK_OPACITY] ?: LensDockOpacity.MEDIUM.name)
                }.getOrDefault(LensDockOpacity.MEDIUM),
                hapticFeedback = p[Keys.HAPTIC] ?: true,
                resultFontSize = runCatching {
                    LensFontSize.valueOf(p[Keys.RESULT_FONT_SIZE] ?: LensFontSize.MEDIUM.name)
                }.getOrDefault(LensFontSize.MEDIUM),
                cardOpacity = runCatching {
                    LensCardOpacity.valueOf(p[Keys.CARD_OPACITY] ?: LensCardOpacity.FROSTED.name)
                }.getOrDefault(LensCardOpacity.FROSTED),
                expandOriginalByDefault = p[Keys.EXPAND_ORIG] ?: false,
                showFuriganaHint = p[Keys.SHOW_FURIGANA] ?: true,
                avoidFoldHinge = p[Keys.AVOID_HINGE] ?: true,
                hideOnSensitiveApps = p[Keys.HIDE_SENSITIVE] ?: true,
                dockOnRight = p[Keys.DOCK_ON_RIGHT] ?: true,
                dockYFractionOuter = p[Keys.DOCK_Y_OUTER] ?: 0.42f,
                dockYFractionInner = p[Keys.DOCK_Y_INNER] ?: 0.46f,
                tapAction = runCatching {
                    LensQuickAction.valueOf(p[Keys.TAP_ACTION] ?: LensQuickAction.RADIAL_MENU.name)
                }.getOrDefault(LensQuickAction.RADIAL_MENU),
                doubleTapAction = runCatching {
                    LensQuickAction.valueOf(p[Keys.DOUBLE_TAP_ACTION] ?: LensQuickAction.FULL_SCREEN_TRANSLATE.name)
                }.getOrDefault(LensQuickAction.FULL_SCREEN_TRANSLATE),
                longPressAction = runCatching {
                    LensQuickAction.valueOf(p[Keys.LONG_PRESS_ACTION] ?: LensQuickAction.FREEZE_CROP.name)
                }.getOrDefault(LensQuickAction.FREEZE_CROP),
            )
            val next = transform(current)
            p[Keys.CAPTURE_PREF] = next.capturePreference.name
            p[Keys.TRANS_MODE] = next.translationMode.name
            p[Keys.READING_MODE] = next.readingMode.name
            p[Keys.RESULT_STYLE] = next.resultStyle.name
            p[Keys.SOURCE_LANG] = next.sourceLanguage
            p[Keys.TARGET_LANG] = next.targetLanguage
            p[Keys.PROVIDER_ID] = next.providerIdOverride.trim()
            p[Keys.FAST_MODEL] = next.fastModelOverride.trim()
            p[Keys.EDGE_AUTO_HIDE] = next.edgeAutoHide
            p[Keys.AUTO_HIDE_DELAY_SEC] = next.autoHideDelaySeconds.coerceIn(1, 5)
            p[Keys.DOCK_OPACITY] = next.dockOpacity.name
            p[Keys.HAPTIC] = next.hapticFeedback
            p[Keys.RESULT_FONT_SIZE] = next.resultFontSize.name
            p[Keys.CARD_OPACITY] = next.cardOpacity.name
            p[Keys.EXPAND_ORIG] = next.expandOriginalByDefault
            p[Keys.SHOW_FURIGANA] = next.showFuriganaHint
            p[Keys.AVOID_HINGE] = next.avoidFoldHinge
            p[Keys.HIDE_SENSITIVE] = next.hideOnSensitiveApps
            p[Keys.DOCK_ON_RIGHT] = next.dockOnRight
            p[Keys.DOCK_Y_OUTER] = next.dockYFractionOuter.coerceIn(0.10f, 0.88f)
            p[Keys.DOCK_Y_INNER] = next.dockYFractionInner.coerceIn(0.10f, 0.88f)
            p[Keys.TAP_ACTION] = next.tapAction.name
            p[Keys.DOUBLE_TAP_ACTION] = next.doubleTapAction.name
            p[Keys.LONG_PRESS_ACTION] = next.longPressAction.name
        }
    }

    companion object {
        private val SENSITIVE_PACKAGE_KEYWORDS = listOf(
            "bank",
            "paypay",
            "alipay",
            "wallet",
            "1password",
            "bitwarden",
            "keepass",
            "authenticator",
            "mufg",
            "smbc",
            "mizuho",
            "rakuten.bank",
            "jpbank",
            "yucho",
        )

        fun isSensitivePackage(packageName: String?): Boolean {
            if (packageName.isNullOrBlank()) return false
            val lower = packageName.lowercase()
            return SENSITIVE_PACKAGE_KEYWORDS.any { lower.contains(it) }
        }
    }
}
