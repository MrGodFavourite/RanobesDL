package app.ranobesdl.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM download_jobs ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadJobEntity>>

    @Query("SELECT * FROM download_jobs WHERE id = :id")
    suspend fun getById(id: Long): DownloadJobEntity?

    @Query("SELECT * FROM download_jobs WHERE status = 'QUEUED' ORDER BY createdAt ASC LIMIT 1")
    suspend fun getNextQueued(): DownloadJobEntity?

    @Query(
        "SELECT COUNT(*) FROM download_jobs WHERE status IN ('QUEUED', 'FETCHING_LIST', 'DOWNLOADING', 'BUILDING_EPUB', 'WAITING_CAPTCHA', 'RATE_LIMITED')"
    )
    fun observeActiveCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(job: DownloadJobEntity): Long

    @Update
    suspend fun update(job: DownloadJobEntity)

    @Query(
        "UPDATE download_jobs SET status = :status, statusDetail = :detail, errorMessage = :error, captchaUrl = :captchaUrl, updatedAt = :now WHERE id = :id"
    )
    suspend fun updateStatus(
        id: Long,
        status: DownloadStatus,
        detail: String? = null,
        error: String? = null,
        captchaUrl: String? = null,
        now: Long = System.currentTimeMillis(),
    )

    @Query(
        "UPDATE download_jobs SET completedChapters = :done, totalToDownload = :total, skippedCount = :skipped, etaSeconds = :etaSeconds, updatedAt = :now WHERE id = :id"
    )
    suspend fun updateProgress(
        id: Long,
        done: Int,
        total: Int,
        skipped: Int,
        etaSeconds: Long?,
        now: Long = System.currentTimeMillis(),
    )

    @Query(
        "UPDATE download_jobs SET status = 'PAUSED', errorMessage = :reason, captchaUrl = NULL, etaSeconds = NULL, updatedAt = :now WHERE status IN ('FETCHING_LIST', 'DOWNLOADING', 'BUILDING_EPUB', 'WAITING_CAPTCHA', 'RATE_LIMITED')"
    )
    suspend fun recoverInterruptedJobs(reason: String, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM download_jobs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM download_jobs WHERE status IN ('COMPLETED', 'CANCELLED')")
    suspend fun clearFinished()

    // Skipped chapters
    @Query("SELECT * FROM skipped_chapters WHERE jobId = :jobId ORDER BY chapterNumber ASC")
    fun observeSkippedForJob(jobId: Long): Flow<List<SkippedChapterEntity>>

    @Query("SELECT * FROM skipped_chapters WHERE jobId = :jobId ORDER BY chapterNumber ASC")
    suspend fun getSkippedForJob(jobId: Long): List<SkippedChapterEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSkipped(skipped: SkippedChapterEntity)

    @Query("DELETE FROM skipped_chapters WHERE jobId = :jobId")
    suspend fun clearSkippedForJob(jobId: Long)
}

@Dao
interface LibraryDao {

    @Query("SELECT * FROM library_books ORDER BY downloadedAt DESC")
    fun observeAll(): Flow<List<LibraryBookEntity>>

    @Query("SELECT * FROM library_books WHERE id = :id")
    suspend fun getById(id: Long): LibraryBookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(book: LibraryBookEntity): Long

    @Query("UPDATE library_books SET totalChaptersOnSite = :total WHERE id = :id")
    suspend fun updateTotalChapters(id: Long, total: Int)

    @Query("DELETE FROM library_books WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface TrackerDao {

    @Query(
        """
        SELECT tn.*,
            (SELECT COUNT(*) FROM tracked_chapters tc WHERE tc.novelId = tn.id AND tc.isDownloaded = 1) AS downloadedCount,
            (SELECT COUNT(*) FROM tracked_chapters tc WHERE tc.novelId = tn.id AND tc.isRead = 1) AS readCount,
            (SELECT COUNT(*) FROM tracked_chapters tc WHERE tc.novelId = tn.id AND tc.isFailed = 1) AS failedCount,
            (SELECT COUNT(*) FROM tracked_chapters tc WHERE tc.novelId = tn.id) AS trackedChapterCount
        FROM tracked_novels tn
        ORDER BY tn.updatedAt DESC
        """
    )
    fun observeAllWithStats(): Flow<List<TrackedNovelWithStats>>

    @Query(
        """
        SELECT tn.*,
            (SELECT COUNT(*) FROM tracked_chapters tc WHERE tc.novelId = tn.id AND tc.isDownloaded = 1) AS downloadedCount,
            (SELECT COUNT(*) FROM tracked_chapters tc WHERE tc.novelId = tn.id AND tc.isRead = 1) AS readCount,
            (SELECT COUNT(*) FROM tracked_chapters tc WHERE tc.novelId = tn.id AND tc.isFailed = 1) AS failedCount,
            (SELECT COUNT(*) FROM tracked_chapters tc WHERE tc.novelId = tn.id) AS trackedChapterCount
        FROM tracked_novels tn
        WHERE tn.id = :novelId
        """
    )
    fun observeNovelWithStats(novelId: Long): Flow<TrackedNovelWithStats?>

    @Query("SELECT * FROM tracked_novels ORDER BY updatedAt DESC")
    suspend fun getAllNovels(): List<TrackedNovelEntity>

    @Query("SELECT * FROM tracked_novels WHERE id = :id")
    suspend fun getNovelById(id: Long): TrackedNovelEntity?

    @Query("SELECT * FROM tracked_novels WHERE novelUrl = :novelUrl LIMIT 1")
    suspend fun getNovelByUrl(novelUrl: String): TrackedNovelEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNovel(novel: TrackedNovelEntity): Long

    @Update
    suspend fun updateNovel(novel: TrackedNovelEntity)

    @Query("UPDATE tracked_novels SET status = :status, updatedAt = :now WHERE id = :novelId")
    suspend fun updateNovelStatus(novelId: Long, status: NovelStatus, now: Long = System.currentTimeMillis())

    @Query(
        """
        UPDATE tracked_novels
        SET lastReadChapterUrl = :chapterUrl,
            lastReadChapterNumber = :chapterNumber,
            lastReadParagraphIndex = :paragraphIndex,
            lastReadScrollOffset = :scrollOffset,
            lastReadAt = :now,
            updatedAt = :now
        WHERE id = :novelId
        """
    )
    suspend fun updateReadingPosition(
        novelId: Long,
        chapterUrl: String,
        chapterNumber: Int,
        paragraphIndex: Int,
        scrollOffset: Int,
        now: Long = System.currentTimeMillis(),
    )

    @Query(
        """
        UPDATE tracked_novels
        SET ttsChapterUrl = :chapterUrl,
            ttsParagraphIndex = :paragraphIndex,
            lastReadChapterUrl = :chapterUrl,
            lastReadChapterNumber = :chapterNumber,
            lastReadParagraphIndex = :paragraphIndex,
            lastReadAt = :now,
            updatedAt = :now
        WHERE id = :novelId
        """
    )
    suspend fun updateTtsPosition(
        novelId: Long,
        chapterUrl: String,
        chapterNumber: Int,
        paragraphIndex: Int,
        now: Long = System.currentTimeMillis(),
    )

    @Query("DELETE FROM tracked_novels WHERE id = :novelId")
    suspend fun deleteNovel(novelId: Long)

    // Chapters (URL-keyed)
    @Query("SELECT * FROM tracked_chapters WHERE novelId = :novelId ORDER BY chapterNumber ASC")
    fun observeChapters(novelId: Long): Flow<List<TrackedChapterEntity>>

    @Query("SELECT * FROM tracked_chapters WHERE novelId = :novelId ORDER BY chapterNumber ASC")
    suspend fun getChapters(novelId: Long): List<TrackedChapterEntity>

    @Query("SELECT * FROM tracked_chapters WHERE novelId = :novelId AND chapterUrl = :chapterUrl LIMIT 1")
    suspend fun getChapterByUrl(novelId: Long, chapterUrl: String): TrackedChapterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChapter(chapter: TrackedChapterEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChapters(chapters: List<TrackedChapterEntity>)

    @Query(
        "UPDATE tracked_chapters SET isRead = 1, isNew = 0, readAt = :now WHERE novelId = :novelId AND chapterUrl = :chapterUrl"
    )
    suspend fun markChapterRead(novelId: Long, chapterUrl: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE tracked_chapters SET isNew = 0 WHERE novelId = :novelId")
    suspend fun clearNewFlags(novelId: Long)

    // EPUBs
    @Query("SELECT * FROM novel_epubs WHERE novelId = :novelId ORDER BY createdAt DESC")
    fun observeEpubs(novelId: Long): Flow<List<NovelEpubEntity>>

    @Query("SELECT * FROM novel_epubs WHERE novelId = :novelId ORDER BY createdAt DESC")
    suspend fun getEpubs(novelId: Long): List<NovelEpubEntity>

    @Query("SELECT * FROM novel_epubs")
    suspend fun getAllEpubs(): List<NovelEpubEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEpub(epub: NovelEpubEntity): Long

    @Query("UPDATE novel_epubs SET isMissing = :missing WHERE id = :epubId")
    suspend fun updateEpubMissing(epubId: Long, missing: Boolean)

    @Query("DELETE FROM novel_epubs WHERE id = :epubId")
    suspend fun deleteEpub(epubId: Long)

    // Bookmarks
    @Query("SELECT * FROM reader_bookmarks WHERE novelId = :novelId ORDER BY createdAt DESC")
    fun observeBookmarks(novelId: Long): Flow<List<ReaderBookmarkEntity>>

    @Query("SELECT * FROM reader_bookmarks WHERE novelId = :novelId ORDER BY createdAt DESC")
    suspend fun getBookmarks(novelId: Long): List<ReaderBookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookmark(bookmark: ReaderBookmarkEntity): Long

    @Query("DELETE FROM reader_bookmarks WHERE id = :bookmarkId")
    suspend fun deleteBookmark(bookmarkId: Long)
}
