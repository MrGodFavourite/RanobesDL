package app.ranobesdl.core.epub

import android.content.Context
import android.net.Uri
import app.ranobesdl.core.network.ChapterContent
import org.jsoup.Jsoup
import java.util.zip.ZipInputStream

/**
 * Reads chapters directly from a saved EPUB file (MediaStore or SAF URI) as a fallback
 * when the chapter cache has been cleared.
 */
class EpubReader(private val context: Context) {

    fun readChapterByNumber(epubUri: String, chapterNumber: Int, fallbackIndex: Int = 0): ChapterContent? {
        val uri = runCatching { Uri.parse(epubUri) }.getOrNull() ?: return null
        val targetSuffix = "ch_%05d.xhtml".format(chapterNumber)
        val htmlEntries = linkedMapOf<String, String>()

        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ZipInputStream(stream).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        if (!entry.isDirectory && name.endsWith(".xhtml", ignoreCase = true) && !name.endsWith("nav.xhtml")) {
                            val text = zis.bufferedReader(Charsets.UTF_8).readText()
                            if (name.endsWith(targetSuffix)) {
                                return parseXhtmlChapter(text, chapterNumber)
                            }
                            htmlEntries[name] = text
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
        }

        val ordered = htmlEntries.entries.sortedBy { it.key }
        val fallback = ordered.getOrNull(fallbackIndex) ?: return null
        return parseXhtmlChapter(fallback.value, chapterNumber)
    }

    private fun parseXhtmlChapter(xhtml: String, chapterNumber: Int): ChapterContent? {
        val doc = Jsoup.parse(xhtml)
        val title = doc.selectFirst("h1")?.text()?.trim()
            ?: doc.title().trim().ifEmpty { "Chapter $chapterNumber" }
        doc.selectFirst("h1")?.remove()
        val bodyHtml = doc.body().html().trim()
        if (bodyHtml.isBlank()) return null
        return ChapterContent(
            title = title,
            bodyXhtml = bodyHtml,
            imageUrls = emptyList(),
            number = chapterNumber,
        )
    }
}
