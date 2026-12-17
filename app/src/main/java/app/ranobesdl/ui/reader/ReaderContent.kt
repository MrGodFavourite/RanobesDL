package app.ranobesdl.ui.reader

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ranobesdl.R
import app.ranobesdl.core.reader.ReaderBlock
import app.ranobesdl.data.preferences.UserSettings
import app.ranobesdl.data.repository.LoadedChapter
import coil.compose.AsyncImage
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.roundToInt

private const val AUTO_SCROLL_PAUSE_AFTER_MANUAL_MS = 4_000L

sealed interface ReaderListItem {
    val key: String
    val chapterIndex: Int
    val chapterUrl: String

    data class ChapterHeading(
        override val chapterIndex: Int,
        override val chapterUrl: String,
        val title: String,
        val isFirstChapter: Boolean,
    ) : ReaderListItem {
        override val key: String = "heading_${chapterUrl}"
    }

    data class BlockItem(
        override val chapterIndex: Int,
        override val chapterUrl: String,
        val block: ReaderBlock,
    ) : ReaderListItem {
        override val key: String = "block_${chapterUrl}_${block.index}"
    }
}

/**
 * Continuous vertical scroll reader (QuickNovel-style):
 * - Chapters flow seamlessly into each other with auto-loading at chapter end
 * - Proper top status-bar inset so chapter headings never overlap the status bar
 * - Bottom margin reserved for the thin clock/progress footer
 * - Standard Android text selection (long-press) without breaking center tap
 * - In-text rounded spoken-line highlight that pauses auto-scroll after manual scrolling
 */
@OptIn(FlowPreview::class)
@Composable
fun ScrollReaderBody(
    listState: LazyListState,
    chapters: List<LoadedChapter>,
    isLoadingNextChapter: Boolean,
    nextChapterError: String?,
    isTtsActive: Boolean,
    activeTtsChapterUrl: String,
    activeTtsBlockIndex: Int,
    activeSentenceStart: Int,
    activeSentenceEnd: Int,
    palette: ReaderColors,
    fontFamily: FontFamily,
    settings: UserSettings,
    onToggleOverlays: () -> Unit,
    onTapParagraphWhileTtsOn: (chapterIndex: Int, blockIndex: Int) -> Unit,
    onScrollPositionChanged: (chapterIndex: Int, paragraphIndex: Int, scrollOffset: Int, progressPercent: Int) -> Unit,
    onReachEndOfChapters: () -> Unit,
    onRetryNextChapter: () -> Unit,
) {
    val flatItems = remember(chapters) {
        buildList {
            chapters.forEachIndexed { chIdx, chapter ->
                add(
                    ReaderListItem.ChapterHeading(
                        chapterIndex = chIdx,
                        chapterUrl = chapter.chapterUrl,
                        title = chapter.title,
                        isFirstChapter = chIdx == 0,
                    )
                )
                chapter.blocks.forEach { block ->
                    add(
                        ReaderListItem.BlockItem(
                            chapterIndex = chIdx,
                            chapterUrl = chapter.chapterUrl,
                            block = block,
                        )
                    )
                }
            }
        }
    }

    // Track manual user drag so TTS auto-scroll does not fight the user
    var lastManualScrollMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(listState.interactionSource) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start || interaction is DragInteraction.Stop) {
                lastManualScrollMs = System.currentTimeMillis()
            }
        }
    }

    // Observe scroll position, active chapter, and chapter progress %
    LaunchedEffect(listState, flatItems, chapters) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
            .debounce(250L)
            .collect { (firstIdx, offset) ->
                val item = flatItems.getOrNull(firstIdx) ?: return@collect
                val chIdx = item.chapterIndex
                val chapter = chapters.getOrNull(chIdx) ?: return@collect
                val blockIdx = when (item) {
                    is ReaderListItem.BlockItem -> item.block.index
                    is ReaderListItem.ChapterHeading -> 0
                }
                val totalBlocks = chapter.blocks.size.coerceAtLeast(1)
                val progress = if (totalBlocks <= 1) {
                    100
                } else {
                    (((blockIdx + 1).toFloat() / totalBlocks.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
                }
                onScrollPositionChanged(chIdx, blockIdx, offset, progress)
            }
    }

    // Auto-load next chapter when approaching the end of the last loaded chapter
    val nearEnd by remember(flatItems.size) {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            flatItems.isNotEmpty() && lastVisible >= (flatItems.lastIndex - 4).coerceAtLeast(0)
        }
    }
    LaunchedEffect(nearEnd, chapters.size) {
        if (nearEnd) {
            onReachEndOfChapters()
        }
    }

    // Smooth TTS auto-scroll (respects recent manual scroll)
    LaunchedEffect(activeTtsChapterUrl, activeTtsBlockIndex, activeSentenceStart) {
        if (!isTtsActive || activeTtsBlockIndex < 0 || activeTtsChapterUrl.isBlank()) return@LaunchedEffect
        val now = System.currentTimeMillis()
        if (now - lastManualScrollMs < AUTO_SCROLL_PAUSE_AFTER_MANUAL_MS) return@LaunchedEffect

        val targetIndex = flatItems.indexOfFirst {
            it is ReaderListItem.BlockItem &&
                it.chapterUrl == activeTtsChapterUrl &&
                it.block.index == activeTtsBlockIndex
        }
        if (targetIndex < 0) return@LaunchedEffect

        val visible = listState.layoutInfo.visibleItemsInfo
        val isComfortablyVisible = visible.any { info ->
            info.index == targetIndex &&
                info.offset >= 0 &&
                info.offset < (listState.layoutInfo.viewportEndOffset * 0.72f)
        }
        if (!isComfortablyVisible) {
            listState.animateScrollToItem(index = targetIndex, scrollOffset = -120)
        }
    }

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val hasNextChapter = chapters.lastOrNull()?.nextChapterUrl != null

    val contentList: @Composable () -> Unit = {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(onToggleOverlays) {
                    detectTapGestures(onTap = { onToggleOverlays() })
                },
            contentPadding = PaddingValues(
                start = settings.readerMarginDp.dp,
                end = settings.readerMarginDp.dp,
                top = statusTop + 20.dp,
                bottom = navBottom + 44.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(settings.readerParagraphSpacingDp.dp),
        ) {
            items(
                items = flatItems,
                key = { it.key },
                contentType = { item ->
                    when (item) {
                        is ReaderListItem.ChapterHeading -> 0
                        is ReaderListItem.BlockItem -> when (item.block) {
                            is ReaderBlock.Paragraph -> 1
                            is ReaderBlock.SceneBreak -> 2
                            is ReaderBlock.Illustration -> 3
                        }
                    }
                },
            ) { item ->
                when (item) {
                    is ReaderListItem.ChapterHeading -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    top = if (item.isFirstChapter) 0.dp else 32.dp,
                                    bottom = 8.dp,
                                ),
                        ) {
                            if (!item.isFirstChapter) {
                                HorizontalDivider(
                                    color = palette.muted.copy(alpha = 0.25f),
                                    modifier = Modifier.padding(bottom = 24.dp),
                                )
                            }
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = fontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.text,
                                ),
                            )
                        }
                    }

                    is ReaderListItem.BlockItem -> {
                        val isBlockActive = isTtsActive &&
                            item.chapterUrl == activeTtsChapterUrl &&
                            item.block.index == activeTtsBlockIndex

                        ReaderBlockView(
                            block = item.block,
                            isHighlighted = isBlockActive,
                            highlightStart = if (isBlockActive) activeSentenceStart else -1,
                            highlightEnd = if (isBlockActive) activeSentenceEnd else -1,
                            palette = palette,
                            fontFamily = fontFamily,
                            fontSizeSp = settings.readerFontSizeSp,
                            lineSpacing = settings.readerLineSpacing,
                            boldText = settings.readerBoldText,
                            justifyText = settings.readerJustifyText,
                            onTap = {
                                if (isTtsActive && item.block is ReaderBlock.Paragraph) {
                                    onTapParagraphWhileTtsOn(item.chapterIndex, item.block.index)
                                } else {
                                    onToggleOverlays()
                                }
                            },
                        )
                    }
                }
            }

            item(key = "continuous_chapter_tail") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        isLoadingNextChapter -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.dp,
                                    color = palette.muted,
                                )
                                Text(
                                    text = stringResource(R.string.reader_loading_next_chapter),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.muted,
                                )
                            }
                        }
                        nextChapterError != null -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = nextChapterError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.muted,
                                    textAlign = TextAlign.Center,
                                )
                                OutlinedButton(onClick = onRetryNextChapter) {
                                    Text(stringResource(R.string.home_retry))
                                }
                            }
                        }
                        hasNextChapter -> {
                            OutlinedButton(onClick = onReachEndOfChapters) {
                                Text(stringResource(R.string.reader_load_next_chapter))
                            }
                        }
                        else -> {
                            Text(
                                text = stringResource(R.string.reader_end_of_novel),
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.muted.copy(alpha = 0.7f),
                            )
                        }
                    }
                }
            }
        }
    }

    if (settings.readerTextSelectable) {
        SelectionContainer(modifier = Modifier.fillMaxSize()) {
            contentList()
        }
    } else {
        contentList()
    }
}

@Composable
fun PagedReaderBody(
    chapter: LoadedChapter,
    isTtsActive: Boolean,
    activeTtsBlockIndex: Int,
    activeSentenceStart: Int,
    activeSentenceEnd: Int,
    palette: ReaderColors,
    fontFamily: FontFamily,
    settings: UserSettings,
    onToggleOverlays: () -> Unit,
    onTapParagraphWhileTtsOn: (Int) -> Unit,
    onPageParagraphChanged: (paragraphIndex: Int, progressPercent: Int) -> Unit,
) {
    val charsPerPage = (1150 * (18f / settings.readerFontSizeSp.coerceAtLeast(13))).roundToInt().coerceIn(450, 1600)
    val pages = remember(chapter.blocks, charsPerPage) {
        val result = mutableListOf<List<ReaderBlock>>()
        var current = mutableListOf<ReaderBlock>()
        var count = 0
        for (block in chapter.blocks) {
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

    LaunchedEffect(pagerState.currentPage, pages) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { pageIdx ->
                val firstBlock = pages.getOrNull(pageIdx)?.firstOrNull()?.index ?: 0
                val progress = (((pageIdx + 1).toFloat() / pages.size.coerceAtLeast(1)) * 100f)
                    .roundToInt()
                    .coerceIn(0, 100)
                onPageParagraphChanged(firstBlock, progress)
            }
    }

    LaunchedEffect(activeTtsBlockIndex) {
        if (!isTtsActive || activeTtsBlockIndex < 0) return@LaunchedEffect
        val targetPage = pages.indexOfFirst { page -> page.any { it.index == activeTtsBlockIndex } }
        if (targetPage >= 0 && targetPage != pagerState.currentPage) {
            pagerState.animateScrollToPage(targetPage)
        }
    }

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val pagerContent: @Composable () -> Unit = {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(onToggleOverlays) {
                    detectTapGestures(onTap = { onToggleOverlays() })
                },
        ) { pageIndex ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = settings.readerMarginDp.dp,
                        end = settings.readerMarginDp.dp,
                        top = statusTop + 20.dp,
                        bottom = navBottom + 44.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(settings.readerParagraphSpacingDp.dp),
            ) {
                if (pageIndex == 0) {
                    Text(
                        text = chapter.title,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = fontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.text,
                        ),
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                pages[pageIndex].forEach { block ->
                    val isBlockActive = isTtsActive && block.index == activeTtsBlockIndex
                    ReaderBlockView(
                        block = block,
                        isHighlighted = isBlockActive,
                        highlightStart = if (isBlockActive) activeSentenceStart else -1,
                        highlightEnd = if (isBlockActive) activeSentenceEnd else -1,
                        palette = palette,
                        fontFamily = fontFamily,
                        fontSizeSp = settings.readerFontSizeSp,
                        lineSpacing = settings.readerLineSpacing,
                        boldText = settings.readerBoldText,
                        justifyText = settings.readerJustifyText,
                        onTap = {
                            if (isTtsActive && block is ReaderBlock.Paragraph) {
                                onTapParagraphWhileTtsOn(block.index)
                            } else {
                                onToggleOverlays()
                            }
                        },
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }

    if (settings.readerTextSelectable) {
        SelectionContainer(modifier = Modifier.fillMaxSize()) {
            pagerContent()
        }
    } else {
        pagerContent()
    }
}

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
    boldText: Boolean,
    justifyText: Boolean,
    onTap: () -> Unit,
) {
    when (block) {
        is ReaderBlock.Paragraph -> {
            val baseWeight = if (boldText) FontWeight.SemiBold else FontWeight.Normal
            val rawCombined = remember(block.runs) {
                buildString { block.runs.forEach { append(it.text) } }
            }
            val annotated = remember(block.runs, boldText) {
                buildAnnotatedString {
                    block.runs.forEach { run ->
                        withStyle(
                            SpanStyle(
                                fontWeight = if (run.bold || boldText) FontWeight.Bold else FontWeight.Normal,
                                fontStyle = if (run.italic) FontStyle.Italic else FontStyle.Normal,
                            )
                        ) {
                            append(run.text)
                        }
                    }
                }
            }
            val mappedRange = remember(isHighlighted, highlightStart, highlightEnd, rawCombined) {
                if (!isHighlighted) null
                else HighlightRangeMapper.mapSentenceRange(rawCombined, highlightStart, highlightEnd)
            }
            var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

            Text(
                text = annotated,
                fontFamily = fontFamily,
                fontSize = fontSizeSp.sp,
                fontWeight = baseWeight,
                lineHeight = (fontSizeSp * lineSpacing).sp,
                textAlign = if (justifyText) TextAlign.Justify else TextAlign.Start,
                color = palette.text,
                onTextLayout = { textLayoutResult = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .drawSpokenHighlight(
                        layoutResult = textLayoutResult,
                        startChar = mappedRange?.first ?: -1,
                        endChar = if (mappedRange != null) mappedRange.last + 1 else -1,
                        highlightColor = palette.highlight,
                    )
                    .pointerInput(onTap) {
                        detectTapGestures(onTap = { onTap() })
                    },
            )
        }
        is ReaderBlock.SceneBreak -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                HorizontalDivider(
                    modifier = Modifier.fillMaxWidth(0.35f),
                    color = palette.muted.copy(alpha = 0.4f),
                )
            }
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
