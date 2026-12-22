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
import app.ranobesdl.core.network.DownloadRangePlanner
import app.ranobesdl.core.network.EmbeddedImage
import app.ranobesdl.core.network.LazyChapterListResolver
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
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

    /** Added to the request delay each time the site pushes back; reset for every job. */
    @Volatile
    private var slowdownMs: Long = 0L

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
                    text = getString(R.string.notif_preparing_text),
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
        slowdownMs = 0L

        try {
            storage.checkStorageSpace()

            val novelInfo = NovelInfo(
                url = initialJob.novelUrl,
                title = initialJob.title,
                author = initialJob.author,
                coverUrl = initialJob.coverUrl,
                listUrl = initialJob.listUrl,
            )
            val trackedNovel = tracker.ensureTrackedNovel(
                info = novelInfo,
                totalChapters = initialJob.totalRemoteChapters,
            )

            // Reuse any chapter URLs already persisted in Room from earlier runs or partial fetches.
            val savedChapters = tracker.getChapters(trackedNovel.id)
            val savedByNumber = HashMap<Int, ListPageChapter>(savedChapters.size)
            for (ch in savedChapters) {
                if (ch.chapterNumber >= 1 && ch.chapterUrl.startsWith("http")) {
                    savedByNumber[ch.chapterNumber] = ListPageChapter(
                        url = ch.chapterUrl,
                        title = ch.title,
                    )
                }
            }

            val baseListUrl = initialJob.listUrl.trimEnd('/')
            var currentStage = DownloadStatus.FETCHING_LIST

            val resolver = LazyChapterListResolver(
                fetchPage = { page ->
                    val pageUrl = if (page <= 1) "$baseListUrl/" else "$baseListUrl/page/$page/"
                    val html = fetchWithRetry(
                        jobId = jobId,
                        novelTitle = initialJob.title,
                        url = pageUrl,
                        delayMs = settings.requestDelayMs,
                        restoreStatus = currentStage,
                    )
                    RanobesParser.parseListPage(html, pageUrl)
                        ?: throw IOException("List page $page not readable")
                },
                onPageParsed = { _, numberedChapters, totalChapters ->
                    // Persist every list page to Room immediately so cancel/resume never loses it.
                    tracker.reconcileChapterRange(
                        novelId = trackedNovel.id,
                        novelTitle = initialJob.title,
                        numberedChapters = numberedChapters,
                        totalChaptersOnSite = totalChapters,
                        markNewlyDiscovered = false,
                    )
                },
                initialKnownChapters = savedByNumber,
            )

            // Parse explicit chapter list if present, otherwise use the user's [fromChapter..toChapter].
            val requestedExplicit = initialJob.targetChapterNumbersCsv
                ?.split(",")
                ?.mapNotNull { it.trim().toIntOrNull() }
                ?.filter { it >= 1 }
                ?.distinct()
                ?.sorted()
                ?.takeIf { it.isNotEmpty() }

            val requestedFrom = initialJob.fromChapter.coerceAtLeast(1)
            val requestedTo = initialJob.toChapter.coerceAtLeast(requestedFrom)
            val prelimTargets: List<Int> = requestedExplicit ?: (requestedFrom..requestedTo).toList()

            // Only fetch list page 1 upfront if at least one requested chapter is missing from Room.
            val allAlreadyKnown = prelimTargets.all { it in savedByNumber }
            val remoteTotal = if (allAlreadyKnown) {
                maxOf(initialJob.totalRemoteChapters, trackedNovel.totalChaptersOnSite, prelimTargets.last())
            } else {
                val checkingText = getString(R.string.notif_fetching_list_text)
                dao.updateStatus(jobId, DownloadStatus.FETCHING_LIST, detail = checkingText)
                updateForegroundNotification(
                    jobId = jobId,
                    title = initialJob.title,
                    text = checkingText,
                    progress = 0,
                    max = 0,
                    indeterminate = true,
                )
                val header = resolver.initialize(
                    fallbackTotal = maxOf(initialJob.totalRemoteChapters, trackedNovel.totalChaptersOnSite, prelimTargets.last()),
                )
                if (header.totalChapters <= 0) {
                    throw IOException(getString(R.string.error_no_chapters))
                }
                maxOf(header.totalChapters, prelimTargets.last().takeIf { allAlreadyKnown } ?: 0)
            }

            val planned = DownloadRangePlanner.planRange(
                fromChapter = requestedFrom,
                toChapter = requestedTo,
                explicitChapters = requestedExplicit,
                remoteTotalChapters = remoteTotal,
            ) ?: throw IOException(getString(R.string.error_no_chapters))

            val targetNumbers = planned.targets
            val from = planned.fromChapter
            val last = planned.toChapter
            val totalCount = targetNumbers.size

            // Pre-scan locally cached chapters in the chosen range so cancel/resume continues
            // directly from the first not-yet-downloaded chapter without re-fetching the list.
            val chaptersByNumber = HashMap<Int, ChapterContent>(totalCount)
            val cachedNumbers = HashSet<Int>()
            for (chapterNum in targetNumbers) {
                val known = savedByNumber[chapterNum] ?: continue
                val cached = cache.readChapter(initialJob.title, known.url, chapterNum)
                if (cached != null) {
                    chaptersByNumber[chapterNum] = cached
                    cachedNumbers += chapterNum
                }
            }

            val partition = DownloadRangePlanner.partitionResumeRange(targetNumbers, cachedNumbers)
            var doneCount = partition.initialDoneCount
            var skippedCount = 0
            var networkFetchedCount = 0
            var totalNetworkMs = 0L

            currentStage = DownloadStatus.DOWNLOADING
            dao.clearSkippedForJob(jobId)
            dao.updateStatus(jobId, DownloadStatus.DOWNLOADING, detail = null)
            dao.updateProgress(jobId, done = doneCount, total = totalCount, skipped = 0, etaSeconds = null)

            // Download only the pending (not-yet-cached) chapters in the chosen range.
            for (chapterNum in partition.pendingToDownload) {
                if (pauseRequestedForJobId == jobId || cancelRequestedForJobId == jobId) {
                    throw CancellationException()
                }

                val remaining = (totalCount - doneCount).coerceAtLeast(1)
                val etaSec = if (networkFetchedCount > 0) {
                    ((totalNetworkMs / networkFetchedCount) * remaining) / 1000L
                } else {
                    null
                }

                dao.updateProgress(
                    id = jobId,
                    done = doneCount,
                    total = totalCount,
                    skipped = skippedCount,
                    etaSeconds = etaSec,
                )
                val etaLabel = DownloadNotifications.formatEta(etaSec)
                    .ifEmpty { getString(R.string.downloads_eta_calculating) }
                updateForegroundNotification(
                    jobId = jobId,
                    title = initialJob.title,
                    text = getString(R.string.notif_downloading_text, doneCount, totalCount, etaLabel),
                    progress = doneCount,
                    max = totalCount,
                    indeterminate = false,
                )

                val remoteItem = resolver.resolveChapter(chapterNum)
                if (remoteItem == null) {
                    skippedCount++
                    doneCount++
                    val reason = "Chapter $chapterNum not found in chapter list"
                    dao.insertSkipped(
                        SkippedChapterEntity(
                            jobId = jobId,
                            chapterNumber = chapterNum,
                            chapterUrl = initialJob.listUrl,
                            reason = reason,
                        )
                    )
                    continue
                }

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
                        fetchWithRetry(
                            jobId = jobId,
                            novelTitle = initialJob.title,
                            url = chapterUrl,
                            delayMs = settings.requestDelayMs,
                            restoreStatus = DownloadStatus.DOWNLOADING,
                        )
                    } catch (e: IOException) {
                        if (e is NoInternetException || e is CaptchaCancelled || e is StorageFullException) {
                            throw e
                        }
                        skippedCount++
                        doneCount++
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
                        continue
                    }
                    totalNetworkMs += (System.currentTimeMillis() - startMs).coerceAtLeast(200L)
                    networkFetchedCount++

                    val parsed = RanobesParser.parseChapter(html, chapterUrl)?.copy(number = chapterNum)
                    if (parsed == null) {
                        skippedCount++
                        doneCount++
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
                        continue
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

                chaptersByNumber[chapterNum] = chapter
                doneCount++
            }

            // Assemble chapters in exact requested chronological order and load/fetch inline images.
            val chapters = targetNumbers.mapNotNull { chaptersByNumber[it] }
            if (chapters.isEmpty()) {
                throw IOException(getString(R.string.error_no_chapters))
            }

            val embeddedImages = LinkedHashMap<String, EmbeddedImage>()
            for (chapter in chapters) {
                val referer = savedByNumber[chapter.number]?.url ?: initialJob.novelUrl
                for (imgUrl in chapter.imageUrls) {
                    if (embeddedImages.containsKey(imgUrl)) continue
                    val cachedImg = cache.readImage(initialJob.title, imgUrl)
                    if (cachedImg != null) {
                        embeddedImages[imgUrl] = cachedImg
                    } else {
                        val downloaded = client.bytes(imgUrl, referer = referer)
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
            }

            // Build EPUB & save to MediaStore Downloads or SAF folder
            val buildingText = getString(R.string.notif_building_text)
            dao.updateStatus(jobId, DownloadStatus.BUILDING_EPUB, detail = buildingText)
            dao.updateProgress(jobId, done = totalCount, total = totalCount, skipped = skippedCount, etaSeconds = 0L)
            updateForegroundNotification(
                jobId = jobId,
                title = initialJob.title,
                text = buildingText,
                progress = totalCount,
                max = totalCount,
                indeterminate = true,
            )

            val finalRemoteTotal = maxOf(remoteTotal, resolver.currentTotalChapters())
            val coverPair = initialJob.coverUrl?.let { client.bytes(it, referer = initialJob.novelUrl) }
            val localCoverPath = coverPair?.let { cache.saveCoverLocally(initialJob.title, it.first, it.second) }
            if (localCoverPath != null) {
                tracker.ensureTrackedNovel(novelInfo, finalRemoteTotal, localCoverPath)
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
                totalRemoteChapters = finalRemoteTotal,
                completedChapters = totalCount,
                totalToDownload = totalCount,
                skippedCount = skippedCount,
                status = DownloadStatus.COMPLETED,
                statusDetail = null,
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
                    totalChaptersOnSite = finalRemoteTotal,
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
            dao.updateStatus(jobId, targetStatus, detail = null)
            DownloadNotifications.clearJobAlert(this, jobId)
        } catch (e: CaptchaCancelled) {
            dao.updateStatus(jobId, DownloadStatus.PAUSED, detail = null, error = getString(R.string.error_captcha_cancelled))
            DownloadNotifications.clearJobAlert(this, jobId)
        } catch (e: NoInternetException) {
            val msg = getString(R.string.error_no_internet)
            dao.updateStatus(jobId, DownloadStatus.FAILED, detail = null, error = msg)
            DownloadNotifications.postFailed(this, jobId, initialJob.title, msg)
        } catch (e: StorageFullException) {
            val msg = getString(R.string.error_storage_full)
            dao.updateStatus(jobId, DownloadStatus.FAILED, detail = null, error = msg)
            DownloadNotifications.postFailed(this, jobId, initialJob.title, msg)
        } catch (e: Exception) {
            val msg = e.message ?: getString(R.string.error_generic, "Unknown error")
            dao.updateStatus(jobId, DownloadStatus.FAILED, detail = null, error = msg)
            DownloadNotifications.postFailed(this, jobId, initialJob.title, msg)
        }
    }

    private enum class CaptchaWaitOutcome {
        SOLVED,
        CANCELLED,
        NEW_NETWORK,
    }

    private suspend fun awaitCaptchaOrNewNetwork(
        jobId: Long,
        genBefore: Long,
    ): CaptchaWaitOutcome = coroutineScope {
        val result = CompletableDeferred<CaptchaWaitOutcome>()
        val captchaJob = launch {
            val solved = DownloadCoordinator.awaitCaptcha(jobId)
            result.complete(if (solved) CaptchaWaitOutcome.SOLVED else CaptchaWaitOutcome.CANCELLED)
        }
        val networkJob = launch {
            val switched = container.ranobesClient.awaitNewNetwork(
                sinceGeneration = genBefore,
                timeoutMs = 24L * 60L * 60L * 1000L,
            )
            if (switched) {
                result.complete(CaptchaWaitOutcome.NEW_NETWORK)
                DownloadCoordinator.cancelAllForJob(jobId)
            }
        }
        try {
            result.await()
        } finally {
            captchaJob.cancel()
            networkJob.cancel()
        }
    }

    private suspend fun fetchWithRetry(
        jobId: Long,
        novelTitle: String,
        url: String,
        delayMs: Long,
        restoreStatus: DownloadStatus,
    ): String {
        val dao = container.downloadDao
        val client = container.ranobesClient
        var captchaTries = 0
        var rateTries = 0
        var reconnectTries = 0

        while (true) {
            if (pauseRequestedForJobId == jobId || cancelRequestedForJobId == jobId) {
                throw CancellationException()
            }
            val genBefore = client.networkGeneration.value
            try {
                val body = client.get(url)
                delay(delayMs + slowdownMs)
                return body
            } catch (e: NoInternetException) {
                if (++reconnectTries > 3) throw e
                val waitingText = getString(R.string.status_waiting_network)
                dao.updateStatus(
                    id = jobId,
                    status = DownloadStatus.RATE_LIMITED,
                    detail = waitingText,
                )
                updateForegroundNotification(
                    jobId = jobId,
                    title = novelTitle,
                    text = waitingText,
                    progress = 0,
                    max = 0,
                    indeterminate = true,
                )
                val backOnline = client.awaitOnline(timeoutMs = 45_000L)
                if (!backOnline) throw e
                rateTries = 0
                captchaTries = 0
                dao.updateStatus(jobId, restoreStatus, detail = null)
            } catch (e: ChallengeException) {
                slowDown()
                if (++captchaTries > 3) {
                    throw IOException("Still blocked after 3 security checks")
                }
                val captchaStatusText = getString(R.string.status_waiting_captcha)
                dao.updateStatus(
                    id = jobId,
                    status = DownloadStatus.WAITING_CAPTCHA,
                    detail = captchaStatusText,
                    captchaUrl = e.url,
                )
                updateForegroundNotification(
                    jobId = jobId,
                    title = novelTitle,
                    text = captchaStatusText,
                    progress = 0,
                    max = 0,
                    indeterminate = true,
                )
                DownloadNotifications.postCaptchaAlert(this, jobId, novelTitle, e.url)
                val outcome = awaitCaptchaOrNewNetwork(jobId, genBefore)
                DownloadNotifications.clearJobAlert(this, jobId)
                when (outcome) {
                    CaptchaWaitOutcome.NEW_NETWORK -> {
                        captchaTries = 0
                        rateTries = 0
                        dao.updateStatus(jobId, restoreStatus, detail = null, captchaUrl = null)
                    }
                    CaptchaWaitOutcome.SOLVED -> {
                        dao.updateStatus(jobId, restoreStatus, detail = null, captchaUrl = null)
                    }
                    CaptchaWaitOutcome.CANCELLED -> throw CaptchaCancelled()
                }
            } catch (e: RateLimitException) {
                slowDown()
                if (++rateTries > 5) {
                    throw IOException(getString(R.string.error_rate_limited))
                }
                val waitSec = 15L * rateTries
                val detail = getString(R.string.status_rate_limited_seconds, waitSec)
                dao.updateStatus(
                    id = jobId,
                    status = DownloadStatus.RATE_LIMITED,
                    detail = detail,
                )
                updateForegroundNotification(
                    jobId = jobId,
                    title = novelTitle,
                    text = detail,
                    progress = 0,
                    max = 0,
                    indeterminate = true,
                )
                val switchedNetwork = client.awaitNewNetwork(genBefore, waitSec * 1000L)
                if (switchedNetwork) {
                    rateTries = 0
                    captchaTries = 0
                }
                dao.updateStatus(jobId, restoreStatus, detail = null)
            }
        }
    }

    private fun slowDown() {
        slowdownMs = (slowdownMs + 1_000L).coerceAtMost(8_000L)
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
