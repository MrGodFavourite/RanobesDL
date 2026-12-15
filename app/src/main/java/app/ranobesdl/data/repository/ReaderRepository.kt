package app.ranobesdl.data.repository

import app.ranobesdl.core.epub.ChapterCache
import app.ranobesdl.core.epub.EpubReader
import app.ranobesdl.core.network.ChapterContent
import app.ranobesdl.core.network.RanobesClient
import app.ranobesdl.core.network.RanobesParser
import app.ranobesdl.core.network.RanobesUrlClassifier
import app.ranobesdl.core.reader.ChapterParagraphParser
import app.ranobesdl.core.reader.ReaderBlock
import app.ranobesdl.data.db.ReaderBookmarkEntity
import app.ranobesdl.data.db.TrackedChapterEntity
import app.ranobesdl.data.db.TrackedNovelEntity
import app.ranobesdl.data.db.TrackerDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.IOException

enum class ChapterLoadSource {
    CACHE,
    EPUB,
    ONLINE,
}

data class LoadedChapter(
    val novelId: Long?,
    val novelTitle: String,
    val chapterUrl: String,
    val chapterNumber: Int,
    val title: String,
    val blocks: List<ReaderBlock>,
    val source: ChapterLoadSource,
    val prevChapterUrl: String?,
    val nextChapterUrl: String?,
    val chaptersList: List<TrackedChapterEntity>,
)

/**
 * Loads chapters for the built-in Reader from local cache, saved EPUBs, or online Ranobes pages,
 * and persists reading/TTS position and bookmarks into Room.
 */
class ReaderRepository(
    private val trackerDao: TrackerDao,
    private val chapterCache: ChapterCache,
    private val epubReader: EpubReader,
    private val ranobesClient: RanobesClient,
) {
    fun observeBookmarks(novelId: Long): Flow<List<ReaderBookmarkEntity>> =
        trackerDao.observeBookmarks(novelId)

    suspend fun loadChapter(
        novelId: Long?,
        chapterUrl: String,
        fallbackNovelTitle: String = "",
    ): LoadedChapter = withContext(Dispatchers.IO) {
        val canonicalUrl = RanobesUrlClassifier.canonicalize(chapterUrl)
        val novel: TrackedNovelEntity? = novelId?.let { trackerDao.getNovelById(it) }
        val chapters: List<TrackedChapterEntity> = novel?.let { trackerDao.getChapters(it.id) }.orEmpty()
        val matchedIndex = chapters.indexOfFirst {
            RanobesUrlClassifier.canonicalize(it.chapterUrl) == canonicalUrl
        }
        val matchedChapter = chapters.getOrNull(matchedIndex)
        val chapterNumber = matchedChapter?.chapterNumber ?: 1
        val novelTitle = novel?.title?.ifBlank { fallbackNovelTitle } ?: fallbackNovelTitle

        val prevFromTracker = if (matchedIndex > 0) chapters[matchedIndex - 1].chapterUrl else null
        val nextFromTracker = if (matchedIndex in 0 until chapters.lastIndex) chapters[matchedIndex + 1].chapterUrl else null

        // 1. Try local ChapterCache first
        if (novelTitle.isNotBlank()) {
            val cached = chapterCache.readChapter(novelTitle, canonicalUrl, chapterNumber)
                ?: chapterCache.readChapter(novelTitle, chapterUrl, chapterNumber)
            if (cached != null) {
                val blocks = ChapterParagraphParser.parse(cached.bodyXhtml, cached.imageUrls)
                return@withContext LoadedChapter(
                    novelId = novel?.id,
                    novelTitle = novelTitle,
                    chapterUrl = canonicalUrl,
                    chapterNumber = chapterNumber,
                    title = cached.title.ifBlank { matchedChapter?.title.orEmpty().ifBlank { "Chapter $chapterNumber" } },
                    blocks = blocks,
                    source = ChapterLoadSource.CACHE,
                    prevChapterUrl = prevFromTracker,
                    nextChapterUrl = nextFromTracker,
                    chaptersList = chapters,
                )
            }
        }

        // 2. Try reading from a saved EPUB for this novel
        if (novel != null) {
            val epubs = trackerDao.getEpubs(novel.id)
            val matchingEpub = epubs.firstOrNull { !it.isMissing && chapterNumber in it.fromChapter..it.toChapter }
                ?: epubs.firstOrNull { !it.isMissing }
            if (matchingEpub != null) {
                val fromEpub = epubReader.readChapterByNumber(
                    epubUri = matchingEpub.fileUri,
                    chapterNumber = chapterNumber,
                    fallbackIndex = (chapterNumber - matchingEpub.fromChapter).coerceAtLeast(0),
                )
                if (fromEpub != null) {
                    val blocks = ChapterParagraphParser.parse(fromEpub.bodyXhtml, fromEpub.imageUrls)
                    return@withContext LoadedChapter(
                        novelId = novel.id,
                        novelTitle = novelTitle,
                        chapterUrl = canonicalUrl,
                        chapterNumber = chapterNumber,
                        title = fromEpub.title.ifBlank { matchedChapter?.title.orEmpty().ifBlank { "Chapter $chapterNumber" } },
                        blocks = blocks,
                        source = ChapterLoadSource.EPUB,
                        prevChapterUrl = prevFromTracker,
                        nextChapterUrl = nextFromTracker,
                        chaptersList = chapters,
                    )
                }
            }
        }

        // 3. Fetch online via RanobesClient (shares WebView cookies and User-Agent)
        val html = ranobesClient.get(canonicalUrl)
        val parsed = RanobesParser.parseChapter(html, canonicalUrl)
            ?: throw IOException("Could not read chapter text from this page")
        val pageLinks = RanobesParser.parseChapterPageLinks(html, canonicalUrl)

        if (novelTitle.isNotBlank()) {
            runCatching { chapterCache.writeChapter(novelTitle, canonicalUrl, parsed.copy(number = chapterNumber)) }
        }

        val blocks = ChapterParagraphParser.parse(parsed.bodyXhtml, parsed.imageUrls)
        LoadedChapter(
            novelId = novel?.id,
            novelTitle = novelTitle.ifBlank { "Ranobes Reader" },
            chapterUrl = canonicalUrl,
            chapterNumber = chapterNumber,
            title = parsed.title.ifBlank { matchedChapter?.title.orEmpty().ifBlank { "Chapter $chapterNumber" } },
            blocks = blocks,
            source = ChapterLoadSource.ONLINE,
            prevChapterUrl = prevFromTracker ?: pageLinks.prevChapterUrl,
            nextChapterUrl = nextFromTracker ?: pageLinks.nextChapterUrl,
            chaptersList = chapters,
        )
    }

    suspend fun saveReadingPosition(
        novelId: Long,
        chapterUrl: String,
        chapterNumber: Int,
        paragraphIndex: Int,
        scrollOffset: Int,
    ) = withContext(Dispatchers.IO) {
        val canonical = RanobesUrlClassifier.canonicalize(chapterUrl)
        trackerDao.updateReadingPosition(
            novelId = novelId,
            chapterUrl = canonical,
            chapterNumber = chapterNumber,
            paragraphIndex = paragraphIndex,
            scrollOffset = scrollOffset,
        )
        trackerDao.markChapterRead(novelId, canonical)
    }

    suspend fun saveTtsPosition(
        novelId: Long,
        chapterUrl: String,
        chapterNumber: Int,
        paragraphIndex: Int,
    ) = withContext(Dispatchers.IO) {
        val canonical = RanobesUrlClassifier.canonicalize(chapterUrl)
        trackerDao.updateTtsPosition(
            novelId = novelId,
            chapterUrl = canonical,
            chapterNumber = chapterNumber,
            paragraphIndex = paragraphIndex,
        )
        trackerDao.markChapterRead(novelId, canonical)
    }

    suspend fun addBookmark(
        novelId: Long,
        chapterUrl: String,
        chapterNumber: Int,
        chapterTitle: String,
        paragraphIndex: Int,
        excerpt: String,
    ): Long = withContext(Dispatchers.IO) {
        trackerDao.insertBookmark(
            ReaderBookmarkEntity(
                novelId = novelId,
                chapterUrl = RanobesUrlClassifier.canonicalize(chapterUrl),
                chapterNumber = chapterNumber,
                chapterTitle = chapterTitle,
                paragraphIndex = paragraphIndex,
                excerpt = excerpt.take(160),
            )
        )
    }

    suspend fun removeBookmark(bookmarkId: Long) = withContext(Dispatchers.IO) {
        trackerDao.deleteBookmark(bookmarkId)
    }
}
