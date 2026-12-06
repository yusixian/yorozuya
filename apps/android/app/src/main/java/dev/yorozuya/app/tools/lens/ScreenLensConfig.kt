package dev.yorozuya.app.tools.lens

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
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

enum class LensTranslationMode(val label: String, val summary: String) {
    OFFLINE_OCR_THEN_AI("本地识字 + AI", "图片先离线识字，再由轻模型流式译文，省流且响应快。"),
    AI_STREAM("AI 极速流式", "文本直传轻模型流式翻译，图片可一键切换多模态精读。"),
    LOCAL_OCR_ONLY("仅离线提取", "不联网消耗额度，仅读取或离线提取屏幕中的原文。"),
}

enum class LensQuickAction(val label: String) {
    RADIAL_MENU("展开轮盘"),
    FULL_SCREEN_TRANSLATE("全屏双语"),
    FREEZE_CROP("冻结框选"),
    WORD_PICKER("屏幕取字"),
}

data class ScreenLensConfig(
    val capturePreference: CapturePreference = CapturePreference.AUTO_HYBRID,
    val translationMode: LensTranslationMode = LensTranslationMode.OFFLINE_OCR_THEN_AI,
    val sourceLanguage: String = "auto",
    val targetLanguage: String = "zh-Hans",
    val fastModelOverride: String = "",
    val edgeAutoHide: Boolean = true,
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
        val SOURCE_LANG = stringPreferencesKey("source_lang")
        val TARGET_LANG = stringPreferencesKey("target_lang")
        val FAST_MODEL = stringPreferencesKey("fast_model_override")
        val EDGE_AUTO_HIDE = booleanPreferencesKey("edge_auto_hide")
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

    val configFlow: Flow<ScreenLensConfig> = context.screenLensDataStore.data.map { p ->
        ScreenLensConfig(
            capturePreference = runCatching {
                CapturePreference.valueOf(p[Keys.CAPTURE_PREF] ?: CapturePreference.AUTO_HYBRID.name)
            }.getOrDefault(CapturePreference.AUTO_HYBRID),
            translationMode = runCatching {
                LensTranslationMode.valueOf(p[Keys.TRANS_MODE] ?: LensTranslationMode.OFFLINE_OCR_THEN_AI.name)
            }.getOrDefault(LensTranslationMode.OFFLINE_OCR_THEN_AI),
            sourceLanguage = p[Keys.SOURCE_LANG] ?: "auto",
            targetLanguage = p[Keys.TARGET_LANG] ?: "zh-Hans",
            fastModelOverride = p[Keys.FAST_MODEL].orEmpty(),
            edgeAutoHide = p[Keys.EDGE_AUTO_HIDE] ?: true,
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
                translationMode = runCatching {
                    LensTranslationMode.valueOf(p[Keys.TRANS_MODE] ?: LensTranslationMode.OFFLINE_OCR_THEN_AI.name)
                }.getOrDefault(LensTranslationMode.OFFLINE_OCR_THEN_AI),
                sourceLanguage = p[Keys.SOURCE_LANG] ?: "auto",
                targetLanguage = p[Keys.TARGET_LANG] ?: "zh-Hans",
                fastModelOverride = p[Keys.FAST_MODEL].orEmpty(),
                edgeAutoHide = p[Keys.EDGE_AUTO_HIDE] ?: true,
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
            p[Keys.SOURCE_LANG] = next.sourceLanguage
            p[Keys.TARGET_LANG] = next.targetLanguage
            p[Keys.FAST_MODEL] = next.fastModelOverride.trim()
            p[Keys.EDGE_AUTO_HIDE] = next.edgeAutoHide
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
        /**
         * 隐私敏感包名关键词（银行、支付、密码管理器与安全输入法），命中时自动隐藏悬浮球且不读节点。
         */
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
