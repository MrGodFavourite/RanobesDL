package app.ranobesdl.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import app.ranobesdl.CaptchaActivity
import app.ranobesdl.MainActivity
import app.ranobesdl.R

object DownloadNotifications {
    const val CHANNEL_PROGRESS = "downloads_progress"
    const val CHANNEL_ALERTS = "downloads_alerts"
    const val CHANNEL_TTS = "tts_playback"
    const val CHANNEL_UPDATES = "library_updates"

    const val FOREGROUND_NOTIFICATION_ID = 1001
    const val TTS_NOTIFICATION_ID = 1002
    private const val ALERT_BASE_ID = 2000
    private const val UPDATE_SUMMARY_ID = 3001
    private const val UPDATE_CHALLENGE_ID = 3002
    private const val APP_UPDATE_AVAILABLE_ID = 3003
    private const val APP_UPDATE_PROGRESS_ID = 3004

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val progressChannel = NotificationChannel(
            CHANNEL_PROGRESS,
            context.getString(R.string.notif_channel_progress_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notif_channel_progress_desc)
            setShowBadge(false)
        }
        val alertsChannel = NotificationChannel(
            CHANNEL_ALERTS,
            context.getString(R.string.notif_channel_alerts_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notif_channel_alerts_desc)
        }
        val ttsChannel = NotificationChannel(
            CHANNEL_TTS,
            context.getString(R.string.notif_channel_tts_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notif_channel_tts_desc)
            setShowBadge(false)
        }
        val updatesChannel = NotificationChannel(
            CHANNEL_UPDATES,
            context.getString(R.string.notif_channel_updates_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notif_channel_updates_desc)
        }

        nm.createNotificationChannel(progressChannel)
        nm.createNotificationChannel(alertsChannel)
        nm.createNotificationChannel(ttsChannel)
        nm.createNotificationChannel(updatesChannel)
    }

    fun buildProgressNotification(
        context: Context,
        jobId: Long,
        title: String,
        contentText: String,
        progress: Int,
        max: Int,
        indeterminate: Boolean,
    ): Notification {
        val openDownloads = PendingIntent.getActivity(
            context,
            100,
            Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_NAV_DEST, MainActivity.DEST_DOWNLOADS)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val pauseIntent = PendingIntent.getService(
            context,
            200 + jobId.toInt(),
            DownloadService.pauseIntent(context, jobId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val cancelIntent = PendingIntent.getService(
            context,
            300 + jobId.toInt(),
            DownloadService.cancelIntent(context, jobId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(context.getString(R.string.notif_downloading_title, title))
            .setContentText(contentText)
            .setContentIntent(openDownloads)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(max, progress, indeterminate)
            .addAction(0, context.getString(R.string.notif_action_pause), pauseIntent)
            .addAction(0, context.getString(R.string.notif_action_cancel), cancelIntent)
            .build()
    }

    fun postCaptchaAlert(context: Context, jobId: Long, novelTitle: String, url: String) {
        val solveIntent = PendingIntent.getActivity(
            context,
            400 + jobId.toInt(),
            CaptchaActivity.createIntent(context, url = url, jobId = jobId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(context.getString(R.string.notif_captcha_title))
            .setContentText(context.getString(R.string.notif_captcha_text, novelTitle))
            .setContentIntent(solveIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, context.getString(R.string.notif_action_solve), solveIntent)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(ALERT_BASE_ID + jobId.toInt(), notification)
    }

    fun clearJobAlert(context: Context, jobId: Long) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(ALERT_BASE_ID + jobId.toInt())
    }

    fun postCompleted(context: Context, jobId: Long, novelTitle: String, chapterCount: Int) {
        val openLibrary = PendingIntent.getActivity(
            context,
            500 + jobId.toInt(),
            Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_NAV_DEST, MainActivity.DEST_LIBRARY)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(context.getString(R.string.notif_completed_title))
            .setContentText(context.getString(R.string.notif_completed_text, novelTitle, chapterCount))
            .setContentIntent(openLibrary)
            .setAutoCancel(true)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(ALERT_BASE_ID + jobId.toInt(), notification)
    }

    fun postFailed(context: Context, jobId: Long, novelTitle: String, errorText: String) {
        val openDownloads = PendingIntent.getActivity(
            context,
            600 + jobId.toInt(),
            Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_NAV_DEST, MainActivity.DEST_DOWNLOADS)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(context.getString(R.string.notif_failed_title))
            .setContentText("$novelTitle — $errorText")
            .setContentIntent(openDownloads)
            .setAutoCancel(true)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(ALERT_BASE_ID + jobId.toInt(), notification)
    }

    fun postUpdatesFound(context: Context, novelsUpdated: Int, totalNewChapters: Int) {
        val openLibrary = PendingIntent.getActivity(
            context,
            701,
            Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_NAV_DEST, MainActivity.DEST_LIBRARY)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(context.getString(R.string.notif_updates_title))
            .setContentText(context.getString(R.string.notif_updates_text, totalNewChapters, novelsUpdated))
            .setContentIntent(openLibrary)
            .setAutoCancel(true)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(UPDATE_SUMMARY_ID, notification)
    }

    fun postUpdateCheckChallengeNeeded(context: Context, novelTitle: String?) {
        val openBrowse = PendingIntent.getActivity(
            context,
            702,
            Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_NAV_DEST, MainActivity.DEST_BROWSE)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = if (!novelTitle.isNullOrBlank()) {
            context.getString(R.string.notif_update_challenge_text_named, novelTitle)
        } else {
            context.getString(R.string.notif_update_challenge_text)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(context.getString(R.string.notif_update_challenge_title))
            .setContentText(text)
            .setContentIntent(openBrowse)
            .setAutoCancel(true)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(UPDATE_CHALLENGE_ID, notification)
    }

    fun postAppUpdateAvailable(context: Context, versionLabel: String) {
        val openSettings = PendingIntent.getActivity(
            context,
            703,
            Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_NAV_DEST, MainActivity.DEST_SETTINGS)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(context.getString(R.string.notif_app_update_title, versionLabel))
            .setContentText(context.getString(R.string.notif_app_update_text))
            .setContentIntent(openSettings)
            .setAutoCancel(true)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(APP_UPDATE_AVAILABLE_ID, notification)
    }

    fun postAppUpdateProgress(context: Context, versionLabel: String, progressPercent: Int?) {
        val openSettings = PendingIntent.getActivity(
            context,
            704,
            Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_NAV_DEST, MainActivity.DEST_SETTINGS)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val indeterminate = progressPercent == null
        val pct = (progressPercent ?: 0).coerceIn(0, 100)
        val contentText = if (indeterminate) {
            context.getString(R.string.update_downloading_indeterminate)
        } else {
            context.getString(R.string.update_downloading, pct)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(context.getString(R.string.notif_app_update_downloading, versionLabel))
            .setContentText(contentText)
            .setContentIntent(openSettings)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, pct, indeterminate)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(APP_UPDATE_PROGRESS_ID, notification)
    }

    fun clearAppUpdateProgress(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(APP_UPDATE_PROGRESS_ID)
    }

    fun formatEta(seconds: Long?): String {
        if (seconds == null || seconds <= 0L) return ""
        val mins = seconds / 60
        val secs = seconds % 60
        return when {
            mins >= 60 -> "${mins / 60}h ${mins % 60}m"
            mins > 0 -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }
}
