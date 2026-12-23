package app.ranobesdl

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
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
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import app.ranobesdl.core.network.UserAgentProvider
import app.ranobesdl.data.preferences.UserSettings
import app.ranobesdl.service.DownloadCoordinator
import app.ranobesdl.ui.theme.RanobesDLTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Displays the Ranobes security check in a WebView so the user can solve it manually (no bypass).
 * Cookies persist directly in WebView's CookieManager, which OkHttp's WebViewCookieJar reads.
 */
class CaptchaActivity : ComponentActivity() {

    private var webView: WebView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var loaded = false
    private var hadError = false
    private var finished = false
    private var clearPolls = 0
    private var jobId: Long = -1L
    private var isLoadingPage by mutableStateOf(true)

    // True only when none of the known challenge markers are present and real content exists
    private val clearCheckJs = """(function(){
        var t = document.title || '';
        var marker = document.querySelector('#vb-challenge-form,[name=vb_challenge],#challenge-form,#cf-challenge-running,#challenge-running,#challenge-stage,.cf-challenge,.cf-turnstile');
        var hasContent = !!(document.querySelector('h1.title, #arrticle, #chapters-data, .r-fullstory-spec') || (document.body && document.body.innerText && document.body.innerText.trim().length > 200));
        return /^https?:$/.test(location.protocol) && !marker && !/Just a moment|Attention Required|Checking your browser/i.test(t) && hasContent;
    })()"""

    private val pollRunnable = object : Runnable {
        override fun run() {
            val w = webView
            if (loaded && !finished && w != null) {
                w.evaluateJavascript(clearCheckJs) { result ->
                    clearPolls = if (result == "true") clearPolls + 1 else 0
                    if (clearPolls >= 2) finishSolved()
                }
            }
            if (!finished) handler.postDelayed(this, 1500)
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val url = intent.getStringExtra(EXTRA_URL)
        if (url.isNullOrBlank()) {
            finish()
            return
        }
        jobId = intent.getLongExtra(EXTRA_JOB_ID, -1L)
        val userAgent = intent.getStringExtra(EXTRA_UA) ?: UserAgentProvider.get(this)
        val container = (application as RanobesApp).container
        val settingsRepo = container.settingsRepository
        val ranobesClient = container.ranobesClient

        // Automatically clear WebView cache and reload when the user toggles Airplane Mode for a new IP
        lifecycleScope.launch {
            ranobesClient.networkGeneration.drop(1).collect {
                if (!finished) {
                    // Give the new mobile connection time to come up.
                    delay(3000L)
                    webView?.let { wv ->
                        // The site may remember the limit in page storage.
                        wv.evaluateJavascript("try{localStorage.clear();sessionStorage.clear()}catch(e){}", null)
                        wv.clearCache(true)
                        wv.loadUrl(url)
                    }
                }
            }
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    finishCancelled()
                }
            }
        )

        setContent {
            val userSettings by settingsRepo.settingsFlow.collectAsState(initial = UserSettings())
            RanobesDLTheme(
                themeMode = userSettings.themeMode,
                dynamicColor = userSettings.dynamicColor,
            ) {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text(text = stringResource(R.string.captcha_title)) },
                            navigationIcon = {
                                IconButton(onClick = { finishCancelled() }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.captcha_close),
                                    )
                                }
                            },
                            actions = {
                                IconButton(
                                    onClick = {
                                        // Full reset; the collector above then reloads the page.
                                        ranobesClient.resetSession()
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = stringResource(R.string.captcha_reload),
                                    )
                                }
                                TextButton(onClick = { finishSolved() }) {
                                    Text(text = stringResource(R.string.captcha_done))
                                }
                            },
                        )
                    },
                ) { padding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding),
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.captcha_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            )
                        }
                        if (isLoadingPage) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        AndroidView(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.loadsImagesAutomatically = true
                                    settings.blockNetworkImage = false
                                    settings.userAgentString = userAgent
                                    CookieManager.getInstance().setAcceptCookie(true)
                                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                    webViewClient = object : WebViewClient() {
                                        override fun onPageStarted(view: WebView?, u: String?, favicon: Bitmap?) {
                                            loaded = false
                                            hadError = false
                                            clearPolls = 0
                                            isLoadingPage = true
                                        }

                                        override fun onPageFinished(view: WebView?, u: String?) {
                                            isLoadingPage = false
                                            if (!hadError) loaded = true
                                        }

                                        override fun onReceivedError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            error: WebResourceError?,
                                        ) {
                                            if (request?.isForMainFrame == true) {
                                                hadError = true
                                                loaded = false
                                                clearPolls = 0
                                                isLoadingPage = false
                                            }
                                        }
                                    }
                                    webView = this
                                    loadUrl(url)
                                }
                            },
                        )
                    }
                }
            }
        }

        handler.postDelayed(pollRunnable, 2500)
    }

    private fun finishSolved() {
        if (finished) return
        finished = true
        CookieManager.getInstance().flush()
        if (jobId > 0L) DownloadCoordinator.completeCaptcha(jobId, solved = true)
        setResult(RESULT_OK)
        finish()
    }

    private fun finishCancelled() {
        if (finished) return
        finished = true
        if (jobId > 0L) DownloadCoordinator.completeCaptcha(jobId, solved = false)
        setResult(RESULT_CANCELED)
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (!finished && jobId > 0L) {
            DownloadCoordinator.completeCaptcha(jobId, solved = false)
        }
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_UA = "ua"
        const val EXTRA_JOB_ID = "job_id"

        fun createIntent(context: Context, url: String, jobId: Long = -1L): Intent =
            Intent(context, CaptchaActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_UA, UserAgentProvider.get(context))
                putExtra(EXTRA_JOB_ID, jobId)
            }
    }
}
