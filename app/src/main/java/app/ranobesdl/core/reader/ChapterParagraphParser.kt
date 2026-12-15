package app.ranobesdl.core.reader

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

data class StyledRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
)

sealed interface ReaderBlock {
    val index: Int

    data class Paragraph(
        override val index: Int,
        val runs: List<StyledRun>,
        val plainText: String,
    ) : ReaderBlock

    data class SceneBreak(
        override val index: Int,
    ) : ReaderBlock

    data class Illustration(
        override val index: Int,
        val imageUrl: String,
        val alt: String,
    ) : ReaderBlock
}

/**
 * Parses sanitized chapter XHTML into structured [ReaderBlock] items shared by the
 * visual Reader (Scroll & Page modes), Bookmarks, and the TTS engine.
 */
object ChapterParagraphParser {

    private val IMG_PLACEHOLDER = Regex("""\{\{IMG:(\d+)\|([^}]*)\}\}""")

    fun parse(bodyXhtml: String, imageUrls: List<String> = emptyList()): List<ReaderBlock> {
        if (bodyXhtml.isBlank()) return emptyList()
        val doc = Jsoup.parseBodyFragment(bodyXhtml)
        val blocks = mutableListOf<ReaderBlock>()

        for (child in doc.body().children()) {
            when (child.normalName()) {
                "hr" -> blocks += ReaderBlock.SceneBreak(index = blocks.size)
                "figure" -> {
                    val text = child.text()
                    val match = IMG_PLACEHOLDER.find(text)
                    if (match != null) {
                        val imgIdx = match.groupValues[1].toIntOrNull()
                        val alt = match.groupValues[2].ifBlank { "Illustration" }
                        val url = imgIdx?.let { imageUrls.getOrNull(it) }
                        if (!url.isNullOrBlank()) {
                            blocks += ReaderBlock.Illustration(
                                index = blocks.size,
                                imageUrl = url,
                                alt = alt,
                            )
                        }
                    }
                }
                else -> {
                    val runs = mutableListOf<StyledRun>()
                    collectRuns(child, bold = false, italic = false, out = runs)
                    val plain = runs.joinToString("") { it.text }.trim()
                    if (plain.isNotEmpty()) {
                        blocks += ReaderBlock.Paragraph(
                            index = blocks.size,
                            runs = mergeAdjacentRuns(runs),
                            plainText = plain,
                        )
                    }
                }
            }
        }

        if (blocks.isEmpty()) {
            val fallback = doc.body().text().trim()
            if (fallback.isNotEmpty()) {
                blocks += ReaderBlock.Paragraph(
                    index = 0,
                    runs = listOf(StyledRun(fallback)),
                    plainText = fallback,
                )
            }
        }
        return blocks
    }

    private fun collectRuns(node: Node, bold: Boolean, italic: Boolean, out: MutableList<StyledRun>) {
        when (node) {
            is TextNode -> {
                val t = node.text()
                if (t.isNotEmpty()) out += StyledRun(text = t, bold = bold, italic = italic)
            }
            is Element -> {
                when (node.normalName()) {
                    "br" -> out += StyledRun(text = "\n", bold = bold, italic = italic)
                    "b", "strong" -> node.childNodes().forEach { collectRuns(it, true, italic, out) }
                    "i", "em" -> node.childNodes().forEach { collectRuns(it, bold, true, out) }
                    else -> node.childNodes().forEach { collectRuns(it, bold, italic, out) }
                }
            }
        }
    }

    private fun mergeAdjacentRuns(runs: List<StyledRun>): List<StyledRun> {
        if (runs.size <= 1) return runs
        val merged = mutableListOf<StyledRun>()
        for (run in runs) {
            val last = merged.lastOrNull()
            if (last != null && last.bold == run.bold && last.italic == run.italic) {
                merged[merged.lastIndex] = last.copy(text = last.text + run.text)
            } else {
                merged += run
            }
        }
        return merged
    }
}
