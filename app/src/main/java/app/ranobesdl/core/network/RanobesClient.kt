package app.ranobesdl.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.webkit.CookieManager
import android.webkit.WebSettings
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Provides a single consistent User-Agent for both OkHttp and WebViews,
 * stripping the "; wv" token so Ranobes treats the WebView as a normal mobile browser.
 */
object UserAgentProvider {
    fun get(context: Context): String {
        val raw = runCatching { WebSettings.getDefaultUserAgent(context) }
            .getOrElse { "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36" }
        return raw.replace("; wv)", ")").replace("; wv;", ";")
    }
}

/**
 * OkHttp cookies live directly in the WebView's CookieManager so once the user logs in or solves
 * a security check in Browse/CaptchaActivity, every OkHttp request shares the same session.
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

class RanobesClient(
    private val context: Context,
    val userAgent: String = UserAgentProvider.get(context),
) {
    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(WebViewCookieJar())
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("User-Agent", userAgent)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .build()
            )
        }
        .build()

    fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Blocking; call from Dispatchers.IO. */
    fun get(url: String): String {
        if (!isOnline()) throw NoInternetException()
        try {
            okHttpClient.newCall(Request.Builder().url(url).build()).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (RanobesParser.isChallenge(body) || r.code == 403) throw ChallengeException(url)
                if (r.code == 429 || r.code == 503) throw RateLimitException(url)
                if (!r.isSuccessful) throw IOException("HTTP ${r.code} for $url")
                return body
            }
        } catch (e: UnknownHostException) {
            throw NoInternetException(e)
        } catch (e: SocketTimeoutException) {
            if (!isOnline()) throw NoInternetException(e)
            throw e
        }
    }

    /** Blocking; downloads binary image data with optional Referer header. */
    fun bytes(url: String, referer: String? = null): Pair<ByteArray, String>? = try {
        val req = Request.Builder().url(url).apply {
            if (!referer.isNullOrBlank()) header("Referer", referer)
        }.build()
        okHttpClient.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val data = r.body?.bytes() ?: return null
            val contentType = r.header("Content-Type").orEmpty().lowercase()
            val ext = when {
                contentType.contains("png") -> "png"
                contentType.contains("webp") -> "webp"
                contentType.contains("gif") -> "gif"
                contentType.contains("jpeg") || contentType.contains("jpg") -> "jpg"
                else -> url.substringBefore('?').substringAfterLast('.').lowercase()
                    .takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif") } ?: "jpg"
            }
            data to ext
        }
    } catch (_: Exception) {
        null
    }

    fun fetchCatalogPage(
        appPage: Int,
        genreSlug: String? = null,
        searchQuery: String? = null,
        sitePagesPerLoad: Int = 2,
    ): CatalogPageResult {
        val base = when {
            !searchQuery.isNullOrBlank() -> {
                val encoded = URLEncoder.encode(searchQuery.trim(), "UTF-8").replace("+", "%20")
                "$MAIN_URL/f/l.title=$encoded/sort=news_read/order=desc/"
            }
            !genreSlug.isNullOrBlank() -> "$MAIN_URL/tags/genre/$genreSlug/"
            else -> "$MAIN_URL/novels/"
        }
        val firstSitePage = (appPage.coerceAtLeast(1) - 1) * sitePagesPerLoad + 1
        val found = LinkedHashMap<String, CatalogNovelCard>()
        var hitEnd = false

        for (sitePage in firstSitePage until firstSitePage + sitePagesPerLoad) {
            val pageUrl = if (sitePage <= 1) base else "${base}page/$sitePage/"
            val html = try {
                get(pageUrl)
            } catch (e: ChallengeException) {
                throw e
            } catch (e: NoInternetException) {
                throw e
            } catch (e: Exception) {
                if (sitePage == firstSitePage) throw e
                hitEnd = true
                break
            }
            val cards = RanobesParser.parseCatalogPage(html, pageUrl)
            val before = found.size
            cards.forEach { found.putIfAbsent(RanobesUrlClassifier.canonicalize(it.url), it) }
            if (cards.isEmpty() || found.size == before) {
                hitEnd = true
                break
            }
        }
        return CatalogPageResult(
            novels = found.values.toList(),
            hasMore = !hitEnd && found.isNotEmpty(),
        )
    }

    /** Fetches and parses a single chapter list page (1 = newest). */
    fun fetchListPage(listUrl: String, page: Int): ListPageResult {
        val base = listUrl.trimEnd('/')
        val pageUrl = if (page <= 1) "$base/" else "$base/page/$page/"
        val html = get(pageUrl)
        return RanobesParser.parseListPage(html, pageUrl)
            ?: throw IOException("Chapter list page $page not readable")
    }

    /** Loads novel metadata and page 1 of the chapter list for fast preview, native novel page, and update checks. */
    fun fetchNovelPreview(novelUrl: String): NovelPreview {
        val html = get(novelUrl)
        val info = RanobesParser.parseNovel(novelUrl, html)
        val listBase = info.listUrl.trimEnd('/') + "/"
        val page1 = try {
            val listHtml = get(listBase)
            RanobesParser.parseListPage(listHtml, listBase)
        } catch (e: ChallengeException) {
            throw e
        } catch (e: NoInternetException) {
            throw e
        } catch (_: Exception) {
            null
        }

        if (page1 != null) {
            val pageLimit = (page1.limit ?: ChapterListLayout.DEFAULT_LIMIT).coerceAtLeast(1)
            val estimatedTotal = page1.totalChaptersHint
                ?: maxOf(
                    info.novelPageTotalChapters,
                    if (page1.pagesCount <= 1) {
                        page1.links.size
                    } else {
                        (page1.pagesCount - 1) * pageLimit + page1.links.size
                    },
                ).coerceAtLeast(page1.links.size)
            return NovelPreview(
                info = info,
                totalChapters = estimatedTotal,
                listPagesCount = page1.pagesCount,
                firstListPage = page1,
            )
        }

        // Fallback for short novels when list page wasn't readable but inline chapters exist
        if (info.inlineChapters.isNotEmpty()) {
            val total = maxOf(info.novelPageTotalChapters, info.inlineChapters.size)
            val syntheticPage = ListPageResult(
                links = info.inlineChapters.asReversed().map { it.url },
                pagesCount = 1,
                totalChaptersHint = total,
                limit = ChapterListLayout.DEFAULT_LIMIT,
                chapters = info.inlineChapters.asReversed(),
            )
            return NovelPreview(
                info = info,
                totalChapters = total,
                listPagesCount = 1,
                firstListPage = syntheticPage,
            )
        }

        throw IOException("Chapter list not readable")
    }

    companion object {
        const val MAIN_URL = "https://ranobes.net"
    }
}
