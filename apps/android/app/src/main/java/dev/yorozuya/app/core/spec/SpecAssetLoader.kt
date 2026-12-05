package dev.yorozuya.app.core.spec

import android.content.Context
import dev.yorozuya.app.core.model.PromptPreset
import dev.yorozuya.app.core.model.PromptPresetCatalog
import kotlinx.serialization.json.Json

/**
 * 从 Gradle syncSpecPrompts 自动打包的 assets/spec/prompts.json 加载内置 Prompt 预设（SSOT）。
 */
class SpecAssetLoader(
    private val context: Context,
    private val json: Json = DefaultSpecJson,
) {
    fun loadBuiltinPresets(): List<PromptPreset> {
        val raw = context.assets.open(PROMPTS_ASSET_PATH).bufferedReader().use { it.readText() }
        val catalog = json.decodeFromString<PromptPresetCatalog>(raw)
        return catalog.presets.sortedBy { it.sortOrder }
    }

    companion object {
        const val PROMPTS_ASSET_PATH = "spec/prompts.json"

        val DefaultSpecJson: Json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    }
}
