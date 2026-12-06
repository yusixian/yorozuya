package dev.yorozuya.app.core.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class UiDensity(val label: String) {
    COMPACT("高密"),
    MEDIUM("适中"),
    COMFORTABLE("宽松"),
}

enum class LiveTranslateMode(
    val label: String,
    val shortLabel: String,
    val summary: String,
) {
    OFFLINE_FIRST_THEN_AI(
        label = "离线优先 + AI",
        shortLabel = "离线优先",
        summary = "本地秒出大意，联网再用 AI 润色，断网自动保留离线译文",
    ),
    OFFLINE_ONLY(
        label = "仅离线",
        shortLabel = "仅离线",
        summary = "全程本地端侧翻译，零流量零额度，无网环境照常可用",
    ),
    AI_ONLY(
        label = "仅联网 AI",
        shortLabel = "仅 AI",
        summary = "直接联网调用默认接口流式翻译，保留上下文连贯性",
    ),
}

data class UserPreferences(
    val darkTheme: Boolean = true,
    val density: UiDensity = UiDensity.COMPACT,
    val fontScale: Float = 1.0f,
    val highResSmallText: Boolean = false,
    val updateRepoSlug: String = "",
    val activeAsrModelId: String = "",
    val liveSubtitlesEnabled: Boolean = true,
    val liveTranslateEnabled: Boolean = true,
    val liveTranslateMode: LiveTranslateMode = LiveTranslateMode.OFFLINE_FIRST_THEN_AI,
    val autoRenameEnabled: Boolean = true,
    val renameProviderId: String = "",
    val renameModelOverride: String = "",
    val cloudBaseUrl: String = "",
    val cloudUserName: String = "",
    val cloudUserEmail: String = "",
    val cloudUserRole: String = "",
    val lastCloudSyncAt: String = "",
)

private val Context.yorozuyaPrefsDataStore by preferencesDataStore(name = "yorozuya_user_prefs")

class UserPreferencesRepository(
    private val context: Context,
) {
    val preferencesFlow: Flow<UserPreferences> = context.yorozuyaPrefsDataStore.data.map { prefs ->
        val densityName = prefs[KEY_DENSITY] ?: UiDensity.COMPACT.name
        val density = UiDensity.entries.firstOrNull { it.name == densityName } ?: UiDensity.COMPACT
        val liveTranslateModeName = prefs[KEY_LIVE_TRANSLATE_MODE] ?: LiveTranslateMode.OFFLINE_FIRST_THEN_AI.name
        val liveTranslateMode = LiveTranslateMode.entries.firstOrNull { it.name == liveTranslateModeName }
            ?: LiveTranslateMode.OFFLINE_FIRST_THEN_AI
        UserPreferences(
            darkTheme = prefs[KEY_DARK_THEME] ?: true,
            density = density,
            fontScale = (prefs[KEY_FONT_SCALE] ?: 1.0f).coerceIn(0.9f, 1.3f),
            highResSmallText = prefs[KEY_HIGH_RES_SMALL_TEXT] ?: false,
            updateRepoSlug = prefs[KEY_UPDATE_REPO_SLUG].orEmpty(),
            activeAsrModelId = prefs[KEY_ACTIVE_ASR_MODEL_ID].orEmpty(),
            liveSubtitlesEnabled = prefs[KEY_LIVE_SUBTITLES_ENABLED] ?: true,
            liveTranslateEnabled = prefs[KEY_LIVE_TRANSLATE_ENABLED] ?: true,
            liveTranslateMode = liveTranslateMode,
            autoRenameEnabled = prefs[KEY_AUTO_RENAME_ENABLED] ?: true,
            renameProviderId = prefs[KEY_RENAME_PROVIDER_ID].orEmpty(),
            renameModelOverride = prefs[KEY_RENAME_MODEL_OVERRIDE].orEmpty(),
            cloudBaseUrl = prefs[KEY_CLOUD_BASE_URL].orEmpty(),
            cloudUserName = prefs[KEY_CLOUD_USER_NAME].orEmpty(),
            cloudUserEmail = prefs[KEY_CLOUD_USER_EMAIL].orEmpty(),
            cloudUserRole = prefs[KEY_CLOUD_USER_ROLE].orEmpty(),
            lastCloudSyncAt = prefs[KEY_LAST_CLOUD_SYNC_AT].orEmpty(),
        )
    }

    suspend fun setDarkTheme(darkTheme: Boolean) {
        context.yorozuyaPrefsDataStore.edit { it[KEY_DARK_THEME] = darkTheme }
    }

    suspend fun setDensity(density: UiDensity) {
        context.yorozuyaPrefsDataStore.edit { it[KEY_DENSITY] = density.name }
    }

    suspend fun setFontScale(scale: Float) {
        context.yorozuyaPrefsDataStore.edit { it[KEY_FONT_SCALE] = scale.coerceIn(0.9f, 1.3f) }
    }

    suspend fun setHighResSmallText(enabled: Boolean) {
        context.yorozuyaPrefsDataStore.edit { it[KEY_HIGH_RES_SMALL_TEXT] = enabled }
    }

    suspend fun setUpdateRepoSlug(slug: String) {
        context.yorozuyaPrefsDataStore.edit { it[KEY_UPDATE_REPO_SLUG] = slug.trim() }
    }

    suspend fun setActiveAsrModelId(modelId: String) {
        context.yorozuyaPrefsDataStore.edit { it[KEY_ACTIVE_ASR_MODEL_ID] = modelId.trim() }
    }

    suspend fun setLiveSubtitlesEnabled(enabled: Boolean) {
        context.yorozuyaPrefsDataStore.edit { it[KEY_LIVE_SUBTITLES_ENABLED] = enabled }
    }

    suspend fun setLiveTranslateEnabled(enabled: Boolean) {
        context.yorozuyaPrefsDataStore.edit { it[KEY_LIVE_TRANSLATE_ENABLED] = enabled }
    }

    suspend fun setLiveTranslateMode(mode: LiveTranslateMode) {
        context.yorozuyaPrefsDataStore.edit { it[KEY_LIVE_TRANSLATE_MODE] = mode.name }
    }

    suspend fun setAutoRenameEnabled(enabled: Boolean) {
        context.yorozuyaPrefsDataStore.edit { it[KEY_AUTO_RENAME_ENABLED] = enabled }
    }

    suspend fun setRenameModelConfig(providerId: String, modelOverride: String) {
        context.yorozuyaPrefsDataStore.edit {
            it[KEY_RENAME_PROVIDER_ID] = providerId.trim()
            it[KEY_RENAME_MODEL_OVERRIDE] = modelOverride.trim()
        }
    }

    suspend fun setCloudBaseUrl(baseUrl: String) {
        context.yorozuyaPrefsDataStore.edit {
            it[KEY_CLOUD_BASE_URL] = baseUrl.trim().trimEnd('/')
        }
    }

    suspend fun setCloudUserProfile(
        name: String,
        email: String,
        role: String,
        lastSyncAt: String,
    ) {
        context.yorozuyaPrefsDataStore.edit {
            it[KEY_CLOUD_USER_NAME] = name.trim()
            it[KEY_CLOUD_USER_EMAIL] = email.trim()
            it[KEY_CLOUD_USER_ROLE] = role.trim()
            it[KEY_LAST_CLOUD_SYNC_AT] = lastSyncAt.trim()
        }
    }

    suspend fun clearCloudUserProfile() {
        context.yorozuyaPrefsDataStore.edit {
            it.remove(KEY_CLOUD_USER_NAME)
            it.remove(KEY_CLOUD_USER_EMAIL)
            it.remove(KEY_CLOUD_USER_ROLE)
            it.remove(KEY_LAST_CLOUD_SYNC_AT)
        }
    }

    private companion object {
        val KEY_DARK_THEME = booleanPreferencesKey("dark_theme")
        val KEY_DENSITY = stringPreferencesKey("ui_density")
        val KEY_FONT_SCALE = floatPreferencesKey("font_scale")
        val KEY_HIGH_RES_SMALL_TEXT = booleanPreferencesKey("high_res_small_text")
        val KEY_UPDATE_REPO_SLUG = stringPreferencesKey("update_repo_slug")
        val KEY_ACTIVE_ASR_MODEL_ID = stringPreferencesKey("active_asr_model_id")
        val KEY_LIVE_SUBTITLES_ENABLED = booleanPreferencesKey("live_subtitles_enabled")
        val KEY_LIVE_TRANSLATE_ENABLED = booleanPreferencesKey("live_translate_enabled")
        val KEY_LIVE_TRANSLATE_MODE = stringPreferencesKey("live_translate_mode")
        val KEY_AUTO_RENAME_ENABLED = booleanPreferencesKey("auto_rename_enabled")
        val KEY_RENAME_PROVIDER_ID = stringPreferencesKey("rename_provider_id")
        val KEY_RENAME_MODEL_OVERRIDE = stringPreferencesKey("rename_model_override")
        val KEY_CLOUD_BASE_URL = stringPreferencesKey("cloud_base_url")
        val KEY_CLOUD_USER_NAME = stringPreferencesKey("cloud_user_name")
        val KEY_CLOUD_USER_EMAIL = stringPreferencesKey("cloud_user_email")
        val KEY_CLOUD_USER_ROLE = stringPreferencesKey("cloud_user_role")
        val KEY_LAST_CLOUD_SYNC_AT = stringPreferencesKey("last_cloud_sync_at")
    }
}
