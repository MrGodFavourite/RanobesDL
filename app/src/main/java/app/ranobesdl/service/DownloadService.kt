package app.ranobesdl.service

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.ranobesdl.R
import app.ranobesdl.RanobesApp
import app.ranobesdl.core.epub.EpubBuilder
import app.ranobesdl.core.network.CaptchaCancelled
import app.ranobesdl.core.network.ChallengeException
import app.ranobesdl.core.network.ChapterContent
import app.ranobesdl.core.network.EmbeddedImage
import app.ranobesdl.core.network.ListPageChapter
import app.ranobesdl.core.network.NoInternetException
import app.ranobesdl.core.network.NovelInfo
import app.ranobesdl.core.network.RanobesParser
import app.ranobesdl.core.network.RateLimitException
import app.ranobesdl.core.network.StorageFullException
import app.ranobesdl.data.db.DownloadJobEntity
import app.ranobesdl.data.db.DownloadStatus
import app.ranobesdl.data.db.LibraryBookEntity
import app.ranobesdl.data.db.SkippedChapterEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException

class DownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var queueLoopJob: Job? = null
    private var activeTaskJob: Job? = null

    @Volatile
    private var activeJobId: Long = -1L

    @Volatile
    private var pauseRequestedForJobId: Long = -1L

    @Volatile
    private var cancelRequestedForJobId: Long = -1L

    private val container get() = (application as RanobesApp).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        DownloadNotifications.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                val jobId = intent.getLongExtra(EXTRA_JOB_ID, -1L)
                if (jobId > 0L) handlePause(jobId)
            }
            ACTION_CANCEL -> {
                val jobId = intent.getLongExtra(EXTRA_JOB_ID, -1L)
                if (jobId > 0L) handleCancel(jobId)
            }
            else -> {
                startForegroundSafe(
                    jobId = activeJobId.coerceAtLeast(1L),
                    title = getString(R.string.app_name),
                    text = getString(R.string.notif_fetching_list_text),
                    progress = 0,
                    max = 0,
                    indeterminate = true,
                )
                ensureQueueRunning()
            }
        }
        return START_NOT_STICKY
    }

    private fun handlePause(jobId: Long) {
        if (activeJobId == jobId) {
            pauseRequestedForJobId = jobId
            DownloadCoordinator.cancelAllForJob(jobId)
            activeTaskJob?.cancel()
        } else {
            serviceScope.launch {
                container.downloadDao.updateStatus(jobId, DownloadStatus.PAUSED)
            }
        }
    }

    private fun handleCancel(jobId: Long) {
        if (activeJobId == jobId) {
            cancelRequestedForJobId = jobId
            DownloadCoordinator.cancelAllForJob(jobId)
            activeTaskJob?.cancel()
        } else {
            serviceScope.launch {
                container.downloadDao.updateStatus(jobId, DownloadStatus.CANCELLED)
            }
        }
    }

    private fun ensureQueueRunning() {
        if (queueLoopJob?.isActive == true) return
        queueLoopJob = serviceScope.launch {
            while (isActive) {
                val nextJob = container.downloadDao.getNextQueued() ?: break
                activeJobId = nextJob.id
                pauseRequestedForJobId = -1L
                cancelRequestedForJobId = -1L

                val jobTask = launch { runSingleJob(nextJob) }
                activeTaskJob = jobTask
                jobTask.join()
                activeTaskJob = null
                activeJobId = -1L
            }
            ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private suspend fun runSingleJob(initialJob: DownloadJobEntity) {
        val dao = container.downloadDao
        val cache = container.chapterCache
        val client = container.ranobesClient
        val storage = container.epubStorage
        val tracker = container.trackerRepository
        val settings = container.settingsRepository.current()
        val jobId = initialJob.id

        try {
            storage.checkStorageSpace()
            dao.updateStatus(jobId, DownloadStatus.FETCHING_LIST)
            updateForegroundNotification(
                jobId = jobId,
                title = initialJob.title,
                text = getString(R.string.notif_fetching_list_text),
                progress = 0,
                max = 0,
                indeterminate = true,
            )

            // 1. Fetch chronological chapter list and reconcile into the Novel Tracker by URL
            val remoteChapters = fetchAllChapters(
                jobId = jobId,
                novelTitle = initialJob.title,
                listUrl = initialJob.listUrl,
                delayMs = settings.requestDelayMs,
            )
            if (remoteChapters.isEmpty()) throw IOException(getString(R.string.error_no_chapters))

            val novelInfo = NovelInfo(
                url = initialJob.novelUrl,
                title = initialJob.title,
                author = initialJob.author,
                coverUrl = initialJob.coverUrl,
                listUrl = initialJob.listUrl,
            )
            val trackedNovel = tracker.ensureTrackedNovel(
                info = novelInfo,
                totalChapters = remoteChapters.size,
            )
            tracker.reconcileChapterList(
                novelId = trackedNovel.id,
                novelTitle = initialJob.title,
                chronologicalChapters = remoteChapters,
                markNewlyDiscovered = false,
            )

            val explicitTargets = initialJob.targetChapterNumbersCsv
                ?.split(",")
                ?.mapNotNull { it.trim().toIntOrNull() }
                ?.filter { it in 1..remoteChapters.size }
                ?.distinct()
                ?.sorted()
                ?.takeIf { it.isNotEmpty() }

            val targetNumbers: List<Int> = explicitTargets ?: run {
                val from = initialJob.fromChapter.coerceAtLeast(1)
                val last = initialJob.toChapter.coerceAtMost(remoteChapters.size).coerceAtLeast(from)
                (from..last).toList()
            }
            val from = targetNumbers.first()
            val last = targetNumbers.last()
            val totalCount = targetNumbers.size

            dao.clearSkippedForJob(jobId)
            dao.updateStatus(jobId, DownloadStatus.DOWNLOADING)
            dao.updateProgress(jobId, done = 0, total = totalCount, skipped = 0, etaSeconds = null)

            val chapters = ArrayList<ChapterContent>(totalCount)
            val embeddedImages = LinkedHashMap<String, EmbeddedImage>()
            var skippedCount = 0
            var networkFetchedCount = 0
            var totalNetworkMs = 0L

            // 2. Download chapters with cache resume, inline images, and tracker sync
            targetNumbers.forEachIndexed { doneIndex, chapterNum ->
                if (pauseRequestedForJobId == jobId || cancelRequestedForJobId == jobId) {
                    throw CancellationException()
                }
                val remaining = totalCount - doneIndex
                val etaSec = if (networkFetchedCount > 0) {
                    ((totalNetworkMs / networkFetchedCount) * remaining) / 1000L
                } else {
                    null
                }

                dao.updateProgress(
                    id = jobId,
                    done = doneIndex,
                    total = totalCount,
                    skipped = skippedCount,
                    etaSeconds = etaSec,
                )
                val etaLabel = DownloadNotifications.formatEta(etaSec)
                    .ifEmpty { getString(R.string.downloads_eta_calculating) }
                updateForegroundNotification(
                    jobId = jobId,
                    title = initialJob.title,
                    text = getString(R.string.notif_downloading_text, doneIndex + 1, totalCount, etaLabel),
                    progress = doneIndex,
                    max = totalCount,
                    indeterminate = false,
                )

                val remoteItem = remoteChapters[chapterNum - 1]
                val chapterUrl = remoteItem.url
                val cached = cache.readChapter(initialJob.title, chapterUrl, chapterNum)
                val chapter = if (cached != null) {
                    tracker.markChapterDownloaded(
                        novelId = trackedNovel.id,
                        chapterUrl = chapterUrl,
                        chapterNumber = chapterNum,
                        title = cached.title.ifBlank { remoteItem.title },
                    )
                    cached
                } else {
                    val startMs = System.currentTimeMillis()
                    val html = try {
                        fetchWithRetry(jobId, initialJob.title, chapterUrl, settings.requestDelayMs)
                    } catch (e: IOException) {
                        if (e is NoInternetException || e is CaptchaCancelled || e is StorageFullException) {
                            throw e
                        }
                        skippedCount++
                        val reason = e.message ?: "Network error"
                        dao.insertSkipped(
                            SkippedChapterEntity(
                                jobId = jobId,
                                chapterNumber = chapterNum,
                                chapterUrl = chapterUrl,
                                reason = reason,
                            )
                        )
                        tracker.markChapterFailed(trackedNovel.id, chapterUrl, chapterNum, reason)
                        return@forEachIndexed
                    }
                    totalNetworkMs += (System.currentTimeMillis() - startMs).coerceAtLeast(200L)
                    networkFetchedCount++

                    val parsed = RanobesParser.parseChapter(html, chapterUrl)?.copy(number = chapterNum)
                    if (parsed == null) {
                        skippedCount++
                        val reason = "Empty or unreadable chapter body"
                        dao.insertSkipped(
                            SkippedChapterEntity(
                                jobId = jobId,
                                chapterNumber = chapterNum,
                                chapterUrl = chapterUrl,
                                reason = reason,
                            )
                        )
                        tracker.markChapterFailed(trackedNovel.id, chapterUrl, chapterNum, reason)
                        return@forEachIndexed
                    }
                    cache.writeChapter(initialJob.title, chapterUrl, parsed)
                    tracker.markChapterDownloaded(
                        novelId = trackedNovel.id,
                        chapterUrl = chapterUrl,
                        chapterNumber = chapterNum,
                        title = parsed.title.ifBlank { remoteItem.title },
                    )
                    parsed
                }

                // Download or load cached inline images for this chapter
                for (imgUrl in chapter.imageUrls) {
                    if (embeddedImages.containsKey(imgUrl)) continue
                    val cachedImg = cache.readImage(initialJob.title, imgUrl)
                    if (cachedImg != null) {
                        embeddedImages[imgUrl] = cachedImg
                    } else {
                        val downloaded = client.bytes(imgUrl, referer = chapterUrl)
                        if (downloaded != null) {
                            val savedImg = cache.writeImage(
                                novelTitle = initialJob.title,
                                imageUrl = imgUrl,
                                bytes = downloaded.first,
                                ext = downloaded.second,
                            )
                            embeddedImages[imgUrl] = savedImg
                        }
                    }
                }
                chapters += chapter
            }

            if (chapters.isEmpty()) {
                throw IOException(getString(R.string.error_no_chapters))
            }

            // 3. Build EPUB & save to MediaStore Downloads or SAF folder
            dao.updateStatus(jobId, DownloadStatus.BUILDING_EPUB)
            dao.updateProgress(jobId, done = totalCount, total = totalCount, skipped = skippedCount, etaSeconds = 0L)
            updateForegroundNotification(
                jobId = jobId,
                title = initialJob.title,
                text = getString(R.string.notif_building_text),
                progress = totalCount,
                max = totalCount,
                indeterminate = true,
            )

            val coverPair = initialJob.coverUrl?.let { client.bytes(it, referer = initialJob.novelUrl) }
            val localCoverPath = coverPair?.let { cache.saveCoverLocally(initialJob.title, it.first, it.second) }
            if (localCoverPath != null) {
                tracker.ensureTrackedNovel(novelInfo, remoteChapters.size, localCoverPath)
            }

            val suggestedName = "${EpubBuilder.slug(initialJob.title)}_${from}-${last}.epub"
            val saved = storage.saveEpub(
                suggestedFileName = suggestedName,
                customFolderTreeUri = settings.saveFolderUri,
            ) { out ->
                EpubBuilder.write(
                    out = out,
                    novel = novelInfo,
                    chapters = chapters,
                    cover = coverPair,
                    chapterImages = embeddedImages,
                )
            }

            val completedJob = (dao.getById(jobId) ?: initialJob).copy(
                completedChapters = totalCount,
                totalToDownload = totalCount,
                skippedCount = skippedCount,
                status = DownloadStatus.COMPLETED,
                errorMessage = null,
                captchaUrl = null,
                etaSeconds = null,
                outputUri = saved.uri,
                outputFileName = saved.displayName,
                updatedAt = System.currentTimeMillis(),
            )
            dao.update(completedJob)

            val locationLabel = settings.saveFolderLabel ?: getString(R.string.settings_save_folder_default)
            tracker.recordGeneratedEpub(
                novelId = trackedNovel.id,
                fromChapter = from,
                toChapter = last,
                fileUri = saved.uri,
                fileName = saved.displayName,
                fileSizeBytes = saved.sizeBytes,
                locationLabel = locationLabel,
            )

            container.libraryDao.insert(
                LibraryBookEntity(
                    novelUrl = initialJob.novelUrl,
                    listUrl = initialJob.listUrl,
                    title = initialJob.title,
                    author = initialJob.author,
                    coverUrl = initialJob.coverUrl,
                    localCoverPath = localCoverPath,
                    fromChapter = from,
                    toChapter = last,
                    totalChaptersOnSite = remoteChapters.size,
                    fileUri = saved.uri,
                    fileName = saved.displayName,
                    fileSizeBytes = saved.sizeBytes,
                )
            )

            DownloadNotifications.clearJobAlert(this, jobId)
            DownloadNotifications.postCompleted(this, jobId, initialJob.title, chapters.size)
        } catch (e: CancellationException) {
            val targetStatus = when {
                cancelRequestedForJobId == jobId -> DownloadStatus.CANCELLED
                pauseRequestedForJobId == jobId -> DownloadStatus.PAUSED
                else -> DownloadStatus.PAUSED
            }
            dao.updateStatus(jobId, targetStatus)
            DownloadNotifications.clearJobAlert(this, jobId)
        } catch (e: CaptchaCancelled) {
            dao.updateStatus(jobId, DownloadStatus.PAUSED, error = getString(R.string.error_captcha_cancelled))
            DownloadNotifications.clearJobAlert(this, jobId)
        } catch (e: NoInternetException) {
            val msg = getString(R.string.error_no_internet)
            dao.updateStatus(jobId, DownloadStatus.FAILED, error = msg)
            DownloadNotifications.postFailed(this, jobId, initialJob.title, msg)
        } catch (e: StorageFullException) {
            val msg = getString(R.string.error_storage_full)
            dao.updateStatus(jobId, DownloadStatus.FAILED, error = msg)
            DownloadNotifications.postFailed(this, jobId, initialJob.title, msg)
        } catch (e: Exception) {
            val msg = e.message ?: getString(R.string.error_generic, "Unknown error")
            dao.updateStatus(jobId, DownloadStatus.FAILED, error = msg)
            DownloadNotifications.postFailed(this, jobId, initialJob.title, msg)
        }
    }

    private suspend fun fetchAllChapters(
        jobId: Long,
        novelTitle: String,
        listUrl: String,
        delayMs: Long,
    ): List<ListPageChapter> {
        val base = listUrl.trimEnd('/')
        val firstHtml = fetchWithRetry(jobId, novelTitle, "$base/", delayMs)
        val firstPage = RanobesParser.parseListPage(firstHtml, "$base/")
            ?: throw IOException("Chapter list not readable")

        val perPage = mutableListOf(firstPage.chapters)
        for (p in 2..firstPage.pagesCount) {
            if (pauseRequestedForJobId == jobId || cancelRequestedForJobId == jobId) {
                throw CancellationException()
            }
            updateForegroundNotification(
                jobId = jobId,
                title = novelTitle,
                text = "${getString(R.string.notif_fetching_list_text)} ($p/${firstPage.pagesCount})",
                progress = p,
                max = firstPage.pagesCount,
                indeterminate = false,
            )
            val pageHtml = fetchWithRetry(jobId, novelTitle, "$base/page/$p/", delayMs)
            val parsed = RanobesParser.parseListPage(pageHtml, "$base/page/$p/")
                ?: throw IOException("List page $p not readable")
            perPage += parsed.chapters
        }

        // Page 1 = newest chapters, last page = oldest; rows within each page are newest-first
        val seen = HashSet<String>()
        return perPage.asReversed().flatMap { it.asReversed() }.filter { seen.add(it.url) }
    }

    private suspend fun fetchWithRetry(
        jobId: Long,
        novelTitle: String,
        url: String,
        delayMs: Long,
    ): String {
        val dao = container.downloadDao
        val client = container.ranobesClient
        var captchaTries = 0
        var rateTries = 0

        while (true) {
            if (pauseRequestedForJobId == jobId || cancelRequestedForJobId == jobId) {
                throw CancellationException()
            }
            try {
                val body = client.get(url)
                delay(delayMs)
                return body
            } catch (e: ChallengeException) {
                if (++captchaTries > 3) {
                    throw IOException("Still blocked after 3 security checks")
                }
                dao.updateStatus(
                    id = jobId,
                    status = DownloadStatus.WAITING_CAPTCHA,
                    captchaUrl = e.url,
                )
                DownloadNotifications.postCaptchaAlert(this, jobId, novelTitle, e.url)
                val solved = DownloadCoordinator.awaitCaptcha(jobId)
                DownloadNotifications.clearJobAlert(this, jobId)
                if (!solved) throw CaptchaCancelled()
                dao.updateStatus(jobId, DownloadStatus.DOWNLOADING, captchaUrl = null)
            } catch (e: RateLimitException) {
                if (++rateTries > 5) {
                    throw IOException(getString(R.string.error_rate_limited))
                }
                val waitSec = 15L * rateTries
                dao.updateStatus(
                    id = jobId,
                    status = DownloadStatus.RATE_LIMITED,
                    detail = "${waitSec}s",
                )
                delay(waitSec * 1000L)
                dao.updateStatus(jobId, DownloadStatus.DOWNLOADING)
            }
        }
    }

    private fun startForegroundSafe(
        jobId: Long,
        title: String,
        text: String,
        progress: Int,
        max: Int,
        indeterminate: Boolean,
    ) {
        val notification = DownloadNotifications.buildProgressNotification(
            context = this,
            jobId = jobId,
            title = title,
            contentText = text,
            progress = progress,
            max = max,
            indeterminate = indeterminate,
        )
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            DownloadNotifications.FOREGROUND_NOTIFICATION_ID,
            notification,
            fgType,
        )
    }

    private fun updateForegroundNotification(
        jobId: Long,
        title: String,
        text: String,
        progress: Int,
        max: Int,
        indeterminate: Boolean,
    ) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(
            DownloadNotifications.FOREGROUND_NOTIFICATION_ID,
            DownloadNotifications.buildProgressNotification(
                context = this,
                jobId = jobId,
                title = title,
                contentText = text,
                progress = progress,
                max = max,
                indeterminate = indeterminate,
            ),
        )
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_START_QUEUE = "app.ranobesdl.action.START_QUEUE"
        private const val ACTION_PAUSE = "app.ranobesdl.action.PAUSE"
        private const val ACTION_CANCEL = "app.ranobesdl.action.CANCEL"
        private const val EXTRA_JOB_ID = "extra_job_id"

        fun startQueue(context: Context) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_START_QUEUE
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun pauseIntent(context: Context, jobId: Long): Intent =
            Intent(context, DownloadService::class.java).apply {
                action = ACTION_PAUSE
                putExtra(EXTRA_JOB_ID, jobId)
            }

        fun cancelIntent(context: Context, jobId: Long): Intent =
            Intent(context, DownloadService::class.java).apply {
                action = ACTION_CANCEL
                putExtra(EXTRA_JOB_ID, jobId)
            }

        fun pause(context: Context, jobId: Long) {
            context.startService(pauseIntent(context, jobId))
        }

        fun cancel(context: Context, jobId: Long) {
            context.startService(cancelIntent(context, jobId))
        }
    }
}
