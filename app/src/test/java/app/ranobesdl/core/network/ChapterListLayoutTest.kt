package app.ranobesdl.core.network

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterListLayoutTest {

    @Test
    fun singlePage_mapsEveryChapterToPage1() {
        val layout = ChapterListLayout(
            pagesCount = 1,
            oldestPageSize = 12,
            middlePageSize = 25,
            firstPageSize = 12,
        )
        assertEquals(12, layout.totalChapters)
        assertEquals(ChapterPageSlot(page = 1, offsetInOldestFirst = 0), layout.locateChapter(1))
        assertEquals(ChapterPageSlot(page = 1, offsetInOldestFirst = 11), layout.locateChapter(12))
        assertNull(layout.locateChapter(0))
        assertNull(layout.locateChapter(13))
        assertEquals(1, layout.startChapterNumberForPage(1))
    }

    @Test
    fun shortFirstPage_mapsOldestMiddleAndNewestPagesAccurately() {
        // 3 pages: page 3 (oldest) = 25 [1..25], page 2 = 25 [26..50], page 1 (newest) = 5 [51..55]
        val layout = ChapterListLayout(
            pagesCount = 3,
            oldestPageSize = 25,
            middlePageSize = 25,
            firstPageSize = 5,
        )
        assertEquals(55, layout.totalChapters)
        assertEquals(ChapterPageSlot(page = 3, offsetInOldestFirst = 0), layout.locateChapter(1))
        assertEquals(ChapterPageSlot(page = 3, offsetInOldestFirst = 24), layout.locateChapter(25))
        assertEquals(ChapterPageSlot(page = 2, offsetInOldestFirst = 0), layout.locateChapter(26))
        assertEquals(ChapterPageSlot(page = 2, offsetInOldestFirst = 24), layout.locateChapter(50))
        assertEquals(ChapterPageSlot(page = 1, offsetInOldestFirst = 0), layout.locateChapter(51))
        assertEquals(ChapterPageSlot(page = 1, offsetInOldestFirst = 4), layout.locateChapter(55))
        assertNull(layout.locateChapter(56))

        assertEquals(1, layout.startChapterNumberForPage(3))
        assertEquals(26, layout.startChapterNumberForPage(2))
        assertEquals(51, layout.startChapterNumberForPage(1))
    }

    @Test
    fun shortLastPage_andNon25MiddlePage_mapsAccurately() {
        // 4 pages: page 4 (oldest) = 7 [1..7], page 3 = 20 [8..27], page 2 = 20 [28..47], page 1 = 20 [48..67]
        val layout = ChapterListLayout(
            pagesCount = 4,
            oldestPageSize = 7,
            middlePageSize = 20,
            firstPageSize = 20,
        )
        assertEquals(67, layout.totalChapters)
        assertEquals(ChapterPageSlot(page = 4, offsetInOldestFirst = 0), layout.locateChapter(1))
        assertEquals(ChapterPageSlot(page = 4, offsetInOldestFirst = 6), layout.locateChapter(7))
        assertEquals(ChapterPageSlot(page = 3, offsetInOldestFirst = 0), layout.locateChapter(8))
        assertEquals(ChapterPageSlot(page = 3, offsetInOldestFirst = 19), layout.locateChapter(27))
        assertEquals(ChapterPageSlot(page = 2, offsetInOldestFirst = 0), layout.locateChapter(28))
        assertEquals(ChapterPageSlot(page = 2, offsetInOldestFirst = 19), layout.locateChapter(47))
        assertEquals(ChapterPageSlot(page = 1, offsetInOldestFirst = 0), layout.locateChapter(48))
        assertEquals(ChapterPageSlot(page = 1, offsetInOldestFirst = 19), layout.locateChapter(67))
        assertNull(layout.locateChapter(68))

        assertEquals(listOf(4, 3), layout.pagesNeededForChapters(1..20))
    }

    @Test
    fun largeNovel82Pages_onlyRequestsNeededPagesAndPersistsIncrementally() = runTest {
        // 82 pages: page 82 = 25 [1..25], pages 81..2 = 25 each, page 1 = 15 [2026..2040] -> 2040 chapters
        val total = 2040
        val pages = 82
        val fetchedOrder = mutableListOf<Int>()
        val persistedPages = mutableListOf<Pair<Int, List<Int>>>()

        fun buildFakePage(page: Int): ListPageResult {
            val start = when (page) {
                pages -> 1
                else -> 25 + (pages - 1 - page) * 25 + 1
            }
            val size = if (page == 1) 15 else 25
            // Ranobes pages are newest-first
            val newestFirst = (start + size - 1 downTo start).map { n ->
                ListPageChapter(url = "https://ranobes.net/novel/$n.html", title = "Chapter $n")
            }
            return ListPageResult(
                links = newestFirst.map { it.url },
                pagesCount = pages,
                totalChaptersHint = total,
                limit = 25,
                chapters = newestFirst,
            )
        }

        val resolver = LazyChapterListResolver(
            fetchPage = { page ->
                fetchedOrder += page
                buildFakePage(page)
            },
            onPageParsed = { page, numbered, _ ->
                persistedPages += page to numbered.map { it.first }
            },
        )

        val header = resolver.initialize()
        assertEquals(2040, header.totalChapters)
        assertEquals(82, header.pagesCount)
        assertEquals(listOf(1), fetchedOrder)

        // Resolving Ch 1..25 only fetches page 82 (does not even fetch page 2 yet)
        val ch1 = resolver.resolveChapter(1)
        assertNotNull(ch1)
        assertEquals("https://ranobes.net/novel/1.html", ch1!!.url)
        val ch25 = resolver.resolveChapter(25)
        assertEquals("https://ranobes.net/novel/25.html", ch25!!.url)
        assertEquals(listOf(1, 82), fetchedOrder)
        assertTrue(persistedPages.any { it.first == 82 && it.second == (1..25).toList() })

        // Resolving Ch 26..50 fetches page 2 (to measure middle size) and page 81, total 4 requests
        val ch26 = resolver.resolveChapter(26)
        assertEquals("https://ranobes.net/novel/26.html", ch26!!.url)
        val ch50 = resolver.resolveChapter(50)
        assertEquals("https://ranobes.net/novel/50.html", ch50!!.url)
        assertEquals(listOf(1, 82, 2, 81), fetchedOrder)
        assertTrue(persistedPages.any { it.first == 81 && it.second == (26..50).toList() })
    }

    @Test
    fun reuseSavedChapters_skipsNetworkAndHandlesNewChaptersAdded() = runTest {
        // Previously saved chapters 1..50 in Room from an earlier 55-chapter run
        val savedInRoom = (1..50).associateWith { n ->
            ListPageChapter(url = "https://ranobes.net/novel/$n.html", title = "Chapter $n")
        }

        // Now 3 new chapters were released on Ranobes (total 58, 3 pages: p3=25 [1..25], p2=25 [26..50], p1=8 [51..58])
        val fetchedPages = mutableListOf<Int>()
        fun fakePageAfterUpdate(page: Int): ListPageResult {
            val range = when (page) {
                3 -> 1..25
                2 -> 26..50
                1 -> 51..58
                else -> IntRange.EMPTY
            }
            val newestFirst = range.reversed().map { n ->
                ListPageChapter(url = "https://ranobes.net/novel/$n.html", title = "Chapter $n")
            }
            return ListPageResult(
                links = newestFirst.map { it.url },
                pagesCount = 3,
                totalChaptersHint = 58,
                limit = 25,
                chapters = newestFirst,
            )
        }

        val resolver = LazyChapterListResolver(
            fetchPage = { page ->
                fetchedPages += page
                fakePageAfterUpdate(page)
            },
            initialKnownChapters = savedInRoom,
        )

        // All of 1..50 resolve from Room with zero network requests
        for (n in 1..50) {
            val resolved = resolver.resolveChapter(n)
            assertNotNull(resolved)
            assertEquals("https://ranobes.net/novel/$n.html", resolved!!.url)
        }
        assertTrue(fetchedPages.isEmpty())

        // Requesting newly released Ch 58 measures layout and resolves Ch 58 accurately
        val ch58 = resolver.resolveChapter(58)
        assertNotNull(ch58)
        assertEquals("https://ranobes.net/novel/58.html", ch58!!.url)
        assertEquals(58, resolver.currentTotalChapters())
    }
}
