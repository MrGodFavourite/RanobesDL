package app.ranobesdl.ui.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.ranobesdl.core.network.ChallengeException
import app.ranobesdl.core.network.NoInternetException
import app.ranobesdl.core.network.NovelPreview
import app.ranobesdl.core.network.RanobesClient
import app.ranobesdl.core.network.RanobesPageType
import app.ranobesdl.core.network.RanobesParser
import app.ranobesdl.core.network.RanobesUrlClassifier
import app.ranobesdl.data.preferences.SettingsRepository
import app.ranobesdl.data.preferences.UserSettings
import app.ranobesdl.data.repository.DownloadRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface PreviewError {
    data object InvalidUrl : PreviewError
    data object InvalidRange : PreviewError
    data object NoInternet : PreviewError
    data class ChallengeRequired(val url: String) : PreviewError
    data class Generic(val message: String) : PreviewError
}

data class BrowseUiState(
    val currentUrl: String = UserSettings.DEFAULT_BROWSER_URL,
    val pageTitle: String = "",
    val progress: Int = 100,
    val isRefreshing: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val pageType: RanobesPageType = RanobesPageType.SITE,
    // Preview bottom sheet (moved from Home)
    val showPreviewSheet: Boolean = false,
    val previewUrlInput: String = "",
    val isLoadingPreview: Boolean = false,
    val preview: NovelPreview? = null,
    val fromText: String = "1",
    val toText: String = "",
    val previewError: PreviewError? = null,
    val queuedEventId: Long? = null,
) {
    val totalChapters: Int get() = preview?.totalChapters ?: 0
    val fromInt: Int get() = (fromText.toIntOrNull() ?: 1).coerceIn(1, totalChapters.coerceAtLeast(1))
    val toInt: Int
        get() = (toText.toIntOrNull() ?: totalChapters.coerceAtLeast(1))
            .coerceIn(fromInt, totalChapters.coerceAtLeast(1))
}

class BrowseViewModel(
    private val settingsRepository: SettingsRepository,
    private val downloadRepository: DownloadRepository,
    private val ranobesClient: RanobesClient,
) : ViewModel() {

    private val _uiState = MutableStateFlow(BrowseUiState())
    val uiState: StateFlow<BrowseUiState> = _uiState.asStateFlow()

    val settings: StateFlow<UserSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    private var fetchJob: Job? = null

    init {
        viewModelScope.launch {
            val saved = settingsRepository.settingsFlow.first().lastBrowserUrl
            _uiState.update {
                it.copy(
                    currentUrl = saved,
                    pageType = RanobesUrlClassifier.classify(saved),
                )
            }
        }
    }

    fun onPageStateChanged(
        url: String?,
        title: String?,
        canGoBack: Boolean,
        canGoForward: Boolean,
    ) {
        val cleanUrl = url?.takeIf { it.startsWith("http") } ?: return
        val type = RanobesUrlClassifier.classify(cleanUrl)
        _uiState.update {
            it.copy(
                currentUrl = cleanUrl,
                pageTitle = title.orEmpty(),
                canGoBack = canGoBack,
                canGoForward = canGoForward,
                pageType = type,
            )
        }
        viewModelScope.launch {
            settingsRepository.setLastBrowserUrl(cleanUrl)
        }
    }

    fun onProgressChanged(progress: Int) {
        _uiState.update {
            it.copy(
                progress = progress.coerceIn(0, 100),
                isRefreshing = if (progress >= 100) false else it.isRefreshing,
            )
        }
    }

    fun setRefreshing(refreshing: Boolean) {
        _uiState.update { it.copy(isRefreshing = refreshing) }
    }

    fun toggleAdBlock(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAdBlockEnabled(enabled)
        }
    }

    fun openPreviewSheet(initialUrl: String? = null) {
        val target = initialUrl?.takeIf { it.isNotBlank() } ?: _uiState.value.currentUrl
        _uiState.update {
            it.copy(
                showPreviewSheet = true,
                previewUrlInput = target,
                previewError = null,
            )
        }
        if (RanobesParser.isValidRanobesUrl(target)) {
            fetchPreviewForUrl(target)
        }
    }

    fun closePreviewSheet() {
        _uiState.update { it.copy(showPreviewSheet = false) }
    }

    fun onSharedUrlReceived(raw: String) {
        val extracted = Regex("https?://\\S+").find(raw)?.value?.trimEnd('.', ',', ')', ']') ?: raw.trim()
        openPreviewSheet(extracted)
    }

    fun onPreviewUrlChanged(value: String) {
        _uiState.update { it.copy(previewUrlInput = value, previewError = null) }
    }

    fun fetchPreview() {
        fetchPreviewForUrl(_uiState.value.previewUrlInput)
    }

    private fun fetchPreviewForUrl(rawUrl: String) {
        val normalized = RanobesParser.normalizeUrl(rawUrl)
        if (normalized == null || !RanobesParser.isValidRanobesUrl(normalized)) {
            _uiState.update { it.copy(previewError = PreviewError.InvalidUrl, preview = null) }
            return
        }

        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    previewUrlInput = normalized,
                    isLoadingPreview = true,
                    previewError = null,
                )
            }
            try {
                // If user tapped Download on a chapter page, resolve parent novel URL first
                val targetNovelUrl = if (RanobesUrlClassifier.classify(normalized) == RanobesPageType.CHAPTER) {
                    withContext(Dispatchers.IO) {
                        val html = ranobesClient.get(normalized)
                        RanobesParser.parseChapterPageLinks(html, normalized).novelUrl
                    } ?: normalized
                } else {
                    normalized
                }

                val preview = downloadRepository.fetchNovelPreview(targetNovelUrl)
                _uiState.update {
                    it.copy(
                        previewUrlInput = targetNovelUrl,
                        isLoadingPreview = false,
                        preview = preview,
                        fromText = "1",
                        toText = preview.totalChapters.coerceAtLeast(1).toString(),
                        previewError = null,
                    )
                }
            } catch (e: ChallengeException) {
                _uiState.update {
                    it.copy(isLoadingPreview = false, previewError = PreviewError.ChallengeRequired(e.url))
                }
            } catch (_: NoInternetException) {
                _uiState.update {
                    it.copy(isLoadingPreview = false, previewError = PreviewError.NoInternet)
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingPreview = false,
                        previewError = PreviewError.Generic(e.message ?: "Could not load novel"),
                    )
                }
            }
        }
    }

    fun onRangeSliderChanged(from: Int, to: Int) {
        val max = _uiState.value.totalChapters.coerceAtLeast(1)
        val clampedFrom = from.coerceIn(1, max)
        val clampedTo = to.coerceIn(clampedFrom, max)
        _uiState.update {
            it.copy(
                fromText = clampedFrom.toString(),
                toText = clampedTo.toString(),
                previewError = null,
            )
        }
    }

    fun onFromTextChanged(value: String) {
        _uiState.update { it.copy(fromText = value.filter { ch -> ch.isDigit() }, previewError = null) }
    }

    fun onToTextChanged(value: String) {
        _uiState.update { it.copy(toText = value.filter { ch -> ch.isDigit() }, previewError = null) }
    }

    fun selectAllChapters() {
        val total = _uiState.value.totalChapters.coerceAtLeast(1)
        _uiState.update { it.copy(fromText = "1", toText = total.toString(), previewError = null) }
    }

    fun startDownload() {
        val st = _uiState.value
        val preview = st.preview ?: return
        val max = preview.totalChapters.coerceAtLeast(1)
        val from = st.fromText.toIntOrNull() ?: 1
        val to = st.toText.toIntOrNull() ?: max
        if (from < 1 || to < from || from > max) {
            _uiState.update { it.copy(previewError = PreviewError.InvalidRange) }
            return
        }
        val clampedTo = to.coerceAtMost(max)
        viewModelScope.launch {
            val id = downloadRepository.enqueueDownload(preview, from, clampedTo)
            _uiState.update {
                it.copy(
                    queuedEventId = id,
                    showPreviewSheet = false,
                    previewError = null,
                )
            }
        }
    }

    fun consumeQueuedEvent() {
        _uiState.update { it.copy(queuedEventId = null) }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val downloadRepository: DownloadRepository,
        private val ranobesClient: RanobesClient,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            BrowseViewModel(settingsRepository, downloadRepository, ranobesClient) as T
    }
}
