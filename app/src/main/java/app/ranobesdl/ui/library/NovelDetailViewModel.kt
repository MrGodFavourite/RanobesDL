package app.ranobesdl.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.ranobesdl.core.tracking.ChapterRangeFormatter
import app.ranobesdl.data.db.NovelEpubEntity
import app.ranobesdl.data.db.NovelStatus
import app.ranobesdl.data.db.TrackedChapterEntity
import app.ranobesdl.data.db.TrackedNovelWithStats
import app.ranobesdl.data.repository.DownloadRepository
import app.ranobesdl.data.repository.TrackerRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class ChapterFilter {
    ALL,
    DOWNLOADED,
    READ,
    FAILED,
    NEW,
}

class NovelDetailViewModel(
    private val novelId: Long,
    private val trackerRepository: TrackerRepository,
    private val downloadRepository: DownloadRepository,
) : ViewModel() {

    val novelWithStats: StateFlow<TrackedNovelWithStats?> =
        trackerRepository.observeNovelWithStats(novelId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val allChapters: StateFlow<List<TrackedChapterEntity>> =
        trackerRepository.observeChapters(novelId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val epubs: StateFlow<List<NovelEpubEntity>> =
        trackerRepository.observeEpubs(novelId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _chapterFilter = MutableStateFlow(ChapterFilter.ALL)
    val chapterFilter: StateFlow<ChapterFilter> = _chapterFilter.asStateFlow()

    val filteredChapters: StateFlow<List<TrackedChapterEntity>> = combine(
        allChapters,
        _chapterFilter,
    ) { list, filter ->
        when (filter) {
            ChapterFilter.ALL -> list
            ChapterFilter.DOWNLOADED -> list.filter { it.isDownloaded }
            ChapterFilter.READ -> list.filter { it.isRead }
            ChapterFilter.FAILED -> list.filter { it.isFailed }
            ChapterFilter.NEW -> list.filter { it.isNew }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloadedRangesSummary: StateFlow<String> = combine(allChapters, novelWithStats) { chs, _ ->
        ChapterRangeFormatter.format(chs.filter { it.isDownloaded }.map { it.chapterNumber })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "None")

    val missingChapterNumbers: StateFlow<List<Int>> = combine(allChapters, novelWithStats) { chs, stats ->
        val total = stats?.effectiveTotalChapters ?: chs.size
        val downloaded = chs.filter { it.isDownloaded }.map { it.chapterNumber }.toSet()
        (1..total).filter { it !in downloaded }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val failedChapterNumbers: StateFlow<List<Int>> = combine(allChapters, novelWithStats) { chs, _ ->
        chs.filter { it.isFailed }.map { it.chapterNumber }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            trackerRepository.verifyEpubFiles(novelId)
        }
    }

    fun setChapterFilter(filter: ChapterFilter) {
        _chapterFilter.value = filter
    }

    fun updateStatus(status: NovelStatus) {
        viewModelScope.launch { trackerRepository.updateNovelStatus(novelId, status) }
    }

    fun downloadNewChapters(onQueued: () -> Unit) {
        val stats = novelWithStats.value ?: return
        val novel = stats.novel
        val total = stats.effectiveTotalChapters
        val highestDownloaded = allChapters.value.filter { it.isDownloaded }.maxOfOrNull { it.chapterNumber } ?: 0
        val from = (highestDownloaded + 1).coerceAtMost(total.coerceAtLeast(1))
        if (total < from) return
        viewModelScope.launch {
            downloadRepository.enqueueNovelRange(novel, fromChapter = from, toChapter = total)
            onQueued()
        }
    }

    fun downloadMissingChapters(onQueued: () -> Unit) {
        val novel = novelWithStats.value?.novel ?: return
        val missing = missingChapterNumbers.value
        if (missing.isEmpty()) return
        viewModelScope.launch {
            downloadRepository.enqueueNovelRange(
                novel = novel,
                fromChapter = missing.first(),
                toChapter = missing.last(),
                specificChapterNumbers = missing,
            )
            onQueued()
        }
    }

    fun retryFailedChapters(onQueued: () -> Unit) {
        val novel = novelWithStats.value?.novel ?: return
        val failed = failedChapterNumbers.value
        if (failed.isEmpty()) return
        viewModelScope.launch {
            downloadRepository.enqueueNovelRange(
                novel = novel,
                fromChapter = failed.first(),
                toChapter = failed.last(),
                specificChapterNumbers = failed,
            )
            onQueued()
        }
    }

    fun resolveContinueReadingTarget(): Pair<String, Int>? {
        val novel = novelWithStats.value?.novel ?: return null
        val savedUrl = novel.lastReadChapterUrl
        if (!savedUrl.isNullOrBlank()) {
            return savedUrl to novel.lastReadParagraphIndex
        }
        val firstChapter = allChapters.value.firstOrNull { it.isDownloaded } ?: allChapters.value.firstOrNull()
        return firstChapter?.chapterUrl?.let { it to 0 }
    }

    fun deleteEpub(epub: NovelEpubEntity, deleteFile: Boolean) {
        viewModelScope.launch { trackerRepository.deleteEpub(epub, deleteFile) }
    }

    fun deleteNovel(deleteEpubs: Boolean, onDeleted: () -> Unit) {
        viewModelScope.launch {
            trackerRepository.deleteNovel(novelId, deleteEpubs)
            onDeleted()
        }
    }

    class Factory(
        private val novelId: Long,
        private val trackerRepository: TrackerRepository,
        private val downloadRepository: DownloadRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            NovelDetailViewModel(novelId, trackerRepository, downloadRepository) as T
    }
}
