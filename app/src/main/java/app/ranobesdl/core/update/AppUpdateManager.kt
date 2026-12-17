package app.ranobesdl.core.update

import android.content.Context
import app.ranobesdl.data.preferences.SettingsRepository
import app.ranobesdl.service.DownloadNotifications
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(val latestTag: String, val isManual: Boolean) : AppUpdateState
    data class Available(
        val release: GithubRelease,
        val versionLabel: String,
    ) : AppUpdateState

    data class Downloading(
        val release: GithubRelease,
        val versionLabel: String,
        val progressPercent: Int?,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : AppUpdateState

    data class Verifying(
        val release: GithubRelease,
        val versionLabel: String,
    ) : AppUpdateState

    data class ReadyToInstall(
        val release: GithubRelease,
        val versionLabel: String,
        val apkFile: File,
    ) : AppUpdateState

    data class Error(
        val reason: UpdateErrorReason,
        val detail: String? = null,
        val isChecksumError: Boolean = false,
        val isManual: Boolean = true,
    ) : AppUpdateState
}

/**
 * Coordinates in-app GitHub Releases update checks, 12-hour startup throttling, APK download,
 * SHA-256 verification, and install handoff.
 */
class AppUpdateManager(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    val releaseClient: GithubReleaseClient = GithubReleaseClient(),
    val apkDownloader: ApkDownloader = ApkDownloader(context, releaseClient.httpClient),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private var downloadJob: Job? = null

    fun cleanOldApks() {
        scope.launch(Dispatchers.IO) {
            apkDownloader.cleanOldUpdates()
        }
    }

    fun checkOnLaunchIfDue() {
        scope.launch {
            val settings = settingsRepository.current()
            if (!settings.appUpdateAutoCheck) return@launch
            val now = System.currentTimeMillis()
            if (now - settings.appUpdateLastCheckedAt < LAUNCH_THROTTLE_MS) return@launch
            checkForUpdates(manual = false)
        }
    }

    fun checkForUpdates(manual: Boolean) {
        if (_state.value is AppUpdateState.Checking || _state.value is AppUpdateState.Downloading) return
        scope.launch {
            val settings = settingsRepository.current()
            if (manual) {
                _state.value = AppUpdateState.Checking
            }
            val result = releaseClient.checkLatestRelease(
                includePrereleases = settings.appUpdateIncludePrereleases,
            )
            settingsRepository.setAppUpdateLastCheckedAt(System.currentTimeMillis())

            when (result) {
                is ReleaseCheckResult.UpdateAvailable -> {
                    val skipped = settings.appUpdateSkippedVersion
                    if (!manual && !skipped.isNullOrBlank() &&
                        skipped.equals(result.release.tagName, ignoreCase = true)
                    ) {
                        _state.value = AppUpdateState.Idle
                    } else {
                        _state.value = AppUpdateState.Available(
                            release = result.release,
                            versionLabel = result.versionLabel,
                        )
                    }
                }
                is ReleaseCheckResult.UpToDate -> {
                    _state.value = if (manual) {
                        AppUpdateState.UpToDate(result.latestTag, isManual = true)
                    } else {
                        AppUpdateState.Idle
                    }
                }
                is ReleaseCheckResult.Error -> {
                    _state.value = if (manual) {
                        AppUpdateState.Error(
                            reason = result.reason,
                            detail = result.detail,
                            isManual = true,
                        )
                    } else {
                        AppUpdateState.Idle
                    }
                }
            }
        }
    }

    fun startDownload(release: GithubRelease, versionLabel: String) {
        val apkAsset = release.selectedApk ?: run {
            _state.value = AppUpdateState.Error(UpdateErrorReason.NO_APK_ASSET)
            return
        }
        downloadJob?.cancel()
        downloadJob = scope.launch {
            _state.value = AppUpdateState.Downloading(
                release = release,
                versionLabel = versionLabel,
                progressPercent = null,
                downloadedBytes = 0L,
                totalBytes = apkAsset.sizeBytes,
            )
            DownloadNotifications.postAppUpdateProgress(context, versionLabel, null)

            try {
                val expectedSha256 = releaseClient.fetchExpectedSha256(apkAsset, release.sha256AssetUrl)
                var lastNotifPct = -1
                val file = apkDownloader.downloadAndVerify(
                    asset = apkAsset,
                    expectedSha256 = expectedSha256,
                    onProgress = { downloaded, total ->
                        val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else null
                        _state.value = AppUpdateState.Downloading(
                            release = release,
                            versionLabel = versionLabel,
                            progressPercent = pct,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                        )
                        if (pct != null && (pct - lastNotifPct >= 5 || pct == 100)) {
                            lastNotifPct = pct
                            DownloadNotifications.postAppUpdateProgress(context, versionLabel, pct)
                        }
                    },
                    onVerifying = {
                        _state.value = AppUpdateState.Verifying(release, versionLabel)
                    },
                )
                DownloadNotifications.clearAppUpdateProgress(context)
                _state.value = AppUpdateState.ReadyToInstall(
                    release = release,
                    versionLabel = versionLabel,
                    apkFile = file,
                )
            } catch (_: CancellationException) {
                DownloadNotifications.clearAppUpdateProgress(context)
                _state.value = AppUpdateState.Available(release, versionLabel)
            } catch (e: ChecksumMismatchException) {
                DownloadNotifications.clearAppUpdateProgress(context)
                _state.value = AppUpdateState.Error(
                    reason = UpdateErrorReason.UNKNOWN,
                    detail = e.message,
                    isChecksumError = true,
                    isManual = true,
                )
            } catch (e: Exception) {
                DownloadNotifications.clearAppUpdateProgress(context)
                _state.value = AppUpdateState.Error(
                    reason = UpdateErrorReason.NETWORK,
                    detail = e.message,
                    isManual = true,
                )
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        DownloadNotifications.clearAppUpdateProgress(context)
    }

    fun skipVersion(tagName: String) {
        scope.launch {
            settingsRepository.setAppUpdateSkippedVersion(tagName)
        }
        _state.value = AppUpdateState.Idle
    }

    fun dismiss() {
        if (_state.value !is AppUpdateState.Downloading && _state.value !is AppUpdateState.Verifying) {
            _state.value = AppUpdateState.Idle
        }
    }

    companion object {
        private const val LAUNCH_THROTTLE_MS = 12L * 60L * 60L * 1000L
    }
}
