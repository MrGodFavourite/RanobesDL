package app.ranobesdl.ui.reader

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ranobesdl.CaptchaActivity
import app.ranobesdl.R
import app.ranobesdl.core.reader.ReaderBlock
import app.ranobesdl.core.tts.TtsEngineHelper
import app.ranobesdl.data.preferences.ReaderFont
import app.ranobesdl.data.preferences.ReaderMode
import app.ranobesdl.data.preferences.ReaderTheme
import app.ranobesdl.data.preferences.ThemeMode
import androidx.compose.material3.ColorScheme
import app.ranobesdl.data.preferences.UserSettings
import app.ranobesdl.service.TtsPlaybackState
import app.ranobesdl.service.TtsSleepMode
import app.ranobesdl.ui.components.ErrorStateCard
import coil.compose.AsyncImage
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private data class ReaderColors(
    val background: Color,
    val text: Color,
    val muted: Color,
    val highlight: Color,
    val paragraphTint: Color,
    val barBg: Color,
)

private fun readerPalette(
    theme: ReaderTheme,
    appThemeMode: ThemeMode,
    colorScheme: ColorScheme,
): ReaderColors {
    val accent = colorScheme.primary
    return when (theme) {
        ReaderTheme.LIGHT -> ReaderColors(
            background = Color(0xFFFAF8F5),
            text = Color(0xFF1A1B22),
            muted = Color(0xFF60626E),
            highlight = accent.copy(alpha = 0.28f),
            paragraphTint = accent.copy(alpha = 0.10f),
            barBg = Color(0xFFF2EFE9),
        )
        ReaderTheme.SEPIA -> ReaderColors(
            background = Color(0xFFF4ECD8),
            text = Color(0xFF3B2E1E),
            muted = Color(0xFF75644E),
            highlight = accent.copy(alpha = 0.28f),
            paragraphTint = accent.copy(alpha = 0.10f),
            barBg = Color(0xFFECE0C4),
        )
        ReaderTheme.DARK -> if (appThemeMode.isOled) {
            ReaderColors(
                background = Color(0xFF000000),
                text = Color(0xFFF5F5F7),
                muted = Color(0xFFA8A8B3),
                highlight = accent.copy(alpha = 0.36f),
                paragraphTint = accent.copy(alpha = 0.14f),
                barBg = Color(0xFF050505),
            )
        } else {
            ReaderColors(
                background = Color(0xFF0A0B0F),
                text = Color(0xFFE8EAF0),
                muted = Color(0xFF9498AA),
                highlight = accent.copy(alpha = 0.34f),
                paragraphTint = accent.copy(alpha = 0.13f),
                barBg = Color(0xFF13151C),
            )
        }
    }
}

private fun readerFontFamily(font: ReaderFont): FontFamily = when (font) {
    ReaderFont.SERIF -> FontFamily.Serif
    ReaderFont.SANS -> FontFamily.SansSerif
    ReaderFont.MONOSPACE -> FontFamily.Monospace
}

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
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
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showOverlays by remember { mutableStateOf(true) }
    var showAppearanceSheet by remember { mutableStateOf(false) }
    var showChapterListSheet by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var showTtsSheet by remember { mutableStateOf(false) }
    var autoTtsTriggered by remember(chapterUrl) { mutableStateOf(false) }

    val bookmarkAddedMsg = stringResource(R.string.reader_bookmark_added)

    val captchaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.openChapter(novelId, chapterUrl, fallbackNovelTitle, startParagraphIndex, startScrollOffset)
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

    // Keep the visual Reader synchronized when TTS auto-advances or skips chapters
    LaunchedEffect(ttsState.chapterUrl) {
        val currentUrl = state.chapter?.chapterUrl
        if (ttsState.isActive &&
            ttsState.chapterUrl.isNotBlank() &&
            currentUrl != null &&
            ttsState.chapterUrl != currentUrl
        ) {
            viewModel.openChapter(
                novelId = ttsState.novelId ?: novelId,
                chapterUrl = ttsState.chapterUrl,
                fallbackNovelTitle = ttsState.novelTitle.ifBlank { fallbackNovelTitle },
                startParagraphIndex = ttsState.currentBlockIndex.coerceAtLeast(0),
            )
        }
    }

    val palette = readerPalette(settings.readerTheme, settings.themeMode, MaterialTheme.colorScheme)
    val fontFamily = readerFontFamily(settings.readerFont)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        when {
            state.isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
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
            state.chapter != null -> {
                val chapter = state.chapter!!
                val isTtsOnThisChapter = ttsState.isActive && ttsState.chapterUrl == chapter.chapterUrl
                val activeTtsBlock = if (isTtsOnThisChapter) ttsState.currentBlockIndex else -1
                val activeSentenceStart = if (isTtsOnThisChapter) ttsState.currentSentenceStart else -1
                val activeSentenceEnd = if (isTtsOnThisChapter) ttsState.currentSentenceEnd else -1

                if (settings.readerMode == ReaderMode.SCROLL) {
                    ScrollReaderBody(
                        chapterTitle = chapter.title,
                        blocks = chapter.blocks,
                        initialIndex = state.initialParagraphIndex,
                        initialOffset = state.initialScrollOffset,
                        activeTtsBlockIndex = activeTtsBlock,
                        activeSentenceStart = activeSentenceStart,
                        activeSentenceEnd = activeSentenceEnd,
                        palette = palette,
                        fontFamily = fontFamily,
                        settings = settings,
                        hasPrev = chapter.prevChapterUrl != null,
                        hasNext = chapter.nextChapterUrl != null,
                        onToggleOverlays = { showOverlays = !showOverlays },
                        onLongPressParagraph = { blockIdx -> viewModel.ttsJumpToBlock(context, blockIdx) },
                        onScrollSettled = viewModel::onScrollPositionChanged,
                        onPrevChapter = viewModel::goToPreviousChapter,
                        onNextChapter = viewModel::goToNextChapter,
                    )
                } else {
                    PagedReaderBody(
                        chapterTitle = chapter.title,
                        blocks = chapter.blocks,
                        activeTtsBlockIndex = activeTtsBlock,
                        activeSentenceStart = activeSentenceStart,
                        activeSentenceEnd = activeSentenceEnd,
                        palette = palette,
                        fontFamily = fontFamily,
                        settings = settings,
                        onToggleOverlays = { showOverlays = !showOverlays },
                        onLongPressParagraph = { blockIdx -> viewModel.ttsJumpToBlock(context, blockIdx) },
                        onPageParagraphChanged = { idx -> viewModel.onScrollPositionChanged(idx, 0) },
                    )
                }
            }
        }

        // Top Overlay Bar
        AnimatedVisibility(
            visible = showOverlays,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Surface(
                color = palette.barBg.copy(alpha = 0.96f),
                contentColor = palette.text,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.browse_back),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.chapter?.title.orEmpty().ifBlank { stringResource(R.string.reader_title) },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!state.chapter?.novelTitle.isNullOrBlank()) {
                            Text(
                                text = state.chapter!!.novelTitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (state.chapter?.novelId != null) {
                        IconButton(
                            onClick = {
                                viewModel.addBookmarkAtCurrentPosition {
                                    scope.launch { snackbarHostState.showSnackbar(bookmarkAddedMsg) }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BookmarkAdd,
                                contentDescription = stringResource(R.string.reader_add_bookmark),
                            )
                        }
                        IconButton(onClick = { showBookmarksSheet = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Bookmarks,
                                contentDescription = stringResource(R.string.reader_bookmarks),
                            )
                        }
                    }
                    if (!state.chapter?.chaptersList.isNullOrEmpty()) {
                        IconButton(onClick = { showChapterListSheet = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                                contentDescription = stringResource(R.string.reader_chapters),
                            )
                        }
                    }
                    IconButton(onClick = { viewModel.toggleTtsPlayPause(context) }) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = stringResource(R.string.tts_title),
                            tint = if (ttsState.isActive) MaterialTheme.colorScheme.primary else palette.text,
                        )
                    }
                    IconButton(onClick = { showAppearanceSheet = true }) {
                        Icon(
                            imageVector = Icons.Rounded.TextFields,
                            contentDescription = stringResource(R.string.reader_appearance),
                        )
                    }
                }
            }
        }

        // Bottom Controls + Active TTS Mini-Bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            SnackbarHost(hostState = snackbarHostState)

            if (ttsState.isActive) {
                TtsMiniBar(
                    ttsState = ttsState,
                    barBg = palette.barBg,
                    contentColor = palette.text,
                    onPrev = viewModel::ttsPreviousSentence,
                    onPlayPause = { viewModel.toggleTtsPlayPause(context) },
                    onNext = viewModel::ttsNextSentence,
                    onOpenSettings = { showTtsSheet = true },
                    onStop = viewModel::ttsStop,
                )
            }

            AnimatedVisibility(
                visible = showOverlays && state.chapter != null,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                val ch = state.chapter!!
                Surface(
                    color = palette.barBg.copy(alpha = 0.96f),
                    contentColor = palette.text,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = viewModel::goToPreviousChapter,
                            enabled = ch.prevChapterUrl != null,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.NavigateBefore, contentDescription = null)
                            Text(stringResource(R.string.reader_prev))
                        }
                        Text(
                            text = stringResource(R.string.reader_chapter_number, ch.chapterNumber),
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.muted,
                        )
                        TextButton(
                            onClick = viewModel::goToNextChapter,
                            enabled = ch.nextChapterUrl != null,
                        ) {
                            Text(stringResource(R.string.reader_next))
                            Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = null)
                        }
                    }
                }
            }
        }
    }

    if (showAppearanceSheet) {
        ModalBottomSheet(onDismissRequest = { showAppearanceSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            ReaderAppearanceSheet(
                settings = settings,
                onThemeChange = viewModel::setTheme,
                onFontChange = viewModel::setFont,
                onFontSizeChange = viewModel::setFontSize,
                onLineSpacingChange = viewModel::setLineSpacing,
                onMarginChange = viewModel::setMarginDp,
                onModeChange = viewModel::setMode,
            )
        }
    }

    if (showChapterListSheet && state.chapter != null) {
        ModalBottomSheet(onDismissRequest = { showChapterListSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            val chapters = state.chapter!!.chaptersList
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
            ) {
                Text(
                    text = stringResource(R.string.reader_chapters),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                LazyColumn(modifier = Modifier.height(380.dp)) {
                    items(chapters, key = { it.chapterUrl }) { item ->
                        val isCurrent = item.chapterUrl == state.chapter!!.chapterUrl
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                    else Color.Transparent
                                )
                                .clickable {
                                    showChapterListSheet = false
                                    viewModel.openChapter(novelId, item.chapterUrl, fallbackNovelTitle)
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = item.title.ifBlank { stringResource(R.string.reader_chapter_number, item.chapterNumber) },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (item.isDownloaded) {
                                Text(
                                    text = stringResource(R.string.detail_badge_downloaded),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showBookmarksSheet) {
        ModalBottomSheet(onDismissRequest = { showBookmarksSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
            ) {
                Text(
                    text = stringResource(R.string.reader_bookmarks),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                if (state.bookmarks.isEmpty()) {
                    Text(
                        text = stringResource(R.string.reader_bookmarks_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                } else {
                    LazyColumn(modifier = Modifier.height(320.dp)) {
                        items(state.bookmarks, key = { it.id }) { bm ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showBookmarksSheet = false
                                        viewModel.openChapter(
                                            novelId = novelId,
                                            chapterUrl = bm.chapterUrl,
                                            fallbackNovelTitle = fallbackNovelTitle,
                                            startParagraphIndex = bm.paragraphIndex,
                                        )
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = bm.chapterTitle.ifBlank {
                                            stringResource(R.string.reader_chapter_number, bm.chapterNumber)
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = bm.excerpt,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { viewModel.deleteBookmark(bm.id) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = stringResource(R.string.library_delete),
                                    )
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    if (showTtsSheet) {
        ModalBottomSheet(onDismissRequest = { showTtsSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            TtsSettingsSheet(
                ttsState = ttsState,
                onSpeedChange = viewModel::ttsSetSpeed,
                onPitchChange = viewModel::ttsSetPitch,
                onSelectLanguage = viewModel::ttsSelectLanguage,
                onSelectVoice = viewModel::ttsSelectVoice,
                onSleepModeChange = viewModel::ttsSetSleepMode,
                onAutoContinueChange = viewModel::ttsSetAutoContinue,
                onInstallGoogleTts = {
                    runCatching { context.startActivity(TtsEngineHelper.openGoogleTtsPlayStoreIntent()) }
                },
                onInstallVoiceData = {
                    runCatching { context.startActivity(TtsEngineHelper.installVoiceDataIntent()) }
                },
            )
        }
    }
}

@OptIn(FlowPreview::class)
@Composable
private fun ScrollReaderBody(
    chapterTitle: String,
    blocks: List<ReaderBlock>,
    initialIndex: Int,
    initialOffset: Int,
    activeTtsBlockIndex: Int,
    activeSentenceStart: Int,
    activeSentenceEnd: Int,
    palette: ReaderColors,
    fontFamily: FontFamily,
    settings: UserSettings,
    hasPrev: Boolean,
    hasNext: Boolean,
    onToggleOverlays: () -> Unit,
    onLongPressParagraph: (Int) -> Unit,
    onScrollSettled: (paragraphIndex: Int, scrollOffset: Int) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
) {
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (initialIndex + 1).coerceIn(0, blocks.size),
        initialFirstVisibleItemScrollOffset = initialOffset.coerceAtLeast(0),
    )

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .debounce(600L)
            .collect { (itemIdx, offset) ->
                val blockIdx = (itemIdx - 1).coerceAtLeast(0)
                onScrollSettled(blockIdx, offset)
            }
    }

    // Smooth auto-scroll to keep the spoken sentence's paragraph comfortably visible
    LaunchedEffect(activeTtsBlockIndex, activeSentenceStart) {
        if (activeTtsBlockIndex < 0) return@LaunchedEffect
        val targetItemIdx = activeTtsBlockIndex + 1
        val visible = listState.layoutInfo.visibleItemsInfo.map { it.index }
        if (visible.isEmpty() || targetItemIdx !in visible || targetItemIdx == visible.lastOrNull()) {
            listState.animateScrollToItem(targetItemIdx)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggleOverlays,
            ),
        contentPadding = PaddingValues(
            start = settings.readerMarginDp.dp,
            end = settings.readerMarginDp.dp,
            top = 92.dp,
            bottom = 148.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "chapter_header") {
            Text(
                text = chapterTitle,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFamily = fontFamily,
                    color = palette.text,
                ),
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }

        items(blocks, key = { it.index }) { block ->
            val isBlockActive = block.index == activeTtsBlockIndex
            ReaderBlockView(
                block = block,
                isHighlighted = isBlockActive,
                highlightStart = if (isBlockActive) activeSentenceStart else -1,
                highlightEnd = if (isBlockActive) activeSentenceEnd else -1,
                palette = palette,
                fontFamily = fontFamily,
                fontSizeSp = settings.readerFontSizeSp,
                lineSpacing = settings.readerLineSpacing,
                onTap = onToggleOverlays,
                onLongPress = { onLongPressParagraph(block.index) },
            )
        }

        item(key = "chapter_footer_nav") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (hasPrev) {
                    OutlinedButton(
                        onClick = onPrevChapter,
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Text(stringResource(R.string.reader_prev))
                    }
                }
                if (hasNext) {
                    Button(
                        onClick = onNextChapter,
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Text(stringResource(R.string.reader_next))
                    }
                }
            }
        }
    }
}

@Composable
private fun PagedReaderBody(
    chapterTitle: String,
    blocks: List<ReaderBlock>,
    activeTtsBlockIndex: Int,
    activeSentenceStart: Int,
    activeSentenceEnd: Int,
    palette: ReaderColors,
    fontFamily: FontFamily,
    settings: UserSettings,
    onToggleOverlays: () -> Unit,
    onLongPressParagraph: (Int) -> Unit,
    onPageParagraphChanged: (Int) -> Unit,
) {
    val charsPerPage = (1150 * (18f / settings.readerFontSizeSp.coerceAtLeast(13))).roundToInt().coerceIn(450, 1600)
    val pages = remember(blocks, charsPerPage) {
        val result = mutableListOf<List<ReaderBlock>>()
        var current = mutableListOf<ReaderBlock>()
        var count = 0
        for (block in blocks) {
            val len = when (block) {
                is ReaderBlock.Paragraph -> block.plainText.length + 60
                is ReaderBlock.SceneBreak -> 80
                is ReaderBlock.Illustration -> 500
            }
            if (current.isNotEmpty() && count + len > charsPerPage) {
                result += current
                current = mutableListOf()
                count = 0
            }
            current += block
            count += len
        }
        if (current.isNotEmpty()) result += current
        if (result.isEmpty()) result.add(emptyList())
        result
    }

    val pagerState = rememberPagerState(pageCount = { pages.size })

    LaunchedEffect(pagerState.currentPage) {
        val firstBlock = pages.getOrNull(pagerState.currentPage)?.firstOrNull()?.index ?: 0
        onPageParagraphChanged(firstBlock)
    }

    LaunchedEffect(activeTtsBlockIndex) {
        if (activeTtsBlockIndex < 0) return@LaunchedEffect
        val targetPage = pages.indexOfFirst { page -> page.any { it.index == activeTtsBlockIndex } }
        if (targetPage >= 0 && targetPage != pagerState.currentPage) {
            pagerState.animateScrollToPage(targetPage)
        }
    }

    HorizontalPager(
        state = pagerState,
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggleOverlays,
            ),
    ) { pageIndex ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = settings.readerMarginDp.dp,
                    end = settings.readerMarginDp.dp,
                    top = 84.dp,
                    bottom = 120.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (pageIndex == 0) {
                Text(
                    text = chapterTitle,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontFamily = fontFamily,
                        color = palette.text,
                    ),
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            pages[pageIndex].forEach { block ->
                val isBlockActive = block.index == activeTtsBlockIndex
                ReaderBlockView(
                    block = block,
                    isHighlighted = isBlockActive,
                    highlightStart = if (isBlockActive) activeSentenceStart else -1,
                    highlightEnd = if (isBlockActive) activeSentenceEnd else -1,
                    palette = palette,
                    fontFamily = fontFamily,
                    fontSizeSp = settings.readerFontSizeSp,
                    lineSpacing = settings.readerLineSpacing,
                    onTap = onToggleOverlays,
                    onLongPress = { onLongPressParagraph(block.index) },
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "${pageIndex + 1} / ${pages.size}",
                style = MaterialTheme.typography.labelSmall,
                color = palette.muted,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReaderBlockView(
    block: ReaderBlock,
    isHighlighted: Boolean,
    highlightStart: Int,
    highlightEnd: Int,
    palette: ReaderColors,
    fontFamily: FontFamily,
    fontSizeSp: Int,
    lineSpacing: Float,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    when (block) {
        is ReaderBlock.Paragraph -> {
            val annotated = remember(block.runs, isHighlighted, highlightStart, highlightEnd, palette.highlight) {
                buildAnnotatedString {
                    var totalLen = 0
                    val rawCombined = StringBuilder()
                    block.runs.forEach { run ->
                        rawCombined.append(run.text)
                        withStyle(
                            SpanStyle(
                                fontWeight = if (run.bold) FontWeight.Bold else FontWeight.Normal,
                                fontStyle = if (run.italic) FontStyle.Italic else FontStyle.Normal,
                            )
                        ) {
                            append(run.text)
                        }
                        totalLen += run.text.length
                    }
                    if (isHighlighted && highlightStart >= 0 && highlightEnd > highlightStart && totalLen > 0) {
                        val rawStr = rawCombined.toString()
                        val leadingSpaces = rawStr.length - rawStr.trimStart().length
                        val spanStart = (highlightStart + leadingSpaces).coerceIn(0, totalLen)
                        val spanEnd = (highlightEnd + leadingSpaces).coerceIn(spanStart, totalLen)
                        if (spanEnd > spanStart) {
                            addStyle(
                                style = SpanStyle(background = palette.highlight),
                                start = spanStart,
                                end = spanEnd,
                            )
                        }
                    }
                }
            }
            Text(
                text = annotated,
                fontFamily = fontFamily,
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp * lineSpacing).sp,
                color = palette.text,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isHighlighted) palette.paragraphTint else Color.Transparent)
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onTap,
                        onLongClick = onLongPress,
                    )
                    .padding(horizontal = if (isHighlighted) 8.dp else 0.dp, vertical = if (isHighlighted) 4.dp else 0.dp),
            )
        }
        is ReaderBlock.SceneBreak -> {
            HorizontalDivider(
                modifier = Modifier
                    .fillMaxWidth(0.35f)
                    .padding(vertical = 12.dp),
                color = palette.muted.copy(alpha = 0.4f),
            )
        }
        is ReaderBlock.Illustration -> {
            AsyncImage(
                model = block.imageUrl,
                contentDescription = block.alt,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp)),
            )
        }
    }
}

@Composable
private fun TtsMiniBar(
    ttsState: TtsPlaybackState,
    barBg: Color,
    contentColor: Color,
    onPrev: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onOpenSettings: () -> Unit,
    onStop: () -> Unit,
) {
    Surface(
        color = barBg,
        contentColor = contentColor,
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrev) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = stringResource(R.string.tts_prev_sentence))
                }
                IconButton(onClick = onPlayPause) {
                    Icon(
                        imageVector = if (ttsState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (ttsState.isPlaying) R.string.tts_pause else R.string.tts_play
                        ),
                    )
                }
                IconButton(onClick = onNext) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = stringResource(R.string.tts_next_sentence))
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(onClick = onOpenSettings) {
                    Text(String.format(Locale.US, "%.1fx", ttsState.speed))
                }
                if (ttsState.sleepMode != TtsSleepMode.OFF) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Timer,
                            contentDescription = stringResource(R.string.tts_sleep_timer),
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.secondary,
                        )
                        val mins = ttsState.sleepRemainingMinutes
                        if (mins != null && mins > 0) {
                            Text(
                                text = "${mins}m",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Rounded.Tune, contentDescription = stringResource(R.string.tts_settings))
                }
                IconButton(onClick = onStop) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.tts_stop))
                }
            }
        }
    }
}

@Composable
private fun ReaderAppearanceSheet(
    settings: UserSettings,
    onThemeChange: (ReaderTheme) -> Unit,
    onFontChange: (ReaderFont) -> Unit,
    onFontSizeChange: (Int) -> Unit,
    onLineSpacingChange: (Float) -> Unit,
    onMarginChange: (Int) -> Unit,
    onModeChange: (ReaderMode) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(text = stringResource(R.string.reader_appearance), style = MaterialTheme.typography.titleLarge)

        val themes = listOf(
            ReaderTheme.LIGHT to stringResource(R.string.reader_theme_light),
            ReaderTheme.SEPIA to stringResource(R.string.reader_theme_sepia),
            ReaderTheme.DARK to stringResource(R.string.reader_theme_dark),
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            themes.forEachIndexed { idx, (theme, label) ->
                SegmentedButton(
                    selected = settings.readerTheme == theme,
                    onClick = { onThemeChange(theme) },
                    shape = SegmentedButtonDefaults.itemShape(idx, themes.size),
                    label = { Text(label) },
                )
            }
        }

        val modes = listOf(
            ReaderMode.SCROLL to stringResource(R.string.reader_mode_scroll),
            ReaderMode.PAGE to stringResource(R.string.reader_mode_page),
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            modes.forEachIndexed { idx, (mode, label) ->
                SegmentedButton(
                    selected = settings.readerMode == mode,
                    onClick = { onModeChange(mode) },
                    shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                    label = { Text(label) },
                )
            }
        }

        val fonts = listOf(
            ReaderFont.SERIF to stringResource(R.string.reader_font_serif),
            ReaderFont.SANS to stringResource(R.string.reader_font_sans),
            ReaderFont.MONOSPACE to stringResource(R.string.reader_font_mono),
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            fonts.forEachIndexed { idx, (font, label) ->
                SegmentedButton(
                    selected = settings.readerFont == font,
                    onClick = { onFontChange(font) },
                    shape = SegmentedButtonDefaults.itemShape(idx, fonts.size),
                    label = { Text(label) },
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.reader_font_size), style = MaterialTheme.typography.titleSmall)
            Text("${settings.readerFontSizeSp} sp", style = MaterialTheme.typography.labelMedium)
        }
        Slider(
            value = settings.readerFontSizeSp.toFloat(),
            onValueChange = { onFontSizeChange(it.roundToInt()) },
            valueRange = 13f..32f,
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.reader_line_spacing), style = MaterialTheme.typography.titleSmall)
            Text(String.format(Locale.US, "%.1fx", settings.readerLineSpacing), style = MaterialTheme.typography.labelMedium)
        }
        Slider(
            value = settings.readerLineSpacing,
            onValueChange = { onLineSpacingChange((it * 10f).roundToInt() / 10f) },
            valueRange = 1.2f..2.2f,
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.reader_margins), style = MaterialTheme.typography.titleSmall)
            Text("${settings.readerMarginDp} dp", style = MaterialTheme.typography.labelMedium)
        }
        Slider(
            value = settings.readerMarginDp.toFloat(),
            onValueChange = { onMarginChange(it.roundToInt()) },
            valueRange = 8f..40f,
        )
    }
}

@Composable
private fun TtsSettingsSheet(
    ttsState: TtsPlaybackState,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onSelectVoice: (app.ranobesdl.service.TtsVoiceOption) -> Unit,
    onSleepModeChange: (TtsSleepMode) -> Unit,
    onAutoContinueChange: (Boolean) -> Unit,
    onInstallGoogleTts: () -> Unit,
    onInstallVoiceData: () -> Unit,
) {
    var selectedLangFilter by remember(ttsState.selectedLanguageTag) {
        mutableStateOf(ttsState.selectedLanguageTag)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(text = stringResource(R.string.tts_settings), style = MaterialTheme.typography.titleLarge)

        if (!ttsState.googleTtsInstalled || ttsState.voiceDataMissing) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (!ttsState.googleTtsInstalled) {
                            stringResource(R.string.tts_google_missing_title)
                        } else {
                            stringResource(R.string.tts_voice_data_missing_title)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = stringResource(R.string.tts_install_guide_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!ttsState.googleTtsInstalled) {
                            Button(onClick = onInstallGoogleTts) {
                                Text(stringResource(R.string.tts_install_google))
                            }
                        }
                        OutlinedButton(onClick = onInstallVoiceData) {
                            Text(stringResource(R.string.tts_install_voice_data))
                        }
                    }
                }
            }
        }

        // Speed (0.5x to 4.0x)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.tts_speed), style = MaterialTheme.typography.titleSmall)
            Text(String.format(Locale.US, "%.1fx", ttsState.speed), style = MaterialTheme.typography.labelMedium)
        }
        Slider(
            value = ttsState.speed,
            onValueChange = { onSpeedChange((it * 10f).roundToInt() / 10f) },
            valueRange = 0.5f..4.0f,
        )

        // Pitch (0.5x to 2.0x)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.tts_pitch), style = MaterialTheme.typography.titleSmall)
            Text(String.format(Locale.US, "%.1fx", ttsState.pitch), style = MaterialTheme.typography.labelMedium)
        }
        Slider(
            value = ttsState.pitch,
            onValueChange = { onPitchChange((it * 10f).roundToInt() / 10f) },
            valueRange = 0.5f..2.0f,
        )

        // Auto-continue to next chapter
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(R.string.tts_auto_continue), style = MaterialTheme.typography.titleSmall)
            Switch(checked = ttsState.autoContinue, onCheckedChange = onAutoContinueChange)
        }

        // Sleep timer
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.tts_sleep_timer), style = MaterialTheme.typography.titleSmall)
            val remaining = ttsState.sleepRemainingMinutes
            if (remaining != null && remaining > 0) {
                Text("${remaining}m left", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(TtsSleepMode.entries) { mode ->
                val label = when (mode) {
                    TtsSleepMode.OFF -> stringResource(R.string.tts_sleep_off)
                    TtsSleepMode.MIN_15 -> "15m"
                    TtsSleepMode.MIN_30 -> "30m"
                    TtsSleepMode.MIN_45 -> "45m"
                    TtsSleepMode.MIN_60 -> "60m"
                    TtsSleepMode.END_OF_CHAPTER -> stringResource(R.string.tts_sleep_chapter_end)
                }
                FilterChip(
                    selected = ttsState.sleepMode == mode,
                    onClick = { onSleepModeChange(mode) },
                    label = { Text(label) },
                )
            }
        }

        // Language filter + Voice picker
        if (ttsState.availableLanguages.isNotEmpty()) {
            Text(stringResource(R.string.tts_voice_language), style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "lang_all") {
                    FilterChip(
                        selected = selectedLangFilter == null,
                        onClick = { selectedLangFilter = null },
                        label = { Text(stringResource(R.string.status_filter_all)) },
                    )
                }
                items(ttsState.availableLanguages, key = { it.first }) { (tag, label) ->
                    FilterChip(
                        selected = selectedLangFilter.equals(tag, ignoreCase = true),
                        onClick = {
                            selectedLangFilter = tag
                            onSelectLanguage(tag)
                        },
                        label = { Text(label) },
                    )
                }
            }
        }

        val filteredVoices = remember(ttsState.availableVoices, selectedLangFilter) {
            if (selectedLangFilter.isNullOrBlank()) {
                ttsState.availableVoices.take(60)
            } else {
                ttsState.availableVoices.filter { it.localeTag.equals(selectedLangFilter, ignoreCase = true) }
            }
        }

        if (filteredVoices.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                filteredVoices.forEach { voice ->
                    val selected = voice.name == ttsState.selectedVoiceName
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectVoice(voice) },
                    ) {
                        Text(
                            text = voice.displayLabel,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
