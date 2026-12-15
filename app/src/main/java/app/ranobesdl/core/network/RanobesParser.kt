package app.ranobesdl.core.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.io.IOException

/**
 * Pure-JVM HTML/JSON parser for Ranobes pages.
 * Keeps all proven selectors from Ranobes DL and QuickNovel's RanobesProvider.
 */
object RanobesParser {

    // Characters illegal in XML 1.0
    private val ILLEGAL_XML = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\uFFFE\\uFFFF]")

    private val SKIP_TAGS = setOf(
        "script", "style", "iframe", "ins", "noscript", "button", "form", "input", "svg", "nav"
    )

    private val COVER_URL_REGEX = Regex("""url\(\s*['"]?([^'")\s]+)""")

    fun escapeXml(input: String): String =
        ILLEGAL_XML.replace(input, "")
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")

    fun normalizeUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val https = if (trimmed.startsWith("http://", ignoreCase = true)) {
            "https://" + trimmed.substring(7)
        } else {
            trimmed
        }
        return https.toHttpUrlOrNull()?.toString()
    }

    fun isValidRanobesUrl(raw: String): Boolean {
        val normalized = normalizeUrl(raw) ?: return false
        val httpUrl = normalized.toHttpUrlOrNull() ?: return false
        val host = httpUrl.host.lowercase()
        val isRanobesHost = host == "ranobes.top" || host.endsWith(".ranobes.top") ||
            host == "ranobes.net" || host.endsWith(".ranobes.net") ||
            host == "ranobes.com" || host.endsWith(".ranobes.com")
        return isRanobesHost && (
            httpUrl.encodedPath.contains("/novels/") ||
                httpUrl.encodedPath.contains("/chapters/") ||
                RanobesUrlClassifier.classify(normalized) == RanobesPageType.CHAPTER
            )
    }

    fun isChallenge(body: String): Boolean =
        body.contains("vb-challenge-form") ||
            body.contains("name=\"vb_challenge\"") ||
            body.contains("name=vb_challenge") ||
            body.contains("Just a moment...") ||
            body.contains("cf-challenge")

    /**
     * Parses novel cards from `/novels/`, `/tags/genre/<tag>/`, and `/f/l.title=.../` pages.
     * Uses QuickNovel's proven selectors (`article.shortstory` / `div.short-cont`, `h2.title > a`,
     * and both `<figure class="cover"><img>` and legacy `background-image: url(...)` covers).
     */
    fun parseCatalogPage(html: String, baseUrl: String): List<CatalogNovelCard> {
        val doc = Jsoup.parse(html, baseUrl)
        val baseHttp = baseUrl.toHttpUrlOrNull()
        val cards = doc.select("article.shortstory").ifEmpty { doc.select("div.short-cont") }
        return cards.mapNotNull { card ->
            val link = card.selectFirst("h2.title > a") ?: return@mapNotNull null
            val href = link.attr("href").trim()
            val url = resolveAbsoluteUrl(href, baseHttp) ?: return@mapNotNull null
            val title = link.text().trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            CatalogNovelCard(
                url = url,
                title = title,
                coverUrl = extractCardCover(card, baseHttp),
            )
        }
    }

    private fun extractCardCover(card: Element, baseHttp: okhttp3.HttpUrl?): String? {
        val img = card.selectFirst("figure.cover img, a.poster img, img.cover__img")
        val src = img?.let {
            it.attr("src").ifBlank { it.attr("data-src") }.ifBlank { it.attr("data-original") }
        }?.trim()
        if (!src.isNullOrBlank() && !src.startsWith("data:", ignoreCase = true)) {
            return resolveAbsoluteUrl(src, baseHttp)
        }
        val style = (card.selectFirst("figure.cover")
            ?: card.selectFirst("div.cont.showcont > div > a > figure"))?.attr("style")
        val match = COVER_URL_REGEX.find(style ?: return null) ?: return null
        return resolveAbsoluteUrl(match.groupValues[1], baseHttp)
    }

    private fun resolveAbsoluteUrl(raw: String, baseHttp: okhttp3.HttpUrl?): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("//")) {
            val scheme = baseHttp?.scheme ?: "https"
            return "$scheme:$trimmed"
        }
        return baseHttp?.resolve(trimmed)?.toString()
            ?: trimmed.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }

    fun parseNovel(url: String, html: String): NovelInfo {
        val doc = Jsoup.parse(html, url)
        val baseHttp = url.toHttpUrlOrNull()
        val h1 = doc.selectFirst("h1.title")
        val title = h1?.let { h -> h.ownText().trim().ifEmpty { h.text().trim() } }
            ?.takeIf { it.isNotEmpty() }
            ?: throw IOException("Novel title not found (wrong URL or the page changed)")

        val author = doc.select(".r-fullstory-spec li")
            .firstOrNull { it.text().trim().startsWith("Author", ignoreCase = true) }
            ?.select("a")
            ?.joinToString(", ") { it.text().trim() }
            ?.takeIf { it.isNotBlank() }
            ?: doc.select("h1.title > span").lastOrNull()?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: "Unknown"

        val cover = doc.selectFirst("div.poster > a > img")
            ?.absUrl("src")
            ?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("div.poster img")
                ?.absUrl("src")
                ?.takeIf { it.isNotBlank() }

        val listUrl = (doc.selectFirst("a.read-continue[rel=index]")
            ?: doc.selectFirst("a.read-continue[href*=/chapters/]"))
            ?.absUrl("href")
            ?.takeIf { it.isNotBlank() }
            ?: Regex("/novels/(\\d+)").find(url)?.groupValues?.get(1)?.let { id ->
                baseHttp?.let { "${it.scheme}://${it.host}/chapters/$id/" }
            }
            ?: throw IOException("Chapter list link not found")

        val genres = doc.select("#mc-fs-genre a")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        val rating = doc.selectFirst("#rate_b > div > div > div > span.bold")
            ?.text()
            ?.substringBefore("/")
            ?.trim()
            ?.toFloatOrNull()

        val votes = doc.selectFirst("div.rate-stat-num > span.small.grey")
            ?.text()
            ?.filter { it.isDigit() }
            ?.toIntOrNull()
            ?: 0

        val synopsis = doc.selectFirst("div.moreless")?.text()?.trim().orEmpty()

        val status = doc.selectFirst("li[title=Original status in: Chinese, Japanese, English, etc.] > span")
            ?.text()
            ?.trim()
            ?.takeIf { it.isNotBlank() }

        val novelPageTotalChapters = doc.selectFirst("li[title^=Glossary] span")
            ?.text()
            ?.filter { it.isDigit() }
            ?.toIntOrNull()
            ?: 0

        // Short novels list chapters directly on the novel page (newest-first in DOM -> reversed to oldest-first)
        val inlineChapters = doc.select("ul.chapters-scroll-list li")
            .reversed()
            .mapIndexedNotNull { index, li ->
                val href = li.selectFirst("a")?.attr("href")?.trim() ?: return@mapIndexedNotNull null
                val resolved = resolveAbsoluteUrl(href, baseHttp) ?: return@mapIndexedNotNull null
                val chTitle = li.selectFirst("span.title")?.text()?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Chapter ${index + 1}"
                ListPageChapter(url = resolved, title = chTitle)
            }

        return NovelInfo(
            url = url,
            title = title,
            author = author,
            coverUrl = cover,
            listUrl = listUrl,
            rating = rating,
            votes = votes,
            genres = genres,
            synopsis = synopsis,
            status = status,
            novelPageTotalChapters = novelPageTotalChapters,
            inlineChapters = inlineChapters,
        )
    }

    fun parseListPage(html: String, base: String): ListPageResult? {
        val doc = Jsoup.parse(html, base)
        val json = doc.selectFirst("script#chapters-data")?.data()?.trim()?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("script:containsData(window.__DATA__)")?.data()?.let { d ->
                val m = Regex("""window\.__DATA__\s*=\s*""").find(d) ?: return null
                d.substring(m.range.last + 1)
            }
            ?: return null

        return try {
            val root = (JSONTokener(json.trimStart()).nextValue() as? JSONObject) ?: return null
            val arr = root.getJSONArray("chapters")
            val baseUrl = base.toHttpUrlOrNull()
            val chapters = (0 until arr.length()).mapNotNull { i ->
                val item = arr.getJSONObject(i)
                val link = item.optString("link").takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val resolved = baseUrl?.resolve(link)?.toString()
                    ?: link.takeIf { it.startsWith("http") }
                    ?: return@mapNotNull null
                val title = item.optString("title").trim()
                ListPageChapter(url = resolved, title = title)
            }
            val links = chapters.map { it.url }
            val pagesCount = root.optInt("pages_count", 1).coerceAtLeast(1)
            val countAll = root.optInt("count_all", 0).takeIf { it > 0 }
                ?: if (pagesCount == 1) links.size else null
            val limit = root.optInt("limit", 0).takeIf { it > 0 }
            ListPageResult(
                links = links,
                pagesCount = pagesCount,
                totalChaptersHint = countAll,
                limit = limit,
                chapters = chapters,
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Extracts parent novel URL, chapter list URL, and previous/next chapter links from a chapter page.
     */
    fun parseChapterPageLinks(html: String, baseUrl: String): ChapterPageLinks {
        val doc = Jsoup.parse(html, baseUrl)
        val prev = (doc.selectFirst("a#prev")
            ?: doc.selectFirst("a[rel=prev]")
            ?: doc.selectFirst(".chapter-nav a.prev"))
            ?.absUrl("href")
            ?.takeIf { it.startsWith("http") }

        val next = (doc.selectFirst("a#next")
            ?: doc.selectFirst("a[rel=next]")
            ?: doc.selectFirst(".chapter-nav a.next"))
            ?.absUrl("href")
            ?.takeIf { it.startsWith("http") }

        val novel = (doc.selectFirst(".speedbar a[href*=/novels/]")
            ?: doc.selectFirst("a[href*=/novels/].story-link")
            ?: doc.selectFirst("a[href*=/novels/]"))
            ?.absUrl("href")
            ?.takeIf { it.startsWith("http") }

        val list = doc.selectFirst("a[href*=/chapters/]")
            ?.absUrl("href")
            ?.takeIf { it.startsWith("http") && !it.endsWith(".html", ignoreCase = true) }

        return ChapterPageLinks(
            novelUrl = novel,
            listUrl = list,
            prevChapterUrl = prev,
            nextChapterUrl = next,
        )
    }

    /**
     * Parses a Ranobes chapter page, preserving bold (`<strong>`), italics (`<em>`),
     * line breaks (`<br/>`), horizontal rules (`<hr/>`), and inline images (`<img>`),
     * while stripping scripts, ads, and invalid XML characters.
     */
    fun parseChapter(html: String, baseUrl: String = ""): ChapterContent? {
        val doc = Jsoup.parse(html, baseUrl)
        val body = doc.selectFirst("#arrticle") ?: return null
        val h1 = doc.selectFirst("#dle-content article h1") ?: doc.selectFirst("h1")
        val title = h1?.let { h -> h.ownText().trim().ifEmpty { h.text().trim() } }.orEmpty()

        val imageUrls = mutableListOf<String>()
        val blocks = mutableListOf<String>()
        val inlineBuf = StringBuilder()

        fun flushInline() {
            val content = normalizeInline(inlineBuf.toString())
            inlineBuf.clear()
            if (content.isNotEmpty() && stripTags(content).isNotBlank()) {
                blocks += "<p>$content</p>"
            }
        }

        fun resolveImageUrl(el: Element): String? {
            val candidates = listOf(
                el.absUrl("data-src"),
                el.absUrl("data-lazy-src"),
                el.absUrl("src"),
                el.attr("data-src").trim(),
                el.attr("src").trim(),
            )
            return candidates.firstOrNull {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            }
        }

        fun isAdElement(el: Element): Boolean {
            val cls = el.className().lowercase()
            val id = el.id().lowercase()
            return cls.contains("adsbygoogle") || cls.contains("ad-block") ||
                cls.contains("advert") || id.contains("yandex_rtb") || id.contains("ad_")
        }

        fun walk(node: Node, inBold: Boolean, inItalic: Boolean) {
            when (node) {
                is TextNode -> {
                    val raw = node.text()
                    if (raw.isEmpty()) return
                    val escaped = escapeXml(raw)
                    val wrapped = when {
                        inBold && inItalic -> "<strong><em>$escaped</em></strong>"
                        inBold -> "<strong>$escaped</strong>"
                        inItalic -> "<em>$escaped</em>"
                        else -> escaped
                    }
                    inlineBuf.append(wrapped)
                }
                is Element -> {
                    val tag = node.normalName()
                    if (tag in SKIP_TAGS || isAdElement(node)) return

                    when (tag) {
                        "br" -> inlineBuf.append("<br/>")
                        "hr" -> {
                            flushInline()
                            blocks += "<hr/>"
                        }
                        "img" -> {
                            val imgUrl = resolveImageUrl(node)
                            if (imgUrl != null) {
                                flushInline()
                                val idx = imageUrls.indexOf(imgUrl).let { existing ->
                                    if (existing >= 0) existing else {
                                        imageUrls += imgUrl
                                        imageUrls.lastIndex
                                    }
                                }
                                val alt = escapeXml(node.attr("alt").trim().ifEmpty { "Illustration" })
                                blocks += """<figure class="chapter-img">{{IMG:$idx|$alt}}</figure>"""
                            }
                        }
                        "b", "strong" -> {
                            node.childNodes().forEach { walk(it, inBold = true, inItalic = inItalic) }
                        }
                        "i", "em" -> {
                            node.childNodes().forEach { walk(it, inBold = inBold, inItalic = true) }
                        }
                        else -> {
                            val isBlock = node.isBlock
                            if (isBlock) flushInline()
                            node.childNodes().forEach { walk(it, inBold = inBold, inItalic = inItalic) }
                            if (isBlock) flushInline()
                        }
                    }
                }
            }
        }

        body.childNodes().forEach { walk(it, inBold = false, inItalic = false) }
        flushInline()

        if (blocks.isEmpty()) return null
        val hasReadableContent = imageUrls.isNotEmpty() ||
            blocks.any { it != "<hr/>" && stripTags(it).isNotBlank() }
        if (!hasReadableContent) return null

        return ChapterContent(
            title = title,
            bodyXhtml = blocks.joinToString("\n"),
            imageUrls = imageUrls,
        )
    }

    private fun normalizeInline(raw: String): String {
        return raw
            .replace(Regex("</strong>\\s*<strong>"), " ")
            .replace(Regex("</em>\\s*<em>"), " ")
            .replace(Regex("^(?:<br/>|\\s)+"), "")
            .replace(Regex("(?:<br/>|\\s)+$"), "")
            .replace(Regex("[ \\t\\r\\n]+"), " ")
            .trim()
    }

    private fun stripTags(xhtml: String): String =
        xhtml.replace(Regex("<[^>]+>"), "").trim()
}
