package app.ranobesdl.ui.browse

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ranobesdl.R
import app.ranobesdl.core.adblock.AdBlockEngine
import app.ranobesdl.core.network.RanobesPageType
import app.ranobesdl.core.network.UserAgentProvider
import app.ranobesdl.data.preferences.UserSettings
import app.ranobesdl.ui.components.BookCoverImage
import app.ranobesdl.ui.components.ErrorStateCard
import app.ranobesdl.ui.components.ShimmerBox
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    viewModel: BrowseViewModel,
    adBlockEngine: AdBlockEngine,
    externalUrlToLoad: String?,
    onExternalUrlConsumed: () -> Unit,
    onReadChapterHere: (chapterUrl: String, title: String) -> Unit,
    onNavigateToDownloads: () -> Unit,
    onOpenAdBlockRules: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var showOverflow by remember { mutableStateOf(false) }

    val queuedSnackbar = stringResource(R.string.home_queued_snackbar)
    val viewActionLabel = stringResource(R.string.home_view_downloads)
    val clipboardEmptyText = stringResource(R.string.home_clipboard_empty)

    LaunchedEffect(externalUrlToLoad) {
        if (!externalUrlToLoad.isNullOrBlank()) {
            webViewRef?.loadUrl(externalUrlToLoad)
            onExternalUrlConsumed()
        }
    }

    LaunchedEffect(state.queuedEventId) {
        if (state.queuedEventId != null) {
            viewModel.consumeQueuedEvent()
            val res = snackbarHostState.showSnackbar(
                message = queuedSnackbar,
                actionLabel = viewActionLabel,
                duration = SnackbarDuration.Short,
            )
            if (res == SnackbarResult.ActionPerformed) {
                onNavigateToDownloads()
            }
        }
    }

    // System back button navigates inside WebView history before leaving the tab
    BackHandler(enabled = state.canGoBack) {
        webViewRef?.goBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            CookieManager.getInstance().flush()
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = state.pageTitle.ifBlank { stringResource(R.string.nav_browse) },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = state.currentUrl.removePrefix("https://").removePrefix("http://"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { webViewRef?.goBack() },
                            enabled = state.canGoBack,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.browse_back),
                            )
                        }
                        IconButton(
                            onClick = { webViewRef?.goForward() },
                            enabled = state.canGoForward,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = stringResource(R.string.browse_forward),
                            )
                        }
                        IconButton(onClick = { webViewRef?.reload() }) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.browse_refresh),
                            )
                        }
                        IconButton(onClick = { webViewRef?.loadUrl(UserSettings.DEFAULT_BROWSER_URL) }) {
                            Icon(
                                imageVector = Icons.Rounded.Home,
                                contentDescription = stringResource(R.string.browse_home),
                            )
                        }
                        Box {
                            IconButton(onClick = { showOverflow = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = stringResource(R.string.browse_more),
                                )
                            }
                            DropdownMenu(
                                expanded = showOverflow,
                                onDismissRequest = { showOverflow = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.browse_paste_download)) },
                                    leadingIcon = { Icon(Icons.Rounded.ContentPaste, contentDescription = null) },
                                    onClick = {
                                        showOverflow = false
                                        val clip = clipboard.getText()?.text?.trim()
                                        if (clip.isNullOrBlank()) {
                                            viewModel.openPreviewSheet("")
                                            scope.launch { snackbarHostState.showSnackbar(clipboardEmptyText) }
                                        } else {
                                            viewModel.onSharedUrlReceived(clip)
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (settings.adBlockEnabled) {
                                                stringResource(R.string.browse_adblock_on)
                                            } else {
                                                stringResource(R.string.browse_adblock_off)
                                            }
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.Shield, contentDescription = null) },
                                    onClick = {
                                        showOverflow = false
                                        val next = !settings.adBlockEnabled
                                        viewModel.toggleAdBlock(next)
                                        webViewRef?.reload()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.settings_adblock_edit_rules)) },
                                    onClick = {
                                        showOverflow = false
                                        onOpenAdBlockRules()
                                    },
                                )
                            }
                        }
                    },
                )
                if (state.progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { state.progress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = {
                    viewModel.setRefreshing(true)
                    webViewRef?.reload()
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                RanobesWebView(
                    initialUrl = state.currentUrl,
                    adBlockEngine = adBlockEngine,
                    onWebViewReady = { webViewRef = it },
                    onPageStateChanged = viewModel::onPageStateChanged,
                    onProgressChanged = viewModel::onProgressChanged,
                )
            }

            // Contextual floating actions on novel and chapter pages
            val showFloatingActions =
                state.pageType == RanobesPageType.NOVEL || state.pageType == RanobesPageType.CHAPTER

            AnimatedVisibility(
                visible = showFloatingActions,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (state.pageType == RanobesPageType.CHAPTER) {
                        ExtendedFloatingActionButton(
                            onClick = {
                                onReadChapterHere(state.currentUrl, state.pageTitle)
                            },
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            icon = { Icon(Icons.Rounded.AutoStories, contentDescription = null) },
                            text = { Text(stringResource(R.string.browse_read_here)) },
                        )
                    }
                    ExtendedFloatingActionButton(
                        onClick = { viewModel.openPreviewSheet(state.currentUrl) },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        icon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                        text = { Text(stringResource(R.string.browse_download)) },
                    )
                }
            }

            // Compact paste-link FAB on general site pages so Home's manual URL entry is always one tap away
            AnimatedVisibility(
                visible = !showFloatingActions,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            ) {
                SmallFloatingActionButton(
                    onClick = { viewModel.openPreviewSheet("") },
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = stringResource(R.string.browse_paste_download),
                    )
                }
            }
        }
    }

    if (state.showPreviewSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = viewModel::closePreviewSheet,
            sheetState = sheetState,
        ) {
            DownloadPreviewSheetContent(
                state = state,
                onUrlChanged = viewModel::onPreviewUrlChanged,
                onPaste = {
                    val clip = clipboard.getText()?.text?.trim()
                    if (!clip.isNullOrBlank()) {
                        viewModel.onSharedUrlReceived(clip)
                    }
                },
                onFetch = viewModel::fetchPreview,
                onRangeSliderChanged = viewModel::onRangeSliderChanged,
                onFromTextChanged = viewModel::onFromTextChanged,
                onToTextChanged = viewModel::onToTextChanged,
                onSelectAll = viewModel::selectAllChapters,
                onDownload = viewModel::startDownload,
                onOpenChallengeInBrowser = { challengeUrl ->
                    viewModel.closePreviewSheet()
                    webViewRef?.loadUrl(challengeUrl)
                },
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun RanobesWebView(
    initialUrl: String,
    adBlockEngine: AdBlockEngine,
    onWebViewReady: (WebView) -> Unit,
    onPageStateChanged: (url: String?, title: String?, canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    onProgressChanged: (Int) -> Unit,
) {
    val context = LocalContext.current
    val userAgent = remember { UserAgentProvider.get(context) }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.databaseEnabled = true
                settings.loadsImagesAutomatically = true
                settings.blockNetworkImage = false
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                settings.setSupportMultipleWindows(true)
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                settings.userAgentString = userAgent

                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                cm.setAcceptThirdPartyCookies(this, true)

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        onProgressChanged(newProgress)
                    }

                    override fun onCreateWindow(
                        view: WebView?,
                        isDialog: Boolean,
                        isUserGesture: Boolean,
                        resultMsg: Message?,
                    ): Boolean {
                        // Inspect target URL of pop-up windows and block ad/tracker pop-ups
                        val hitUrl = view?.hitTestResult?.extra
                        if (hitUrl != null && !adBlockEngine.shouldBlockNavigation(hitUrl, isPopup = true)) {
                            view.loadUrl(hitUrl)
                        }
                        return false
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val reqUrl = request?.url?.toString() ?: return null
                        if (adBlockEngine.shouldBlockRequest(reqUrl, isMainFrame = request.isForMainFrame)) {
                            return WebResourceResponse(
                                "text/plain",
                                "utf-8",
                                ByteArrayInputStream(ByteArray(0)),
                            )
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val targetUrl = request?.url?.toString() ?: return false
                        if (adBlockEngine.shouldBlockNavigation(targetUrl, isPopup = false)) {
                            return true
                        }
                        return false
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        onPageStateChanged(url, view?.title, view?.canGoBack() == true, view?.canGoForward() == true)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        CookieManager.getInstance().flush()
                        onPageStateChanged(url, view?.title, view?.canGoBack() == true, view?.canGoForward() == true)
                        val cosmeticJs = adBlockEngine.buildCosmeticCssScript()
                        if (cosmeticJs != null) {
                            view?.evaluateJavascript(cosmeticJs, null)
                        }
                    }
                }

                onWebViewReady(this)
                loadUrl(initialUrl)
            }
        },
    )
}

@Composable
private fun DownloadPreviewSheetContent(
    state: BrowseUiState,
    onUrlChanged: (String) -> Unit,
    onPaste: () -> Unit,
    onFetch: () -> Unit,
    onRangeSliderChanged: (Int, Int) -> Unit,
    onFromTextChanged: (String) -> Unit,
    onToTextChanged: (String) -> Unit,
    onSelectAll: () -> Unit,
    onDownload: () -> Unit,
    onOpenChallengeInBrowser: (String) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = stringResource(R.string.browse_preview_title),
            style = MaterialTheme.typography.headlineSmall,
        )

        OutlinedTextField(
            value = state.previewUrlInput,
            onValueChange = onUrlChanged,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.home_url_label)) },
            placeholder = { Text(stringResource(R.string.home_url_placeholder)) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Search,
            ),
            keyboardActions = KeyboardActions(
                onSearch = {
                    keyboard?.hide()
                    onFetch()
                }
            ),
            trailingIcon = {
                Row {
                    if (state.previewUrlInput.isNotEmpty()) {
                        IconButton(onClick = { onUrlChanged("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.home_clear))
                        }
                    }
                    IconButton(onClick = onPaste) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = stringResource(R.string.home_paste))
                    }
                }
            },
        )

        Button(
            onClick = {
                keyboard?.hide()
                onFetch()
            },
            enabled = state.previewUrlInput.isNotBlank() && !state.isLoadingPreview,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (state.isLoadingPreview) {
                    stringResource(R.string.home_fetching)
                } else {
                    stringResource(R.string.home_fetch_novel)
                }
            )
        }

        if (state.isLoadingPreview) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                ShimmerBox(modifier = Modifier.width(84.dp).height(126.dp), cornerRadius = 12.dp)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ShimmerBox(modifier = Modifier.fillMaxWidth().height(22.dp))
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.6f).height(16.dp))
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.45f).height(24.dp))
                }
            }
        }

        when (val err = state.previewError) {
            is PreviewError.InvalidUrl -> ErrorStateCard(
                message = stringResource(R.string.home_error_invalid_url),
                primaryActionLabel = stringResource(R.string.home_retry),
                onPrimaryAction = onFetch,
            )
            is PreviewError.InvalidRange -> ErrorStateCard(
                message = stringResource(R.string.home_error_invalid_range),
                primaryActionLabel = stringResource(R.string.home_range_all, state.totalChapters.coerceAtLeast(1)),
                onPrimaryAction = onSelectAll,
            )
            is PreviewError.NoInternet -> ErrorStateCard(
                message = stringResource(R.string.home_error_no_internet),
                primaryActionLabel = stringResource(R.string.home_retry),
                onPrimaryAction = onFetch,
            )
            is PreviewError.ChallengeRequired -> ErrorStateCard(
                message = stringResource(R.string.home_error_challenge),
                primaryActionLabel = stringResource(R.string.browse_solve_in_browser),
                onPrimaryAction = { onOpenChallengeInBrowser(err.url) },
            )
            is PreviewError.Generic -> ErrorStateCard(
                message = err.message,
                primaryActionLabel = stringResource(R.string.home_retry),
                onPrimaryAction = onFetch,
            )
            null -> Unit
        }

        val preview = state.preview
        if (preview != null && !state.isLoadingPreview) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    BookCoverImage(
                        title = preview.info.title,
                        coverUrl = preview.info.coverUrl,
                        modifier = Modifier.width(84.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = preview.info.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(
                                R.string.home_author_prefix,
                                preview.info.author.ifBlank { stringResource(R.string.home_author_unknown) },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.home_chapters_count, preview.totalChapters),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            val maxCh = preview.totalChapters.coerceAtLeast(1)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.home_range_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                FilterChip(
                    selected = state.fromInt == 1 && state.toInt == maxCh,
                    onClick = onSelectAll,
                    label = { Text(stringResource(R.string.home_range_all, maxCh)) },
                )
            }

            if (maxCh > 1) {
                RangeSlider(
                    value = state.fromInt.toFloat()..state.toInt.toFloat(),
                    onValueChange = { range ->
                        onRangeSliderChanged(range.start.roundToInt(), range.endInclusive.roundToInt())
                    },
                    valueRange = 1f..maxCh.toFloat(),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = state.fromText,
                    onValueChange = onFromTextChanged,
                    modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.home_range_from)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    value = state.toText,
                    onValueChange = onToTextChanged,
                    modifier = Modifier.weight(1f),
                    label = { Text(stringResource(R.string.home_range_to)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }

            val selectedCount = (state.toInt - state.fromInt + 1).coerceAtLeast(1)
            Text(
                text = stringResource(R.string.home_range_summary, selectedCount, state.fromInt, state.toInt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = onDownload,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.home_download_epub))
            }
        }
    }
}
