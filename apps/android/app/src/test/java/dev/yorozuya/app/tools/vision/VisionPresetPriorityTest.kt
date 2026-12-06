package dev.yorozuya.app.tools.vision

import dev.yorozuya.app.core.model.PromptCategory
import dev.yorozuya.app.core.model.PromptOutputContract
import dev.yorozuya.app.core.model.PromptPreset
import dev.yorozuya.app.core.model.ToolKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class VisionPresetPriorityTest {
    private fun preset(
        id: String,
        tools: List<ToolKind>,
        sortOrder: Int,
        category: PromptCategory = PromptCategory.FREEFORM,
    ): PromptPreset = PromptPreset(
        id = id,
        title = id,
        subtitle = "desc",
        category = category,
        supportedTools = tools,
        iconKey = "chat_bubble_outline",
        systemPrompt = "system prompt for testing",
        userPromptTemplate = "user prompt {{userNote}}",
        outputContract = PromptOutputContract("markdown", "## 核心结论与行动项"),
        sortOrder = sortOrder,
        isBuiltin = true,
        version = 1,
    )

    @Test
    fun `prioritizeVisionPresets puts freeform ask first and filters out audio only presets`() {
        val input = listOf(
            preset("official-doc-bill", listOf(ToolKind.VISION, ToolKind.AUDIO), sortOrder = 10, PromptCategory.BUREAUCRACY),
            preset("japanese-email-reply", listOf(ToolKind.VISION), sortOrder = 20, PromptCategory.EMAIL),
            preset("general-long-audio", listOf(ToolKind.AUDIO), sortOrder = 30, PromptCategory.AUDIO_GENERAL),
            preset("freeform-ask", listOf(ToolKind.VISION, ToolKind.AUDIO), sortOrder = 60, PromptCategory.FREEFORM),
            preset("appliance-panel-guide", listOf(ToolKind.VISION), sortOrder = 40, PromptCategory.APPLIANCE),
        )

        val result = prioritizeVisionPresets(input)

        assertEquals(
            listOf("freeform-ask", "official-doc-bill", "japanese-email-reply", "appliance-panel-guide"),
            result.map { it.id },
        )
        assertFalse(result.any { it.id == "general-long-audio" })
    }
}
