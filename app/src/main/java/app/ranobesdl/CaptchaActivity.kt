package app.ranobesdl

import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * Shows the site in a WebView so the person can solve the check by hand. The cookies end up in
 * the WebView's CookieManager, which the downloader's HTTP client reads: no copying needed.
 */
class CaptchaActivity : AppCompatActivity() {
    private var web: WebView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var loaded = false
    private var hadError = false
    private var done = false
    private var clearPolls = 0

    // true only when none of the known check markers are on the page
    private val js = """(function(){
        var t = document.title || '';
        var marker = document.querySelector('#vb-challenge-form,[name=vb_challenge],#challenge-form,#cf-challenge-running,#challenge-running,#challenge-stage,.cf-challenge,.cf-turnstile');
        return /^https?:$/.test(location.protocol) && !marker && !/Just a moment|Attention Required|Checking your browser/i.test(t) && !!document.body;
    })()"""

    private val poll = object : Runnable {
        override fun run() {
            val w = web
            if (loaded && !done && w != null) {
                w.evaluateJavascript(js) {
                    // the page must look clear on two checks in a row, so a redirect can't trip it
                    clearPolls = if (it == "true") clearPolls + 1 else 0
                    if (clearPolls >= 2) finishOk()
                }
            }
            if (!done) handler.postDelayed(this, 1500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra("url")
        if (url == null) { finish(); return }
        val ua = intent.getStringExtra("ua")
        val d = resources.displayMetrics.density

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
        }
        val hint = TextView(this).apply {
            text = "Solve the check. This closes by itself, or tap Done once the real page shows."
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btn = Button(this).apply { text = "Done"; setOnClickListener { finishOk() } }
        bar.addView(hint); bar.addView(btn)
        val w = WebView(this)
        web = w
        root.addView(bar)
        root.addView(w, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        if (ua != null) w.settings.userAgentString = ua // must match the downloader's User-Agent
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, u: String?, favicon: Bitmap?) {
                loaded = false; hadError = false; clearPolls = 0
            }
            override fun onPageFinished(view: WebView?, u: String?) {
                if (!hadError) loaded = true
            }
            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) { hadError = true; loaded = false; clearPolls = 0 }
            }
        }
        w.loadUrl(url)
        handler.postDelayed(poll, 2500)
    }

    private fun finishOk() {
        if (done) return
        done = true
        CookieManager.getInstance().flush()
        setResult(RESULT_OK)
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        web?.destroy()
        web = null
        super.onDestroy()
    }
}
