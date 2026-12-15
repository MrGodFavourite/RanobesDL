package app.ranobesdl.core.backup

import app.ranobesdl.data.db.NovelEpubEntity
import app.ranobesdl.data.db.NovelStatus
import app.ranobesdl.data.db.ReaderBookmarkEntity
import app.ranobesdl.data.db.TrackedChapterEntity
import app.ranobesdl.data.db.TrackedNovelEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryBackupManagerTest {

    @Test
    fun jsonRoundTripPreservesNovelChaptersEpubsAndBookmarks() {
        val payload = LibraryBackupPayload(
            novels = listOf(
                BackupNovelBundle(
                    novel = TrackedNovelEntity(
                        novelUrl = "https://ranobes.net/novels/12345-test.html",
                        listUrl = "https://ranobes.net/chapters/12345/",
                        title = "Test Novel",
                        author = "Author Name",
                        status = NovelStatus.READING,
                        totalChaptersOnSite = 480,
                        lastReadChapterUrl = "https://ranobes.net/chapters/12345/999.html",
                        lastReadChapterNumber = 120,
                        lastReadParagraphIndex = 14,
                    ),
                    chapters = listOf(
                        TrackedChapterEntity(
                            novelId = 1L,
                            chapterUrl = "https://ranobes.net/chapters/12345/999.html",
                            chapterNumber = 120,
                            title = "Chapter 120",
                            isDownloaded = true,
                            isRead = true,
                        )
                    ),
                    epubs = listOf(
                        NovelEpubEntity(
                            novelId = 1L,
                            fromChapter = 1,
                            toChapter = 200,
                            fileUri = "content://downloads/test.epub",
                            fileName = "test_1-200.epub",
                            fileSizeBytes = 102400L,
                        )
                    ),
                    bookmarks = listOf(
                        ReaderBookmarkEntity(
                            novelId = 1L,
                            chapterUrl = "https://ranobes.net/chapters/12345/999.html",
                            chapterNumber = 120,
                            chapterTitle = "Chapter 120",
                            paragraphIndex = 14,
                            excerpt = "A memorable quote",
                        )
                    ),
                )
            )
        )

        val json = LibraryBackupManager.toJson(payload)
        val restored = LibraryBackupManager.fromJson(json)

        assertEquals(1, restored.novels.size)
        val bundle = restored.novels[0]
        assertEquals("Test Novel", bundle.novel.title)
        assertEquals(NovelStatus.READING, bundle.novel.status)
        assertEquals(120, bundle.novel.lastReadChapterNumber)
        assertEquals(14, bundle.novel.lastReadParagraphIndex)
        assertEquals(1, bundle.chapters.size)
        assertEquals(true, bundle.chapters[0].isDownloaded)
        assertEquals(1, bundle.epubs.size)
        assertEquals(1, bundle.bookmarks.size)
        assertEquals("A memorable quote", bundle.bookmarks[0].excerpt)
    }
}
