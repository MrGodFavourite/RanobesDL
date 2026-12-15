package app.ranobesdl.data.repository

import android.content.Context
import app.ranobesdl.core.epub.ChapterCache
import app.ranobesdl.core.epub.EpubStorage
import app.ranobesdl.core.network.NovelPreview
import app.ranobesdl.core.network.RanobesClient
import app.ranobesdl.data.db.DownloadDao
import app.ranobesdl.data.db.DownloadJobEntity
import app.ranobesdl.data.db.DownloadStatus
import app.ranobesdl.data.db.LibraryBookEntity
import app.ranobesdl.data.db.LibraryDao
import app.ranobesdl.data.db.SkippedChapterEntity
import app.ranobesdl.data.db.TrackedNovelEntity
import app.ranobesdl.service.DownloadService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class DownloadRepository(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val libraryDao: LibraryDao,
    private val ranobesClient: RanobesClient,
    private val chapterCache: ChapterCache,
    private val epubStorage: EpubStorage,
) {
    val downloadsFlow: Flow<List<DownloadJobEntity>> = downloadDao.observeAll()
    val activeDownloadCountFlow: Flow<Int> = downloadDao.observeActiveCount()
    val libraryFlow: Flow<List<LibraryBookEntity>> = libraryDao.observeAll()

    fun observeSkippedForJob(jobId: Long): Flow<List<SkippedChapterEntity>> =
        downloadDao.observeSkippedForJob(jobId)

    suspend fun fetchNovelPreview(url: String): NovelPreview = withContext(Dispatchers.IO) {
        ranobesClient.fetchNovelPreview(url)
    }

    suspend fun enqueueDownload(
        preview: NovelPreview,
        fromChapter: Int,
        toChapter: Int,
    ): Long {
        val id = downloadDao.insert(
            DownloadJobEntity(
                novelUrl = preview.info.url,
                title = preview.info.title,
                author = preview.info.author,
                coverUrl = preview.info.coverUrl,
                listUrl = preview.info.listUrl,
                fromChapter = fromChapter,
                toChapter = toChapter,
                totalRemoteChapters = preview.totalChapters,
                totalToDownload = (toChapter - fromChapter + 1).coerceAtLeast(1),
                status = DownloadStatus.QUEUED,
            )
        )
        DownloadService.startQueue(context)
        return id
    }

    suspend fun enqueueNovelRange(
        novel: TrackedNovelEntity,
        fromChapter: Int,
        toChapter: Int,
        specificChapterNumbers: List<Int>? = null,
    ): Long {
        val sortedTargets = specificChapterNumbers?.filter { it > 0 }?.distinct()?.sorted()
        val effectiveFrom = sortedTargets?.firstOrNull() ?: fromChapter
        val effectiveTo = sortedTargets?.lastOrNull() ?: toChapter
        val count = sortedTargets?.size ?: (effectiveTo - effectiveFrom + 1).coerceAtLeast(1)
        val csv = sortedTargets?.joinToString(",")

        val id = downloadDao.insert(
            DownloadJobEntity(
                novelUrl = novel.novelUrl,
                title = novel.title,
                author = novel.author,
                coverUrl = novel.coverUrl,
                listUrl = novel.listUrl,
                fromChapter = effectiveFrom,
                toChapter = effectiveTo,
                totalRemoteChapters = maxOf(novel.totalChaptersOnSite, effectiveTo),
                totalToDownload = count,
                status = DownloadStatus.QUEUED,
                targetChapterNumbersCsv = csv,
            )
        )
        DownloadService.startQueue(context)
        return id
    }

    fun pauseDownload(jobId: Long) {
        DownloadService.pause(context, jobId)
    }

    suspend fun resumeOrRetryDownload(jobId: Long) {
        ranobesClient.evictConnections()
        downloadDao.updateStatus(jobId, DownloadStatus.QUEUED, error = null, captchaUrl = null)
        DownloadService.startQueue(context)
    }

    fun cancelDownload(jobId: Long) {
        DownloadService.cancel(context, jobId)
    }

    suspend fun removeDownload(jobId: Long) {
        downloadDao.deleteById(jobId)
    }

    suspend fun clearFinishedDownloads() {
        downloadDao.clearFinished()
    }

    suspend fun retrySkippedAndRebuild(jobId: Long) {
        ranobesClient.evictConnections()
        downloadDao.clearSkippedForJob(jobId)
        downloadDao.updateStatus(jobId, DownloadStatus.QUEUED, error = null, captchaUrl = null)
        DownloadService.startQueue(context)
    }

    fun epubExists(uri: String): Boolean = epubStorage.exists(uri)

    suspend fun getCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        chapterCache.totalCacheBytes()
    }

    suspend fun clearCache(): Boolean = withContext(Dispatchers.IO) {
        chapterCache.clearAll()
    }
}
