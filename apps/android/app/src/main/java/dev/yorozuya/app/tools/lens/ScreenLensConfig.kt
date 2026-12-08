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
        summary = "先本地直译，联网时再用 AI 润色注音。",
    ),
    LOCAL_ONLY(
        label = "仅离线",
        shortLabel = "仅离线",
        summary = "全程本地识字与翻译，不消耗额度。",
    ),
    AI_STREAM(
        label = "仅 AI",
        shortLabel = "仅 AI",
        summary = "直接调用所选接口流式翻译。",
    ),
    LOCAL_OCR_ONLY(
        label = "仅取字",
        shortLabel = "仅取字",
        summary = "仅提取屏幕原文，方便复制查词。",
    ),
}

/**
 * 端侧离线识字（OCR）引擎选型：
 * - [PADDLE_PP_OCR_V5]：默认推荐，按需下载约 18.4MB ONNX 模型包（DBNet++ 检测 + PP-OCRv5 日/中/英多语种识别），
 *   未下载完成前自动无感降级到内置轻量引擎；
 * - [MLKIT_LIGHT]：随应用内置、免下载的轻量引擎，零额外存储占用。
 */
enum class LensOcrEngineType(val label: String, val shortLabel: String) {
    PADDLE_PP_OCR_V5("高精度 (PP-OCRv5)", "PP-OCRv5"),
    MLKIT_LIGHT("内置轻量 (ML Kit)", "ML Kit"),
}

/**
 * 屏幕识图的速度/精度档位（面向无法直接读取原生文字的图片/漫画/游戏区域）。
 */
enum class LensOcrQualityMode(val label: String, val shortLabel: String) {
    FAST("快速", "快速"),
    ENHANCED("增强", "增强"),
    VISUAL("看图直译", "看图"),
}

enum class LensQuickAction(val label: String) {
    RADIAL_MENU("展开轮盘"),
    QUICK_COMPOSER("快译输入"),
    FULL_SCREEN_TRANSLATE("智能读屏"),
    FREEZE_CROP("冻结框选"),
    WORD_PICKER("点屏取字"),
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
        summary = "原位显示译文，按住透视原图。",
    ),
    LEARNING(
        label = "学习模式",
        shortLabel = "学习",
        summary = "逐句双语对照，支持点词注音与朗读。",
    ),
}

enum class LensResultStyle(val label: String, val shortLabel: String) {
    IN_PLACE("原位贴译", "原位"),
    FLOATING_BESIDE("旁侧对照", "旁侧"),
}

data class ScreenLensConfig(
    val capturePreference: CapturePreference = CapturePreference.AUTO_HYBRID,
    val translationMode: LensTranslationMode = LensTranslationMode.LOCAL_FIRST_THEN_AI,
    val ocrEngineType: LensOcrEngineType = LensOcrEngineType.PADDLE_PP_OCR_V5,
    val ocrQualityMode: LensOcrQualityMode = LensOcrQualityMode.ENHANCED,
    val autoVisualOnLowConfidence: Boolean = true,
    val showSourceTrustBadge: Boolean = true,
    val deepReadSystemPrompt: String = "",
    val readingMode: LensReadingMode = LensReadingMode.NORMAL,
    val resultStyle: LensResultStyle = LensResultStyle.IN_PLACE,
    val fullScreenDisplayMode: FullScreenDisplayMode = FullScreenDisplayMode.READER_DRAWER,
    val fullScreenMainPaneOnly: Boolean = true,
    val sourceLanguage: String = "auto",
    val targetLanguage: String = "zh-Hans",
    val favoriteTargetLanguages: List<String> = LensSupportedLanguages.DEFAULT_FAVORITE_CODES,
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
        val OCR_ENGINE = stringPreferencesKey("ocr_engine_type")
        val OCR_QUALITY = stringPreferencesKey("ocr_quality_mode")
        val AUTO_VISUAL_LOW_CONF = booleanPreferencesKey("auto_visual_low_conf")
        val SHOW_TRUST_BADGE = booleanPreferencesKey("show_source_trust_badge")
        val DEEP_READ_PROMPT = stringPreferencesKey("deep_read_system_prompt")
        val READING_MODE = stringPreferencesKey("reading_mode")
        val RESULT_STYLE = stringPreferencesKey("result_style")
        val FULL_SCREEN_DISPLAY_MODE = stringPreferencesKey("full_screen_display_mode")
        val FULL_SCREEN_MAIN_PANE_ONLY = booleanPreferencesKey("full_screen_main_pane_only")
        val SOURCE_LANG = stringPreferencesKey("source_lang")
        val TARGET_LANG = stringPreferencesKey("target_lang")
        val FAVORITE_TARGET_LANGS = stringPreferencesKey("favorite_target_langs")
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

    private fun mapPreferences(p: androidx.datastore.preferences.core.Preferences): ScreenLensConfig =
        ScreenLensConfig(
            capturePreference = runCatching {
                CapturePreference.valueOf(p[Keys.CAPTURE_PREF] ?: CapturePreference.AUTO_HYBRID.name)
            }.getOrDefault(CapturePreference.AUTO_HYBRID),
            translationMode = parseMode(p[Keys.TRANS_MODE]),
            ocrEngineType = runCatching {
                LensOcrEngineType.valueOf(p[Keys.OCR_ENGINE] ?: LensOcrEngineType.PADDLE_PP_OCR_V5.name)
            }.getOrDefault(LensOcrEngineType.PADDLE_PP_OCR_V5),
            ocrQualityMode = runCatching {
                LensOcrQualityMode.valueOf(p[Keys.OCR_QUALITY] ?: LensOcrQualityMode.ENHANCED.name)
            }.getOrDefault(LensOcrQualityMode.ENHANCED),
            autoVisualOnLowConfidence = p[Keys.AUTO_VISUAL_LOW_CONF] ?: true,
            showSourceTrustBadge = p[Keys.SHOW_TRUST_BADGE] ?: true,
            deepReadSystemPrompt = p[Keys.DEEP_READ_PROMPT].orEmpty(),
            readingMode = runCatching {
                LensReadingMode.valueOf(p[Keys.READING_MODE] ?: LensReadingMode.NORMAL.name)
            }.getOrDefault(LensReadingMode.NORMAL),
            resultStyle = runCatching {
                LensResultStyle.valueOf(p[Keys.RESULT_STYLE] ?: LensResultStyle.IN_PLACE.name)
            }.getOrDefault(LensResultStyle.IN_PLACE),
            fullScreenDisplayMode = runCatching {
                FullScreenDisplayMode.valueOf(p[Keys.FULL_SCREEN_DISPLAY_MODE] ?: FullScreenDisplayMode.READER_DRAWER.name)
            }.getOrDefault(FullScreenDisplayMode.READER_DRAWER),
            fullScreenMainPaneOnly = p[Keys.FULL_SCREEN_MAIN_PANE_ONLY] ?: true,
            sourceLanguage = p[Keys.SOURCE_LANG] ?: "auto",
            targetLanguage = p[Keys.TARGET_LANG] ?: "zh-Hans",
            favoriteTargetLanguages = p[Keys.FAVORITE_TARGET_LANGS]
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.takeIf { it.size >= 2 }
                ?: LensSupportedLanguages.DEFAULT_FAVORITE_CODES,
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

    val configFlow: Flow<ScreenLensConfig> = context.screenLensDataStore.data.map(::mapPreferences)

    suspend fun update(transform: (ScreenLensConfig) -> ScreenLensConfig) {
        context.screenLensDataStore.edit { p ->
            val current = mapPreferences(p)
            val next = transform(current)
            p[Keys.CAPTURE_PREF] = next.capturePreference.name
            p[Keys.TRANS_MODE] = next.translationMode.name
            p[Keys.OCR_ENGINE] = next.ocrEngineType.name
            p[Keys.OCR_QUALITY] = next.ocrQualityMode.name
            p[Keys.AUTO_VISUAL_LOW_CONF] = next.autoVisualOnLowConfidence
            p[Keys.SHOW_TRUST_BADGE] = next.showSourceTrustBadge
            p[Keys.DEEP_READ_PROMPT] = next.deepReadSystemPrompt.trim()
            p[Keys.READING_MODE] = next.readingMode.name
            p[Keys.RESULT_STYLE] = next.resultStyle.name
            p[Keys.FULL_SCREEN_DISPLAY_MODE] = next.fullScreenDisplayMode.name
            p[Keys.FULL_SCREEN_MAIN_PANE_ONLY] = next.fullScreenMainPaneOnly
            p[Keys.SOURCE_LANG] = next.sourceLanguage
            p[Keys.TARGET_LANG] = next.targetLanguage
            p[Keys.FAVORITE_TARGET_LANGS] = next.favoriteTargetLanguages
                .distinct()
                .joinToString(",")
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

    suspend fun saveDockPosition(isInnerScreen: Boolean, dockOnRight: Boolean, yFraction: Float) {
        context.screenLensDataStore.edit { p ->
            p[Keys.DOCK_ON_RIGHT] = dockOnRight
            val clamped = yFraction.coerceIn(0.10f, 0.88f)
            if (isInnerScreen) {
                p[Keys.DOCK_Y_INNER] = clamped
            } else {
                p[Keys.DOCK_Y_OUTER] = clamped
            }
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
