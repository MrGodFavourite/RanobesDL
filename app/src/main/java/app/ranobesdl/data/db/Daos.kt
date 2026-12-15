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
