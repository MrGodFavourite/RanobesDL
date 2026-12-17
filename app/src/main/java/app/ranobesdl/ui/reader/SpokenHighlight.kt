package app.ranobesdl.ui.reader

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin helper that maps a sentence's `[sentenceStart, sentenceEnd)` character range
 * (computed on `Paragraph.plainText`, which is trimmed) back onto the raw concatenated
 * `StyledRun` string rendered by Compose.
 */
object HighlightRangeMapper {

    fun mapSentenceRange(
        rawText: String,
        sentenceStart: Int,
        sentenceEnd: Int,
    ): IntRange? {
        if (rawText.isEmpty() || sentenceStart < 0 || sentenceEnd <= sentenceStart) return null
        val totalLen = rawText.length
        val leadingSpaces = rawText.length - rawText.trimStart().length
        val start = (sentenceStart + leadingSpaces).coerceIn(0, totalLen)
        val end = (sentenceEnd + leadingSpaces).coerceIn(start, totalLen)
        return if (end > start) start until end else null
    }
}

/**
 * Draws a QuickNovel-style rounded in-text background highlight directly behind the spoken
 * character range `[startChar, endChar)` using the laid-out [TextLayoutResult].
 * Handles both single-line and multi-line wrapped sentences cleanly without re-creating
 * paragraph backgrounds or shifting text layout.
 */
fun Modifier.drawSpokenHighlight(
    layoutResult: TextLayoutResult?,
    startChar: Int,
    endChar: Int,
    highlightColor: Color,
): Modifier = drawBehind {
    val layout = layoutResult ?: return@drawBehind
    val textLength = layout.layoutInput.text.length
    if (textLength == 0 || startChar < 0 || endChar <= startChar) return@drawBehind

    val safeStart = startChar.coerceIn(0, textLength - 1)
    val safeEndExclusive = endChar.coerceIn(safeStart + 1, textLength)
    val safeEndInclusive = (safeEndExclusive - 1).coerceAtLeast(safeStart)

    val startLine = layout.getLineForOffset(safeStart)
    val endLine = layout.getLineForOffset(safeEndInclusive)

    val hPad = 3.dp.toPx()
    val vPad = 1.dp.toPx()
    val corner = CornerRadius(6.dp.toPx(), 6.dp.toPx())

    for (line in startLine..endLine) {
        val rawLeft = if (line == startLine) {
            layout.getHorizontalPosition(safeStart, usePrimaryDirection = true)
        } else {
            layout.getLineLeft(line)
        }
        val rawRight = if (line == endLine) {
            val endBox = layout.getBoundingBox(safeEndInclusive)
            val pos = layout.getHorizontalPosition(safeEndExclusive, usePrimaryDirection = true)
            if (safeEndExclusive == layout.getLineEnd(line, visibleEnd = true)) {
                max(pos, endBox.right)
            } else {
                pos
            }
        } else {
            layout.getLineRight(line)
        }

        val left = (min(rawLeft, rawRight) - hPad).coerceAtLeast(0f)
        val right = (max(rawLeft, rawRight) + hPad).coerceAtMost(size.width)
        val top = (layout.getLineTop(line) - vPad).coerceAtLeast(0f)
        val bottom = (layout.getLineBottom(line) + vPad).coerceAtMost(size.height)

        if (right > left && bottom > top) {
            drawRoundRect(
                color = highlightColor,
                topLeft = Offset(left, top),
                size = Size(right - left, bottom - top),
                cornerRadius = corner,
            )
        }
    }
}
