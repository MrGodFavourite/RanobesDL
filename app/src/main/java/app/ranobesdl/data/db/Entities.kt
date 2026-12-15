package app.ranobesdl.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class DownloadStatus {
    QUEUED,
    FETCHING_LIST,
    DOWNLOADING,
    BUILDING_EPUB,
    WAITING_CAPTCHA,
    RATE_LIMITED,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED,
}

enum class NovelStatus {
    READING,
    PLAN_TO_READ,
    COMPLETED,
    DROPPED,
}

@Entity(tableName = "download_jobs")
data class DownloadJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val novelUrl: String,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val listUrl: String,
    val fromChapter: Int,
    val toChapter: Int,
    val totalRemoteChapters: Int,
    val completedChapters: Int = 0,
    val totalToDownload: Int = 0,
    val skippedCount: Int = 0,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val statusDetail: String? = null,
    val errorMessage: String? = null,
    val captchaUrl: String? = null,
    val etaSeconds: Long? = null,
    val outputUri: String? = null,
    val outputFileName: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Optional comma-separated list of specific chapter numbers (for gap-fill or retry-failed jobs). */
    val targetChapterNumbersCsv: String? = null,
)

@Entity(
    tableName = "skipped_chapters",
    foreignKeys = [
        ForeignKey(
            entity = DownloadJobEntity::class,
            parentColumns = ["id"],
            childColumns = ["jobId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index(value = ["jobId"])],
)
data class SkippedChapterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val jobId: Long,
    val chapterNumber: Int,
    val chapterUrl: String,
    val reason: String,
)

@Entity(
    tableName = "library_books",
    indices = [Index(value = ["novelUrl"])],
)
data class LibraryBookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val novelUrl: String,
    val listUrl: String,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val localCoverPath: String?,
    val fromChapter: Int,
    val toChapter: Int,
    val totalChaptersOnSite: Int,
    val fileUri: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val downloadedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "tracked_novels",
    indices = [Index(value = ["novelUrl"], unique = true)],
)
data class TrackedNovelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val novelUrl: String,
    val listUrl: String,
    val title: String,
    val author: String,
    val coverUrl: String? = null,
    val localCoverPath: String? = null,
    val status: NovelStatus = NovelStatus.READING,
    val totalChaptersOnSite: Int = 0,
    val newChaptersCount: Int = 0,
    val lastCheckedAt: Long = 0L,
    val lastReadChapterUrl: String? = null,
    val lastReadChapterNumber: Int = 0,
    val lastReadParagraphIndex: Int = 0,
    val lastReadScrollOffset: Int = 0,
    val lastReadAt: Long = 0L,
    val ttsChapterUrl: String? = null,
    val ttsParagraphIndex: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "tracked_chapters",
    foreignKeys = [
        ForeignKey(
            entity = TrackedNovelEntity::class,
            parentColumns = ["id"],
            childColumns = ["novelId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [
        Index(value = ["novelId", "chapterUrl"], unique = true),
        Index(value = ["novelId", "chapterNumber"]),
    ],
)
data class TrackedChapterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val novelId: Long,
    val chapterUrl: String,
    val chapterNumber: Int,
    val title: String = "",
    val isDownloaded: Boolean = false,
    val isRead: Boolean = false,
    val isFailed: Boolean = false,
    val failReason: String? = null,
    val isNew: Boolean = false,
    val downloadedAt: Long? = null,
    val readAt: Long? = null,
)

@Entity(
    tableName = "novel_epubs",
    foreignKeys = [
        ForeignKey(
            entity = TrackedNovelEntity::class,
            parentColumns = ["id"],
            childColumns = ["novelId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index(value = ["novelId"])],
)
data class NovelEpubEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val novelId: Long,
    val fromChapter: Int,
    val toChapter: Int,
    val fileUri: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val locationLabel: String = "Downloads",
    val createdAt: Long = System.currentTimeMillis(),
    val isMissing: Boolean = false,
)

@Entity(
    tableName = "reader_bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = TrackedNovelEntity::class,
            parentColumns = ["id"],
            childColumns = ["novelId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index(value = ["novelId"])],
)
data class ReaderBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val novelId: Long,
    val chapterUrl: String,
    val chapterNumber: Int,
    val chapterTitle: String,
    val paragraphIndex: Int,
    val excerpt: String,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * Aggregated Library card projection combining novel metadata with live chapter counts.
 */
data class TrackedNovelWithStats(
    @Embedded val novel: TrackedNovelEntity,
    val downloadedCount: Int,
    val readCount: Int,
    val failedCount: Int,
    val trackedChapterCount: Int,
) {
    val effectiveTotalChapters: Int
        get() = maxOf(novel.totalChaptersOnSite, trackedChapterCount, downloadedCount)
}
