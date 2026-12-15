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
import java.util.concurrent.TimeUnit

/**
 * Optional daily background worker checking tracked novels for new chapters.
 * Honors configured request delays and rate-limit backoff; if a security check
 * appears, stops cleanly and notifies the user to open the app.
 */
class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? RanobesApp ?: return Result.failure()
        val container = app.container
        DownloadNotifications.ensureChannels(applicationContext)

        val summary = container.trackerRepository.checkAllNovelsForUpdates()
        container.settingsRepository.setLastBackgroundCheckAt(System.currentTimeMillis())

        if (summary.challengeUrl != null) {
            DownloadNotifications.postUpdateCheckChallengeNeeded(
                context = applicationContext,
                novelTitle = summary.challengeNovelTitle,
            )
        }
        if (summary.totalNewChapters > 0) {
            DownloadNotifications.postUpdatesFound(
                context = applicationContext,
                novelsUpdated = summary.novelsWithUpdates,
                totalNewChapters = summary.totalNewChapters,
            )
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "ranobesdl_daily_update_check"

        fun syncSchedule(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (enabled) {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(24, TimeUnit.HOURS)
                    .setConstraints(constraints)
                    .build()
                wm.enqueueUniquePeriodicWork(
                    UNIQUE_WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    request,
                )
            } else {
                wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            }
        }
    }
}
