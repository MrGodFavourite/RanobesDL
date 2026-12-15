package app.ranobesdl.data.repository

import android.content.Context
import android.net.Uri
import app.ranobesdl.core.backup.BackupNovelBundle
import app.ranobesdl.core.backup.LibraryBackupManager
import app.ranobesdl.core.backup.LibraryBackupPayload
import app.ranobesdl.core.epub.ChapterCache
import app.ranobesdl.core.epub.EpubStorage
import app.ranobesdl.core.network.ChallengeException
import app.ranobesdl.core.network.ListPageChapter
import app.ranobesdl.core.network.NovelInfo
import app.ranobesdl.core.network.RanobesClient
import app.ranobesdl.core.network.RanobesUrlClassifier
import app.ranobesdl.core.network.RateLimitException
import app.ranobesdl.data.db.NovelEpubEntity
import app.ranobesdl.data.db.NovelStatus
import app.ranobesdl.data.db.ReaderBookmarkEntity
import app.ranobesdl.data.db.TrackedChapterEntity
import app.ranobesdl.data.db.TrackedNovelEntity
import app.ranobesdl.data.db.TrackedNovelWithStats
import app.ranobesdl.data.db.TrackerDao
import app.ranobesdl.data.preferences.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

data class UpdateCheckSummary(
    val checkedNovels: Int,
    val novelsWithUpdates: Int,
    val totalNewChapters: Int,
    val challengeUrl: String? = null,
    val challengeNovelTitle: String? = null,
)

data class CacheImportResult(
    val novelsScanned: Int,
    val chaptersMarkedDownloaded: Int,
)

data class BackupImportResult(
    val novelsImported: Int,
    val chaptersImported: Int,
    val bookmarksImported: Int,
)

/**
 * Coordinates novel tracking, URL-keyed chapter reconciliation, EPUB presence verification,
 * cache importing, update checks, and library JSON backup/restore.
 */
class TrackerRepository(
    private val context: Context,
    private val trackerDao: TrackerDao,
    private val ranobesClient: RanobesClient,
    private val chapterCache: ChapterCache,
    private val epubStorage: EpubStorage,
    private val settingsRepository: SettingsRepository,
) {
    val allNovelsWithStatsFlow: Flow<List<TrackedNovelWithStats>> = trackerDao.observeAllWithStats()

    fun observeNovelWithStats(novelId: Long): Flow<TrackedNovelWithStats?> =
        trackerDao.observeNovelWithStats(novelId)

    fun observeChapters(novelId: Long): Flow<List<TrackedChapterEntity>> =
        trackerDao.observeChapters(novelId)

    fun observeEpubs(novelId: Long): Flow<List<NovelEpubEntity>> =
        trackerDao.observeEpubs(novelId)

    fun observeBookmarks(novelId: Long): Flow<List<ReaderBookmarkEntity>> =
        trackerDao.observeBookmarks(novelId)

    suspend fun getNovelById(novelId: Long): TrackedNovelEntity? = trackerDao.getNovelById(novelId)

    suspend fun getNovelByUrl(novelUrl: String): TrackedNovelEntity? =
        trackerDao.getNovelByUrl(RanobesUrlClassifier.canonicalize(novelUrl))

    suspend fun getChapters(novelId: Long): List<TrackedChapterEntity> = trackerDao.getChapters(novelId)

    suspend fun getEpubs(novelId: Long): List<NovelEpubEntity> = trackerDao.getEpubs(novelId)

    suspend fun ensureTrackedNovel(
        info: NovelInfo,
        totalChapters: Int = 0,
        localCoverPath: String? = null,
    ): TrackedNovelEntity = withContext(Dispatchers.IO) {
        val canonicalUrl = RanobesUrlClassifier.canonicalize(info.url)
        val existing = trackerDao.getNovelByUrl(canonicalUrl)
        val now = System.currentTimeMillis()
        if (existing != null) {
            val updated = existing.copy(
                listUrl = info.listUrl.ifBlank { existing.listUrl },
                title = info.title.ifBlank { existing.title },
                author = info.author.ifBlank { existing.author },
                coverUrl = info.coverUrl ?: existing.coverUrl,
                localCoverPath = localCoverPath ?: existing.localCoverPath,
                totalChaptersOnSite = maxOf(existing.totalChaptersOnSite, totalChapters),
                updatedAt = now,
            )
            trackerDao.updateNovel(updated)
            updated
        } else {
            val fresh = TrackedNovelEntity(
                novelUrl = canonicalUrl,
                listUrl = info.listUrl,
                title = info.title,
                author = info.author,
                coverUrl = info.coverUrl,
                localCoverPath = localCoverPath,
                status = NovelStatus.READING,
                totalChaptersOnSite = totalChapters,
                createdAt = now,
                updatedAt = now,
            )
            val id = trackerDao.insertNovel(fresh)
            val resolvedId = if (id > 0L) id else (trackerDao.getNovelByUrl(canonicalUrl)?.id ?: 0L)
            fresh.copy(id = resolvedId)
        }
    }

    /**
     * Reconciles a complete chronological remote chapter list (1..N) against Room by canonical URL.
     * Delegates to [reconcileChapterRange].
     */
    suspend fun reconcileChapterList(
        novelId: Long,
        novelTitle: String,
        chronologicalChapters: List<ListPageChapter>,
        markNewlyDiscovered: Boolean,
    ): Int = reconcileChapterRange(
        novelId = novelId,
        novelTitle = novelTitle,
        numberedChapters = chronologicalChapters.mapIndexed { idx, ch -> (idx + 1) to ch },
        totalChaptersOnSite = chronologicalChapters.size,
        markNewlyDiscovered = markNewlyDiscovered,
    )

    /**
     * Reconciles a partial (or full) set of remote chapters carrying their exact 1-based absolute
     * chapter numbers against Room by canonical URL.
     *
     * Because `tracked_chapters` is uniquely keyed by `(novelId, chapterUrl)`, saving individual
     * list pages incrementally never damages existing downloaded/read/failed flags or other
     * previously persisted pages, and cleanly updates chapter numbers if the site shifts rows.
     */
    suspend fun reconcileChapterRange(
        novelId: Long,
        novelTitle: String,
        numberedChapters: List<Pair<Int, ListPageChapter>>,
        totalChaptersOnSite: Int,
        markNewlyDiscovered: Boolean,
    ): Int = withContext(Dispatchers.IO) {
        if (numberedChapters.isEmpty()) return@withContext 0
        val existingList = trackerDao.getChapters(novelId)
        val existingByUrl = existingList.associateBy { RanobesUrlClassifier.canonicalize(it.chapterUrl) }
        val hadExistingChapters = existingList.isNotEmpty()
        val cachedKeys = chapterCache.listCachedKeys(novelTitle)
        var newlyAddedCount = 0
        val now = System.currentTimeMillis()

        // Deduplicate by canonical URL within this batch so last/exact assignment wins cleanly
        val deduped = LinkedHashMap<String, Pair<Int, ListPageChapter>>()
        for ((number, remote) in numberedChapters) {
            if (number < 1) continue
            val canonicalUrl = RanobesUrlClassifier.canonicalize(remote.url)
            deduped[canonicalUrl] = number to remote
        }

        val toUpsert = deduped.map { (canonicalUrl, pair) ->
            val (number, remote) = pair
            val existing = existingByUrl[canonicalUrl]
            val isCachedOnDisk = chapterCache.cacheKey(remote.url) in cachedKeys ||
                chapterCache.cacheKey(canonicalUrl) in cachedKeys

            if (existing != null) {
                existing.copy(
                    chapterNumber = number,
                    title = remote.title.ifBlank { existing.title },
                    isDownloaded = existing.isDownloaded || isCachedOnDisk,
                    downloadedAt = existing.downloadedAt ?: if (isCachedOnDisk) now else null,
                )
            } else {
                val isNew = markNewlyDiscovered && hadExistingChapters && !isCachedOnDisk
                if (isNew) newlyAddedCount++
                TrackedChapterEntity(
                    novelId = novelId,
                    chapterUrl = canonicalUrl,
                    chapterNumber = number,
                    title = remote.title.ifBlank { "Chapter $number" },
                    isDownloaded = isCachedOnDisk,
                    isRead = false,
                    isFailed = false,
                    isNew = isNew,
                    downloadedAt = if (isCachedOnDisk) now else null,
                )
            }
        }

        if (toUpsert.isNotEmpty()) {
            trackerDao.upsertChapters(toUpsert)
        }

        val novel = trackerDao.getNovelById(novelId)
        if (novel != null) {
            val maxChapterNum = deduped.values.maxOfOrNull { it.first } ?: 0
            val effectiveTotal = maxOf(totalChaptersOnSite, maxChapterNum, novel.totalChaptersOnSite)
            val totalNewFlags = trackerDao.getChapters(novelId).count { it.isNew }
            trackerDao.updateNovel(
                novel.copy(
                    totalChaptersOnSite = effectiveTotal,
                    newChaptersCount = totalNewFlags,
                    lastCheckedAt = now,
                    updatedAt = now,
                )
            )
        }
        newlyAddedCount
    }

    suspend fun markChapterDownloaded(
        novelId: Long,
        chapterUrl: String,
        chapterNumber: Int,
        title: String,
    ) = withContext(Dispatchers.IO) {
        val canonical = RanobesUrlClassifier.canonicalize(chapterUrl)
        val existing = trackerDao.getChapterByUrl(novelId, canonical)
        val now = System.currentTimeMillis()
        val updated = existing?.copy(
            chapterNumber = chapterNumber,
            title = title.ifBlank { existing.title },
            isDownloaded = true,
            isFailed = false,
            failReason = null,
            isNew = false,
            downloadedAt = now,
        ) ?: TrackedChapterEntity(
            novelId = novelId,
            chapterUrl = canonical,
            chapterNumber = chapterNumber,
            title = title.ifBlank { "Chapter $chapterNumber" },
            isDownloaded = true,
            isFailed = false,
            isNew = false,
            downloadedAt = now,
        )
        trackerDao.upsertChapter(updated)
    }

    suspend fun markChapterFailed(
        novelId: Long,
        chapterUrl: String,
        chapterNumber: Int,
        reason: String,
    ) = withContext(Dispatchers.IO) {
        val canonical = RanobesUrlClassifier.canonicalize(chapterUrl)
        val existing = trackerDao.getChapterByUrl(novelId, canonical)
        val updated = existing?.copy(
            chapterNumber = chapterNumber,
            isFailed = true,
            failReason = reason,
        ) ?: TrackedChapterEntity(
            novelId = novelId,
            chapterUrl = canonical,
            chapterNumber = chapterNumber,
            title = "Chapter $chapterNumber",
            isDownloaded = false,
            isFailed = true,
            failReason = reason,
        )
        trackerDao.upsertChapter(updated)
    }

    suspend fun recordGeneratedEpub(
        novelId: Long,
        fromChapter: Int,
        toChapter: Int,
        fileUri: String,
        fileName: String,
        fileSizeBytes: Long,
        locationLabel: String,
    ) = withContext(Dispatchers.IO) {
        trackerDao.insertEpub(
            NovelEpubEntity(
                novelId = novelId,
                fromChapter = fromChapter,
                toChapter = toChapter,
                fileUri = fileUri,
                fileName = fileName,
                fileSizeBytes = fileSizeBytes,
                locationLabel = locationLabel,
                createdAt = System.currentTimeMillis(),
                isMissing = false,
            )
        )
        // Recalculate remaining new chapter flags
        val chapters = trackerDao.getChapters(novelId)
        val newRemaining = chapters.count { it.isNew }
        trackerDao.getNovelById(novelId)?.let { novel ->
            trackerDao.updateNovel(
                novel.copy(
                    newChaptersCount = newRemaining,
                    updatedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    suspend fun updateNovelStatus(novelId: Long, status: NovelStatus) {
        trackerDao.updateNovelStatus(novelId, status)
    }

    suspend fun deleteNovel(novelId: Long, deleteEpubFiles: Boolean) = withContext(Dispatchers.IO) {
        if (deleteEpubFiles) {
            trackerDao.getEpubs(novelId).forEach { epub ->
                epubStorage.deleteFile(epub.fileUri)
            }
        }
        trackerDao.deleteNovel(novelId)
    }

    suspend fun deleteEpub(epub: NovelEpubEntity, deleteFile: Boolean) = withContext(Dispatchers.IO) {
        if (deleteFile) {
            epubStorage.deleteFile(epub.fileUri)
        }
        trackerDao.deleteEpub(epub.id)
    }

    /**
     * Checks whether tracked EPUB URIs still exist on disk and updates [NovelEpubEntity.isMissing].
     */
    suspend fun verifyEpubFiles(novelId: Long? = null) = withContext(Dispatchers.IO) {
        val epubs = if (novelId != null) trackerDao.getEpubs(novelId) else trackerDao.getAllEpubs()
        epubs.forEach { epub ->
            val missing = epub.fileUri.isBlank() || !epubStorage.exists(epub.fileUri)
            if (missing != epub.isMissing) {
                trackerDao.updateEpubMissing(epub.id, missing)
            }
        }
    }

    /**
     * Scans `ChapterCache` on disk for all tracked novels and marks matching URL-hashed chapters
     * as downloaded.
     */
    suspend fun importCachedChapters(): CacheImportResult = withContext(Dispatchers.IO) {
        val novels = trackerDao.getAllNovels()
        var marked = 0
        val now = System.currentTimeMillis()
        for (novel in novels) {
            val cachedKeys = chapterCache.listCachedKeys(novel.title)
            if (cachedKeys.isEmpty()) continue
            val chapters = trackerDao.getChapters(novel.id)
            val updates = mutableListOf<TrackedChapterEntity>()
            for (ch in chapters) {
                if (ch.isDownloaded) continue
                val key = chapterCache.cacheKey(ch.chapterUrl)
                if (key in cachedKeys) {
                    updates += ch.copy(
                        isDownloaded = true,
                        isFailed = false,
                        failReason = null,
                        downloadedAt = ch.downloadedAt ?: now,
                    )
                    marked++
                }
            }
            if (updates.isNotEmpty()) {
                trackerDao.upsertChapters(updates)
            }
        }
        CacheImportResult(novelsScanned = novels.size, chaptersMarkedDownloaded = marked)
    }

    /**
     * Checks one novel for new chapters using page 1 of its chapter list (respecting rate limits).
     * Reuses [NovelPreview.firstListPage] to avoid a duplicate network request.
     */
    suspend fun checkSingleNovelForUpdates(novel: TrackedNovelEntity): Int = withContext(Dispatchers.IO) {
        val preview = ranobesClient.fetchNovelPreview(novel.novelUrl)
        val knownTotal = novel.totalChaptersOnSite
        val remoteTotal = preview.totalChapters
        val delta = (remoteTotal - knownTotal).coerceAtLeast(0)

        val page1 = preview.firstListPage
        if (page1 != null && page1.chapters.isNotEmpty()) {
            val numbered = page1.chapters.mapIndexed { idxFromNewest, item ->
                val approxNum = (remoteTotal - idxFromNewest).coerceAtLeast(1)
                approxNum to item
            }
            reconcileChapterRange(
                novelId = novel.id,
                novelTitle = preview.info.title.ifBlank { novel.title },
                numberedChapters = numbered,
                totalChaptersOnSite = remoteTotal,
                markNewlyDiscovered = true,
            )
        }

        val effectiveNew = maxOf(
            delta,
            trackerDao.getChapters(novel.id).count { it.isNew },
        )
        val freshNovel = trackerDao.getNovelById(novel.id) ?: novel
        trackerDao.updateNovel(
            freshNovel.copy(
                title = preview.info.title.ifBlank { freshNovel.title },
                author = preview.info.author.ifBlank { freshNovel.author },
                coverUrl = preview.info.coverUrl ?: freshNovel.coverUrl,
                listUrl = preview.info.listUrl.ifBlank { freshNovel.listUrl },
                totalChaptersOnSite = maxOf(remoteTotal, freshNovel.totalChaptersOnSite),
                newChaptersCount = effectiveNew,
                lastCheckedAt = System.currentTimeMillis(),
                updatedAt = if (delta > 0) System.currentTimeMillis() else freshNovel.updatedAt,
            )
        )
        delta
    }

    /**
     * Checks all active (non-dropped) tracked novels sequentially while honoring
     * `requestDelayMs` and rate-limit backoff. Stops cleanly if a security check appears.
     */
    suspend fun checkAllNovelsForUpdates(
        onProgress: ((checked: Int, total: Int, title: String) -> Unit)? = null,
    ): UpdateCheckSummary = withContext(Dispatchers.IO) {
        val delayMs = settingsRepository.current().requestDelayMs
        val targets = trackerDao.getAllNovels().filter { it.status != NovelStatus.DROPPED }
        var checked = 0
        var withUpdates = 0
        var totalNew = 0

        for (novel in targets) {
            onProgress?.invoke(checked, targets.size, novel.title)
            var rateTries = 0
            while (true) {
                try {
                    val delta = checkSingleNovelForUpdates(novel)
                    checked++
                    if (delta > 0) {
                        withUpdates++
                        totalNew += delta
                    }
                    break
                } catch (e: ChallengeException) {
                    return@withContext UpdateCheckSummary(
                        checkedNovels = checked,
                        novelsWithUpdates = withUpdates,
                        totalNewChapters = totalNew,
                        challengeUrl = e.url,
                        challengeNovelTitle = novel.title,
                    )
                } catch (_: RateLimitException) {
                    if (++rateTries > 3) break
                    delay(15_000L * rateTries)
                } catch (_: Exception) {
                    break
                }
            }
            if (checked < targets.size) {
                delay(delayMs)
            }
        }

        UpdateCheckSummary(
            checkedNovels = checked,
            novelsWithUpdates = withUpdates,
            totalNewChapters = totalNew,
        )
    }

    suspend fun exportBackupToUri(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val novels = trackerDao.getAllNovels()
            val bundles = novels.map { novel ->
                BackupNovelBundle(
                    novel = novel,
                    chapters = trackerDao.getChapters(novel.id),
                    epubs = trackerDao.getEpubs(novel.id),
                    bookmarks = trackerDao.getBookmarks(novel.id),
                )
            }
            val json = LibraryBackupManager.toJson(LibraryBackupPayload(novels = bundles))
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("Could not open backup destination")
            novels.size
        }
    }

    suspend fun importBackupFromUri(uri: Uri): Result<BackupImportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                input.bufferedReader(Charsets.UTF_8).readText()
            } ?: error("Could not read backup file")
            val payload = LibraryBackupManager.fromJson(raw)
            var novelsCount = 0
            var chaptersCount = 0
            var bookmarksCount = 0

            for (bundle in payload.novels) {
                val canonicalUrl = RanobesUrlClassifier.canonicalize(bundle.novel.novelUrl)
                val existing = trackerDao.getNovelByUrl(canonicalUrl)
                val novelId = if (existing != null) {
                    val merged = existing.copy(
                        title = bundle.novel.title.ifBlank { existing.title },
                        author = bundle.novel.author.ifBlank { existing.author },
                        coverUrl = bundle.novel.coverUrl ?: existing.coverUrl,
                        status = bundle.novel.status,
                        totalChaptersOnSite = maxOf(existing.totalChaptersOnSite, bundle.novel.totalChaptersOnSite),
                        lastReadChapterUrl = if (bundle.novel.lastReadAt > existing.lastReadAt) {
                            bundle.novel.lastReadChapterUrl
                        } else {
                            existing.lastReadChapterUrl
                        },
                        lastReadChapterNumber = if (bundle.novel.lastReadAt > existing.lastReadAt) {
                            bundle.novel.lastReadChapterNumber
                        } else {
                            existing.lastReadChapterNumber
                        },
                        lastReadParagraphIndex = if (bundle.novel.lastReadAt > existing.lastReadAt) {
                            bundle.novel.lastReadParagraphIndex
                        } else {
                            existing.lastReadParagraphIndex
                        },
                        lastReadAt = maxOf(existing.lastReadAt, bundle.novel.lastReadAt),
                        ttsChapterUrl = bundle.novel.ttsChapterUrl ?: existing.ttsChapterUrl,
                        ttsParagraphIndex = bundle.novel.ttsParagraphIndex,
                    )
                    trackerDao.updateNovel(merged)
                    existing.id
                } else {
                    val inserted = trackerDao.insertNovel(bundle.novel.copy(id = 0L, novelUrl = canonicalUrl))
                    if (inserted > 0L) inserted else (trackerDao.getNovelByUrl(canonicalUrl)?.id ?: continue)
                }
                novelsCount++

                val existingChapters = trackerDao.getChapters(novelId)
                    .associateBy { RanobesUrlClassifier.canonicalize(it.chapterUrl) }
                val mergedChapters = bundle.chapters.map { ch ->
                    val cUrl = RanobesUrlClassifier.canonicalize(ch.chapterUrl)
                    val ex = existingChapters[cUrl]
                    if (ex != null) {
                        ex.copy(
                            chapterNumber = ch.chapterNumber,
                            title = ch.title.ifBlank { ex.title },
                            isDownloaded = ex.isDownloaded || ch.isDownloaded,
                            isRead = ex.isRead || ch.isRead,
                            isFailed = ex.isFailed && !ch.isDownloaded,
                            downloadedAt = ex.downloadedAt ?: ch.downloadedAt,
                            readAt = ex.readAt ?: ch.readAt,
                        )
                    } else {
                        ch.copy(id = 0L, novelId = novelId, chapterUrl = cUrl)
                    }
                }
                if (mergedChapters.isNotEmpty()) {
                    trackerDao.upsertChapters(mergedChapters)
                    chaptersCount += mergedChapters.size
                }

                val existingEpubUris = trackerDao.getEpubs(novelId).map { it.fileUri }.toSet()
                bundle.epubs.forEach { epub ->
                    if (epub.fileUri.isNotBlank() && epub.fileUri !in existingEpubUris) {
                        trackerDao.insertEpub(
                            epub.copy(
                                id = 0L,
                                novelId = novelId,
                                isMissing = !epubStorage.exists(epub.fileUri),
                            )
                        )
                    }
                }

                val existingBookmarkKeys = trackerDao.getBookmarks(novelId)
                    .map { "${it.chapterUrl}#${it.paragraphIndex}" }.toSet()
                bundle.bookmarks.forEach { bm ->
                    val key = "${bm.chapterUrl}#${bm.paragraphIndex}"
                    if (key !in existingBookmarkKeys) {
                        trackerDao.insertBookmark(bm.copy(id = 0L, novelId = novelId))
                        bookmarksCount++
                    }
                }
            }

            BackupImportResult(
                novelsImported = novelsCount,
                chaptersImported = chaptersCount,
                bookmarksImported = bookmarksCount,
            )
        }
    }
}
