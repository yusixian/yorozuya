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
import androidx.compose.ui.graphics.Color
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

internal data class MarkdownSection(
    val heading: String?,
    val lines: List<String>,
)

/**
 * 轻量原生 Markdown 渲染组件：
 * - 置顶 `## 核心结论与行动项` 自动高亮为暖色便利贴卡片；
 * - 支持标题、多级缩进无序/有序列表、`- [ ]` / `- [x]` 清单、`**粗体**`（支持内嵌行内代码）、行内代码胶囊与表格行；
 * - 完整支持长按选字复制，响应全局密度与字号缩放；`compact = true` 适用于更新日志等嵌入式紧凑卡片。
 */
@Composable
fun YorozuyaMarkdown(
    markdown: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val sections = splitMarkdownSections(markdown)
    val spacing = LocalYorozuyaSpacing.current
    val extColors = LocalYorozuyaColors.current
    val sectionGap = if (compact) 8.dp else spacing.itemGap

    SelectionContainer(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(sectionGap),
        ) {
            sections.forEach { section ->
                val isKeySummary = !compact && section.heading?.contains("核心结论") == true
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
                            MarkdownBodyLines(section.lines, compact = false)
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 5.dp),
                    ) {
                        section.heading?.let { title ->
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = if (compact) 11.5.sp else 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp,
                                ),
                                color = if (compact) extColors.brandWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = if (compact) 2.dp else 6.dp, bottom = 2.dp),
                            )
                        }
                        MarkdownBodyLines(section.lines, compact = compact)
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownBodyLines(
    lines: List<String>,
    compact: Boolean,
) {
    val extColors = LocalYorozuyaColors.current
    val bodyStyle = if (compact) {
        MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp)
    } else {
        MaterialTheme.typography.bodyMedium
    }
    val codeColor = extColors.brandWarm
    val codeBackground = extColors.brandWarm.copy(alpha = if (extColors.isDark) 0.13f else 0.10f)
    val boldColor = MaterialTheme.colorScheme.onSurface
    val bodyColor = if (compact) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f)
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    var idx = 0
    while (idx < lines.size) {
        val rawLine = lines[idx]
        val trimmed = rawLine.trim()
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
                color = extColors.recessedSurface,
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
        val indentLevel = computeListIndentLevel(rawLine)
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
                    color = extColors.recessedSurface,
                ) {
                    Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(extColors.brandWarm),
                        )
                        Text(
                            text = parseInlineMarkdown(
                                text = trimmed.removePrefix(">").trim(),
                                boldColor = boldColor,
                                codeColor = codeColor,
                                codeBackground = codeBackground,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                }
            }
            trimmed.startsWith("# ") -> {
                Text(
                    text = trimmed.removePrefix("# ").trim(),
                    style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                )
            }
            trimmed.startsWith("### ") -> {
                Text(
                    text = trimmed.removePrefix("### ").trim(),
                    style = if (compact) {
                        MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    } else {
                        MaterialTheme.typography.titleSmall
                    },
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            orderedMatch != null -> {
                Row(
                    modifier = Modifier.padding(start = (indentLevel * 14).dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "${orderedMatch.groupValues[1]}.",
                        style = bodyStyle,
                        color = extColors.brandWarm,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = parseInlineMarkdown(
                            text = orderedMatch.groupValues[2],
                            boldColor = boldColor,
                            codeColor = codeColor,
                            codeBackground = codeBackground,
                        ),
                        style = bodyStyle,
                        color = bodyColor,
                    )
                }
            }
            trimmed.startsWith("- [ ] ") || trimmed.startsWith("* [ ] ") -> {
                Row(
                    modifier = Modifier.padding(start = (indentLevel * 14).dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "☐",
                        style = bodyStyle,
                        color = extColors.brandWarm,
                    )
                    Text(
                        text = parseInlineMarkdown(
                            text = trimmed.drop(6),
                            boldColor = boldColor,
                            codeColor = codeColor,
                            codeBackground = codeBackground,
                        ),
                        style = bodyStyle,
                        color = bodyColor,
                    )
                }
            }
            trimmed.startsWith("- [x] ") || trimmed.startsWith("- [X] ") -> {
                Row(
                    modifier = Modifier.padding(start = (indentLevel * 14).dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "☑",
                        style = bodyStyle,
                        color = extColors.success,
                    )
                    Text(
                        text = parseInlineMarkdown(
                            text = trimmed.drop(6),
                            boldColor = boldColor,
                            codeColor = codeColor,
                            codeBackground = codeBackground,
                        ),
                        style = bodyStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                val bulletGlyph = when (indentLevel) {
                    0 -> "•"
                    1 -> "◦"
                    else -> "▪"
                }
                val bulletColor = if (indentLevel == 0) {
                    extColors.brandWarm
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row(
                    modifier = Modifier.padding(start = (indentLevel * 14).dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = bulletGlyph,
                        style = bodyStyle,
                        color = bulletColor,
                    )
                    Text(
                        text = parseInlineMarkdown(
                            text = trimmed.drop(2),
                            boldColor = boldColor,
                            codeColor = codeColor,
                            codeBackground = codeBackground,
                        ),
                        style = bodyStyle,
                        color = bodyColor,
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
                        color = extColors.recessedSurface,
                    ) {
                        Text(
                            text = parseInlineMarkdown(
                                text = cells.joinToString("  ·  "),
                                boldColor = boldColor,
                                codeColor = codeColor,
                                codeBackground = codeBackground,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = bodyColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        )
                    }
                }
            }
            else -> {
                Text(
                    text = parseInlineMarkdown(
                        text = trimmed,
                        boldColor = boldColor,
                        codeColor = codeColor,
                        codeBackground = codeBackground,
                    ),
                    style = bodyStyle,
                    color = bodyColor,
                )
            }
        }
    }
}

private val ORDERED_LIST_REGEX = Regex("^(\\d+)\\.\\s+(.+)$")

internal fun computeListIndentLevel(rawLine: String): Int {
    var spaces = 0
    for (ch in rawLine) {
        when (ch) {
            ' ' -> spaces += 1
            '\t' -> spaces += 2
            else -> break
        }
    }
    return (spaces / 2).coerceAtMost(3)
}

internal fun splitMarkdownSections(markdown: String): List<MarkdownSection> {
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

internal fun parseInlineMarkdown(
    text: String,
    boldColor: Color = Color.Unspecified,
    codeColor: Color = Color.Unspecified,
    codeBackground: Color = Color.Unspecified,
): AnnotatedString = buildAnnotatedString {
    appendInlineRuns(
        text = text,
        isBold = false,
        boldColor = boldColor,
        codeColor = codeColor,
        codeBackground = codeBackground,
    )
}

private fun AnnotatedString.Builder.appendInlineRuns(
    text: String,
    isBold: Boolean,
    boldColor: Color,
    codeColor: Color,
    codeBackground: Color,
) {
    var index = 0
    while (index < text.length) {
        if (!isBold && text.startsWith("**", index)) {
            val end = text.indexOf("**", index + 2)
            if (end > index + 2) {
                val style = SpanStyle(
                    fontWeight = FontWeight.SemiBold,
                    color = boldColor,
                )
                withStyle(style) {
                    appendInlineRuns(
                        text = text.substring(index + 2, end),
                        isBold = true,
                        boldColor = boldColor,
                        codeColor = codeColor,
                        codeBackground = codeBackground,
                    )
                }
                index = end + 2
                continue
            }
        }
        if (text[index] == '`') {
            val end = text.indexOf('`', index + 1)
            if (end > index + 1) {
                val codeStyle = SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = if (isBold) FontWeight.SemiBold else FontWeight.Medium,
                    color = codeColor,
                    background = codeBackground,
                )
                withStyle(codeStyle) {
                    append(" ${text.substring(index + 1, end)} ")
                }
                index = end + 1
                continue
            }
        }
        append(text[index])
        index++
    }
}
