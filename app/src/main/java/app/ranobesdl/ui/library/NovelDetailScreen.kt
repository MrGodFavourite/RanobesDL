package app.ranobesdl.ui.library

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ranobesdl.R
import app.ranobesdl.core.epub.EpubStorage
import app.ranobesdl.data.db.NovelEpubEntity
import app.ranobesdl.data.db.NovelStatus
import app.ranobesdl.data.db.TrackedChapterEntity
import app.ranobesdl.ui.components.BookCoverImage
import app.ranobesdl.ui.components.StatusPill
import app.ranobesdl.ui.components.formatFileSize
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NovelDetailScreen(
    viewModel: NovelDetailViewModel,
    epubStorage: EpubStorage,
    onBack: () -> Unit,
    onOpenReader: (novelId: Long, chapterUrl: String, novelTitle: String, startParagraph: Int) -> Unit,
    onOpenInBrowse: (String) -> Unit,
    onNavigateToDownloads: () -> Unit,
) {
    val stats by viewModel.novelWithStats.collectAsStateWithLifecycle()
    val chapters by viewModel.filteredChapters.collectAsStateWithLifecycle()
    val epubs by viewModel.epubs.collectAsStateWithLifecycle()
    val filter by viewModel.chapterFilter.collectAsStateWithLifecycle()
    val rangesText by viewModel.downloadedRangesSummary.collectAsStateWithLifecycle()
    val missingNumbers by viewModel.missingChapterNumbers.collectAsStateWithLifecycle()
    val failedNumbers by viewModel.failedChapterNumbers.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showDeleteNovelDialog by remember { mutableStateOf(false) }

    val queuedMsg = stringResource(R.string.home_queued_snackbar)
    val noReaderMsg = stringResource(R.string.library_no_reader)

    val novel = stats?.novel

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = novel?.title.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.browse_back),
                        )
                    }
                },
                actions = {
                    if (novel != null) {
                        IconButton(onClick = { onOpenInBrowse(novel.novelUrl) }) {
                            Icon(
                                imageVector = Icons.Rounded.Public,
                                contentDescription = stringResource(R.string.detail_open_source),
                            )
                        }
                        IconButton(onClick = { showDeleteNovelDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.library_delete),
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        if (novel == null || stats == null) {
            Spacer(modifier = Modifier.fillMaxSize())
            return@Scaffold
        }

        val currentStats = stats!!

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header Card
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            BookCoverImage(
                                title = novel.title,
                                coverUrl = novel.coverUrl,
                                localPath = novel.localCoverPath,
                                modifier = Modifier.width(92.dp),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = novel.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(
                                        R.string.home_author_prefix,
                                        novel.author.ifBlank { stringResource(R.string.home_author_unknown) },
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = stringResource(
                                        R.string.library_card_stats,
                                        currentStats.downloadedCount,
                                        currentStats.effectiveTotalChapters,
                                        currentStats.readCount,
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = stringResource(R.string.detail_downloaded_ranges, rangesText),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        // Status selector chips
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(NovelStatus.entries) { st ->
                                FilterChip(
                                    selected = novel.status == st,
                                    onClick = { viewModel.updateStatus(st) },
                                    label = { Text(novelStatusLabel(st)) },
                                )
                            }
                        }
                    }
                }
            }

            // One-tap Action Buttons
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val continueTarget = viewModel.resolveContinueReadingTarget()
                    Button(
                        onClick = {
                            if (continueTarget != null) {
                                onOpenReader(novel.id, continueTarget.first, novel.title, continueTarget.second)
                            }
                        },
                        enabled = continueTarget != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.AutoStories, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (novel.lastReadChapterNumber > 0) {
                                stringResource(R.string.detail_continue_reading_ch, novel.lastReadChapterNumber)
                            } else {
                                stringResource(R.string.detail_continue_reading)
                            }
                        )
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                viewModel.downloadNewChapters {
                                    scope.launch { snackbarHostState.showSnackbar(queuedMsg) }
                                    onNavigateToDownloads()
                                }
                            },
                            enabled = novel.newChaptersCount > 0 || currentStats.downloadedCount < currentStats.effectiveTotalChapters,
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.detail_download_new))
                        }

                        if (missingNumbers.isNotEmpty()) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.downloadMissingChapters {
                                        scope.launch { snackbarHostState.showSnackbar(queuedMsg) }
                                        onNavigateToDownloads()
                                    }
                                },
                            ) {
                                Text(stringResource(R.string.detail_download_missing, missingNumbers.size))
                            }
                        }

                        if (failedNumbers.isNotEmpty()) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.retryFailedChapters {
                                        scope.launch { snackbarHostState.showSnackbar(queuedMsg) }
                                        onNavigateToDownloads()
                                    }
                                },
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.detail_retry_failed, failedNumbers.size))
                            }
                        }
                    }
                }
            }

            // EPUB Files Card
            if (epubs.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.detail_epubs_section),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                items(epubs, key = { "epub_${it.id}" }) { epub ->
                    EpubRecordCard(
                        epub = epub,
                        onOpen = {
                            runCatching { context.startActivity(epubStorage.createOpenIntent(epub.fileUri)) }
                                .onFailure { scope.launch { snackbarHostState.showSnackbar(noReaderMsg) } }
                        },
                        onShare = {
                            val share = epubStorage.createShareIntent(epub.fileUri, novel.title)
                            runCatching { context.startActivity(Intent.createChooser(share, novel.title)) }
                        },
                        onDelete = { viewModel.deleteEpub(epub, deleteFile = !epub.isMissing) },
                    )
                }
            }

            // Chapter List Header & Filter Chips
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.detail_chapters_section, chapters.size),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ChapterFilter.entries) { cf ->
                            val label = when (cf) {
                                ChapterFilter.ALL -> stringResource(R.string.status_filter_all)
                                ChapterFilter.DOWNLOADED -> stringResource(R.string.detail_badge_downloaded)
                                ChapterFilter.READ -> stringResource(R.string.detail_badge_read)
                                ChapterFilter.FAILED -> stringResource(R.string.detail_badge_failed)
                                ChapterFilter.NEW -> stringResource(R.string.detail_badge_new)
                            }
                            FilterChip(
                                selected = filter == cf,
                                onClick = { viewModel.setChapterFilter(cf) },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }

            items(chapters, key = { it.chapterUrl }) { ch ->
                TrackedChapterRow(
                    chapter = ch,
                    onClick = {
                        onOpenReader(novel.id, ch.chapterUrl, novel.title, 0)
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }

    if (showDeleteNovelDialog && novel != null) {
        AlertDialog(
            onDismissRequest = { showDeleteNovelDialog = false },
            title = { Text(stringResource(R.string.detail_delete_novel_title)) },
            text = { Text(stringResource(R.string.detail_delete_novel_body, novel.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteNovelDialog = false
                        viewModel.deleteNovel(deleteEpubs = false, onDeleted = onBack)
                    }
                ) {
                    Text(stringResource(R.string.library_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteNovelDialog = false }) {
                    Text(stringResource(R.string.library_cancel))
                }
            },
        )
    }
}

@Composable
private fun EpubRecordCard(
    epub: NovelEpubEntity,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val dateLabel = remember(epub.createdAt) {
        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(epub.createdAt))
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = epub.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                StatusPill(
                    text = stringResource(R.string.downloads_range_badge, epub.fromChapter, epub.toChapter),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }

            Text(
                text = "${formatFileSize(epub.fileSizeBytes)} · $dateLabel · ${epub.locationLabel}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (epub.isMissing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.library_file_missing),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                if (!epub.isMissing) {
                    IconButton(onClick = onOpen) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = stringResource(R.string.library_open))
                    }
                    IconButton(onClick = onShare) {
                        Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.library_share))
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.library_delete))
                }
            }
        }
    }
}

@Composable
private fun TrackedChapterRow(
    chapter: TrackedChapterEntity,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = chapter.title.ifBlank { stringResource(R.string.reader_chapter_number, chapter.chapterNumber) },
                style = MaterialTheme.typography.bodyMedium,
                color = if (chapter.isRead) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (chapter.isFailed && !chapter.failReason.isNullOrBlank()) {
                Text(
                    text = chapter.failReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (chapter.isNew) {
                StatusPill(
                    text = stringResource(R.string.detail_badge_new),
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            if (chapter.isFailed) {
                StatusPill(
                    text = stringResource(R.string.detail_badge_failed),
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            if (chapter.isDownloaded) {
                StatusPill(
                    text = stringResource(R.string.detail_badge_downloaded),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            if (chapter.isRead) {
                StatusPill(
                    text = stringResource(R.string.detail_badge_read),
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
