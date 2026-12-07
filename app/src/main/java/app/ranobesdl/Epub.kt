package app.ranobesdl

import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object Epub {
    // characters that are illegal in XML 1.0
    private val illegal = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\uFFFE\\uFFFF]")

    private fun esc(s: String) =
        illegal.replace(s, "").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun slug(s: String): String =
        s.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("")
            .split("-").filter { it.isNotEmpty() }.joinToString("-").ifEmpty { "novel" }

    fun write(out: OutputStream, novel: NovelInfo, chapters: List<ChapterText>, cover: Pair<ByteArray, String>?) {
        require(chapters.isNotEmpty()) { "An EPUB needs at least one chapter" }
        ZipOutputStream(out).use { zip ->
            val mime = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED; size = mime.size.toLong(); compressedSize = size
                crc = CRC32().also { it.update(mime) }.value
            })
            zip.write(mime); zip.closeEntry()

            fun add(name: String, data: ByteArray) { zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry() }
            fun add(name: String, text: String) = add(name, text.toByteArray())

            add("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")

            val manifest = StringBuilder(); val spine = StringBuilder(); val nav = StringBuilder()
            chapters.forEachIndexed { i, ch ->
                val n = i + 1
                val t = ch.title.ifBlank { "Chapter ${if (ch.number > 0) ch.number else n}" }
                val x = StringBuilder("""<?xml version="1.0" encoding="utf-8"?><!DOCTYPE html><html xmlns="http://www.w3.org/1999/xhtml"><head><title>${esc(t)}</title></head><body><h2>${esc(t)}</h2>""")
                ch.paragraphs.forEach { x.append("<p>${esc(it)}</p>") }
                x.append("</body></html>")
                val f = "ch%05d.xhtml".format(n)
                add("OEBPS/$f", x.toString())
                manifest.append("""<item id="c$n" href="$f" media-type="application/xhtml+xml"/>""")
                spine.append("""<itemref idref="c$n"/>""")
                nav.append("""<li><a href="$f">${esc(t)}</a></li>""")
            }
            add("OEBPS/nav.xhtml", """<?xml version="1.0" encoding="utf-8"?><!DOCTYPE html><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Contents</title></head><body><nav epub:type="toc"><ol>$nav</ol></nav></body></html>""")

            var coverMeta = ""
            if (cover != null) {
                val (bytes, ext) = cover
                val mt = when (ext) { "png" -> "image/png"; "webp" -> "image/webp"; "gif" -> "image/gif"; else -> "image/jpeg" }
                add("OEBPS/cover.$ext", bytes)
                manifest.append("""<item id="cover-img" href="cover.$ext" media-type="$mt" properties="cover-image"/>""")
                coverMeta = """<meta name="cover" content="cover-img"/>"""
            }
            add("OEBPS/content.opf", """<?xml version="1.0" encoding="utf-8"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="uid">ranobes-${slug(novel.title)}</dc:identifier><dc:title>${esc(novel.title)}</dc:title><dc:creator>${esc(novel.author)}</dc:creator><dc:language>en</dc:language><meta property="dcterms:modified">2000-01-01T00:00:00Z</meta>$coverMeta</metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>$manifest</manifest><spine>$spine</spine></package>""")
        }
    }
}
