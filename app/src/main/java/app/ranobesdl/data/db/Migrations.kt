package app.ranobesdl.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Safe Room migrations preserving all existing user data across upgrades.
 */
object DatabaseMigrations {

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 1. Extend download_jobs for targeted gap-fill and retry-failed jobs
            db.execSQL("ALTER TABLE download_jobs ADD COLUMN targetChapterNumbersCsv TEXT")

            // 2. Create tracked_novels
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS tracked_novels (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    novelUrl TEXT NOT NULL,
                    listUrl TEXT NOT NULL,
                    title TEXT NOT NULL,
                    author TEXT NOT NULL,
                    coverUrl TEXT,
                    localCoverPath TEXT,
                    status TEXT NOT NULL DEFAULT 'READING',
                    totalChaptersOnSite INTEGER NOT NULL DEFAULT 0,
                    newChaptersCount INTEGER NOT NULL DEFAULT 0,
                    lastCheckedAt INTEGER NOT NULL DEFAULT 0,
                    lastReadChapterUrl TEXT,
                    lastReadChapterNumber INTEGER NOT NULL DEFAULT 0,
                    lastReadParagraphIndex INTEGER NOT NULL DEFAULT 0,
                    lastReadScrollOffset INTEGER NOT NULL DEFAULT 0,
                    lastReadAt INTEGER NOT NULL DEFAULT 0,
                    ttsChapterUrl TEXT,
                    ttsParagraphIndex INTEGER NOT NULL DEFAULT 0,
                    createdAt INTEGER NOT NULL DEFAULT 0,
                    updatedAt INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_tracked_novels_novelUrl ON tracked_novels(novelUrl)")

            // 3. Create tracked_chapters (matched by URL per novel)
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS tracked_chapters (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    novelId INTEGER NOT NULL,
                    chapterUrl TEXT NOT NULL,
                    chapterNumber INTEGER NOT NULL,
                    title TEXT NOT NULL DEFAULT '',
                    isDownloaded INTEGER NOT NULL DEFAULT 0,
                    isRead INTEGER NOT NULL DEFAULT 0,
                    isFailed INTEGER NOT NULL DEFAULT 0,
                    failReason TEXT,
                    isNew INTEGER NOT NULL DEFAULT 0,
                    downloadedAt INTEGER,
                    readAt INTEGER,
                    FOREIGN KEY(novelId) REFERENCES tracked_novels(id) ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS index_tracked_chapters_novelId_chapterUrl ON tracked_chapters(novelId, chapterUrl)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_tracked_chapters_novelId_chapterNumber ON tracked_chapters(novelId, chapterNumber)"
            )

            // 4. Create novel_epubs
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS novel_epubs (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    novelId INTEGER NOT NULL,
                    fromChapter INTEGER NOT NULL,
                    toChapter INTEGER NOT NULL,
                    fileUri TEXT NOT NULL,
                    fileName TEXT NOT NULL,
                    fileSizeBytes INTEGER NOT NULL,
                    locationLabel TEXT NOT NULL DEFAULT 'Downloads',
                    createdAt INTEGER NOT NULL DEFAULT 0,
                    isMissing INTEGER NOT NULL DEFAULT 0,
                    FOREIGN KEY(novelId) REFERENCES tracked_novels(id) ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS index_novel_epubs_novelId ON novel_epubs(novelId)")

            // 5. Create reader_bookmarks
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS reader_bookmarks (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    novelId INTEGER NOT NULL,
                    chapterUrl TEXT NOT NULL,
                    chapterNumber INTEGER NOT NULL,
                    chapterTitle TEXT NOT NULL,
                    paragraphIndex INTEGER NOT NULL,
                    excerpt TEXT NOT NULL,
                    createdAt INTEGER NOT NULL DEFAULT 0,
                    FOREIGN KEY(novelId) REFERENCES tracked_novels(id) ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS index_reader_bookmarks_novelId ON reader_bookmarks(novelId)")

            // 6. Migrate existing v1 library_books rows into tracked_novels & novel_epubs without data loss
            db.execSQL(
                """
                INSERT OR IGNORE INTO tracked_novels (
                    novelUrl, listUrl, title, author, coverUrl, localCoverPath,
                    status, totalChaptersOnSite, newChaptersCount, lastCheckedAt,
                    createdAt, updatedAt
                )
                SELECT
                    novelUrl, listUrl, title, author, coverUrl, localCoverPath,
                    'READING', MAX(totalChaptersOnSite), 0, MAX(downloadedAt),
                    MIN(downloadedAt), MAX(downloadedAt)
                FROM library_books
                GROUP BY novelUrl
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO novel_epubs (
                    novelId, fromChapter, toChapter, fileUri, fileName,
                    fileSizeBytes, locationLabel, createdAt, isMissing
                )
                SELECT
                    tn.id, lb.fromChapter, lb.toChapter, lb.fileUri, lb.fileName,
                    lb.fileSizeBytes, 'Downloads', lb.downloadedAt, 0
                FROM library_books lb
                INNER JOIN tracked_novels tn ON tn.novelUrl = lb.novelUrl
                """.trimIndent()
            )
        }
    }
}
