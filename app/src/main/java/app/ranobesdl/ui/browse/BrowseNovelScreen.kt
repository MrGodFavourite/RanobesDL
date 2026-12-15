package app.ranobesdl.ui.browse

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ranobesdl.CaptchaActivity
import app.ranobesdl.R
import app.ranobesdl.ui.components.BookCoverImage
import app.ranobesdl.ui.components.ErrorStateCard
import app.ranobesdl.ui.components.ShimmerBox
import app.ranobesdl.ui.components.StatusPill
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BrowseNovelScreen(
    viewModel: BrowseNovelViewModel,
    onBack: () -> Unit,
    onOpenReader: (novelId: Long?, chapterUrl: String, novelTitle: String) -> Unit,
    onOpenLibraryNovel: (Long) -> Unit,
    onNavigateToDownloads: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var synopsisExpanded by remember { mutableStateOf(false) }

    val queuedSnackbarMsg = stringResource(R.string.home_queued_snackbar)
    val viewDownloadsLabel = stringResource(R.string.home_view_downloads)

    val captchaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        viewModel.onChallengeResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(state.pendingChallengeUrl) {
        val url = state.pendingChallengeUrl ?: return@LaunchedEffect
        captchaLauncher.launch(CaptchaActivity.createIntent(context, url = url))
    }

    LaunchedEffect(state.queuedJobId) {
        if (state.queuedJobId != null) {
            viewModel.consumeQueuedEvent()
            val res = snackbarHostState.showSnackbar(
                message = queuedSnackbarMsg,
                actionLabel = viewDownloadsLabel,
                duration = SnackbarDuration.Short,
            )
            if (res == SnackbarResult.ActionPerformed) {
                onNavigateToDownloads()
            }
        }
    }

    LaunchedEffect(state.openReaderTarget) {
        val target = state.openReaderTarget ?: return@LaunchedEffect
        viewModel.consumeReaderTarget()
        onOpenReader(target.first, target.second, target.third)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = state.preview?.info?.title.orEmpty(),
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
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        when {
            state.isLoading && state.preview == null -> {
                NovelDetailSkeleton(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                )
            }
            state.error != null && state.preview == null -> {
                val msg = when (val err = state.error) {
                    NovelLoadError.InvalidUrl -> stringResource(R.string.home_error_invalid_url)
                    NovelLoadError.NoInternet -> stringResource(R.string.home_error_no_internet)
                    is NovelLoadError.Generic -> err.message
                    null -> ""
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ErrorStateCard(
                        message = msg,
                        primaryActionLabel = stringResource(R.string.home_retry),
                        onPrimaryAction = viewModel::loadNovel,
                    )
                }
            }
            state.preview != null -> {
                val preview = state.preview!!
                val info = preview.info

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // Header: Cover + Title + Author + Rating + Status + Chapter count
                    item(key = "header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            BookCoverImage(
                                title = info.title,
                                coverUrl = info.coverUrl,
                                modifier = Modifier.width(112.dp),
                                cornerRadius = 14.dp,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = info.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = if (info.author.isNotBlank() && info.author != "Unknown") {
                                        stringResource(R.string.home_author_prefix, info.author)
                                    } else {
                                        stringResource(R.string.home_author_unknown)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (info.rating != null) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Star,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text(
                                                text = if (info.votes > 0) {
                                                    String.format(Locale.US, "%.1f (%d)", info.rating, info.votes)
                                                } else {
                                                    String.format(Locale.US, "%.1f", info.rating)
                                                },
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                    }
                                    if (!info.status.isNullOrBlank()) {
                                        StatusPill(
                                            text = info.status,
                                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(R.string.home_chapters_count, preview.totalChapters),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }

                    // Action buttons: Read, Download, Add to Library
                    item(key = "actions") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Button(
                                    onClick = viewModel::startReading,
                                    enabled = !state.isResolvingReadTarget && preview.totalChapters > 0,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp),
                                    shape = RoundedCornerShape(14.dp),
                                ) {
                                    if (state.isResolvingReadTarget) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoStories,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.browse_novel_read))
                                }

                                FilledTonalButton(
                                    onClick = { viewModel.openDownloadSheet() },
                                    enabled = preview.totalChapters > 0,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp),
                                    shape = RoundedCornerShape(14.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.browse_download))
                                }
                            }

                            val trackedId = state.trackedNovelId
                            OutlinedButton(
                                onClick = {
                                    if (trackedId != null) {
                                        onOpenLibraryNovel(trackedId)
                                    } else {
                                        viewModel.addToLibrary()
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(
                                    imageVector = if (trackedId != null) {
                                        Icons.Rounded.BookmarkAdded
                                    } else {
                                        Icons.Rounded.BookmarkAdd
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (trackedId != null) {
                                        stringResource(R.string.browse_novel_in_library)
                                    } else {
                                        stringResource(R.string.browse_novel_add_library)
                                    },
                                )
                            }
                        }
                    }

                    // Genres
                    if (info.genres.isNotEmpty()) {
                        item(key = "genres") {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                info.genres.forEach { genre ->
                                    AssistChip(
                                        onClick = {},
                                        label = { Text(genre) },
                                    )
                                }
                            }
                        }
                    }

                    // Synopsis
                    if (info.synopsis.isNotBlank()) {
                        item(key = "synopsis") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                tonalElevation = 1.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { synopsisExpanded = !synopsisExpanded },
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.browse_novel_synopsis),
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        text = info.synopsis,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = if (synopsisExpanded) Int.MAX_VALUE else 4,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (synopsisExpanded) {
                                            stringResource(R.string.browse_novel_show_less)
                                        } else {
                                            stringResource(R.string.browse_novel_show_more)
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }

                    // Chapters header & sort toggle
                    item(key = "chapters_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.detail_chapters_section, preview.totalChapters),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = state.chapterSort == ChapterListSort.NEWEST_FIRST,
                                    onClick = { viewModel.toggleChapterSort(ChapterListSort.NEWEST_FIRST) },
                                    label = { Text(stringResource(R.string.browse_chapters_newest)) },
                                )
                                FilterChip(
                                    selected = state.chapterSort == ChapterListSort.OLDEST_FIRST,
                                    onClick = { viewModel.toggleChapterSort(ChapterListSort.OLDEST_FIRST) },
                                    label = { Text(stringResource(R.string.browse_chapters_oldest)) },
                                )
                            }
                        }
                    }

                    // Chapter rows with direct "Download from here" button
                    itemsIndexed(state.chapters, key = { _, ch -> ch.url }) { index, ch ->
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onOpenReader(state.trackedNovelId, ch.url, info.title)
                                    }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "#${ch.number}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.width(44.dp),
                                )
                                Text(
                                    text = ch.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { viewModel.openDownloadFromRow(ch, index) },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = stringResource(R.string.browse_download_from_here, ch.number),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }

                    // Load more / chapter error footer
                    if (state.isLoadingMoreChapters || state.hasMoreChapters || state.chaptersError != null) {
                        item(key = "chapters_footer") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    state.isLoadingMoreChapters -> {
                                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                    }
                                    state.chaptersError != null -> {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = state.chaptersError!!,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            TextButton(onClick = viewModel::loadMoreChapters) {
                                                Text(stringResource(R.string.home_retry))
                                            }
                                        }
                                    }
                                    state.hasMoreChapters -> {
                                        FilledTonalButton(
                                            onClick = viewModel::loadMoreChapters,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp),
                                            shape = RoundedCornerShape(14.dp),
                                        ) {
                                            Text(stringResource(R.string.browse_load_more_chapters))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Download Range Picker bottom sheet
    if (state.showDownloadSheet && state.preview != null) {
        val total = state.totalChapters.coerceAtLeast(1)
        ModalBottomSheet(
            onDismissRequest = viewModel::closeDownloadSheet,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.home_range_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    TextButton(onClick = viewModel::selectAllChapters) {
                        Text(stringResource(R.string.home_range_all, total))
                    }
                }

                if (total > 1) {
                    RangeSlider(
                        value = state.fromInt.toFloat()..state.toInt.toFloat(),
                        onValueChange = { range ->
                            viewModel.onRangeSliderChanged(
                                range.start.roundToInt(),
                                range.endInclusive.roundToInt(),
                            )
                        },
                        valueRange = 1f..total.toFloat(),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = state.fromText,
                        onValueChange = viewModel::onFromTextChanged,
                        label = { Text(stringResource(R.string.home_range_from)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = state.toText,
                        onValueChange = viewModel::onToTextChanged,
                        label = { Text(stringResource(R.string.home_range_to)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }

                val selectedCount = (state.toInt - state.fromInt + 1).coerceAtLeast(1)
                Text(
                    text = stringResource(R.string.home_range_summary, selectedCount, state.fromInt, state.toInt),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (state.rangeError) {
                    Text(
                        text = stringResource(R.string.home_error_invalid_range),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Button(
                    onClick = viewModel::startDownload,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.home_download_epub))
                }
            }
        }
    }
}

@Composable
private fun NovelDetailSkeleton(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ShimmerBox(
                modifier = Modifier
                    .width(112.dp)
                    .aspectRatio(2f / 3f),
                cornerRadius = 14.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ShimmerBox(modifier = Modifier.fillMaxWidth().height(24.dp), cornerRadius = 8.dp)
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.7f).height(18.dp), cornerRadius = 6.dp)
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.5f).height(16.dp), cornerRadius = 6.dp)
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.4f).height(16.dp), cornerRadius = 6.dp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ShimmerBox(modifier = Modifier.weight(1f).height(48.dp), cornerRadius = 14.dp)
            ShimmerBox(modifier = Modifier.weight(1f).height(48.dp), cornerRadius = 14.dp)
        }
        ShimmerBox(modifier = Modifier.fillMaxWidth().height(100.dp), cornerRadius = 16.dp)
        repeat(4) {
            ShimmerBox(modifier = Modifier.fillMaxWidth().height(42.dp), cornerRadius = 8.dp)
        }
    }
}
