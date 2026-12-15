package app.ranobesdl.ui.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.ranobesdl.core.network.ChallengeException
import app.ranobesdl.core.network.ChapterListLayout
import app.ranobesdl.core.network.DownloadRangePlanner
import app.ranobesdl.core.network.ListPageChapter
import app.ranobesdl.core.network.ListPageResult
import app.ranobesdl.core.network.NoInternetException
import app.ranobesdl.core.network.NovelPreview
import app.ranobesdl.core.network.RanobesClient
import app.ranobesdl.core.network.RanobesPageType
import app.ranobesdl.core.network.RanobesParser
import app.ranobesdl.core.network.RanobesUrlClassifier
import app.ranobesdl.data.repository.DownloadRepository
import app.ranobesdl.data.repository.TrackerRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ChapterListSort {
    NEWEST_FIRST,
    OLDEST_FIRST,
}

data class DisplayedChapterRow(
    val number: Int,
    val title: String,
    val url: String,
)

sealed interface NovelLoadError {
    data object InvalidUrl : NovelLoadError
    data object NoInternet : NovelLoadError
    data class Generic(val message: String) : NovelLoadError
}

data class BrowseNovelUiState(
    val sourceUrl: String = "",
    val isLoading: Boolean = true,
    val preview: NovelPreview? = null,
    val error: NovelLoadError? = null,
    val pendingChallengeUrl: String? = null,
    val trackedNovelId: Long? = null,
    // Lazy chapter list
    val chapterSort: ChapterListSort = ChapterListSort.NEWEST_FIRST,
    val chapters: List<DisplayedChapterRow> = emptyList(),
    val isLoadingMoreChapters: Boolean = false,
    val hasMoreChapters: Boolean = false,
    val chaptersError: String? = null,
    // Range picker bottom sheet
    val showDownloadSheet: Boolean = false,
    val fromText: String = "1",
    val toText: String = "",
    val rangeError: Boolean = false,
    val queuedJobId: Long? = null,
    // Pending reader navigation (e.g. when tapping Read button)
    val openReaderTarget: Triple<Long?, String, String>? = null,
    val isResolvingReadTarget: Boolean = false,
) {
    val totalChapters: Int get() = preview?.totalChapters ?: 0
    val fromInt: Int get() = (fromText.toIntOrNull() ?: 1).coerceIn(1, totalChapters.coerceAtLeast(1))
    val toInt: Int
        get() = (toText.toIntOrNull() ?: totalChapters.coerceAtLeast(1))
            .coerceIn(fromInt, totalChapters.coerceAtLeast(1))
}

class BrowseNovelViewModel(
    private val initialUrl: String,
    private val ranobesClient: RanobesClient,
    private val downloadRepository: DownloadRepository,
    private val trackerRepository: TrackerRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(BrowseNovelUiState(sourceUrl = initialUrl))
    val uiState: StateFlow<BrowseNovelUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var pagesCount: Int = 1
    private var limit: Int = ChapterListLayout.DEFAULT_LIMIT
    private var nextPageToLoad: Int = 2
    private var cachedFirstPage: ListPageResult? = null
    private var pendingRetryAction: (() -> Unit)? = null

    init {
        loadNovel()
    }

    fun loadNovel() {
        val normalized = RanobesParser.normalizeUrl(initialUrl)
        if (normalized == null || !RanobesParser.isValidRanobesUrl(normalized)) {
            _uiState.update { it.copy(isLoading = false, error = NovelLoadError.InvalidUrl) }
            return
        }

        loadJob?.cancel()
        pendingRetryAction = { loadNovel() }
        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    error = null,
                    pendingChallengeUrl = null,
                )
            }
            try {
                // If user shared a chapter URL, resolve parent novel URL first
                val targetNovelUrl = withContext(Dispatchers.IO) {
                    if (RanobesUrlClassifier.classify(normalized) == RanobesPageType.CHAPTER) {
                        val html = ranobesClient.get(normalized)
                        RanobesParser.parseChapterPageLinks(html, normalized).novelUrl ?: normalized
                    } else {
                        normalized
                    }
                }

                val preview = withContext(Dispatchers.IO) {
                    ranobesClient.fetchNovelPreview(targetNovelUrl)
                }
                val tracked = trackerRepository.getNovelByUrl(preview.info.url)

                cachedFirstPage = preview.firstListPage
                pagesCount = preview.listPagesCount.coerceAtLeast(1)
                limit = preview.firstListPage?.limit ?: ChapterListLayout.DEFAULT_LIMIT

                val firstRows = buildNewestFirstRows(
                    pageResult = preview.firstListPage,
                    totalChapters = preview.totalChapters,
                )
                nextPageToLoad = 2

                // Persist page 1 immediately if already tracked in Library
                if (tracked != null && firstRows.isNotEmpty()) {
                    trackerRepository.reconcileChapterRange(
                        novelId = tracked.id,
                        novelTitle = preview.info.title,
                        numberedChapters = firstRows.map { it.number to ListPageChapter(it.url, it.title) },
                        totalChaptersOnSite = preview.totalChapters,
                        markNewlyDiscovered = false,
                    )
                }

                _uiState.update { current ->
                    val maxCh = preview.totalChapters.coerceAtLeast(1)
                    val preservedFrom = current.fromText.toIntOrNull()?.coerceIn(1, maxCh)?.toString() ?: "1"
                    val preservedTo = current.toText.toIntOrNull()?.coerceIn(1, maxCh)?.toString() ?: maxCh.toString()
                    current.copy(
                        sourceUrl = targetNovelUrl,
                        isLoading = false,
                        preview = preview,
                        error = null,
                        trackedNovelId = tracked?.id,
                        chapterSort = ChapterListSort.NEWEST_FIRST,
                        chapters = firstRows,
                        hasMoreChapters = pagesCount > 1,
                        chaptersError = null,
                        fromText = preservedFrom,
                        toText = preservedTo,
                        rangeError = false,
                    )
                }
            } catch (e: ChallengeException) {
                _uiState.update {
                    it.copy(isLoading = false, pendingChallengeUrl = e.url)
                }
            } catch (_: NoInternetException) {
                _uiState.update {
                    it.copy(isLoading = false, error = NovelLoadError.NoInternet)
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = NovelLoadError.Generic(e.message ?: "Could not load novel"),
                    )
                }
            }
        }
    }

    fun onChallengeResult(solved: Boolean) {
        _uiState.update { it.copy(pendingChallengeUrl = null) }
        val action = pendingRetryAction
        pendingRetryAction = null
        if (solved && action != null) {
            action.invoke()
        } else if (!solved && _uiState.value.preview == null) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    error = NovelLoadError.Generic("Security check was cancelled"),
                )
            }
        } else if (!solved) {
            _uiState.update {
                it.copy(
                    isLoadingMoreChapters = false,
                    isResolvingReadTarget = false,
                    chaptersError = "Security check was cancelled",
                )
            }
        }
    }

    fun toggleChapterSort(sort: ChapterListSort) {
        val state = _uiState.value
        val preview = state.preview ?: return
        if (state.chapterSort == sort && state.chapters.isNotEmpty()) return

        if (sort == ChapterListSort.NEWEST_FIRST) {
            val firstRows = buildNewestFirstRows(
                pageResult = cachedFirstPage,
                totalChapters = preview.totalChapters,
            )
            nextPageToLoad = 2
            _uiState.update {
                it.copy(
                    chapterSort = sort,
                    chapters = firstRows,
                    hasMoreChapters = pagesCount > 1,
                    chaptersError = null,
                    isLoadingMoreChapters = false,
                )
            }
        } else {
            if (pagesCount <= 1) {
                val oldestRows = buildNewestFirstRows(cachedFirstPage, preview.totalChapters).asReversed()
                _uiState.update {
                    it.copy(
                        chapterSort = sort,
                        chapters = oldestRows,
                        hasMoreChapters = false,
                        chaptersError = null,
                        isLoadingMoreChapters = false,
                    )
                }
            } else {
                nextPageToLoad = pagesCount
                _uiState.update {
                    it.copy(
                        chapterSort = sort,
                        chapters = emptyList(),
                        hasMoreChapters = true,
                        chaptersError = null,
                    )
                }
                loadMoreChapters()
            }
        }
    }

    fun loadMoreChapters() {
        val state = _uiState.value
        val preview = state.preview ?: return
        if (state.isLoadingMoreChapters || !state.hasMoreChapters) return

        val pageToFetch = nextPageToLoad
        if (pageToFetch !in 1..pagesCount) {
            _uiState.update { it.copy(hasMoreChapters = false) }
            return
        }

        pendingRetryAction = { loadMoreChapters() }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMoreChapters = true, chaptersError = null) }
            try {
                val pageResult = if (pageToFetch == 1 && cachedFirstPage != null) {
                    cachedFirstPage!!
                } else {
                    withContext(Dispatchers.IO) {
                        ranobesClient.fetchListPage(preview.info.listUrl, pageToFetch)
                    }
                }

                val newRows = when (state.chapterSort) {
                    ChapterListSort.NEWEST_FIRST -> {
                        val existingLowest = state.chapters.minOfOrNull { it.number } ?: (preview.totalChapters + 1)
                        pageResult.chapters.mapIndexed { idx, ch ->
                            val num = (existingLowest - 1 - idx).coerceAtLeast(1)
                            DisplayedChapterRow(
                                number = num,
                                title = ch.title.ifBlank { "Chapter $num" },
                                url = ch.url,
                            )
                        }
                    }
                    ChapterListSort.OLDEST_FIRST -> {
                        val existingHighest = state.chapters.maxOfOrNull { it.number } ?: 0
                        pageResult.chapters.asReversed().mapIndexed { idx, ch ->
                            val num = existingHighest + 1 + idx
                            DisplayedChapterRow(
                                number = num,
                                title = ch.title.ifBlank { "Chapter $num" },
                                url = ch.url,
                            )
                        }
                    }
                }

                val trackedId = _uiState.value.trackedNovelId
                if (trackedId != null && newRows.isNotEmpty()) {
                    trackerRepository.reconcileChapterRange(
                        novelId = trackedId,
                        novelTitle = preview.info.title,
                        numberedChapters = newRows.map { it.number to ListPageChapter(it.url, it.title) },
                        totalChaptersOnSite = preview.totalChapters,
                        markNewlyDiscovered = false,
                    )
                }

                val nextPage = when (state.chapterSort) {
                    ChapterListSort.NEWEST_FIRST -> pageToFetch + 1
                    ChapterListSort.OLDEST_FIRST -> pageToFetch - 1
                }
                nextPageToLoad = nextPage
                val stillHasMore = nextPage in 1..pagesCount

                _uiState.update { current ->
                    val seen = current.chapters.mapTo(HashSet()) { RanobesUrlClassifier.canonicalize(it.url) }
                    val deduped = newRows.filter { seen.add(RanobesUrlClassifier.canonicalize(it.url)) }
                    current.copy(
                        chapters = current.chapters + deduped,
                        isLoadingMoreChapters = false,
                        hasMoreChapters = stillHasMore,
                        chaptersError = null,
                    )
                }
            } catch (e: ChallengeException) {
                _uiState.update {
                    it.copy(isLoadingMoreChapters = false, pendingChallengeUrl = e.url)
                }
            } catch (_: NoInternetException) {
                _uiState.update {
                    it.copy(isLoadingMoreChapters = false, chaptersError = "No internet connection")
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingMoreChapters = false,
                        chaptersError = e.message ?: "Could not load more chapters",
                    )
                }
            }
        }
    }

    fun addToLibrary() {
        val preview = _uiState.value.preview ?: return
        viewModelScope.launch {
            val tracked = trackerRepository.ensureTrackedNovel(
                info = preview.info,
                totalChapters = preview.totalChapters,
            )
            val rows = _uiState.value.chapters
            if (rows.isNotEmpty()) {
                trackerRepository.reconcileChapterRange(
                    novelId = tracked.id,
                    novelTitle = preview.info.title,
                    numberedChapters = rows.map { it.number to ListPageChapter(it.url, it.title) },
                    totalChaptersOnSite = preview.totalChapters,
                    markNewlyDiscovered = false,
                )
            }
            _uiState.update { it.copy(trackedNovelId = tracked.id) }
        }
    }

    fun startReading() {
        val state = _uiState.value
        val preview = state.preview ?: return
        if (state.isResolvingReadTarget) return

        pendingRetryAction = { startReading() }
        viewModelScope.launch {
            _uiState.update { it.copy(isResolvingReadTarget = true) }
            try {
                val tracked = state.trackedNovelId?.let { trackerRepository.getNovelById(it) }
                if (tracked != null && !tracked.lastReadChapterUrl.isNullOrBlank()) {
                    _uiState.update {
                        it.copy(
                            isResolvingReadTarget = false,
                            openReaderTarget = Triple(tracked.id, tracked.lastReadChapterUrl, preview.info.title),
                        )
                    }
                    return@launch
                }

                val loadedCh1 = state.chapters.firstOrNull { it.number == 1 }
                if (loadedCh1 != null) {
                    _uiState.update {
                        it.copy(
                            isResolvingReadTarget = false,
                            openReaderTarget = Triple(tracked?.id, loadedCh1.url, preview.info.title),
                        )
                    }
                    return@launch
                }

                val lastPage = if (pagesCount <= 1 && cachedFirstPage != null) {
                    cachedFirstPage!!
                } else {
                    withContext(Dispatchers.IO) {
                        ranobesClient.fetchListPage(preview.info.listUrl, pagesCount)
                    }
                }
                val ch1 = lastPage.chapters.lastOrNull()
                if (ch1 != null) {
                    if (tracked != null) {
                        val numbered = lastPage.chapters.asReversed().mapIndexed { i, c -> (i + 1) to c }
                        trackerRepository.reconcileChapterRange(
                            novelId = tracked.id,
                            novelTitle = preview.info.title,
                            numberedChapters = numbered,
                            totalChaptersOnSite = preview.totalChapters,
                            markNewlyDiscovered = false,
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isResolvingReadTarget = false,
                            openReaderTarget = Triple(tracked?.id, ch1.url, preview.info.title),
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(isResolvingReadTarget = false, chaptersError = "Chapter 1 not found")
                    }
                }
            } catch (e: ChallengeException) {
                _uiState.update {
                    it.copy(isResolvingReadTarget = false, pendingChallengeUrl = e.url)
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isResolvingReadTarget = false,
                        chaptersError = e.message ?: "Could not open chapter",
                    )
                }
            }
        }
    }

    fun consumeReaderTarget() {
        _uiState.update { it.copy(openReaderTarget = null) }
    }

    /**
     * Opens the Download Range picker. When [fromChapter] is provided (e.g. from tapping
     * "Download from here" on a chapter row in either ascending or descending order),
     * pre-fills `fromText` with that exact 1-based chronological chapter number.
     */
    fun openDownloadSheet(fromChapter: Int? = null) {
        val state = _uiState.value
        val total = state.totalChapters.coerceAtLeast(1)
        val clampedStart = fromChapter?.coerceIn(1, total)
        _uiState.update {
            it.copy(
                showDownloadSheet = true,
                fromText = clampedStart?.toString() ?: it.fromText.ifBlank { "1" },
                toText = if (clampedStart != null) total.toString() else it.toText.ifBlank { total.toString() },
                rangeError = false,
            )
        }
    }

    fun openDownloadFromRow(row: DisplayedChapterRow, indexInList: Int) {
        val state = _uiState.value
        val resolvedNum = DownloadRangePlanner.resolveChapterNumberFromList(
            explicitChapterNumber = row.number,
            indexInDisplayedList = indexInList,
            totalChapters = state.totalChapters.coerceAtLeast(1),
            isDescending = state.chapterSort == ChapterListSort.NEWEST_FIRST,
        )
        openDownloadSheet(fromChapter = resolvedNum)
    }

    fun closeDownloadSheet() {
        _uiState.update { it.copy(showDownloadSheet = false, rangeError = false) }
    }

    fun onRangeSliderChanged(from: Int, to: Int) {
        val max = _uiState.value.totalChapters.coerceAtLeast(1)
        val clampedFrom = from.coerceIn(1, max)
        val clampedTo = to.coerceIn(clampedFrom, max)
        _uiState.update {
            it.copy(
                fromText = clampedFrom.toString(),
                toText = clampedTo.toString(),
                rangeError = false,
            )
        }
    }

    fun onFromTextChanged(value: String) {
        _uiState.update { it.copy(fromText = value.filter { ch -> ch.isDigit() }, rangeError = false) }
    }

    fun onToTextChanged(value: String) {
        _uiState.update { it.copy(toText = value.filter { ch -> ch.isDigit() }, rangeError = false) }
    }

    fun selectAllChapters() {
        val total = _uiState.value.totalChapters.coerceAtLeast(1)
        _uiState.update { it.copy(fromText = "1", toText = total.toString(), rangeError = false) }
    }

    fun startDownload() {
        val state = _uiState.value
        val preview = state.preview ?: return
        val max = preview.totalChapters.coerceAtLeast(1)
        val from = state.fromText.toIntOrNull()
        val to = state.toText.toIntOrNull()
        if (from == null || to == null || from < 1 || to < from || from > max) {
            _uiState.update { it.copy(rangeError = true) }
            return
        }
        val planned = DownloadRangePlanner.planRange(
            fromChapter = from,
            toChapter = to,
            remoteTotalChapters = max,
        )
        if (planned == null) {
            _uiState.update { it.copy(rangeError = true) }
            return
        }
        viewModelScope.launch {
            val id = downloadRepository.enqueueDownload(preview, planned.fromChapter, planned.toChapter)
            _uiState.update {
                it.copy(
                    queuedJobId = id,
                    showDownloadSheet = false,
                    rangeError = false,
                )
            }
        }
    }

    fun consumeQueuedEvent() {
        _uiState.update { it.copy(queuedJobId = null) }
    }

    private fun buildNewestFirstRows(
        pageResult: ListPageResult?,
        totalChapters: Int,
    ): List<DisplayedChapterRow> {
        if (pageResult == null || pageResult.chapters.isEmpty()) return emptyList()
        val effectiveTotal = maxOf(totalChapters, pageResult.chapters.size)
        return pageResult.chapters.mapIndexed { idx, ch ->
            val num = (effectiveTotal - idx).coerceAtLeast(1)
            DisplayedChapterRow(
                number = num,
                title = ch.title.ifBlank { "Chapter $num" },
                url = ch.url,
            )
        }
    }

    class Factory(
        private val initialUrl: String,
        private val ranobesClient: RanobesClient,
        private val downloadRepository: DownloadRepository,
        private val trackerRepository: TrackerRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            BrowseNovelViewModel(initialUrl, ranobesClient, downloadRepository, trackerRepository) as T
    }
}
