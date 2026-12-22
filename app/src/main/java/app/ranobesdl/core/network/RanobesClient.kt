package app.ranobesdl.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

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

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var clearing = false

    /**
     * Clears WebView/OkHttp cookies (including IP-bound security check cookies such as
     * cf_clearance) but keeps the site login, so switching network does not sign the user out.
     * Runs on the main thread so overlapping network callbacks cannot interleave.
     */
    fun clearSessionKeepingLogin() {
        mainHandler.post {
            // A clear already in progress has saved the login; reading now could find nothing.
            if (clearing) return@post
            runCatching {
                val manager = cm
                val login = LOGIN_SITES.associateWith { site ->
                    manager.getCookie(site).orEmpty()
                        .split(";")
                        .map { it.trim() }
                        .filter { it.substringBefore('=') in LOGIN_COOKIES }
                }
                clearing = true
                manager.removeAllCookies {
                    login.forEach { (site, cookies) ->
                        val domain = site.removePrefix("https://")
                        cookies.forEach { cookie ->
                            manager.setCookie(
                                site,
                                "$cookie; Domain=$domain; Path=/; Max-Age=$LOGIN_MAX_AGE_SEC; Secure; HttpOnly",
                            )
                        }
                    }
                    manager.flush()
                    clearing = false
                }
            }.onFailure { clearing = false }
        }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (clearing) return
        cookies.forEach { cm.setCookie(url.toString(), it.toString()) }
        cm.flush()
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (clearing) return emptyList()
        val raw = cm.getCookie(url.toString()) ?: return emptyList()
        return raw.split(";").mapNotNull { Cookie.parse(url, it.trim()) }
    }

    private companion object {
        val LOGIN_SITES = listOf("https://ranobes.top", "https://ranobes.net", "https://ranobes.com")

        // DataLife Engine (the site's CMS) "remember me" cookies.
        val LOGIN_COOKIES = setOf("dle_user_id", "dle_password", "dle_hash")
        const val LOGIN_MAX_AGE_SEC = 60L * 60L * 24L * 365L
    }
}

class RanobesClient(
    private val context: Context,
    val userAgent: String = UserAgentProvider.get(context),
) {
    private val cookieJar = WebViewCookieJar()

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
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

    private val _networkGeneration = MutableStateFlow(0L)
    val networkGeneration: StateFlow<Long> = _networkGeneration.asStateFlow()

    private val _isConnected = MutableStateFlow(true)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val initialNetworkRecorded = AtomicBoolean(false)
    private val sawNetworkLoss = AtomicBoolean(false)
    private val lastNetworkHandle = AtomicLong(-1L)

    @Volatile
    private var lastLinkAddresses: Set<String> = emptySet()

    init {
        _isConnected.value = isOnline()
        registerNetworkMonitor()
    }

    private fun registerNetworkMonitor() {
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    _isConnected.value = true
                    val handle = network.networkHandle
                    val prevHandle = lastNetworkHandle.getAndSet(handle)
                    val lostBefore = sawNetworkLoss.getAndSet(false)
                    if (!initialNetworkRecorded.compareAndSet(false, true)) {
                        if (lostBefore || (prevHandle != -1L && prevHandle != handle)) {
                            resetSession(clearCookies = true)
                        }
                    }
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities,
                ) {
                    _isConnected.value =
                        networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                }

                override fun onLinkPropertiesChanged(
                    network: Network,
                    linkProperties: LinkProperties,
                ) {
                    val addresses = linkProperties.linkAddresses
                        .mapNotNull { it.address?.hostAddress }
                        .toSet()
                    if (addresses.isEmpty()) return
                    val previous = lastLinkAddresses
                    lastLinkAddresses = addresses
                    if (previous.isNotEmpty() && previous != addresses) {
                        resetSession(clearCookies = true)
                    }
                }

                override fun onLost(network: Network) {
                    sawNetworkLoss.set(true)
                    _isConnected.value = isOnline()
                    evictConnections()
                }
            })
        }
    }

    /** Drops all pooled TCP/TLS sockets so the next request connects over the active IP/network. */
    fun evictConnections() {
        runCatching { okHttpClient.connectionPool.evictAll() }
    }

    /**
     * Resets pooled connections and clears IP-bound cookies, keeping the login (e.g. after toggling Airplane Mode
     * to get a new SIM IP), then bumps [networkGeneration] so active screens and downloads retry.
     */
    fun resetSession(clearCookies: Boolean = true) {
        evictConnections()
        if (clearCookies) {
            cookieJar.clearSessionKeepingLogin()
        }
        _networkGeneration.value = _networkGeneration.value + 1L
    }

    /**
     * Suspends until the device switches to a new network/IP (generation > [sinceGeneration])
     * and has internet connectivity, or returns false if [timeoutMs] elapses first.
     */
    suspend fun awaitNewNetwork(sinceGeneration: Long, timeoutMs: Long): Boolean {
        val changed = withTimeoutOrNull(timeoutMs) {
            networkGeneration.first { it > sinceGeneration }
            if (!isOnline()) {
                isConnected.first { it && isOnline() }
            }
            true
        } ?: false
        if (changed) {
            delay(1500L)
        }
        return changed && isOnline()
    }

    /**
     * Suspends until the device regains internet connectivity (e.g. after toggling Airplane Mode),
     * or returns false if [timeoutMs] elapses while still offline.
     */
    suspend fun awaitOnline(timeoutMs: Long): Boolean {
        if (isOnline()) return true
        val reconnected = withTimeoutOrNull(timeoutMs) {
            isConnected.first { it && isOnline() }
            true
        } ?: false
        if (reconnected) {
            delay(1500L)
        }
        return reconnected && isOnline()
    }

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
        val genBefore = _networkGeneration.value
        try {
            return executeGetOnce(url)
        } catch (e: IOException) {
            if (e is NoInternetException) throw e
            if (!isOnline()) throw NoInternetException(e)
            if (_networkGeneration.value != genBefore) {
                evictConnections()
                return executeGetOnce(url)
            }
            throw e
        }
    }

    private fun executeGetOnce(url: String): String {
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
