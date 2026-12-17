package app.ranobesdl.service

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.ranobesdl.RanobesApp
import app.ranobesdl.core.update.ReleaseCheckResult
import java.util.concurrent.TimeUnit

/**
 * Daily background worker that checks GitHub Releases for a newer Ranobes DL APK
 * and posts a notification when an unskipped update is available.
 * Kept intentionally separate from [UpdateCheckWorker] (novel chapter updates).
 */
class AppUpdateWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? RanobesApp ?: return Result.success()
        val container = app.container
        val settings = container.settingsRepository.current()
        if (!settings.appUpdateAutoCheck) return Result.success()

        val result = container.appUpdateManager.releaseClient.checkLatestRelease(
            includePrereleases = settings.appUpdateIncludePrereleases,
        )
        container.settingsRepository.setAppUpdateLastCheckedAt(System.currentTimeMillis())

        if (result is ReleaseCheckResult.UpdateAvailable) {
            val skipped = settings.appUpdateSkippedVersion
            if (skipped.isNullOrBlank() || !skipped.equals(result.release.tagName, ignoreCase = true)) {
                DownloadNotifications.ensureChannels(applicationContext)
                DownloadNotifications.postAppUpdateAvailable(applicationContext, result.versionLabel)
            }
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "ranobesdl_app_update_check"

        fun syncSchedule(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(UNIQUE_WORK_NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<AppUpdateWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
