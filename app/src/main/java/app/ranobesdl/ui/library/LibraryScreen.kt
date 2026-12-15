package app.ranobesdl.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ranobesdl.R
import app.ranobesdl.data.db.NovelStatus
import app.ranobesdl.data.db.TrackedNovelWithStats
import app.ranobesdl.ui.components.BookCoverImage
import app.ranobesdl.ui.components.EmptyStateCard
import app.ranobesdl.ui.components.StatusPill

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenNovelDetail: (Long) -> Unit,
    onGoBrowse: () -> Unit,
    onOpenUrlInBrowse: (String) -> Unit,
) {
    val novels by viewModel.novels.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val statusFilter by viewModel.statusFilter.collectAsStateWithLifecycle()
    val sortMode by viewModel.sortMode.collectAsStateWithLifecycle()
    val checkProgress by viewModel.checkAllProgress.collectAsStateWithLifecycle()
    val checkSummary by viewModel.checkAllSummary.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var searchExpanded by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val checkAllUpToDateMsg = stringResource(R.string.library_check_all_up_to_date)
    val openBrowserAction = stringResource(R.string.browse_solve_in_browser)

    LaunchedEffect(checkSummary) {
        val summary = checkSummary ?: return@LaunchedEffect
        viewModel.consumeCheckAllSummary()
        when {
            summary.challengeUrl != null -> {
                val res = snackbarHostState.showSnackbar(
                    message = "Security check appeared while checking ${summary.challengeNovelTitle.orEmpty()}. Open Browse to continue.",
                    actionLabel = openBrowserAction,
                    duration = SnackbarDuration.Long,
                )
                if (res == SnackbarResult.ActionPerformed) {
                    onOpenUrlInBrowse(summary.challengeUrl)
                }
            }
            summary.totalNewChapters > 0 -> {
                snackbarHostState.showSnackbar(
                    message = "Found ${summary.totalNewChapters} new chapter(s) across ${summary.novelsWithUpdates} novel(s).",
                    duration = SnackbarDuration.Short,
                )
            }
            else -> {
                snackbarHostState.showSnackbar(checkAllUpToDateMsg)
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.library_title),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    },
                    actions = {
                        IconButton(onClick = { searchExpanded = !searchExpanded }) {
                            Icon(
                                imageVector = if (searchExpanded) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = stringResource(R.string.library_search),
                            )
                        }
                        IconButton(
                            onClick = viewModel::checkAllForUpdates,
                            enabled = checkProgress == null,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.library_check_all),
                            )
                        }
                        Box {
                            IconButton(onClick = { sortMenuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Sort,
                                    contentDescription = stringResource(R.string.library_sort),
                                )
                            }
                            DropdownMenu(
                                expanded = sortMenuExpanded,
                                onDismissRequest = { sortMenuExpanded = false },
                            ) {
                                LibrarySort.entries.forEach { mode ->
                                    val label = when (mode) {
                                        LibrarySort.RECENTLY_READ -> stringResource(R.string.library_sort_recent_read)
                                        LibrarySort.RECENTLY_UPDATED -> stringResource(R.string.library_sort_recent_updated)
                                        LibrarySort.TITLE -> stringResource(R.string.library_sort_title)
                                        LibrarySort.NEW_CHAPTERS -> stringResource(R.string.library_sort_new)
                                    }
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (mode == sortMode) "• $label" else label,
                                                color = if (mode == sortMode) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurface,
                                            )
                                        },
                                        onClick = {
                                            sortMenuExpanded = false
                                            viewModel.onSortChanged(mode)
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
                if (checkProgress != null) {
                    val p = checkProgress!!
                    if (p.total > 0) {
                        LinearProgressIndicator(
                            progress = { p.checked.toFloat() / p.total.coerceAtLeast(1) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (searchExpanded) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = viewModel::onSearchQueryChanged,
                    placeholder = { Text(stringResource(R.string.library_search_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.home_clear))
                            }
                        }
                    },
                )
            }

            // Status Filter Chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    FilterChip(
                        selected = statusFilter == null,
                        onClick = { viewModel.onStatusFilterChanged(null) },
                        label = { Text(stringResource(R.string.status_filter_all)) },
                    )
                }
                items(NovelStatus.entries) { status ->
                    FilterChip(
                        selected = statusFilter == status,
                        onClick = { viewModel.onStatusFilterChanged(status) },
                        label = { Text(novelStatusLabel(status)) },
                    )
                }
            }

            if (novels.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyStateCard(
                        icon = Icons.Rounded.AutoStories,
                        title = stringResource(R.string.library_empty_title),
                        body = stringResource(R.string.library_empty_body),
                        actionLabel = stringResource(R.string.downloads_go_home),
                        onAction = onGoBrowse,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(novels, key = { it.novel.id }) { item ->
                        TrackedNovelCard(
                            item = item,
                            onClick = { onOpenNovelDetail(item.novel.id) },
                        )
                    }
                    item { Spacer(modifier = Modifier.height(16.dp)) }
                }
            }
        }
    }
}

@Composable
private fun TrackedNovelCard(
    item: TrackedNovelWithStats,
    onClick: () -> Unit,
) {
    val novel = item.novel
    val total = item.effectiveTotalChapters.coerceAtLeast(1)
    val dlFraction = (item.downloadedCount.toFloat() / total).coerceIn(0f, 1f)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCoverImage(
                title = novel.title,
                coverUrl = novel.coverUrl,
                localPath = novel.localCoverPath,
                modifier = Modifier.width(68.dp),
                cornerRadius = 12.dp,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = novel.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (novel.newChaptersCount > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusPill(
                            text = stringResource(R.string.library_new_badge, novel.newChaptersCount),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = novel.author.ifBlank { stringResource(R.string.home_author_unknown) },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    StatusPill(
                        text = novelStatusLabel(novel.status),
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Text(
                    text = stringResource(
                        R.string.library_card_stats,
                        item.downloadedCount,
                        item.effectiveTotalChapters,
                        item.readCount,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )

                LinearProgressIndicator(
                    progress = { dlFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp)),
                )
            }
        }
    }
}

@Composable
fun novelStatusLabel(status: NovelStatus): String = when (status) {
    NovelStatus.READING -> stringResource(R.string.novel_status_reading)
    NovelStatus.PLAN_TO_READ -> stringResource(R.string.novel_status_plan)
    NovelStatus.COMPLETED -> stringResource(R.string.novel_status_completed)
    NovelStatus.DROPPED -> stringResource(R.string.novel_status_dropped)
}
