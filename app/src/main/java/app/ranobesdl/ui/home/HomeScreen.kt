package app.ranobesdl.ui.home

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ranobesdl.CaptchaActivity
import app.ranobesdl.R
import app.ranobesdl.ui.components.BookCoverImage
import app.ranobesdl.ui.components.EmptyStateCard
import app.ranobesdl.ui.components.ErrorStateCard
import app.ranobesdl.ui.components.ShimmerBox
import app.ranobesdl.ui.components.StatusPill
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onNavigateToDownloads: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val captchaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.fetchPreview()
        }
    }

    val queuedText = stringResource(R.string.home_queued_snackbar)
    val viewText = stringResource(R.string.home_view_downloads)
    val clipboardEmptyText = stringResource(R.string.home_clipboard_empty)

    LaunchedEffect(state.queuedEventId) {
        if (state.queuedEventId != null) {
            viewModel.consumeQueuedEvent()
            val res = snackbarHostState.showSnackbar(
                message = queuedText,
                actionLabel = viewText,
                duration = SnackbarDuration.Short,
            )
            if (res == SnackbarResult.ActionPerformed) {
                onNavigateToDownloads()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            val clip = clipboard.getText()?.text?.trim().orEmpty()
                            if (clip.isEmpty()) {
                                scope.launch { snackbarHostState.showSnackbar(clipboardEmptyText) }
                            } else {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.onSharedUrlReceived(clip)
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentPaste,
                            contentDescription = stringResource(R.string.home_paste),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.home_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // URL Input Card
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = state.urlInput,
                        onValueChange = viewModel::onUrlChanged,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.home_url_label)) },
                        placeholder = { Text(stringResource(R.string.home_url_placeholder)) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        isError = state.error is HomeError.InvalidUrl,
                        supportingText = if (state.error is HomeError.InvalidUrl) {
                            { Text(stringResource(R.string.home_error_invalid_url)) }
                        } else {
                            null
                        },
                        trailingIcon = {
                            if (state.urlInput.isNotEmpty()) {
                                IconButton(onClick = viewModel::onClearUrl) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.home_clear),
                                    )
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Search,
                        ),
                        keyboardActions = KeyboardActions(
                            onSearch = { viewModel.fetchPreview() },
                        ),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.fetchPreview()
                            },
                            enabled = !state.isLoading && state.urlInput.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (state.isLoading) {
                                    stringResource(R.string.home_fetching)
                                } else {
                                    stringResource(R.string.home_fetch_novel)
                                },
                            )
                        }
                    }
                }
            }

            // Loading Shimmer Skeleton
            AnimatedVisibility(
                visible = state.isLoading,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                NovelPreviewSkeleton()
            }

            // Error States (network, challenge, generic)
            when (val err = state.error) {
                is HomeError.ChallengeRequired -> {
                    ErrorStateCard(
                        message = stringResource(R.string.home_error_challenge),
                        primaryActionLabel = stringResource(R.string.home_solve_check),
                        onPrimaryAction = {
                            captchaLauncher.launch(CaptchaActivity.createIntent(context, err.url))
                        },
                    )
                }
                HomeError.NoInternet -> {
                    ErrorStateCard(
                        message = stringResource(R.string.home_error_no_internet),
                        primaryActionLabel = stringResource(R.string.home_retry),
                        onPrimaryAction = viewModel::fetchPreview,
                    )
                }
                is HomeError.Generic -> {
                    ErrorStateCard(
                        message = err.message,
                        primaryActionLabel = stringResource(R.string.home_retry),
                        onPrimaryAction = viewModel::fetchPreview,
                    )
                }
                else -> Unit
            }

            // Loaded Novel Preview + Range Selector
            val preview = state.preview
            if (!state.isLoading && preview != null) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        BookCoverImage(
                            title = preview.info.title,
                            coverUrl = preview.info.coverUrl,
                            modifier = Modifier.width(104.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = preview.info.title,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (preview.info.author.equals("Unknown", ignoreCase = true)) {
                                    stringResource(R.string.home_author_unknown)
                                } else {
                                    stringResource(R.string.home_author_prefix, preview.info.author)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            StatusPill(
                                text = stringResource(R.string.home_chapters_count, preview.totalChapters),
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }

                // Chapter Range Card
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.home_range_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            FilterChip(
                                selected = state.fromInt == 1 && state.toInt == preview.totalChapters.coerceAtLeast(1),
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.selectAllChapters()
                                },
                                label = { Text(stringResource(R.string.home_range_all, preview.totalChapters)) },
                            )
                        }

                        if (preview.totalChapters > 1) {
                            RangeSlider(
                                value = state.fromInt.toFloat()..state.toInt.toFloat(),
                                onValueChange = { range ->
                                    viewModel.onRangeSliderChanged(
                                        range.start.roundToInt(),
                                        range.endInclusive.roundToInt(),
                                    )
                                },
                                valueRange = 1f..preview.totalChapters.toFloat(),
                                modifier = Modifier.fillMaxWidth(),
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
                                shape = RoundedCornerShape(12.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = state.toText,
                                onValueChange = viewModel::onToTextChanged,
                                label = { Text(stringResource(R.string.home_range_to)) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                        }

                        if (state.error is HomeError.InvalidRange) {
                            Text(
                                text = stringResource(R.string.home_error_invalid_range),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else {
                            val selectedCount = (state.toInt - state.fromInt + 1).coerceAtLeast(1)
                            Text(
                                text = stringResource(
                                    R.string.home_range_summary,
                                    selectedCount,
                                    state.fromInt,
                                    state.toInt,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Button(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.startDownload()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.home_download_epub),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            } else if (!state.isLoading && state.error == null) {
                EmptyStateCard(
                    icon = Icons.Rounded.AutoStories,
                    title = stringResource(R.string.home_empty_title),
                    body = stringResource(R.string.home_empty_body),
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun NovelPreviewSkeleton() {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ShimmerBox(
                modifier = Modifier
                    .width(104.dp)
                    .height(156.dp),
                cornerRadius = 14.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ShimmerBox(modifier = Modifier.fillMaxWidth().height(24.dp), cornerRadius = 8.dp)
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.75f).height(20.dp), cornerRadius = 8.dp)
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.5f).height(16.dp), cornerRadius = 8.dp)
                Spacer(modifier = Modifier.height(8.dp))
                ShimmerBox(modifier = Modifier.width(100.dp).height(26.dp), cornerRadius = 999.dp)
            }
        }
    }
}
