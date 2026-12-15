package app.ranobesdl.core.epub

import app.ranobesdl.core.network.ChapterContent
import app.ranobesdl.core.network.EmbeddedImage
import app.ranobesdl.core.network.NovelInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

class EpubBuilderTest {

    @Test
    fun write_producesValidEpub3WithFormattingCoverAndInlineImages() {
        val novel = NovelInfo(
            url = "https://ranobes.top/novels/1-test.html",
            title = "Chronicles of Ember & Ash",
            author = "A. Writer",
            coverUrl = "https://ranobes.top/cover.jpg",
            listUrl = "https://ranobes.top/chapters/1/",
        )
        val imgUrl = "https://ranobes.top/uploads/scene.png"
        val chapters = listOf(
            ChapterContent(
                title = "Chapter 1: Awakening",
                bodyXhtml = """
                    <p>The <strong>flame</strong> flickered in the <em>dark</em>.</p>
                    <figure class="chapter-img">{{IMG:0|Flame Scene}}</figure>
                """.trimIndent(),
                imageUrls = listOf(imgUrl),
                number = 1,
            ),
        )
        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        val fakeCover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
        val images = mapOf(
            imgUrl to EmbeddedImage(
                filename = "img_scene.png",
                mimeType = "image/png",
                bytes = fakePng,
            )
        )

        val baos = ByteArrayOutputStream()
        EpubBuilder.write(
            out = baos,
            novel = novel,
            chapters = chapters,
            cover = fakeCover to "jpg",
            chapterImages = images,
            modifiedInstant = Instant.parse("2026-12-15T00:00:00Z"),
        )

        val entries = LinkedHashMap<String, Pair<ZipEntry, ByteArray>>()
        ZipInputStream(ByteArrayInputStream(baos.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = entry to zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        // First entry MUST be uncompressed mimetype
        val firstName = entries.keys.first()
        assertEquals("mimetype", firstName)
        assertEquals(ZipEntry.STORED, entries["mimetype"]!!.first.method)
        assertEquals("application/epub+zip", String(entries["mimetype"]!!.second, Charsets.UTF_8))

        // Core EPUB 3 files exist
        assertTrue(entries.containsKey("META-INF/container.xml"))
        assertTrue(entries.containsKey("OEBPS/content.opf"))
        assertTrue(entries.containsKey("OEBPS/nav.xhtml"))
        assertTrue(entries.containsKey("OEBPS/style.css"))
        assertTrue(entries.containsKey("OEBPS/cover.jpg"))
        assertTrue(entries.containsKey("OEBPS/images/img_scene.png"))
        assertTrue(entries.containsKey("OEBPS/ch00001.xhtml"))

        val chapterXhtml = String(entries["OEBPS/ch00001.xhtml"]!!.second, Charsets.UTF_8)
        assertTrue(chapterXhtml.contains("<strong>flame</strong>"))
        assertTrue(chapterXhtml.contains("<em>dark</em>"))
        assertTrue(chapterXhtml.contains("""<img src="images/img_scene.png" alt="Flame Scene"/>"""))

        val opf = String(entries["OEBPS/content.opf"]!!.second, Charsets.UTF_8)
        assertTrue(opf.contains("Chronicles of Ember &amp; Ash"))
        assertTrue(opf.contains("""href="images/img_scene.png""""))
        assertTrue(opf.contains("""href="cover.jpg""""))
        assertTrue(opf.contains("2026-12-15T00:00:00Z"))
    }
}
