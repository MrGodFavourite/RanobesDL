package app.ranobesdl.ui.browse

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Color
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import app.ranobesdl.core.network.UserAgentProvider

/**
 * Holds a single live [WebView] backed by a [MutableContextWrapper] so the Browse tab
 * preserves exact scroll position, DOM state, and login session across bottom-nav tab switches
 * and orientation changes without ever leaking an Activity reference.
 */
class BrowseWebViewHolder(appContext: Context) {

    private val appCtx: Context = appContext.applicationContext
    private val contextWrapper = MutableContextWrapper(appCtx)

    val webView: WebView by lazy { createConfiguredWebView() }
    var hasLoadedInitialUrl: Boolean = false

    @Volatile
    private var jsActionHandler: ((url: String, action: String) -> Unit)? = null

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(): WebView {
        return WebView(contextWrapper).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(Color.BLACK)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = WebView.OVER_SCROLL_NEVER

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                loadsImagesAutomatically = true
                blockNetworkImage = false
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = false
                displayZoomControls = false
                setSupportZoom(false)
                setSupportMultipleWindows(false)
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = UserAgentProvider.get(appCtx)
            }

            val wv = this; CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(wv, true)
            }

            addJavascriptInterface(
                object {
                    @JavascriptInterface
                    fun onCardAction(url: String?, action: String?) {
                        val safeUrl = url?.trim().orEmpty()
                        val safeAction = action?.trim().orEmpty()
                        if (safeUrl.startsWith("http")) {
                            jsActionHandler?.invoke(safeUrl, safeAction)
                        }
                    }
                },
                RanobesWebCleaner.BRIDGE_NAME,
            )
        }
    }

    fun attachTo(activityContext: Context, onJsAction: (url: String, action: String) -> Unit) {
        contextWrapper.baseContext = activityContext
        jsActionHandler = onJsAction
        (webView.parent as? ViewGroup)?.removeView(webView)
    }

    fun detach() {
        jsActionHandler = null
        (webView.parent as? ViewGroup)?.removeView(webView)
        contextWrapper.baseContext = appCtx
        CookieManager.getInstance().flush()
    }

    /**
     * Sets the WebView backing color (pure #000000 on OLED to eliminate white flash) and
     * enables WebSettingsCompat algorithmic darkening / force-dark when supported.
     */
    fun applyTheme(isDark: Boolean, isOled: Boolean, backgroundArgb: Int) {
        webView.setBackgroundColor(if (isOled) Color.BLACK else backgroundArgb)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, isDark)
        } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            @Suppress("DEPRECATION")
            WebSettingsCompat.setForceDark(
                webView.settings,
                if (isDark) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF,
            )
        }
    }

    fun destroy() {
        jsActionHandler = null
        (webView.parent as? ViewGroup)?.removeView(webView)
        CookieManager.getInstance().flush()
        webView.stopLoading()
        webView.destroy()
    }
}

/**
 * Lightweight zero-dependency pull-to-refresh wrapper for [WebView] that only triggers
 * when the WebView is scrolled all the way to the top (`scrollY == 0`) and pulled downward
 * past the threshold, preserving smooth native scrolling everywhere else.
 */
class PullToRefreshWebViewContainer(
    context: Context,
    private val webView: WebView,
    private val onPullProgress: (Float) -> Unit,
    private val onRefreshTriggered: () -> Unit,
) : FrameLayout(context) {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val triggerDistancePx = (96f * resources.displayMetrics.density)
    private var startY = 0f
    private var startX = 0f
    private var pulling = false

    init {
        setBackgroundColor(Color.TRANSPARENT)
        (webView.parent as? ViewGroup)?.removeView(webView)
        addView(
            webView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startY = ev.y
                startX = ev.x
                pulling = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.y - startY
                val dx = kotlin.math.abs(ev.x - startX)
                if (!pulling && webView.scrollY == 0 && dy > touchSlop * 2 && dy > dx * 1.5f) {
                    pulling = true
                }
                if (pulling) {
                    if (dy <= 0f || webView.scrollY > 0) {
                        pulling = false
                        onPullProgress(0f)
                    } else {
                        onPullProgress((dy / triggerDistancePx).coerceIn(0f, 1.2f))
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pulling) {
                    val dy = ev.y - startY
                    pulling = false
                    onPullProgress(0f)
                    if (dy >= triggerDistancePx && webView.scrollY == 0) {
                        onRefreshTriggered()
                    }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}

/**
 * Injected CSS + JS for `ranobes.top`:
 * - Leaves Cloudflare/anti-bot challenge pages completely untouched
 * - Hides cookie consent banners, ad slots, popups, and footer clutter while keeping
 *   the site's own top icon bar and novel listing cards intact
 * - Applies pure-black #000000 OLED canvas styling when an OLED theme is active
 * - Hooks READ / BOOKMARK taps on listing cards for optional in-app interception
 */
object RanobesWebCleaner {

    const val BRIDGE_NAME = "RanobesAppBridge"

    private val CHALLENGE_HOSTS = setOf(
        "challenges.cloudflare.com",
        "turnstile.cloudflare.com",
        "static.cloudflareinsights.com",
    )

    fun isChallengeOrAuthUrl(host: String, path: String): Boolean {
        val h = host.lowercase()
        val p = path.lowercase()
        return CHALLENGE_HOSTS.any { h == it || h.endsWith(".$it") } ||
            p.contains("/cdn-cgi/challenge-platform")
    }

    fun buildCleanupScript(
        adBlockEnabled: Boolean,
        isDarkTheme: Boolean,
        isOledTheme: Boolean,
    ): String {
        val adCss = if (adBlockEnabled) {
            """
            ins.adsbygoogle,
            [id*="google_ads"],
            [id*="ad_unit"],
            [id*="ads-"],
            [class*="ad-banner"],
            [class*="ad-container"],
            [class*="adsbox"],
            .adv, .advert, .reklama, .banner-block,
            iframe[src*="doubleclick"],
            iframe[src*="googlesyndication"],
            iframe[src*="adservice"],
            iframe[src*="exoclick"],
            iframe[src*="popads"],
            div[style*="z-index: 2147483647"] {
                display: none !important;
                visibility: hidden !important;
                height: 0 !important;
                max-height: 0 !important;
                overflow: hidden !important;
            }
            """.trimIndent()
        } else {
            ""
        }

        val oledCss = if (isOledTheme) {
            """
            html, body, .wrapper, .main, #dle-content, .page-wrap, header, .header {
                background-color: #000000 !important;
            }
            article.shortstory, .block, .short-cont, .box {
                background-color: #080808 !important;
            }
            """.trimIndent()
        } else {
            ""
        }

        val css = """
            /* Hide cookie banners, consent overlays, and browser-like footer clutter */
            .cookie-notice, #cookie-notice, .cc-window, .cc-banner,
            .fc-consent-root, .qc-cmp2-container, #onetrust-consent-sdk,
            [class*="cookie-banner"], [id*="cookie-banner"],
            [class*="cookie-consent"], [id*="cookie-consent"],
            footer, .footer, #footer, .copyright, .counters, .up-btn-promo {
                display: none !important;
            }
            $adCss
            $oledCss
            html, body {
                overscroll-behavior-y: contain;
                -webkit-tap-highlight-color: transparent;
                color-scheme: ${if (isDarkTheme) "dark" else "light"};
            }
        """.trimIndent()

        val escapedCss = css
            .replace("\\", "\\\\")
            .replace("`", "\\`")
            .replace("$", "\\$")

        return """
            (function() {
                try {
                    var t = document.title || '';
                    if (/Just a moment|Attention Required|Checking your browser/i.test(t) ||
                        document.querySelector('#vb-challenge-form,[name=vb_challenge],#challenge-form,#cf-challenge-running,#challenge-stage,.cf-turnstile')) {
                        return;
                    }
                    var styleId = 'ranobes-dl-clean-css';
                    var style = document.getElementById(styleId);
                    if (!style) {
                        style = document.createElement('style');
                        style.id = styleId;
                        (document.head || document.documentElement).appendChild(style);
                    }
                    style.textContent = `$escapedCss`;

                    // Sync site dark class if the app is in dark/OLED mode and site hasn't set a theme
                    ${if (isDarkTheme) """
                    if (document.body && !document.body.classList.contains('dark') && !localStorage.getItem('theme')) {
                        document.documentElement.classList.add('dark');
                    }
                    """ else ""}

                    // Observe dynamically inserted popups / cookie notices
                    if (!window.__ranobesCleanObserver) {
                        window.__ranobesCleanObserver = new MutationObserver(function() {
                            var junk = document.querySelectorAll('.fc-consent-root, .cc-window, .cookie-notice, ins.adsbygoogle');
                            for (var i = 0; i < junk.length; i++) {
                                junk[i].style.setProperty('display', 'none', 'important');
                            }
                        });
                        if (document.body) {
                            window.__ranobesCleanObserver.observe(document.body, { childList: true, subtree: true });
                        }
                    }

                    // Delegate clicks on listing card READ / BOOKMARK buttons to native bridge
                    if (!window.__ranobesBridgeInstalled && window.$BRIDGE_NAME) {
                        window.__ranobesBridgeInstalled = true;
                        document.addEventListener('click', function(ev) {
                            var target = ev.target;
                            if (!target || !target.closest) return;
                            var link = target.closest('a[href]');
                            if (!link) return;
                            var href = link.href || '';
                            if (!href) return;
                            var text = (link.innerText || link.textContent || '').trim().toUpperCase();
                            if (text.indexOf('BOOKMARK') !== -1) {
                                var card = link.closest('article, .block, .shortstory, .story');
                                var novelLink = card ? card.querySelector('a[href*="/novels/"]') : null;
                                if (novelLink && novelLink.href) {
                                    window.$BRIDGE_NAME.onCardAction(novelLink.href, 'bookmark');
                                }
                            } else if (text.indexOf('READ') !== -1 && href.indexOf('/novels/') !== -1) {
                                window.$BRIDGE_NAME.onCardAction(href, 'read');
                            }
                        }, true);
                    }
                } catch (e) {}
            })();
        """.trimIndent()
    }
}
