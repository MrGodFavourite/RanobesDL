package app.ranobesdl

import android.webkit.CookieManager
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.io.IOException

/** The site showed its security check; the caller should let the person solve it in a WebView. */
class ChallengeException(val url: String) : Exception("Security check at $url")

/** HTTP 429 / 503 without a check: a WebView can't fix this, waiting can. */
class RateLimitException(val url: String) : Exception("Rate limited at $url")

/** The person closed the security check window without finishing it. */
class CaptchaCancelled : IOException("Security check cancelled")

data class NovelInfo(val title: String, val author: String, val coverUrl: String?, val listUrl: String)

data class ChapterText(val title: String, val paragraphs: List<String>, val number: Int = 0)

/**
 * OkHttp cookies live in the WebView's CookieManager, so once the person solves the check in the
 * WebView, every request here is already authorised. Nothing is copied by hand.
 */
class WebViewCookieJar : CookieJar {
    private val cm get() = CookieManager.getInstance()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        cookies.forEach { cm.setCookie(url.toString(), it.toString()) }
        cm.flush()
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val raw = cm.getCookie(url.toString()) ?: return emptyList()
        return raw.split(";").mapNotNull { Cookie.parse(url, it.trim()) }
    }
}

class RanobesClient(val userAgent: String) {
    private val http = OkHttpClient.Builder()
        .cookieJar(WebViewCookieJar())
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build())
        }
        .build()

    private fun isChallenge(body: String) =
        body.contains("vb-challenge-form") || body.contains("name=\"vb_challenge\"") ||
            body.contains("Just a moment...") || body.contains("cf-challenge")

    /** Blocking; call from a background thread. */
    fun get(url: String): String {
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (isChallenge(body) || r.code == 403) throw ChallengeException(url)
            if (r.code == 429 || r.code == 503) throw RateLimitException(url)
            if (!r.isSuccessful) throw IOException("HTTP ${r.code} for $url")
            return body
        }
    }

    fun bytes(url: String): ByteArray? = try {
        http.newCall(Request.Builder().url(url).build()).execute().use { if (it.isSuccessful) it.body?.bytes() else null }
    } catch (_: Exception) {
        null
    }

    companion object {
        fun parseNovel(url: String, html: String): NovelInfo {
            val doc = Jsoup.parse(html, url)
            val h1 = doc.selectFirst("h1.title")
            val title = h1?.let { h -> h.ownText().trim().ifEmpty { h.text().trim() } }?.takeIf { it.isNotEmpty() }
                ?: throw IOException("Novel title not found (wrong URL or the page changed)")
            val author = doc.select(".r-fullstory-spec li")
                .firstOrNull { it.text().trim().startsWith("Author") }
                ?.select("a")?.joinToString(", ") { it.text() }?.takeIf { it.isNotBlank() } ?: "Unknown"
            val cover = doc.selectFirst("div.poster > a > img")?.absUrl("src")?.takeIf { it.isNotBlank() }
            val listUrl = (doc.selectFirst("a.read-continue[rel=index]")
                ?: doc.selectFirst("a.read-continue[href*=/chapters/]"))
                ?.absUrl("href")?.takeIf { it.isNotBlank() }
                ?: Regex("/novels/(\\d+)").find(url)?.groupValues?.get(1)?.let { id ->
                    url.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}/chapters/$id/" }
                }
                ?: throw IOException("Chapter list link not found")
            return NovelInfo(title, author, cover, listUrl)
        }

        /** (chapter links as listed on the page, pages count) */
        fun parseListPage(html: String, base: String): Pair<List<String>, Int>? {
            val doc = Jsoup.parse(html, base)
            val json = doc.selectFirst("script#chapters-data")?.data()?.trim()?.takeIf { it.isNotBlank() }
                ?: doc.selectFirst("script:containsData(window.__DATA__)")?.data()?.let { d ->
                    val m = Regex("""window\.__DATA__\s*=\s*""").find(d) ?: return null
                    d.substring(m.range.last + 1)
                }
                ?: return null
            return try {
                // JSONTokener reads the first JSON value and ignores any script text after it
                val root = (JSONTokener(json.trimStart()).nextValue() as? JSONObject) ?: return null
                val arr = root.getJSONArray("chapters")
                val baseUrl = base.toHttpUrlOrNull()
                val links = (0 until arr.length()).mapNotNull { i ->
                    val link = arr.getJSONObject(i).optString("link").takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    baseUrl?.resolve(link)?.toString() ?: link.takeIf { it.startsWith("http") }
                }
                links to root.optInt("pages_count", 1).coerceAtLeast(1)
            } catch (_: Exception) {
                null
            }
        }

        private val SKIP = setOf("script", "style", "iframe", "ins", "noscript")

        /** Plain text with line breaks at <br> and block elements; ads and scripts are skipped. */
        private fun collect(node: Node, sb: StringBuilder) {
            when (node) {
                is TextNode -> sb.append(node.text())
                is Element -> {
                    if (node.normalName() in SKIP) return
                    if (node.normalName() == "br") { sb.append('\n'); return }
                    val block = node.isBlock
                    if (block) sb.append('\n')
                    node.childNodes().forEach { collect(it, sb) }
                    if (block) sb.append('\n')
                }
            }
        }

        fun parseChapter(html: String): ChapterText? {
            val doc = Jsoup.parse(html)
            val body = doc.selectFirst("#arrticle") ?: return null
            val h1 = doc.selectFirst("#dle-content article h1") ?: doc.selectFirst("h1")
            val title = h1?.let { h -> h.ownText().trim().ifEmpty { h.text().trim() } }.orEmpty()
            val sb = StringBuilder()
            collect(body, sb)
            val paras = sb.toString().lines().map { it.trim() }.filter { it.isNotEmpty() }
            return if (paras.isEmpty()) null else ChapterText(title, paras)
        }
    }
}
