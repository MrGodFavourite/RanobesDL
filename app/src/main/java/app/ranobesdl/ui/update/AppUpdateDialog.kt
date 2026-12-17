package app.ranobesdl.ui.update

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ranobesdl.R
import app.ranobesdl.core.update.AppUpdateManager
import app.ranobesdl.core.update.AppUpdateState
import app.ranobesdl.core.update.GithubRelease
import app.ranobesdl.core.update.UpdateErrorReason
import app.ranobesdl.ui.components.StatusPill
import app.ranobesdl.ui.components.formatFileSize

/**
 * Global host composable that presents the In-App Update dialog whenever [AppUpdateManager]
 * transitions to an actionable state (`Available`, `Downloading`, `Verifying`, `ReadyToInstall`,
 * or manual `Error`).
 */
@Composable
fun AppUpdateDialogHost(
    appUpdateManager: AppUpdateManager,
) {
    val state by appUpdateManager.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var canInstallUnknownApps by remember {
        mutableStateOf(appUpdateManager.apkDownloader.canRequestPackageInstalls())
    }

    // Re-check install permission when returning from system "Install unknown apps" settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canInstallUnknownApps = appUpdateManager.apkDownloader.canRequestPackageInstalls()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Auto-launch the package installer as soon as download & verification complete if permitted
    val readyState = state as? AppUpdateState.ReadyToInstall
    LaunchedEffect(readyState?.apkFile?.absolutePath) {
        if (readyState != null) {
            canInstallUnknownApps = appUpdateManager.apkDownloader.canRequestPackageInstalls()
            if (canInstallUnknownApps) {
                runCatching {
                    context.startActivity(appUpdateManager.apkDownloader.createInstallIntent(readyState.apkFile))
                }
            }
        }
    }

    when (val current = state) {
        is AppUpdateState.Available -> {
            ReleaseNotesDialog(
                release = current.release,
                versionLabel = current.versionLabel,
                onUpdateNow = { appUpdateManager.startDownload(current.release, current.versionLabel) },
                onLater = { appUpdateManager.dismiss() },
                onSkip = { appUpdateManager.skipVersion(current.release.tagName) },
            )
        }
        is AppUpdateState.Downloading -> {
            AlertDialog(
                onDismissRequest = { /* Keep open while downloading; use Cancel button */ },
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                title = { Text(stringResource(R.string.update_dialog_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = if (current.progressPercent != null) {
                                stringResource(R.string.update_downloading, current.progressPercent)
                            } else {
                                stringResource(R.string.update_downloading_indeterminate)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (current.progressPercent != null) {
                            LinearProgressIndicator(
                                progress = { current.progressPercent / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        if (current.totalBytes > 0L) {
                            Text(
                                text = "${formatFileSize(current.downloadedBytes)} / ${formatFileSize(current.totalBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { appUpdateManager.cancelDownload() }) {
                        Text(stringResource(R.string.notif_action_cancel))
                    }
                },
            )
        }
        is AppUpdateState.Verifying -> {
            AlertDialog(
                onDismissRequest = {},
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                title = { Text(stringResource(R.string.update_dialog_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = stringResource(R.string.update_verifying),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                },
                confirmButton = {},
            )
        }
        is AppUpdateState.ReadyToInstall -> {
            AlertDialog(
                onDismissRequest = { appUpdateManager.dismiss() },
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                title = { Text(stringResource(R.string.update_dialog_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "${current.versionLabel} (${current.apkFile.name})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (!canInstallUnknownApps) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ) {
                                Text(
                                    text = stringResource(R.string.update_permission_needed_banner),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    if (!canInstallUnknownApps) {
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        appUpdateManager.apkDownloader.createUnknownSourcesSettingsIntent()
                                    )
                                }
                            },
                        ) {
                            Text(stringResource(R.string.update_action_grant_permission))
                        }
                    } else {
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        appUpdateManager.apkDownloader.createInstallIntent(current.apkFile)
                                    )
                                }
                            },
                        ) {
                            Text(stringResource(R.string.update_action_install))
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { appUpdateManager.dismiss() }) {
                        Text(stringResource(R.string.update_action_later))
                    }
                },
            )
        }
        is AppUpdateState.Error -> {
            if (current.isManual) {
                val message = when {
                    current.isChecksumError -> stringResource(R.string.update_error_checksum)
                    current.reason == UpdateErrorReason.NO_RELEASES -> stringResource(R.string.update_error_no_releases)
                    current.reason == UpdateErrorReason.RATE_LIMITED -> stringResource(R.string.update_error_rate_limit)
                    current.reason == UpdateErrorReason.NO_APK_ASSET -> stringResource(R.string.update_error_no_apk)
                    current.reason == UpdateErrorReason.NETWORK -> stringResource(R.string.update_error_network)
                    else -> stringResource(R.string.update_error_generic, current.detail ?: "Unknown error")
                }
                AlertDialog(
                    onDismissRequest = { appUpdateManager.dismiss() },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    title = { Text(stringResource(R.string.update_check_now)) },
                    text = { Text(text = message, style = MaterialTheme.typography.bodyMedium) },
                    confirmButton = {
                        TextButton(onClick = { appUpdateManager.dismiss() }) {
                            Text(stringResource(R.string.library_cancel))
                        }
                    },
                )
            }
        }
        else -> Unit
    }
}

@Composable
private fun ReleaseNotesDialog(
    release: GithubRelease,
    versionLabel: String,
    onUpdateNow: () -> Unit,
    onLater: () -> Unit,
    onSkip: () -> Unit,
) {
    val dateLabel = remember(release.publishedAt) {
        release.publishedAt.take(10).ifBlank { "" }
    }
    val apkSizeLabel = remember(release.selectedApk?.sizeBytes) {
        release.selectedApk?.sizeBytes?.takeIf { it > 0L }?.let { formatFileSize(it) }
    }

    AlertDialog(
        onDismissRequest = onLater,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.update_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (dateLabel.isNotBlank()) {
                            stringResource(R.string.update_dialog_version, versionLabel, dateLabel)
                        } else {
                            versionLabel
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (release.isPrerelease) {
                        StatusPill(
                            text = stringResource(R.string.update_dialog_prerelease_badge),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                if (apkSizeLabel != null && release.selectedApk != null) {
                    Text(
                        text = "${release.selectedApk.name} · $apkSizeLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        text = {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                ) {
                    if (release.body.isBlank()) {
                        Text(
                            text = stringResource(R.string.update_dialog_notes_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        MarkdownReleaseNotes(markdown = release.body)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onUpdateNow) {
                Text(stringResource(R.string.update_action_now))
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onSkip) {
                    Text(stringResource(R.string.update_action_skip))
                }
                TextButton(onClick = onLater) {
                    Text(stringResource(R.string.update_action_later))
                }
            }
        },
    )
}
