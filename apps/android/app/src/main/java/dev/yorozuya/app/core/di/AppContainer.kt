package dev.yorozuya.app.core.di

import android.content.Context
import dev.yorozuya.app.core.ai.AiClient
import dev.yorozuya.app.core.ai.AiClientRouter
import dev.yorozuya.app.core.ai.AnalysisOrchestrator
import dev.yorozuya.app.core.ai.GeminiNativeClient
import dev.yorozuya.app.core.ai.LoggingAiClient
import dev.yorozuya.app.core.ai.OpenAiCompatibleClient
import dev.yorozuya.app.core.ai.ProviderModelCatalog
import dev.yorozuya.app.core.cloud.CloudApiClient
import dev.yorozuya.app.core.cloud.CloudSessionManager
import dev.yorozuya.app.core.data.db.YorozuyaDatabase
import dev.yorozuya.app.core.data.prefs.UserPreferencesRepository
import dev.yorozuya.app.core.data.repository.YorozuyaRepository
import dev.yorozuya.app.core.quickentry.QuickEntryAiParser
import dev.yorozuya.app.core.quickentry.QuickEntryRepository
import dev.yorozuya.app.core.security.KeystoreSecretStore
import dev.yorozuya.app.core.security.SecretStore
import dev.yorozuya.app.core.spec.SpecAssetLoader
import dev.yorozuya.app.core.speech.LiveSubtitleTranslator
import dev.yorozuya.app.core.speech.SpeechModelManager
import dev.yorozuya.app.core.translate.LocalTranslateEngine
import dev.yorozuya.app.core.update.AppUpdateManager
import dev.yorozuya.app.core.update.AppUpdater
import dev.yorozuya.app.tools.lens.LocalOcrEngine
import dev.yorozuya.app.tools.lens.OcrModelManager
import dev.yorozuya.app.tools.lens.PaddleOcrEngine
import dev.yorozuya.app.tools.lens.ScreenLensPreferencesRepository
import dev.yorozuya.app.tools.lens.ScreenTranslationEngine
import dev.yorozuya.app.tools.pocket.FxRateRepository
import dev.yorozuya.app.tools.pocket.PocketToolConfigStore
import dev.yorozuya.app.tools.vault.DocumentVaultStore
import dev.yorozuya.app.tools.vision.ImagePreprocessor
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
    val aiClient: AiClient by lazy {
        LoggingAiClient(
            delegate = AiClientRouter(openAiClient, geminiClient),
            onLogRecorded = { log ->
                repository.recordRequestLog(log)
                if (log.source == "cloud") {
                    cloudSessionManager.syncPendingAiUsageAsync()
                }
            },
        )
    }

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

    val imagePreprocessor: ImagePreprocessor by lazy {
        ImagePreprocessor(appContext, mediaRootDir)
    }

    val analysisOrchestrator: AnalysisOrchestrator by lazy {
        AnalysisOrchestrator(
            repository = repository,
            aiClient = aiClient,
            mediaRootDir = mediaRootDir,
            userPreferences = userPreferences,
        )
    }

    val appUpdater: AppUpdater by lazy { AppUpdater() }

    val updatesDir: File by lazy {
        File(appContext.filesDir, "updates").apply { mkdirs() }
    }

    val appUpdateManager: AppUpdateManager by lazy {
        AppUpdateManager(
            updatesDir = updatesDir,
            updater = appUpdater,
            installedApkFile = runCatching { appContext.applicationInfo?.sourceDir?.let(::File) }.getOrNull(),
        )
    }

    val speechModelsDir: File by lazy {
        File(appContext.filesDir, "speech_models").apply { mkdirs() }
    }

    val speechModelManager: SpeechModelManager by lazy {
        SpeechModelManager(speechModelsDir)
    }

    val liveSubtitleTranslator: LiveSubtitleTranslator by lazy {
        LiveSubtitleTranslator(
            repository = repository,
            aiClient = aiClient,
            localTranslateEngine = localTranslateEngine,
        )
    }

    val screenLensPreferences: ScreenLensPreferencesRepository by lazy {
        ScreenLensPreferencesRepository(appContext)
    }

    val ocrModelsDir: File by lazy {
        File(appContext.filesDir, "ocr_models").apply { mkdirs() }
    }

    val ocrModelManager: OcrModelManager by lazy {
        OcrModelManager(ocrModelsDir)
    }

    val paddleOcrEngine: PaddleOcrEngine by lazy {
        PaddleOcrEngine(ocrModelManager)
    }

    val localOcrEngine: LocalOcrEngine by lazy {
        LocalOcrEngine(paddleOcrEngine = paddleOcrEngine)
    }

    val localTranslateEngine: LocalTranslateEngine by lazy { LocalTranslateEngine() }

    val screenTranslationEngine: ScreenTranslationEngine by lazy {
        ScreenTranslationEngine(
            repository = repository,
            aiClient = aiClient,
            mediaRootDir = mediaRootDir,
            localTranslateEngine = localTranslateEngine,
            quickEntryRepository = quickEntryRepository,
        )
    }

    val pocketToolConfigStore: PocketToolConfigStore by lazy {
        PocketToolConfigStore(appContext)
    }

    val documentVaultStore: DocumentVaultStore by lazy {
        DocumentVaultStore(appContext)
    }

    val fxRateRepository: FxRateRepository by lazy {
        FxRateRepository(
            context = appContext,
            pocketToolConfigStore = pocketToolConfigStore,
        )
    }

    val providerModelCatalog: ProviderModelCatalog by lazy {
        ProviderModelCatalog(
            aiClient = aiClient,
            getApiKey = { profile -> repository.getProviderApiKey(profile) },
        )
    }

    val cloudApiClient: CloudApiClient by lazy { CloudApiClient() }

    val mapProviderConfigStore: dev.yorozuya.app.core.places.MapProviderConfigStore by lazy {
        dev.yorozuya.app.core.places.MapProviderConfigStore(
            storeFile = File(appContext.filesDir, "map_providers.json"),
            secretStore = secretStore,
        )
    }

    val googlePlacesClient: dev.yorozuya.app.core.places.GooglePlacesClient by lazy {
        dev.yorozuya.app.core.places.GooglePlacesClient()
    }

    val placeRepository: dev.yorozuya.app.core.places.PlaceRepository by lazy {
        dev.yorozuya.app.core.places.PlaceRepository(
            configStore = mapProviderConfigStore,
            client = googlePlacesClient,
            cacheFile = File(appContext.filesDir, "places_cache.json"),
        )
    }

    val webSearchConfigStore: dev.yorozuya.app.core.search.WebSearchConfigStore by lazy {
        dev.yorozuya.app.core.search.WebSearchConfigStore(
            storeFile = File(appContext.filesDir, "web_search_providers.json"),
            secretStore = secretStore,
        )
    }

    val braveSearchClient: dev.yorozuya.app.core.search.BraveSearchClient by lazy {
        dev.yorozuya.app.core.search.BraveSearchClient()
    }

    val webSearchRepository: dev.yorozuya.app.core.search.WebSearchRepository by lazy {
        dev.yorozuya.app.core.search.WebSearchRepository(
            configStore = webSearchConfigStore,
            client = braveSearchClient,
        )
    }

    val quickEntryRepository: QuickEntryRepository by lazy {
        QuickEntryRepository(dao = database.quickEntryDao())
    }

    val quickEntryAiParser: QuickEntryAiParser by lazy {
        QuickEntryAiParser(
            repository = repository,
            aiClient = aiClient,
        )
    }

    val askYorozuyaEngine: dev.yorozuya.app.core.places.AskYorozuyaEngine by lazy {
        dev.yorozuya.app.core.places.AskYorozuyaEngine(
            repository = repository,
            aiClient = aiClient,
            placeRepository = placeRepository,
            pocketConfigStore = pocketToolConfigStore,
            vaultStore = documentVaultStore,
            webSearchRepository = webSearchRepository,
            quickEntryRepository = quickEntryRepository,
        )
    }

    val cloudSessionManager: CloudSessionManager by lazy {
        CloudSessionManager(
            context = appContext,
            apiClient = cloudApiClient,
            secretStore = secretStore,
            repository = repository,
            userPreferences = userPreferences,
            mapProviderConfigStore = mapProviderConfigStore,
            webSearchConfigStore = webSearchConfigStore,
            documentVaultStore = documentVaultStore,
            pocketToolConfigStore = pocketToolConfigStore,
        )
    }
}
