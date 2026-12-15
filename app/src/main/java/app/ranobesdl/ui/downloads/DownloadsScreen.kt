package app.ranobesdl.ui.downloads

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ranobesdl.CaptchaActivity
import app.ranobesdl.R
import app.ranobesdl.data.db.DownloadJobEntity
import app.ranobesdl.data.db.DownloadStatus
import app.ranobesdl.service.DownloadNotifications
import app.ranobesdl.ui.components.BookCoverImage
import app.ranobesdl.ui.components.EmptyStateCard
import app.ranobesdl.ui.components.StatusPill

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    viewModel: DownloadsViewModel,
    onGoHome: () -> Unit,
) {
    val jobs by viewModel.jobs.collectAsStateWithLifecycle()
    val skippedJobId by viewModel.selectedSkippedJobId.collectAsStateWithLifecycle()
    val skippedChapters by viewModel.skippedChapters.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    val hasFinished = jobs.any { it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.CANCELLED }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.downloads_title),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                },
                actions = {
                    if (hasFinished) {
                        TextButton(onClick = viewModel::clearFinished) {
                            Text(text = stringResource(R.string.downloads_clear_completed))
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (jobs.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                EmptyStateCard(
                    icon = Icons.Rounded.DownloadDone,
                    title = stringResource(R.string.downloads_empty_title),
                    body = stringResource(R.string.downloads_empty_body),
                    actionLabel = stringResource(R.string.downloads_go_home),
                    onAction = onGoHome,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(jobs, key = { it.id }) { job ->
                    DownloadJobCard(
                        job = job,
                        onPause = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.pause(job.id)
                        },
                        onResumeOrRetry = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.resumeOrRetry(job.id)
                        },
                        onCancel = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.cancel(job.id)
                        },
                        onRemove = { viewModel.remove(job.id) },
                        onSolveCaptcha = { url ->
                            context.startActivity(CaptchaActivity.createIntent(context, url = url, jobId = job.id))
                        },
                        onOpenSkipped = { viewModel.openSkippedSheet(job.id) },
                    )
                }
            }
        }
    }

    if (skippedJobId != null) {
        ModalBottomSheet(onDismissRequest = viewModel::closeSkippedSheet) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.downloads_skipped_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = stringResource(R.string.downloads_skipped_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((skippedChapters.size.coerceAtMost(5) * 60).dp.coerceAtLeast(64.dp)),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(skippedChapters, key = { it.id }) { item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = stringResource(R.string.downloads_skipped_chapter_row, item.chapterNumber),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = item.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                Button(
                    onClick = { viewModel.retrySkipped(skippedJobId!!) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.downloads_retry_skipped))
                }
            }
        }
    }
}

@Composable
private fun DownloadJobCard(
    job: DownloadJobEntity,
    onPause: () -> Unit,
    onResumeOrRetry: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    onSolveCaptcha: (String) -> Unit,
    onOpenSkipped: () -> Unit,
) {
    val isActive = job.status in setOf(
        DownloadStatus.QUEUED,
        DownloadStatus.FETCHING_LIST,
        DownloadStatus.DOWNLOADING,
        DownloadStatus.BUILDING_EPUB,
        DownloadStatus.WAITING_CAPTCHA,
        DownloadStatus.RATE_LIMITED,
    )
    val rawProgress = if (job.totalToDownload > 0) {
        (job.completedChapters.toFloat() / job.totalToDownload.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val animatedProgress by animateFloatAsState(targetValue = rawProgress, label = "downloadProgress")

    val (statusLabel, pillBg, pillFg) = when (job.status) {
        DownloadStatus.QUEUED -> Triple(
            stringResource(R.string.status_queued),
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        DownloadStatus.FETCHING_LIST -> Triple(
            stringResource(R.string.status_fetching_list),
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
        DownloadStatus.DOWNLOADING -> Triple(
            stringResource(R.string.status_downloading),
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
        DownloadStatus.BUILDING_EPUB -> Triple(
            stringResource(R.string.status_building_epub),
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        DownloadStatus.WAITING_CAPTCHA -> Triple(
            stringResource(R.string.status_waiting_captcha),
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        DownloadStatus.RATE_LIMITED -> Triple(
            stringResource(R.string.status_rate_limited),
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        DownloadStatus.PAUSED -> Triple(
            stringResource(R.string.status_paused),
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        DownloadStatus.COMPLETED -> Triple(
            stringResource(R.string.status_completed),
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
        DownloadStatus.FAILED -> Triple(
            stringResource(R.string.status_failed),
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
        DownloadStatus.CANCELLED -> Triple(
            stringResource(R.string.status_cancelled),
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                BookCoverImage(
                    title = job.title,
                    coverUrl = job.coverUrl,
                    modifier = Modifier.width(56.dp),
                    cornerRadius = 10.dp,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = job.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusPill(
                            text = statusLabel,
                            containerColor = pillBg,
                            contentColor = pillFg,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        Text(
                            text = stringResource(R.string.downloads_range_badge, job.fromChapter, job.toChapter),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Unified progress bar + stage text matching foreground notification
            if (isActive || job.status == DownloadStatus.PAUSED) {
                val indeterminate = job.status == DownloadStatus.QUEUED ||
                    job.status == DownloadStatus.FETCHING_LIST ||
                    job.status == DownloadStatus.BUILDING_EPUB ||
                    job.status == DownloadStatus.WAITING_CAPTCHA ||
                    job.status == DownloadStatus.RATE_LIMITED
                if (indeterminate) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val leftLabel = when (job.status) {
                        DownloadStatus.FETCHING_LIST ->
                            job.statusDetail?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.notif_fetching_list_text)
                        DownloadStatus.BUILDING_EPUB ->
                            job.statusDetail?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.notif_building_text)
                        DownloadStatus.WAITING_CAPTCHA ->
                            stringResource(R.string.status_waiting_captcha)
                        DownloadStatus.RATE_LIMITED ->
                            job.statusDetail?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.status_rate_limited)
                        DownloadStatus.QUEUED ->
                            stringResource(R.string.notif_preparing_text)
                        else -> stringResource(
                            R.string.downloads_progress_chapters,
                            job.completedChapters,
                            job.totalToDownload.coerceAtLeast(1),
                        )
                    }
                    Text(
                        text = leftLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val etaFormatted = DownloadNotifications.formatEta(job.etaSeconds)
                    if (job.status == DownloadStatus.DOWNLOADING && etaFormatted.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.downloads_eta_remaining, etaFormatted),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }

            if (!job.errorMessage.isNullOrBlank()) {
                Text(
                    text = job.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // Captcha prompt button
            if (job.status == DownloadStatus.WAITING_CAPTCHA && !job.captchaUrl.isNullOrBlank()) {
                Button(
                    onClick = { onSolveCaptcha(job.captchaUrl) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.downloads_action_solve_captcha))
                }
            }

            // Action row + Skipped chapters chip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (job.skippedCount > 0) {
                    FilledTonalButton(
                        onClick = onOpenSkipped,
                        modifier = Modifier.height(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.downloads_skipped_badge, job.skippedCount))
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (job.status) {
                        DownloadStatus.QUEUED,
                        DownloadStatus.FETCHING_LIST,
                        DownloadStatus.DOWNLOADING,
                        DownloadStatus.RATE_LIMITED,
                        DownloadStatus.WAITING_CAPTCHA -> {
                            IconButton(onClick = onPause) {
                                Icon(
                                    imageVector = Icons.Rounded.Pause,
                                    contentDescription = stringResource(R.string.downloads_action_pause),
                                )
                            }
                            IconButton(onClick = onCancel) {
                                Icon(
                                    imageVector = Icons.Rounded.Cancel,
                                    contentDescription = stringResource(R.string.downloads_action_cancel),
                                )
                            }
                        }
                        DownloadStatus.PAUSED -> {
                            FilledTonalButton(
                                onClick = onResumeOrRetry,
                                modifier = Modifier.height(48.dp),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.downloads_action_resume))
                            }
                            IconButton(onClick = onCancel) {
                                Icon(
                                    imageVector = Icons.Rounded.Cancel,
                                    contentDescription = stringResource(R.string.downloads_action_cancel),
                                )
                            }
                        }
                        DownloadStatus.FAILED,
                        DownloadStatus.CANCELLED -> {
                            OutlinedButton(
                                onClick = onResumeOrRetry,
                                modifier = Modifier.height(48.dp),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.downloads_action_retry))
                            }
                            IconButton(onClick = onRemove) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.downloads_action_remove),
                                )
                            }
                        }
                        DownloadStatus.COMPLETED -> {
                            IconButton(onClick = onRemove) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.downloads_action_remove),
                                )
                            }
                        }
                        DownloadStatus.BUILDING_EPUB -> Unit
                    }
                }
            }
        }
    }
}
