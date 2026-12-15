package app.ranobesdl.core.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterParagraphParserTest {

    @Test
    fun parsesParagraphsFormattingDividerAndImages() {
        val xhtml = """
            <p>Normal <strong>bold</strong> and <em>italic</em> text.</p>
            <hr/>
            <figure class="chapter-img">{{IMG:0|Map}}</figure>
        """.trimIndent()

        val blocks = ChapterParagraphParser.parse(xhtml, listOf("https://ranobes.net/img/map.jpg"))
        assertEquals(3, blocks.size)

        val p = blocks[0] as ReaderBlock.Paragraph
        assertEquals("Normal bold and italic text.", p.plainText)
        assertTrue(p.runs.any { it.bold && it.text == "bold" })
        assertTrue(p.runs.any { it.italic && it.text == "italic" })

        assertTrue(blocks[1] is ReaderBlock.SceneBreak)

        val img = blocks[2] as ReaderBlock.Illustration
        assertEquals("https://ranobes.net/img/map.jpg", img.imageUrl)
        assertEquals("Map", img.alt)
    }
}
