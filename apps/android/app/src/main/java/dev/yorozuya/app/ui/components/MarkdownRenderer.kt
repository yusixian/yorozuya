package dev.yorozuya.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yorozuya.app.core.theme.LocalYorozuyaColors
import dev.yorozuya.app.core.theme.LocalYorozuyaSpacing

private data class MarkdownSection(
    val heading: String?,
    val lines: List<String>,
)

/**
 * 轻量原生 Markdown 渲染组件：
 * - 置顶 `## 核心结论与行动项` 自动高亮为暖色便利贴卡片；
 * - 支持标题、无序列表、`- [ ]` / `- [x]` 清单、`**粗体**`、行内代码与表格行；
 * - 完整支持长按选字复制，响应全局密度与字号缩放。
 */
@Composable
fun YorozuyaMarkdown(
    markdown: String,
    modifier: Modifier = Modifier,
) {
    val sections = splitMarkdownSections(markdown)
    val spacing = LocalYorozuyaSpacing.current
    val extColors = LocalYorozuyaColors.current

    SelectionContainer(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(spacing.itemGap),
        ) {
            sections.forEach { section ->
                val isKeySummary = section.heading?.contains("核心结论") == true
                if (isKeySummary) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = extColors.highlightSurface,
                        border = BorderStroke(1.dp, extColors.brandWarm.copy(alpha = 0.35f)),
                    ) {
                        Column(
                            modifier = Modifier.padding(spacing.cardPadding),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = section.heading.orEmpty(),
                                style = MaterialTheme.typography.titleMedium,
                                color = extColors.brandWarm,
                            )
                            MarkdownBodyLines(section.lines)
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        section.heading?.let { title ->
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                            )
                        }
                        MarkdownBodyLines(section.lines)
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownBodyLines(lines: List<String>) {
    val extColors = LocalYorozuyaColors.current
    var idx = 0
    while (idx < lines.size) {
        val trimmed = lines[idx].trim()
        if (trimmed.startsWith("```")) {
            val codeLines = mutableListOf<String>()
            idx++
            while (idx < lines.size && !lines[idx].trim().startsWith("```")) {
                codeLines.add(lines[idx])
                idx++
            }
            if (idx < lines.size) idx++
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, extColors.hairline),
            ) {
                Text(
                    text = codeLines.joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(10.dp),
                )
            }
            continue
        }
        idx++
        val orderedMatch = ORDERED_LIST_REGEX.matchEntire(trimmed)
        when {
            trimmed.isEmpty() -> Unit
            trimmed == "---" || trimmed == "***" || trimmed == "___" -> {
                HorizontalDivider(
                    color = extColors.hairline,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
            trimmed.startsWith("> ") || trimmed == ">" -> {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(extColors.brandWarm),
                        )
                        Text(
                            text = parseInlineMarkdown(trimmed.removePrefix(">").trim()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                }
            }
            trimmed.startsWith("### ") -> {
                Text(
                    text = trimmed.removePrefix("### ").trim(),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            orderedMatch != null -> {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "${orderedMatch.groupValues[1]}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = extColors.brandWarm,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = parseInlineMarkdown(orderedMatch.groupValues[2]),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            trimmed.startsWith("- [ ] ") || trimmed.startsWith("* [ ] ") -> {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "☐",
                        style = MaterialTheme.typography.bodyMedium,
                        color = extColors.brandWarm,
                    )
                    Text(
                        text = parseInlineMarkdown(trimmed.drop(6)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            trimmed.startsWith("- [x] ") || trimmed.startsWith("- [X] ") -> {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "☑",
                        style = MaterialTheme.typography.bodyMedium,
                        color = extColors.success,
                    )
                    Text(
                        text = parseInlineMarkdown(trimmed.drop(6)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.bodyMedium,
                        color = extColors.brandWarm,
                    )
                    Text(
                        text = parseInlineMarkdown(trimmed.drop(2)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            trimmed.startsWith("|") && trimmed.endsWith("|") -> {
                val isDivider = trimmed.replace("|", "").replace("-", "").replace(":", "").isBlank()
                if (!isDivider) {
                    val cells = trimmed.trim('|').split('|').map { it.trim() }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    ) {
                        Text(
                            text = parseInlineMarkdown(cells.joinToString("  ·  ")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        )
                    }
                }
            }
            else -> {
                Text(
                    text = parseInlineMarkdown(trimmed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

private val ORDERED_LIST_REGEX = Regex("^(\\d+)\\.\\s+(.+)$")

private fun splitMarkdownSections(markdown: String): List<MarkdownSection> {
    val result = mutableListOf<MarkdownSection>()
    var currentHeading: String? = null
    val currentLines = mutableListOf<String>()

    markdown.lines().forEach { line ->
        val trimmed = line.trim()
        if (trimmed.startsWith("## ")) {
            if (currentHeading != null || currentLines.any { it.isNotBlank() }) {
                result.add(MarkdownSection(currentHeading, currentLines.toList()))
                currentLines.clear()
            }
            currentHeading = trimmed.removePrefix("## ").trim()
        } else {
            currentLines.add(line)
        }
    }
    if (currentHeading != null || currentLines.any { it.isNotBlank() }) {
        result.add(MarkdownSection(currentHeading, currentLines.toList()))
    }
    return result
}

private fun parseInlineMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    var index = 0
    while (index < text.length) {
        if (text.startsWith("**", index)) {
            val end = text.indexOf("**", index + 2)
            if (end > index + 2) {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                    append(text.substring(index + 2, end))
                }
                index = end + 2
                continue
            }
        }
        if (text[index] == '`') {
            val end = text.indexOf('`', index + 1)
            if (end > index + 1) {
                withStyle(SpanStyle(fontWeight = FontWeight.Medium)) {
                    append(text.substring(index + 1, end))
                }
                index = end + 1
                continue
            }
        }
        append(text[index])
        index++
    }
}
