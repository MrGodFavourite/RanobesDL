package app.ranobesdl.ui.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.ranobesdl.data.db.DownloadJobEntity
import app.ranobesdl.data.db.SkippedChapterEntity
import app.ranobesdl.data.repository.DownloadRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModel(
    private val repository: DownloadRepository,
) : ViewModel() {

    val jobs: StateFlow<List<DownloadJobEntity>> = repository.downloadsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedSkippedJobId = MutableStateFlow<Long?>(null)
    val selectedSkippedJobId: StateFlow<Long?> = _selectedSkippedJobId

    val skippedChapters: StateFlow<List<SkippedChapterEntity>> = _selectedSkippedJobId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else repository.observeSkippedForJob(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun pause(jobId: Long) = repository.pauseDownload(jobId)

    fun resumeOrRetry(jobId: Long) {
        viewModelScope.launch { repository.resumeOrRetryDownload(jobId) }
    }

    fun cancel(jobId: Long) = repository.cancelDownload(jobId)

    fun remove(jobId: Long) {
        viewModelScope.launch { repository.removeDownload(jobId) }
    }

    fun clearFinished() {
        viewModelScope.launch { repository.clearFinishedDownloads() }
    }

    fun openSkippedSheet(jobId: Long) {
        _selectedSkippedJobId.value = jobId
    }

    fun closeSkippedSheet() {
        _selectedSkippedJobId.value = null
    }

    fun retrySkipped(jobId: Long) {
        _selectedSkippedJobId.value = null
        viewModelScope.launch { repository.retrySkippedAndRebuild(jobId) }
    }

    class Factory(private val repository: DownloadRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = DownloadsViewModel(repository) as T
    }
}
