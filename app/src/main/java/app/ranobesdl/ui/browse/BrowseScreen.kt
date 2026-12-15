package app.ranobesdl.ui.browse

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ranobesdl.CaptchaActivity
import app.ranobesdl.R
import app.ranobesdl.core.network.CatalogNovelCard
import app.ranobesdl.core.network.RanobesGenres
import app.ranobesdl.ui.components.BookCoverImage
import app.ranobesdl.ui.components.EmptyStateCard
import app.ranobesdl.ui.components.ErrorStateCard
import app.ranobesdl.ui.components.ShimmerBox

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    viewModel: BrowseViewModel,
    onOpenNovel: (String) -> Unit,
    gridState: LazyGridState = rememberLazyGridState(),
    listState: LazyListState = rememberLazyListState(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    val captchaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        viewModel.onChallengeResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(state.pendingChallengeUrl) {
        val url = state.pendingChallengeUrl ?: return@LaunchedEffect
        captchaLauncher.launch(CaptchaActivity.createIntent(context, url = url))
    }

    // Trigger infinite scroll when near the end of the grid or list
    val shouldLoadMoreGrid by remember(gridState, state.novels.size, state.hasMore) {
        derivedStateOf {
            val total = gridState.layoutInfo.totalItemsCount
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 4
        }
    }
    val shouldLoadMoreList by remember(listState, state.novels.size, state.hasMore) {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 3
        }
    }

    LaunchedEffect(shouldLoadMoreGrid, state.isGridLayout, state.hasMore, state.isAppending) {
        if (state.isGridLayout && shouldLoadMoreGrid && state.hasMore && !state.isAppending && state.appendError == null) {
            viewModel.loadNextPage()
        }
    }
    LaunchedEffect(shouldLoadMoreList, state.isGridLayout, state.hasMore, state.isAppending) {
        if (!state.isGridLayout && shouldLoadMoreList && state.hasMore && !state.isAppending && state.appendError == null) {
            viewModel.loadNextPage()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.nav_browse),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                if (state.isSearchExpanded) {
                                    viewModel.clearSearch()
                                } else {
                                    viewModel.setSearchExpanded(true)
                                }
                            },
                        ) {
                            Icon(
                                imageVector = if (state.isSearchExpanded) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = stringResource(R.string.browse_search),
                            )
                        }
                        IconButton(onClick = viewModel::toggleLayout) {
                            Icon(
                                imageVector = if (state.isGridLayout) Icons.Rounded.ViewList else Icons.Rounded.GridView,
                                contentDescription = stringResource(R.string.browse_toggle_layout),
                            )
                        }
                    },
                )

                if (state.isSearchExpanded || state.activeSearchQuery.isNotEmpty()) {
                    OutlinedTextField(
                        value = state.searchInput,
                        onValueChange = viewModel::onSearchInputChanged,
                        placeholder = { Text(stringResource(R.string.browse_search_hint)) },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (state.searchInput.isNotEmpty()) {
                                IconButton(onClick = viewModel::clearSearch) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.home_clear),
                                    )
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                viewModel.submitSearch()
                            },
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }

                // Genre filter strip
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "genre_all") {
                        FilterChip(
                            selected = state.selectedGenre == null && state.activeSearchQuery.isEmpty(),
                            onClick = { viewModel.selectGenre(null) },
                            label = { Text(stringResource(R.string.status_filter_all)) },
                        )
                    }
                    items(RanobesGenres.ALL, key = { it.slug }) { genre ->
                        FilterChip(
                            selected = state.selectedGenre?.slug == genre.slug,
                            onClick = { viewModel.selectGenre(genre) },
                            label = { Text(genre.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                state.isInitialLoading && state.novels.isEmpty() -> {
                    BrowseSkeletonGrid()
                }
                state.error != null && state.novels.isEmpty() -> {
                    val msg = when (val err = state.error) {
                        BrowseError.NoInternet -> stringResource(R.string.home_error_no_internet)
                        is BrowseError.Generic -> err.message
                        null -> ""
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ErrorStateCard(
                            message = msg,
                            primaryActionLabel = stringResource(R.string.home_retry),
                            onPrimaryAction = viewModel::retry,
                        )
                    }
                }
                state.novels.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        EmptyStateCard(
                            icon = Icons.Rounded.AutoStories,
                            title = stringResource(R.string.browse_empty_title),
                            body = if (state.activeSearchQuery.isNotEmpty()) {
                                stringResource(R.string.browse_empty_search_body, state.activeSearchQuery)
                            } else {
                                stringResource(R.string.browse_empty_body)
                            },
                            actionLabel = if (state.activeSearchQuery.isNotEmpty() || state.selectedGenre != null) {
                                stringResource(R.string.browse_reset_filters)
                            } else {
                                stringResource(R.string.home_retry)
                            },
                            onAction = {
                                if (state.activeSearchQuery.isNotEmpty() || state.selectedGenre != null) {
                                    viewModel.selectGenre(null)
                                } else {
                                    viewModel.retry()
                                }
                            },
                        )
                    }
                }
                state.isGridLayout -> {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(minSize = 148.dp),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(state.novels, key = { it.url }) { novel ->
                            BrowseGridCard(
                                novel = novel,
                                onClick = { onOpenNovel(novel.url) },
                            )
                        }
                        if (state.isAppending || state.appendError != null) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "footer") {
                                AppendFooter(
                                    isAppending = state.isAppending,
                                    error = state.appendError,
                                    onRetry = viewModel::loadNextPage,
                                )
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(state.novels, key = { it.url }) { novel ->
                            BrowseListRow(
                                novel = novel,
                                onClick = { onOpenNovel(novel.url) },
                            )
                        }
                        if (state.isAppending || state.appendError != null) {
                            item(key = "footer") {
                                AppendFooter(
                                    isAppending = state.isAppending,
                                    error = state.appendError,
                                    onRetry = viewModel::loadNextPage,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseGridCard(
    novel: CatalogNovelCard,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BookCoverImage(
            title = novel.title,
            coverUrl = novel.coverUrl,
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 14.dp,
        )
        Text(
            text = novel.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BrowseListRow(
    novel: CatalogNovelCard,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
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
                modifier = Modifier.width(56.dp),
                cornerRadius = 10.dp,
            )
            Text(
                text = novel.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun BrowseSkeletonGrid() {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 148.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        userScrollEnabled = false,
        modifier = Modifier.fillMaxSize(),
    ) {
        items(8) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShimmerBox(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f),
                    cornerRadius = 14.dp,
                )
                ShimmerBox(
                    modifier = Modifier
                        .fillMaxWidth(0.85f)
                        .height(16.dp),
                    cornerRadius = 6.dp,
                )
                ShimmerBox(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(14.dp),
                    cornerRadius = 6.dp,
                )
            }
        }
    }
}

@Composable
private fun AppendFooter(
    isAppending: Boolean,
    error: BrowseError?,
    onRetry: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            isAppending -> CircularProgressIndicator(modifier = Modifier.size(28.dp))
            error != null -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = when (error) {
                            BrowseError.NoInternet -> stringResource(R.string.home_error_no_internet)
                            is BrowseError.Generic -> error.message
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    TextButton(onClick = onRetry) {
                        Text(stringResource(R.string.home_retry))
                    }
                }
            }
        }
    }
}
