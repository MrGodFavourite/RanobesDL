package app.ranobesdl.core.network

/**
 * Maps 1-based chapter numbers (1 = oldest) to Ranobes chapter list page numbers (1 = newest)
 * and offsets within each page's oldest-first chapter list.
 *
 * Ranobes list pages can have a short first page (newest) OR a short last page (oldest), and the
 * middle page size does not always equal `limit`. Following QuickNovel's RanobesProvider, the
 * layout is measured from page 1, page 2 (when >= 3 pages), and the last page instead of assuming
 * a fixed 25 items per page.
 */
data class ChapterPageSlot(
    val page: Int,
    val offsetInOldestFirst: Int,
)

data class ChapterListLayout(
    val pagesCount: Int,
    val oldestPageSize: Int,
    val middlePageSize: Int,
    val firstPageSize: Int,
) {
    init {
        require(pagesCount >= 1) { "pagesCount must be >= 1" }
        require(oldestPageSize >= 0) { "oldestPageSize must be >= 0" }
        require(middlePageSize >= 1) { "middlePageSize must be >= 1" }
        require(firstPageSize >= 0) { "firstPageSize must be >= 0" }
    }

    val totalChapters: Int
        get() = when (pagesCount) {
            1 -> firstPageSize
            2 -> oldestPageSize + firstPageSize
            else -> oldestPageSize + (pagesCount - 2) * middlePageSize + firstPageSize
        }

    /**
     * Maps a 1-based [chapterNumber] (1 = oldest) to its list page and 0-based oldest-first offset.
     * Returns null if [chapterNumber] is out of bounds.
     */
    fun locateChapter(chapterNumber: Int): ChapterPageSlot? {
        if (chapterNumber < 1) return null
        val index = chapterNumber - 1

        if (pagesCount == 1) {
            return if (index < firstPageSize) {
                ChapterPageSlot(page = 1, offsetInOldestFirst = index)
            } else {
                null
            }
        }

        if (index < oldestPageSize) {
            return ChapterPageSlot(page = pagesCount, offsetInOldestFirst = index)
        }

        if (pagesCount == 2) {
            val offset = index - oldestPageSize
            return if (offset < firstPageSize) {
                ChapterPageSlot(page = 1, offsetInOldestFirst = offset)
            } else {
                null
            }
        }

        val fromOldest = index - oldestPageSize
        val block = (fromOldest / middlePageSize).coerceAtMost(pagesCount - 2)
        val page = pagesCount - 1 - block
        val offset = fromOldest - block * middlePageSize
        if (page == 1 && offset >= firstPageSize) return null
        if (page > 1 && offset >= middlePageSize) return null
        return ChapterPageSlot(page = page, offsetInOldestFirst = offset)
    }

    /**
     * Returns the 1-based chapter number of the oldest chapter (offset 0 in oldest-first order)
     * on the given 1-based list [page].
     */
    fun startChapterNumberForPage(page: Int): Int {
        val clamped = page.coerceIn(1, pagesCount)
        return when {
            pagesCount == 1 -> 1
            clamped == pagesCount -> 1
            pagesCount == 2 -> oldestPageSize + 1
            else -> {
                val block = pagesCount - 1 - clamped
                oldestPageSize + block * middlePageSize + 1
            }
        }
    }

    /**
     * Assigns exact 1-based chapter numbers to a list page whose [newestFirstChapters] are in
     * Ranobes' native newest-first order. Returns chapters in oldest-first order.
     */
    fun numberPageChapters(
        page: Int,
        newestFirstChapters: List<ListPageChapter>,
    ): List<Pair<Int, ListPageChapter>> {
        if (newestFirstChapters.isEmpty()) return emptyList()
        val start = startChapterNumberForPage(page)
        return newestFirstChapters.asReversed().mapIndexed { offset, chapter ->
            (start + offset) to chapter
        }
    }

    /**
     * Returns the distinct list page numbers required to cover [chapterNumbers], preserving
     * encounter order.
     */
    fun pagesNeededForChapters(chapterNumbers: Collection<Int>): List<Int> {
        val pages = LinkedHashSet<Int>()
        for (num in chapterNumbers) {
            locateChapter(num)?.let { pages += it.page }
        }
        return pages.toList()
    }

    companion object {
        const val DEFAULT_LIMIT = 25

        fun effectivePagesCount(firstPage: ListPageResult, fallbackTotal: Int = 0): Int {
            val limit = (firstPage.limit ?: DEFAULT_LIMIT).coerceAtLeast(1)
            return when {
                firstPage.pagesCount > 1 -> firstPage.pagesCount
                firstPage.totalChaptersHint != null && firstPage.totalChaptersHint > firstPage.chapters.size ->
                    ((firstPage.totalChaptersHint + limit - 1) / limit).coerceAtLeast(1)
                fallbackTotal > firstPage.chapters.size ->
                    ((fallbackTotal + limit - 1) / limit).coerceAtLeast(1)
                else -> firstPage.pagesCount.coerceAtLeast(1)
            }
        }
    }
}

data class LazyListHeader(
    val totalChapters: Int,
    val pagesCount: Int,
    val limit: Int,
)

/**
 * Lazily resolves chapter URLs on demand, measuring the real page layout only when needed,
 * reusing previously saved chapter URLs, and immediately persisting each fetched list page.
 */
class LazyChapterListResolver(
    private val fetchPage: suspend (page: Int) -> ListPageResult,
    private val onPageParsed: suspend (
        page: Int,
        numberedChapters: List<Pair<Int, ListPageChapter>>,
        totalChapters: Int,
    ) -> Unit = { _, _, _ -> },
    initialKnownChapters: Map<Int, ListPageChapter> = emptyMap(),
) {
    private val knownChapters = HashMap<Int, ListPageChapter>(initialKnownChapters)
    private val fetchedPages = HashMap<Int, ListPageResult>()
    private val persistedPages = HashSet<Int>()

    private var pagesCount: Int = 0
    private var limit: Int = ChapterListLayout.DEFAULT_LIMIT
    private var totalChaptersHint: Int = 0
    private var oldestPageSize: Int? = null
    private var middlePageSize: Int? = null
    private var fullLayout: ChapterListLayout? = null
    private var initialized: Boolean = false

    val cachedKnownCount: Int get() = knownChapters.size

    /**
     * Fetches page 1 (or reuses it if already fetched) to obtain the authoritative total chapter
     * count and page count. If the novel has only 1 list page, all chapters are persisted immediately.
     */
    suspend fun initialize(
        preloadedPage1: ListPageResult? = null,
        fallbackTotal: Int = 0,
    ): LazyListHeader {
        val page1 = preloadedPage1 ?: fetchedPages[1] ?: fetchPage(1)
        fetchedPages[1] = page1
        limit = (page1.limit ?: ChapterListLayout.DEFAULT_LIMIT).coerceAtLeast(1)
        pagesCount = ChapterListLayout.effectivePagesCount(page1, fallbackTotal)
        totalChaptersHint = page1.totalChaptersHint
            ?: if (pagesCount == 1) page1.chapters.size else maxOf(fallbackTotal, page1.chapters.size)
        initialized = true

        if (pagesCount == 1) {
            val layout = ChapterListLayout(
                pagesCount = 1,
                oldestPageSize = page1.chapters.size,
                middlePageSize = limit,
                firstPageSize = page1.chapters.size,
            )
            fullLayout = layout
            totalChaptersHint = layout.totalChapters
            persistPage(1, page1, layout)
        }

        return LazyListHeader(
            totalChapters = totalChaptersHint,
            pagesCount = pagesCount,
            limit = limit,
        )
    }

    /**
     * Resolves [chapterNumber] (1-based, oldest = 1), returning immediately if already known
     * from Room or a previously fetched page. Otherwise fetches only the minimum list page(s)
     * required and persists every parsed page immediately.
     */
    suspend fun resolveChapter(chapterNumber: Int): ListPageChapter? {
        if (chapterNumber < 1) return null
        knownChapters[chapterNumber]?.let { return it }

        if (!initialized) {
            initialize()
            knownChapters[chapterNumber]?.let { return it }
        }

        if (pagesCount <= 1) {
            return knownChapters[chapterNumber]
        }

        // Step 1: Measure the oldest (last) page if not yet fetched.
        // Chapters on the oldest page are always numbered 1..oldestPageSize regardless of page 2.
        if (oldestPageSize == null) {
            val lastPage = fetchedPages[pagesCount] ?: fetchPage(pagesCount).also { fetchedPages[pagesCount] = it }
            oldestPageSize = lastPage.chapters.size
            val oldestNumbered = lastPage.chapters.asReversed().mapIndexed { idx, ch -> (idx + 1) to ch }
            recordAndPersist(pagesCount, oldestNumbered, effectiveTotal())

            if (pagesCount == 2) {
                val page1 = fetchedPages[1]!!
                val layout = ChapterListLayout(
                    pagesCount = 2,
                    oldestPageSize = oldestPageSize!!,
                    middlePageSize = limit,
                    firstPageSize = page1.chapters.size,
                )
                fullLayout = layout
                totalChaptersHint = layout.totalChapters
                persistPage(1, page1, layout)
            }

            knownChapters[chapterNumber]?.let { return it }
        }

        // Step 2: If >= 3 pages and still not found, measure page 2 to get exact middlePageSize.
        val layout = fullLayout ?: run {
            val page2 = fetchedPages[2] ?: fetchPage(2).also { fetchedPages[2] = it }
            val measuredMiddle = page2.chapters.size.takeIf { it > 0 } ?: limit
            middlePageSize = measuredMiddle
            val page1 = fetchedPages[1]!!
            val built = ChapterListLayout(
                pagesCount = pagesCount,
                oldestPageSize = oldestPageSize!!,
                middlePageSize = measuredMiddle,
                firstPageSize = page1.chapters.size,
            )
            fullLayout = built
            totalChaptersHint = built.totalChapters
            persistPage(2, page2, built)
            persistPage(1, page1, built)
            built
        }

        knownChapters[chapterNumber]?.let { return it }

        // Step 3: Fetch the exact target page for this chapterNumber.
        val slot = layout.locateChapter(chapterNumber) ?: return null
        val targetPage = fetchedPages[slot.page] ?: fetchPage(slot.page).also { fetchedPages[slot.page] = it }
        persistPage(slot.page, targetPage, layout)

        return knownChapters[chapterNumber]
    }

    fun currentTotalChapters(): Int = effectiveTotal()

    private fun effectiveTotal(): Int = fullLayout?.totalChapters ?: totalChaptersHint

    private suspend fun persistPage(page: Int, result: ListPageResult, layout: ChapterListLayout) {
        val numbered = layout.numberPageChapters(page, result.chapters)
        recordAndPersist(page, numbered, layout.totalChapters)
    }

    private suspend fun recordAndPersist(
        page: Int,
        numbered: List<Pair<Int, ListPageChapter>>,
        total: Int,
    ) {
        for ((num, ch) in numbered) {
            knownChapters[num] = ch
        }
        if (persistedPages.add(page) && numbered.isNotEmpty()) {
            onPageParsed(page, numbered, total)
        }
    }
}
