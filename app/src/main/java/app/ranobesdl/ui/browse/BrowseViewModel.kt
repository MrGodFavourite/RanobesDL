package app.ranobesdl.ui.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.ranobesdl.core.network.CatalogNovelCard
import app.ranobesdl.core.network.ChallengeException
import app.ranobesdl.core.network.NoInternetException
import app.ranobesdl.core.network.RanobesClient
import app.ranobesdl.core.network.RanobesGenre
import app.ranobesdl.core.network.RanobesUrlClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface BrowseError {
    data object NoInternet : BrowseError
    data class Generic(val message: String) : BrowseError
}

data class BrowseUiState(
    val novels: List<CatalogNovelCard> = emptyList(),
    val selectedGenre: RanobesGenre? = null,
    val searchInput: String = "",
    val activeSearchQuery: String = "",
    val isSearchExpanded: Boolean = false,
    val isGridLayout: Boolean = true,
    val isInitialLoading: Boolean = true,
    val isAppending: Boolean = false,
    val isRefreshing: Boolean = false,
    val hasMore: Boolean = true,
    val currentPage: Int = 0,
    val error: BrowseError? = null,
    val appendError: BrowseError? = null,
    val pendingChallengeUrl: String? = null,
)

class BrowseViewModel(
    private val ranobesClient: RanobesClient,
) : ViewModel() {

    private val _uiState = MutableStateFlow(BrowseUiState())
    val uiState: StateFlow<BrowseUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var lastFailedWasAppend: Boolean = false

    init {
        loadFirstPage()
    }

    fun toggleLayout() {
        _uiState.update { it.copy(isGridLayout = !it.isGridLayout) }
    }

    fun setSearchExpanded(expanded: Boolean) {
        _uiState.update { state ->
            if (!expanded && state.activeSearchQuery.isNotEmpty()) {
                state.copy(isSearchExpanded = false, searchInput = "", activeSearchQuery = "")
            } else {
                state.copy(isSearchExpanded = expanded)
            }
        }
        if (!expanded && _uiState.value.activeSearchQuery.isEmpty() && _uiState.value.novels.isEmpty()) {
            loadFirstPage()
        }
    }

    fun onSearchInputChanged(value: String) {
        _uiState.update { it.copy(searchInput = value) }
    }

    fun submitSearch() {
        val query = _uiState.value.searchInput.trim()
        if (query == _uiState.value.activeSearchQuery && _uiState.value.novels.isNotEmpty()) return
        _uiState.update {
            it.copy(
                activeSearchQuery = query,
                selectedGenre = if (query.isNotEmpty()) null else it.selectedGenre,
            )
        }
        loadFirstPage()
    }

    fun clearSearch() {
        val hadActive = _uiState.value.activeSearchQuery.isNotEmpty()
        _uiState.update {
            it.copy(
                searchInput = "",
                activeSearchQuery = "",
                isSearchExpanded = false,
            )
        }
        if (hadActive) {
            loadFirstPage()
        }
    }

    fun selectGenre(genre: RanobesGenre?) {
        val current = _uiState.value
        if (current.selectedGenre == genre && current.activeSearchQuery.isEmpty() && current.novels.isNotEmpty()) {
            return
        }
        _uiState.update {
            it.copy(
                selectedGenre = genre,
                searchInput = "",
                activeSearchQuery = "",
                isSearchExpanded = false,
            )
        }
        loadFirstPage()
    }

    fun refresh() {
        loadFirstPage(isRefresh = true)
    }

    fun retry() {
        if (lastFailedWasAppend && _uiState.value.novels.isNotEmpty()) {
            loadNextPage()
        } else {
            loadFirstPage()
        }
    }

    fun onChallengeResult(solved: Boolean) {
        _uiState.update { it.copy(pendingChallengeUrl = null) }
        if (solved) {
            retry()
        } else {
            _uiState.update {
                if (lastFailedWasAppend && it.novels.isNotEmpty()) {
                    it.copy(
                        isAppending = false,
                        appendError = BrowseError.Generic("Security check was cancelled"),
                    )
                } else {
                    it.copy(
                        isInitialLoading = false,
                        isRefreshing = false,
                        error = BrowseError.Generic("Security check was cancelled"),
                    )
                }
            }
        }
    }

    fun loadFirstPage(isRefresh: Boolean = false) {
        loadJob?.cancel()
        lastFailedWasAppend = false
        val genreSlug = _uiState.value.selectedGenre?.slug
        val query = _uiState.value.activeSearchQuery.takeIf { it.isNotBlank() }

        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInitialLoading = !isRefresh && it.novels.isEmpty(),
                    isRefreshing = isRefresh || it.novels.isNotEmpty(),
                    isAppending = false,
                    error = null,
                    appendError = null,
                    pendingChallengeUrl = null,
                )
            }
            try {
                val result = withContext(Dispatchers.IO) {
                    ranobesClient.fetchCatalogPage(
                        appPage = 1,
                        genreSlug = genreSlug,
                        searchQuery = query,
                    )
                }
                _uiState.update {
                    it.copy(
                        novels = result.novels,
                        currentPage = 1,
                        hasMore = result.hasMore,
                        isInitialLoading = false,
                        isRefreshing = false,
                        error = null,
                        appendError = null,
                    )
                }
            } catch (e: ChallengeException) {
                _uiState.update {
                    it.copy(
                        isInitialLoading = false,
                        isRefreshing = false,
                        pendingChallengeUrl = e.url,
                    )
                }
            } catch (_: NoInternetException) {
                _uiState.update {
                    it.copy(
                        isInitialLoading = false,
                        isRefreshing = false,
                        error = BrowseError.NoInternet,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isInitialLoading = false,
                        isRefreshing = false,
                        error = BrowseError.Generic(e.message ?: "Could not load catalog"),
                    )
                }
            }
        }
    }

    fun loadNextPage() {
        val state = _uiState.value
        if (state.isInitialLoading || state.isRefreshing || state.isAppending || !state.hasMore) return
        if (state.pendingChallengeUrl != null) return

        val nextPage = state.currentPage + 1
        val genreSlug = state.selectedGenre?.slug
        val query = state.activeSearchQuery.takeIf { it.isNotBlank() }
        lastFailedWasAppend = true

        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isAppending = true, appendError = null) }
            try {
                val result = withContext(Dispatchers.IO) {
                    ranobesClient.fetchCatalogPage(
                        appPage = nextPage,
                        genreSlug = genreSlug,
                        searchQuery = query,
                    )
                }
                _uiState.update { current ->
                    val existingUrls = current.novels.mapTo(HashSet()) { RanobesUrlClassifier.canonicalize(it.url) }
                    val uniqueNew = result.novels.filter {
                        existingUrls.add(RanobesUrlClassifier.canonicalize(it.url))
                    }
                    current.copy(
                        novels = current.novels + uniqueNew,
                        currentPage = nextPage,
                        hasMore = result.hasMore && uniqueNew.isNotEmpty(),
                        isAppending = false,
                        appendError = null,
                    )
                }
            } catch (e: ChallengeException) {
                _uiState.update {
                    it.copy(
                        isAppending = false,
                        pendingChallengeUrl = e.url,
                    )
                }
            } catch (_: NoInternetException) {
                _uiState.update {
                    it.copy(
                        isAppending = false,
                        appendError = BrowseError.NoInternet,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAppending = false,
                        appendError = BrowseError.Generic(e.message ?: "Could not load more novels"),
                    )
                }
            }
        }
    }

    class Factory(
        private val ranobesClient: RanobesClient,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            BrowseViewModel(ranobesClient) as T
    }
}
