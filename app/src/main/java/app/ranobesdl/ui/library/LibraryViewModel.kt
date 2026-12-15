package app.ranobesdl.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.ranobesdl.data.db.NovelStatus
import app.ranobesdl.data.db.TrackedNovelWithStats
import app.ranobesdl.data.repository.TrackerRepository
import app.ranobesdl.data.repository.UpdateCheckSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LibrarySort {
    RECENTLY_READ,
    RECENTLY_UPDATED,
    TITLE,
    NEW_CHAPTERS,
}

data class CheckAllProgress(
    val checked: Int,
    val total: Int,
    val currentTitle: String,
)

class LibraryViewModel(
    private val trackerRepository: TrackerRepository,
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _statusFilter = MutableStateFlow<NovelStatus?>(null)
    val statusFilter: StateFlow<NovelStatus?> = _statusFilter.asStateFlow()

    private val _sortMode = MutableStateFlow(LibrarySort.RECENTLY_READ)
    val sortMode: StateFlow<LibrarySort> = _sortMode.asStateFlow()

    private val _checkAllProgress = MutableStateFlow<CheckAllProgress?>(null)
    val checkAllProgress: StateFlow<CheckAllProgress?> = _checkAllProgress.asStateFlow()

    private val _checkAllSummary = MutableStateFlow<UpdateCheckSummary?>(null)
    val checkAllSummary: StateFlow<UpdateCheckSummary?> = _checkAllSummary.asStateFlow()

    val novels: StateFlow<List<TrackedNovelWithStats>> = combine(
        trackerRepository.allNovelsWithStatsFlow,
        _searchQuery,
        _statusFilter,
        _sortMode,
    ) { all, query, filter, sort ->
        val q = query.trim().lowercase()
        val filtered = all.filter { item ->
            val matchesStatus = filter == null || item.novel.status == filter
            val matchesQuery = q.isEmpty() ||
                item.novel.title.lowercase().contains(q) ||
                item.novel.author.lowercase().contains(q)
            matchesStatus && matchesQuery
        }
        when (sort) {
            LibrarySort.RECENTLY_READ -> filtered.sortedWith(
                compareByDescending<TrackedNovelWithStats> { it.novel.lastReadAt }
                    .thenByDescending { it.novel.updatedAt }
            )
            LibrarySort.RECENTLY_UPDATED -> filtered.sortedByDescending { it.novel.updatedAt }
            LibrarySort.TITLE -> filtered.sortedBy { it.novel.title.lowercase() }
            LibrarySort.NEW_CHAPTERS -> filtered.sortedWith(
                compareByDescending<TrackedNovelWithStats> { it.novel.newChaptersCount }
                    .thenByDescending { it.novel.updatedAt }
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
    }

    fun onStatusFilterChanged(status: NovelStatus?) {
        _statusFilter.value = status
    }

    fun onSortChanged(sort: LibrarySort) {
        _sortMode.value = sort
    }

    fun checkAllForUpdates() {
        if (_checkAllProgress.value != null) return
        viewModelScope.launch {
            _checkAllProgress.value = CheckAllProgress(0, 0, "")
            try {
                val summary = trackerRepository.checkAllNovelsForUpdates { checked, total, title ->
                    _checkAllProgress.value = CheckAllProgress(checked, total, title)
                }
                _checkAllSummary.value = summary
            } finally {
                _checkAllProgress.value = null
            }
        }
    }

    fun consumeCheckAllSummary() {
        _checkAllSummary.value = null
    }

    class Factory(private val trackerRepository: TrackerRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            LibraryViewModel(trackerRepository) as T
    }
}
