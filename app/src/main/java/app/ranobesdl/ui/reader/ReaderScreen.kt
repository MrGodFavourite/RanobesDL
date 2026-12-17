package app.ranobesdl.ui.reader

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ranobesdl.CaptchaActivity
import app.ranobesdl.R
import app.ranobesdl.core.tts.TtsEngineHelper
import app.ranobesdl.data.preferences.ReaderMode
import app.ranobesdl.ui.components.ErrorStateCard
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    novelId: Long?,
    chapterUrl: String,
    fallbackNovelTitle: String,
    startParagraphIndex: Int,
    startScrollOffset: Int,
    autoStartTts: Boolean = false,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val ttsState by viewModel.ttsState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val focusRequester = remember { FocusRequester() }

    var showOverlays by remember { mutableStateOf(true) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var settingsInitialTab by remember { mutableStateOf(ReaderSettingsTab.TEXT) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var isRotationLocked by remember { mutableStateOf(false) }
    var autoTtsTriggered by remember(chapterUrl) { mutableStateOf(false) }

    val bookmarkAddedMsg = stringResource(R.string.reader_bookmark_added)
    val rotationLockedMsg = stringResource(R.string.reader_rotation_locked)
    val rotationUnlockedMsg = stringResource(R.string.reader_rotation_unlocked)

    val palette = readerPalette(settings.readerTheme, settings.themeMode, MaterialTheme.colorScheme)
    val fontFamily = readerFontFamily(settings.readerFont)

    val captchaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.openChapter(novelId, chapterUrl, fallbackNovelTitle, startParagraphIndex, startScrollOffset)
        }
    }

    // Keep screen awake when enabled
    DisposableEffect(activity, settings.readerKeepScreenOn) {
        if (settings.readerKeepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Screen rotation lock management
    DisposableEffect(activity, isRotationLocked) {
        if (isRotationLocked) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Status bar icon contrast + optional immersive system bars hiding
    DisposableEffect(view, activity, palette.isDark, settings.readerImmersiveMode, showOverlays) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !palette.isDark
            controller.isAppearanceLightNavigationBars = !palette.isDark
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (settings.readerImmersiveMode && !showOverlays) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            val w = activity?.window
            if (w != null) {
                WindowCompat.getInsetsController(w, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    LaunchedEffect(novelId, chapterUrl) {
        viewModel.openChapter(
            novelId = novelId,
            chapterUrl = chapterUrl,
            fallbackNovelTitle = fallbackNovelTitle,
            startParagraphIndex = startParagraphIndex,
            startScrollOffset = startScrollOffset,
        )
    }

    // Auto-start TTS when launched from Browse's "Listen" action
    LaunchedEffect(autoStartTts, state.chapter) {
        if (autoStartTts && !autoTtsTriggered && state.chapter != null) {
            autoTtsTriggered = true
            viewModel.startTtsFromCurrentPosition(context, blockIndex = startParagraphIndex)
        }
    }

    // Keep visual Reader synchronized when TTS advances to a chapter not yet in loadedChapters
    LaunchedEffect(ttsState.chapterUrl) {
        val ttsUrl = ttsState.chapterUrl
        if (ttsState.isActive && ttsUrl.isNotBlank() && state.loadedChapters.isNotEmpty()) {
            val alreadyLoaded = state.loadedChapters.any { it.chapterUrl == ttsUrl }
            if (!alreadyLoaded) {
                viewModel.openChapter(
                    novelId = ttsState.novelId ?: novelId,
                    chapterUrl = ttsUrl,
                    fallbackNovelTitle = ttsState.novelTitle.ifBlank { fallbackNovelTitle },
                    startParagraphIndex = ttsState.currentBlockIndex.coerceAtLeast(0),
                )
            }
        }
    }

    val firstChapterKey = state.loadedChapters.firstOrNull()?.chapterUrl ?: chapterUrl
    val scrollListState = rememberLazyListState(
        initialFirstVisibleItemIndex = (state.initialParagraphIndex + 1).coerceAtLeast(0),
        initialFirstVisibleItemScrollOffset = state.initialScrollOffset.coerceAtLeast(0),
    )

    // Re-position scroll list when opening a fresh root chapter
    LaunchedEffect(firstChapterKey, state.initialParagraphIndex, state.initialScrollOffset) {
        if (state.loadedChapters.size == 1 && !state.isLoading) {
            val targetIdx = (state.initialParagraphIndex + 1)
                .coerceIn(0, state.loadedChapters.first().blocks.size)
            scrollListState.scrollToItem(targetIdx, state.initialScrollOffset.coerceAtLeast(0))
        }
    }

    LaunchedEffect(settings.readerVolumeKeyScroll) {
        if (settings.readerVolumeKeyScroll) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (!settings.readerVolumeKeyScroll || ttsState.isActive) return@onPreviewKeyEvent false
                if (event.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_VOLUME_DOWN -> {
                        scope.launch { scrollListState.animateScrollBy(600f) }
                        true
                    }
                    KeyEvent.KEYCODE_VOLUME_UP -> {
                        scope.launch { scrollListState.animateScrollBy(-600f) }
                        true
                    }
                    else -> false
                }
            },
    ) {
        when {
            state.isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }
            state.error != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when (val err = state.error!!) {
                        is ReaderError.ChallengeRequired -> ErrorStateCard(
                            message = stringResource(R.string.home_error_challenge),
                            primaryActionLabel = stringResource(R.string.home_solve_check),
                            onPrimaryAction = {
                                captchaLauncher.launch(CaptchaActivity.createIntent(context, err.url))
                            },
                        )
                        is ReaderError.NoInternet -> ErrorStateCard(
                            message = stringResource(R.string.home_error_no_internet),
                            primaryActionLabel = stringResource(R.string.home_retry),
                            onPrimaryAction = {
                                viewModel.openChapter(novelId, chapterUrl, fallbackNovelTitle)
                            },
                        )
                        is ReaderError.Generic -> ErrorStateCard(
                            message = err.message,
                            primaryActionLabel = stringResource(R.string.home_retry),
                            onPrimaryAction = {
                                viewModel.openChapter(novelId, chapterUrl, fallbackNovelTitle)
                            },
                        )
                    }
                }
            }
            state.loadedChapters.isNotEmpty() -> {
                val activeChapter = state.chapter!!
                val isTtsActive = ttsState.isActive

                if (settings.readerMode == ReaderMode.SCROLL) {
                    ScrollReaderBody(
                        listState = scrollListState,
                        chapters = state.loadedChapters,
                        isLoadingNextChapter = state.isLoadingNextChapter,
                        nextChapterError = state.nextChapterError,
                        isTtsActive = isTtsActive,
                        activeTtsChapterUrl = ttsState.chapterUrl,
                        activeTtsBlockIndex = ttsState.currentBlockIndex,
                        activeSentenceStart = ttsState.currentSentenceStart,
                        activeSentenceEnd = ttsState.currentSentenceEnd,
                        palette = palette,
                        fontFamily = fontFamily,
                        settings = settings,
                        onToggleOverlays = { showOverlays = !showOverlays },
                        onTapParagraphWhileTtsOn = { chIdx, blockIdx ->
                            viewModel.ttsJumpToChapterBlock(context, chIdx, blockIdx)
                        },
                        onScrollPositionChanged = viewModel::onScrollPositionChanged,
                        onReachEndOfChapters = viewModel::loadNextChapterContinuously,
                        onRetryNextChapter = viewModel::loadNextChapterContinuously,
                    )
                } else {
                    val isTtsOnThisChapter = isTtsActive && ttsState.chapterUrl == activeChapter.chapterUrl
                    PagedReaderBody(
                        chapter = activeChapter,
                        isTtsActive = isTtsOnThisChapter,
                        activeTtsBlockIndex = if (isTtsOnThisChapter) ttsState.currentBlockIndex else -1,
                        activeSentenceStart = if (isTtsOnThisChapter) ttsState.currentSentenceStart else -1,
                        activeSentenceEnd = if (isTtsOnThisChapter) ttsState.currentSentenceEnd else -1,
                        palette = palette,
                        fontFamily = fontFamily,
                        settings = settings,
                        onToggleOverlays = { showOverlays = !showOverlays },
                        onTapParagraphWhileTtsOn = { blockIdx ->
                            viewModel.ttsJumpToChapterBlock(context, state.activeChapterIndex, blockIdx)
                        },
                        onPageParagraphChanged = { idx, pct ->
                            viewModel.onScrollPositionChanged(state.activeChapterIndex, idx, 0, pct)
                        },
                    )
                }

                // Thin footer overlay (always visible when bars are hidden)
                if (!showOverlays) {
                    ReaderFooterOverlay(
                        chapterTitle = activeChapter.title,
                        progressPercent = state.progressPercent,
                        showClock = settings.readerShowClock,
                        showProgress = settings.readerShowProgress,
                        showBattery = settings.readerShowBattery,
                        showChapterName = settings.readerShowChapterName,
                        palette = palette,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }

        // QuickNovel-style Two-Line Top Bar
        AnimatedVisibility(
            visible = showOverlays,
            enter = slideInVertically(animationSpec = tween(180)) { -it } + fadeIn(tween(180)),
            exit = slideOutVertically(animationSpec = tween(180)) { -it } + fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            ReaderTopBar(
                novelTitle = state.chapter?.novelTitle.orEmpty().ifBlank { fallbackNovelTitle },
                chapterTitle = state.chapter?.title.orEmpty(),
                palette = palette,
                onBack = onBack,
            )
        }

        // Bottom Bar + Snackbar
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
        ) {
            SnackbarHost(hostState = snackbarHostState)

            AnimatedVisibility(
                visible = showOverlays && state.chapter != null,
                enter = slideInVertically(animationSpec = tween(180)) { it } + fadeIn(tween(180)),
                exit = slideOutVertically(animationSpec = tween(180)) { it } + fadeOut(tween(180)),
            ) {
                if (ttsState.isActive) {
                    ReaderTtsControlBar(
                        ttsState = ttsState,
                        palette = palette,
                        onPreviousLine = viewModel::ttsPreviousSentence,
                        onPreviousChapter = viewModel::ttsPreviousChapter,
                        onStop = viewModel::ttsStop,
                        onPlayPause = { viewModel.toggleTtsPlayPause(context) },
                        onNextLine = viewModel::ttsNextSentence,
                        onNextChapter = viewModel::ttsNextChapter,
                        onOpenTtsSettings = {
                            settingsInitialTab = ReaderSettingsTab.VOICE
                            showSettingsSheet = true
                        },
                    )
                } else {
                    ReaderBottomActionBar(
                        isRotationLocked = isRotationLocked,
                        palette = palette,
                        onToggleRotationLock = {
                            isRotationLocked = !isRotationLocked
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    if (isRotationLocked) rotationLockedMsg else rotationUnlockedMsg
                                )
                            }
                        },
                        onStartTts = { viewModel.startTtsFromCurrentPosition(context) },
                        onOpenChapters = { showChaptersSheet = true },
                        onOpenSettings = {
                            settingsInitialTab = ReaderSettingsTab.TEXT
                            showSettingsSheet = true
                        },
                    )
                }
            }
        }
    }

    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            ReaderSettingsSheet(
                settings = settings,
                ttsState = ttsState,
                initialTab = settingsInitialTab,
                onThemeChange = viewModel::setTheme,
                onFontChange = viewModel::setFont,
                onFontSizeChange = viewModel::setFontSize,
                onLineSpacingChange = viewModel::setLineSpacing,
                onMarginChange = viewModel::setMarginDp,
                onParagraphSpacingChange = viewModel::setParagraphSpacingDp,
                onBoldTextChange = viewModel::setBoldText,
                onJustifyTextChange = viewModel::setJustifyText,
                onModeChange = viewModel::setMode,
                onKeepScreenOnChange = viewModel::setKeepScreenOn,
                onImmersiveModeChange = viewModel::setImmersiveMode,
                onTextSelectableChange = viewModel::setTextSelectable,
                onVolumeKeyScrollChange = viewModel::setVolumeKeyScroll,
                onShowClockChange = viewModel::setShowClock,
                onShowProgressChange = viewModel::setShowProgress,
                onShowBatteryChange = viewModel::setShowBattery,
                onShowChapterNameChange = viewModel::setShowChapterName,
                onReloadChapter = {
                    showSettingsSheet = false
                    viewModel.reloadCurrentChapter()
                },
                onTtsSpeedChange = viewModel::ttsSetSpeed,
                onTtsPitchChange = viewModel::ttsSetPitch,
                onTtsSelectLanguage = viewModel::ttsSelectLanguage,
                onTtsSelectVoice = viewModel::ttsSelectVoice,
                onTtsSleepModeChange = viewModel::ttsSetSleepMode,
                onTtsAutoContinueChange = viewModel::ttsSetAutoContinue,
                onInstallGoogleTts = {
                    runCatching { context.startActivity(TtsEngineHelper.openGoogleTtsPlayStoreIntent()) }
                },
                onInstallVoiceData = {
                    runCatching { context.startActivity(TtsEngineHelper.installVoiceDataIntent()) }
                },
            )
        }
    }

    if (showChaptersSheet && state.chapter != null) {
        ModalBottomSheet(
            onDismissRequest = { showChaptersSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            val activeChapter = state.chapter!!
            ChaptersAndBookmarksSheet(
                chapters = activeChapter.chaptersList,
                currentChapterUrl = activeChapter.chapterUrl,
                bookmarks = state.bookmarks,
                canBookmark = activeChapter.novelId != null,
                onSelectChapter = { item ->
                    showChaptersSheet = false
                    viewModel.openChapter(novelId, item.chapterUrl, fallbackNovelTitle)
                },
                onAddBookmark = {
                    viewModel.addBookmarkAtCurrentPosition {
                        scope.launch { snackbarHostState.showSnackbar(bookmarkAddedMsg) }
                    }
                },
                onSelectBookmark = { bm ->
                    showChaptersSheet = false
                    viewModel.openChapter(
                        novelId = novelId,
                        chapterUrl = bm.chapterUrl,
                        fallbackNovelTitle = fallbackNovelTitle,
                        startParagraphIndex = bm.paragraphIndex,
                    )
                },
                onDeleteBookmark = viewModel::deleteBookmark,
            )
        }
    }
}
