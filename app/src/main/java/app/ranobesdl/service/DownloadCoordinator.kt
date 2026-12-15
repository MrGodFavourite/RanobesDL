package app.ranobesdl.service

import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

/**
 * Bridges background download tasks (or foreground preview fetches) with CaptchaActivity.
 * When a job hits a security check, it suspends on [awaitCaptcha]; CaptchaActivity completes
 * the deferred with true (solved) or false (cancelled).
 */
object DownloadCoordinator {
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<Boolean>>()

    suspend fun awaitCaptcha(jobId: Long): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        pending.put(jobId, deferred)?.cancel()
        return try {
            deferred.await()
        } finally {
            pending.remove(jobId, deferred)
        }
    }

    fun completeCaptcha(jobId: Long, solved: Boolean) {
        pending.remove(jobId)?.complete(solved)
    }

    fun cancelAllForJob(jobId: Long) {
        pending.remove(jobId)?.cancel()
    }
}
