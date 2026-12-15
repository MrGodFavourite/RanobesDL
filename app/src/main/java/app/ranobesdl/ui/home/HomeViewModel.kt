package app.ranobesdl.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.ranobesdl.core.network.ChallengeException
import app.ranobesdl.core.network.NoInternetException
import app.ranobesdl.core.network.NovelPreview
import app.ranobesdl.core.network.RanobesParser
import app.ranobesdl.data.repository.DownloadRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface HomeError {
    data object InvalidUrl : HomeError
    data object InvalidRange : HomeError
    data object NoInternet : HomeError
    data class ChallengeRequired(val url: String) : HomeError
    data class Generic(val message: String) : HomeError
}

data class HomeUiState(
    val urlInput: String = "",
    val isLoading: Boolean = false,
    val preview: NovelPreview? = null,
    val fromText: String = "1",
    val toText: String = "",
    val error: HomeError? = null,
    val queuedEventId: Long? = null,
) {
    val totalChapters: Int get() = preview?.totalChapters ?: 0
    val fromInt: Int get() = (fromText.toIntOrNull() ?: 1).coerceIn(1, totalChapters.coerceAtLeast(1))
    val toInt: Int
        get() = (toText.toIntOrNull() ?: totalChapters.coerceAtLeast(1))
            .coerceIn(fromInt, totalChapters.coerceAtLeast(1))
}

class HomeViewModel(
    private val repository: DownloadRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var fetchJob: Job? = null

    fun onUrlChanged(value: String) {
        _uiState.update { it.copy(urlInput = value, error = null) }
    }

    fun onClearUrl() {
        fetchJob?.cancel()
        _uiState.value = HomeUiState()
    }

    fun onSharedUrlReceived(raw: String) {
        val extracted = extractUrl(raw) ?: raw.trim()
        _uiState.update { it.copy(urlInput = extracted, error = null) }
        if (RanobesParser.isValidRanobesUrl(extracted)) {
            fetchPreview()
        }
    }

    fun fetchPreview() {
        val raw = _uiState.value.urlInput
        val normalized = RanobesParser.normalizeUrl(raw)
        if (normalized == null || !RanobesParser.isValidRanobesUrl(normalized)) {
            _uiState.update { it.copy(error = HomeError.InvalidUrl, preview = null) }
            return
        }

        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            _uiState.update { it.copy(urlInput = normalized, isLoading = true, error = null) }
            try {
                val preview = repository.fetchNovelPreview(normalized)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        preview = preview,
                        fromText = "1",
                        toText = preview.totalChapters.coerceAtLeast(1).toString(),
                        error = null,
                    )
                }
            } catch (e: ChallengeException) {
                _uiState.update { it.copy(isLoading = false, error = HomeError.ChallengeRequired(e.url)) }
            } catch (_: NoInternetException) {
                _uiState.update { it.copy(isLoading = false, error = HomeError.NoInternet) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = HomeError.Generic(e.message ?: "Could not load novel"),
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
                error = null,
            )
        }
    }

    fun onFromTextChanged(value: String) {
        val digits = value.filter { it.isDigit() }
        _uiState.update { it.copy(fromText = digits, error = null) }
    }

    fun onToTextChanged(value: String) {
        val digits = value.filter { it.isDigit() }
        _uiState.update { it.copy(toText = digits, error = null) }
    }

    fun selectAllChapters() {
        val total = _uiState.value.totalChapters.coerceAtLeast(1)
        _uiState.update { it.copy(fromText = "1", toText = total.toString(), error = null) }
    }

    fun startDownload() {
        val state = _uiState.value
        val preview = state.preview ?: return
        val max = preview.totalChapters.coerceAtLeast(1)
        val from = state.fromText.toIntOrNull() ?: 1
        val to = state.toText.toIntOrNull() ?: max
        if (from < 1 || to < from || from > max) {
            _uiState.update { it.copy(error = HomeError.InvalidRange) }
            return
        }
        val clampedTo = to.coerceAtMost(max)
        viewModelScope.launch {
            val id = repository.enqueueDownload(preview, from, clampedTo)
            _uiState.update { it.copy(queuedEventId = id, error = null) }
        }
    }

    fun consumeQueuedEvent() {
        _uiState.update { it.copy(queuedEventId = null) }
    }

    private fun extractUrl(text: String): String? =
        Regex("https?://\\S+").find(text)?.value?.trimEnd('.', ',', ')', ']')

    class Factory(private val repository: DownloadRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = HomeViewModel(repository) as T
    }
}
