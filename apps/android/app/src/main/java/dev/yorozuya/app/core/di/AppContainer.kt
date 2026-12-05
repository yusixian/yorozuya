package dev.yorozuya.app.core.di

import android.app.Application
import android.content.Context
import dev.yorozuya.app.core.ai.AiClient
import dev.yorozuya.app.core.ai.AiClientRouter
import dev.yorozuya.app.core.ai.GeminiNativeClient
import dev.yorozuya.app.core.ai.OpenAiCompatibleClient
import dev.yorozuya.app.core.data.db.YorozuyaDatabase
import dev.yorozuya.app.core.data.prefs.UserPreferencesRepository
import dev.yorozuya.app.core.data.repository.YorozuyaRepository
import dev.yorozuya.app.core.security.KeystoreSecretStore
import dev.yorozuya.app.core.security.SecretStore
import dev.yorozuya.app.core.spec.SpecAssetLoader
import java.io.File

/**
 * 显式轻量依赖容器（无 Hilt 魔法，编译快、边界清晰）。
 */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    val database: YorozuyaDatabase by lazy { YorozuyaDatabase.create(appContext) }
    val secretStore: SecretStore by lazy { KeystoreSecretStore(appContext) }
    val specAssetLoader: SpecAssetLoader by lazy { SpecAssetLoader(appContext) }
    val userPreferences: UserPreferencesRepository by lazy { UserPreferencesRepository(appContext) }

    val openAiClient: OpenAiCompatibleClient by lazy { OpenAiCompatibleClient() }
    val geminiClient: GeminiNativeClient by lazy { GeminiNativeClient() }
    val aiClient: AiClient by lazy { AiClientRouter(openAiClient, geminiClient) }

    val mediaRootDir: File by lazy {
        File(appContext.filesDir, "media").apply { mkdirs() }
    }

    val repository: YorozuyaRepository by lazy {
        YorozuyaRepository(
            db = database,
            secretStore = secretStore,
            specAssetLoader = specAssetLoader,
        )
    }
}
