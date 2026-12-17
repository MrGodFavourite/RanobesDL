package app.ranobesdl.ui.update

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp

/**
 * Lightweight Compose Markdown renderer for GitHub Release notes.
 * Supports headings (`#`–`###`), bullet lists (`-`, `*`), `**bold**`, `*italic*`,
 * `` `inline code` ``, and `[label](url)` links without pulling in an external dependency.
 */
@Composable
fun MarkdownReleaseNotes(
    markdown: String,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    codeBackground: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    val rendered = remember(markdown, textColor, accentColor, codeBackground) {
        renderMarkdownToAnnotatedString(
            markdown = markdown,
            textColor = textColor,
            accentColor = accentColor,
            codeBackground = codeBackground,
        )
    }
    Text(
        text = rendered,
        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
        color = textColor,
        modifier = modifier,
    )
}

internal fun renderMarkdownToAnnotatedString(
    markdown: String,
    textColor: Color,
    accentColor: Color,
    codeBackground: Color,
): AnnotatedString = buildAnnotatedString {
    val lines = markdown.replace("\r\n", "\n").lines()
    lines.forEachIndexed { index, rawLine ->
        val trimmed = rawLine.trim()
        when {
            trimmed.startsWith("### ") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = accentColor)) {
                    appendInlineMarkdown(trimmed.removePrefix("### ").trim(), accentColor, codeBackground)
                }
            }
            trimmed.startsWith("## ") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 15.sp, color = accentColor)) {
                    appendInlineMarkdown(trimmed.removePrefix("## ").trim(), accentColor, codeBackground)
                }
            }
            trimmed.startsWith("# ") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp, color = textColor)) {
                    appendInlineMarkdown(trimmed.removePrefix("# ").trim(), accentColor, codeBackground)
                }
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                withStyle(SpanStyle(color = accentColor, fontWeight = FontWeight.Bold)) {
                    append("•  ")
                }
                appendInlineMarkdown(trimmed.drop(2).trim(), accentColor, codeBackground)
            }
            else -> {
                appendInlineMarkdown(rawLine, accentColor, codeBackground)
            }
        }
        if (index < lines.lastIndex) {
            append('\n')
        }
    }
}

private val INLINE_TOKEN_REGEX = Regex(
    """(\*\*[^*]+\*\*)|(\*[^*\n]+\*)|(`[^`\n]+`)|(\[[^\]]+\]\([^)]+\))"""
)

private fun AnnotatedString.Builder.appendInlineMarkdown(
    text: String,
    accentColor: Color,
    codeBackground: Color,
) {
    var cursor = 0
    for (match in INLINE_TOKEN_REGEX.findAll(text)) {
        if (match.range.first > cursor) {
            append(text.substring(cursor, match.range.first))
        }
        val token = match.value
        when {
            token.startsWith("**") && token.endsWith("**") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(token.substring(2, token.length - 2))
                }
            }
            token.startsWith("*") && token.endsWith("*") -> {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(token.substring(1, token.length - 1))
                }
            }
            token.startsWith("`") && token.endsWith("`") -> {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = codeBackground,
                        fontSize = 12.sp,
                    )
                ) {
                    append(" ${token.substring(1, token.length - 1)} ")
                }
            }
            token.startsWith("[") -> {
                val closeBracket = token.indexOf(']')
                val label = if (closeBracket > 1) token.substring(1, closeBracket) else token
                withStyle(
                    SpanStyle(
                        color = accentColor,
                        textDecoration = TextDecoration.Underline,
                    )
                ) {
                    append(label)
                }
            }
            else -> append(token)
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
}
