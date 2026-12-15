package app.ranobesdl.core.epub

import app.ranobesdl.core.network.ChapterContent
import app.ranobesdl.core.network.EmbeddedImage
import app.ranobesdl.core.network.NovelInfo
import app.ranobesdl.core.network.RanobesParser
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object EpubBuilder {

    private val IMG_TOKEN = Regex("""<figure class="chapter-img">\{\{IMG:(\d+)\|([^}]*)\}\}</figure>""")
    private val MODIFIED_FMT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC)

    private const val BOOK_CSS = """
body {
  font-family: Georgia, "Times New Roman", serif;
  line-height: 1.65;
  margin: 1em;
}
h1, h2 {
  font-weight: 600;
  line-height: 1.3;
  margin: 1.2em 0 0.8em 0;
}
p {
  margin: 0.65em 0;
  text-align: left;
}
hr {
  border: 0;
  border-top: 1px solid #999;
  margin: 1.5em auto;
  width: 35%;
}
figure.chapter-img {
  margin: 1.2em 0;
  text-align: center;
}
figure.chapter-img img {
  max-width: 100%;
  height: auto;
}
"""

    fun slug(s: String): String =
        s.lowercase()
            .map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }
            .joinToString("")
            .split("-")
            .filter { it.isNotEmpty() }
            .joinToString("-")
            .ifEmpty { "novel" }

    fun mimeTypeForExt(ext: String): String = when (ext.lowercase()) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        else -> "image/jpeg"
    }

    /**
     * Writes a valid EPUB 3.0 archive to [out].
     * [chapterImages] maps absolute image URL -> [EmbeddedImage] to bundle inside `OEBPS/images/`.
     */
    fun write(
        out: OutputStream,
        novel: NovelInfo,
        chapters: List<ChapterContent>,
        cover: Pair<ByteArray, String>?,
        chapterImages: Map<String, EmbeddedImage> = emptyMap(),
        modifiedInstant: Instant = Instant.now(),
    ) {
        require(chapters.isNotEmpty()) { "An EPUB needs at least one chapter" }

        ZipOutputStream(out).use { zip ->
            // 1. Uncompressed mimetype MUST be the first entry in an EPUB archive
            val mime = "application/epub+zip".toByteArray(Charsets.UTF_8)
            zip.putNextEntry(
                ZipEntry("mimetype").apply {
                    method = ZipEntry.STORED
                    size = mime.size.toLong()
                    compressedSize = size
                    crc = CRC32().also { it.update(mime) }.value
                }
            )
            zip.write(mime)
            zip.closeEntry()

            fun addBytes(name: String, data: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }

            fun addText(name: String, text: String) = addBytes(name, text.toByteArray(Charsets.UTF_8))

            // 2. Container & shared stylesheet
            addText(
                "META-INF/container.xml",
                """<?xml version="1.0" encoding="utf-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>"""
            )
            addText("OEBPS/style.css", BOOK_CSS.trimIndent())

            val manifest = StringBuilder()
            val spine = StringBuilder()
            val nav = StringBuilder()
            val writtenImages = LinkedHashMap<String, EmbeddedImage>()

            manifest.append("""    <item id="style" href="style.css" media-type="text/css"/>""").append('\n')

            // 3. Chapters with rich XHTML formatting & resolved inline images
            chapters.forEachIndexed { idx, ch ->
                val n = idx + 1
                val displayTitle = ch.title.ifBlank { "Chapter ${if (ch.number > 0) ch.number else n}" }
                val escapedTitle = RanobesParser.escapeXml(displayTitle)

                val resolvedBody = IMG_TOKEN.replace(ch.bodyXhtml) { match ->
                    val imgIdx = match.groupValues[1].toIntOrNull()
                    val alt = match.groupValues[2].ifBlank { "Illustration" }
                    val url = imgIdx?.let { ch.imageUrls.getOrNull(it) }
                    val embedded = url?.let { chapterImages[it] }
                    if (embedded != null) {
                        writtenImages.putIfAbsent(embedded.filename, embedded)
                        """<figure class="chapter-img"><img src="images/${embedded.filename}" alt="$alt"/></figure>"""
                    } else {
                        ""
                    }
                }

                val xhtml = """<?xml version="1.0" encoding="utf-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="en" lang="en">
<head>
  <meta charset="utf-8"/>
  <title>$escapedTitle</title>
  <link rel="stylesheet" type="text/css" href="style.css"/>
</head>
<body>
  <h2>$escapedTitle</h2>
  $resolvedBody
</body>
</html>"""
                val filename = "ch%05d.xhtml".format(n)
                addText("OEBPS/$filename", xhtml)
                manifest.append("""    <item id="c$n" href="$filename" media-type="application/xhtml+xml"/>""").append('\n')
                spine.append("""    <itemref idref="c$n"/>""").append('\n')
                nav.append("""      <li><a href="$filename">$escapedTitle</a></li>""").append('\n')
            }

            // 4. Inline chapter images
            var imgCounter = 0
            writtenImages.values.forEach { img ->
                imgCounter++
                addBytes("OEBPS/images/${img.filename}", img.bytes)
                manifest.append(
                    """    <item id="img$imgCounter" href="images/${img.filename}" media-type="${img.mimeType}"/>"""
                ).append('\n')
            }

            // 5. Navigation TOC
            addText(
                "OEBPS/nav.xhtml",
                """<?xml version="1.0" encoding="utf-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="en" lang="en">
<head>
  <meta charset="utf-8"/>
  <title>Contents</title>
  <link rel="stylesheet" type="text/css" href="style.css"/>
</head>
<body>
  <nav epub:type="toc">
    <h1>Contents</h1>
    <ol>
$nav    </ol>
  </nav>
</body>
</html>"""
            )

            // 6. Cover image
            var coverMeta = ""
            if (cover != null) {
                val (bytes, ext) = cover
                val cleanExt = ext.lowercase().takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif") } ?: "jpg"
                val mt = mimeTypeForExt(cleanExt)
                addBytes("OEBPS/cover.$cleanExt", bytes)
                manifest.append(
                    """    <item id="cover-img" href="cover.$cleanExt" media-type="$mt" properties="cover-image"/>"""
                ).append('\n')
                coverMeta = """    <meta name="cover" content="cover-img"/>"""
            }

            // 7. OPF package document
            val modified = MODIFIED_FMT.format(modifiedInstant)
            addText(
                "OEBPS/content.opf",
                """<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="uid">ranobes-${slug(novel.title)}</dc:identifier>
    <dc:title>${RanobesParser.escapeXml(novel.title)}</dc:title>
    <dc:creator>${RanobesParser.escapeXml(novel.author)}</dc:creator>
    <dc:language>en</dc:language>
    <meta property="dcterms:modified">$modified</meta>
$coverMeta
  </metadata>
  <manifest>
    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
$manifest  </manifest>
  <spine>
$spine  </spine>
</package>"""
            )
        }
    }
}
