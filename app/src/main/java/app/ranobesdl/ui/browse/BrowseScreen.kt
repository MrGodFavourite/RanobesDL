package app.ranobesdl.ui.browse

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ranobesdl.R
import app.ranobesdl.core.network.RanobesPageType
import app.ranobesdl.core.network.RanobesUrlClassifier
import app.ranobesdl.data.preferences.ThemeMode
import app.ranobesdl.ui.components.ErrorStateCard
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Composable
fun BrowseScreen(
    viewModel: BrowseViewModel,
    onOpenNovel: (String) -> Unit,
    onOpenChapter: (chapterUrl: String, autoStartTts: Boolean) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    val isOledTheme = settings.themeMode.isOled
    val isDarkTheme = when (settings.themeMode) {
        ThemeMode.DARK, ThemeMode.RED_OLED, ThemeMode.PURPLE_OLED -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val surfaceBgColor = MaterialTheme.colorScheme.background
    val surfaceBgArgb = surfaceBgColor.toArgb()

    val latestOpenNovelInApp by rememberUpdatedState(settings.openNovelInApp)
    val latestAdBlockEnabled by rememberUpdatedState(settings.adBlockEnabled)
    val latestIsDark by rememberUpdatedState(isDarkTheme)
    val latestIsOled by rememberUpdatedState(isOledTheme)
    val latestOnOpenNovel by rememberUpdatedState(onOpenNovel)
    val latestOnOpenChapter by rememberUpdatedState(onOpenChapter)

    // Hardware/gesture back navigates WebView history before leaving Browse tab
    BackHandler(enabled = state.canGoBack) {
        viewModel.goBack()
    }

    LaunchedEffect(Unit) {
        viewModel.ensureInitialLoad()
    }

    LaunchedEffect(isDarkTheme, isOledTheme, surfaceBgArgb, settings.adBlockEnabled) {
        val holder = viewModel.webViewHolder
        holder.applyTheme(isDark = isDarkTheme, isOled = isOledTheme, backgroundArgb = surfaceBgArgb)
        if (holder.hasLoadedInitialUrl) {
            val script = RanobesWebCleaner.buildCleanupScript(
                adBlockEnabled = settings.adBlockEnabled,
                isDarkTheme = isDarkTheme,
                isOledTheme = isOledTheme,
            )
            holder.webView.evaluateJavascript(script, null)
        }
    }

    DisposableEffect(viewModel) {
        onDispose {
            viewModel.webViewHolder.detach()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(surfaceBgColor)
            .statusBarsPadding(),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val holder = viewModel.webViewHolder
                holder.attachTo(ctx) { url, _ ->
                    if (latestOpenNovelInApp) {
                        holder.webView.post {
                            when (RanobesUrlClassifier.classify(url)) {
                                RanobesPageType.NOVEL, RanobesPageType.CHAPTER_LIST -> latestOnOpenNovel(url)
                                RanobesPageType.CHAPTER -> latestOnOpenChapter(url, false)
                                else -> Unit
                            }
                        }
                    }
                }
                holder.applyTheme(isDark = latestIsDark, isOled = latestIsOled, backgroundArgb = surfaceBgArgb)

                holder.webView.webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        viewModel.onProgressChanged(newProgress)
                    }
                }

                holder.webView.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val uri = request?.url ?: return false
                        val url = uri.toString()
                        if (!url.startsWith("http://") && !url.startsWith("https://")) {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                            return true
                        }

                        val httpUrl = url.toHttpUrlOrNull()
                        val host = httpUrl?.host.orEmpty()
                        val path = httpUrl?.encodedPath.orEmpty()

                        // Always allow Cloudflare / anti-bot challenge pages inside WebView
                        if (RanobesWebCleaner.isChallengeOrAuthUrl(host, path)) {
                            return false
                        }

                        val pageType = RanobesUrlClassifier.classify(url)
                        return when (pageType) {
                            RanobesPageType.EXTERNAL -> {
                                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                true
                            }
                            RanobesPageType.NOVEL, RanobesPageType.CHAPTER_LIST -> {
                                if (latestOpenNovelInApp && request.isForMainFrame) {
                                    latestOnOpenNovel(url)
                                    true
                                } else {
                                    false
                                }
                            }
                            RanobesPageType.CHAPTER -> {
                                if (latestOpenNovelInApp && request.isForMainFrame) {
                                    latestOnOpenChapter(url, false)
                                    true
                                } else {
                                    false
                                }
                            }
                            RanobesPageType.SITE -> false
                        }
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        viewModel.onPageStarted(url)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        viewModel.onPageFinished(url)
                        CookieManager.getInstance().flush()
                        val script = RanobesWebCleaner.buildCleanupScript(
                            adBlockEnabled = latestAdBlockEnabled,
                            isDarkTheme = latestIsDark,
                            isOledTheme = latestIsOled,
                        )
                        view?.evaluateJavascript(script, null)
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        if (request?.isForMainFrame == true) {
                            viewModel.onMainFrameError(error?.description?.toString())
                        }
                    }
                }

                PullToRefreshWebViewContainer(
                    context = ctx,
                    webView = holder.webView,
                    onPullProgress = viewModel::onPullProgress,
                    onRefreshTriggered = viewModel::refresh,
                )
            },
        )

        // Subtle top progress bar while navigating
        AnimatedVisibility(
            visible = state.isLoading && state.progress in 1..99,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(),
        ) {
            LinearProgressIndicator(
                progress = { state.progress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp),
            )
        }

        // Pull-to-refresh floating indicator
        AnimatedVisibility(
            visible = state.isRefreshing || state.pullProgress > 0.15f,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 4.dp,
                shadowElevation = 4.dp,
            ) {
                Box(
                    modifier = Modifier.padding(8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        CircularProgressIndicator(
                            progress = { state.pullProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                }
            }
        }

        // Error overlay if main frame failed to load
        if (state.errorMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(surfaceBgColor)
                    .padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                ErrorStateCard(
                    message = state.errorMessage!!,
                    primaryActionLabel = stringResource(R.string.home_retry),
                    onPrimaryAction = viewModel::retry,
                )
            }
        }

        // Floating "Download / Listen" action when browsing a novel or chapter in-site
        val showNativeFab = state.errorMessage == null && (
            state.pageType == RanobesPageType.NOVEL ||
                state.pageType == RanobesPageType.CHAPTER_LIST ||
                state.pageType == RanobesPageType.CHAPTER
            )
        AnimatedVisibility(
            visible = showNativeFab,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
        ) {
            when (state.pageType) {
                RanobesPageType.CHAPTER -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SmallFloatingActionButton(
                            onClick = { onOpenNovel(state.currentUrl) },
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = stringResource(R.string.browse_download),
                            )
                        }
                        ExtendedFloatingActionButton(
                            onClick = { onOpenChapter(state.currentUrl, true) },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            icon = { Icon(Icons.Rounded.Headphones, contentDescription = null) },
                            text = { Text(stringResource(R.string.browse_listen_tts)) },
                        )
                    }
                }
                else -> {
                    ExtendedFloatingActionButton(
                        onClick = { onOpenNovel(state.currentUrl) },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                        text = { Text(stringResource(R.string.browse_download_listen)) },
                    )
                }
            }
        }
    }
}
