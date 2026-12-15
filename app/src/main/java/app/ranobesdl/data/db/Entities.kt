package app.ranobesdl.data.db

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
