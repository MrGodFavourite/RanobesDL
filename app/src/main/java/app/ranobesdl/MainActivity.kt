package app.ranobesdl

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebSettings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class MainActivity : AppCompatActivity() {
    private lateinit var urlBox: EditText
    private lateinit var fromBox: EditText
    private lateinit var toBox: EditText
    private lateinit var startBtn: Button
    private lateinit var cancelBtn: Button
    private lateinit var bar: ProgressBar
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private var job: Job? = null
    private var pending: CompletableDeferred<Unit>? = null

    private val captcha = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        // Back / close without solving = stop, instead of reopening the check again and again
        if (result.resultCode == Activity.RESULT_OK) pending?.complete(Unit)
        else pending?.completeExceptionally(CaptchaCancelled())
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(24), dp(16), dp(16)) }
        urlBox = EditText(this).apply {
            hint = "Novel URL (https://ranobes.net/novels/...)"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        fromBox = EditText(this).apply { hint = "From (1)"; inputType = InputType.TYPE_CLASS_NUMBER }
        toBox = EditText(this).apply { hint = "To (all)"; inputType = InputType.TYPE_CLASS_NUMBER }
        val range = LinearLayout(this).apply {
            addView(fromBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(toBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        startBtn = Button(this).apply { text = "Download EPUB"; setOnClickListener { start() } }
        cancelBtn = Button(this).apply { text = "Cancel"; visibility = View.GONE; setOnClickListener { job?.cancel() } }
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        logView = TextView(this).apply { setTextIsSelectable(true) }
        logScroll = ScrollView(this).apply { addView(logView) }
        col.addView(urlBox); col.addView(range); col.addView(startBtn); col.addView(cancelBtn); col.addView(bar)
        col.addView(logScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(col)
    }

    // safe to call from any thread
    private fun log(msg: String) = runOnUiThread {
        logView.append(msg + "\n")
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun start() {
        val typed = urlBox.text.toString().trim().let {
            if (it.startsWith("http://", ignoreCase = true)) "https://" + it.substring(7) else it
        }
        val novelUrl = typed.toHttpUrlOrNull()?.toString()
        if (novelUrl == null) { log("That is not a valid URL. Paste the full novel link."); return }
        val from = fromBox.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 1
        val to = toBox.text.toString().toIntOrNull()
        val ua = WebSettings.getDefaultUserAgent(this)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        startBtn.isEnabled = false; cancelBtn.visibility = View.VISIBLE
        job = lifecycleScope.launch {
            try {
                val dl = Downloader(
                    ctx = applicationContext, userAgent = ua, delayMs = 1500,
                    solveCaptcha = { u ->
                        val d = CompletableDeferred<Unit>()
                        withContext(Dispatchers.Main) {
                            pending = d
                            captcha.launch(Intent(this@MainActivity, CaptchaActivity::class.java)
                                .putExtra("url", u).putExtra("ua", ua))
                        }
                        try {
                            d.await()
                        } finally {
                            withContext(Dispatchers.Main) {
                                if (pending === d) pending = null
                            }
                        }
                    },
                    log = ::log,
                    progress = { done, total -> runOnUiThread { bar.max = total; bar.progress = done } },
                )
                val saved = dl.run(novelUrl, from, to) // runs on a background thread
                log("Done. Saved to Downloads/$saved")
            } catch (e: kotlinx.coroutines.CancellationException) {
                log("Cancelled. Downloaded chapters are kept; run again to resume.")
            } catch (e: Exception) {
                log("Error: ${e.message}")
            } finally {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                startBtn.isEnabled = true; cancelBtn.visibility = View.GONE
            }
        }
    }
}
