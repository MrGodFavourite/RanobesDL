package app.ranobesdl.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.ranobesdl.core.network.ChallengeException
import app.ranobesdl.core.network.NoInternetException
import app.ranobesdl.data.db.LibraryBookEntity
import app.ranobesdl.data.repository.DownloadRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UpdateCheckEvent {
    data class UpToDate(val bookTitle: String, val totalChapters: Int) : UpdateCheckEvent
    data class NewChaptersFound(
        val book: LibraryBookEntity,
        val newCount: Int,
        val fromChapter: Int,
        val toChapter: Int,
    ) : UpdateCheckEvent
    data class ChallengeNeeded(val book: LibraryBookEntity, val url: String) : UpdateCheckEvent
    data object NoInternet : UpdateCheckEvent
    data class Failed(val message: String) : UpdateCheckEvent
}

class LibraryViewModel(
    private val repository: DownloadRepository,
) : ViewModel() {

    val books: StateFlow<List<LibraryBookEntity>> = repository.libraryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _checkingBookId = MutableStateFlow<Long?>(null)
    val checkingBookId: StateFlow<Long?> = _checkingBookId.asStateFlow()

    private val _updateEvent = MutableStateFlow<UpdateCheckEvent?>(null)
    val updateEvent: StateFlow<UpdateCheckEvent?> = _updateEvent.asStateFlow()

    fun epubExists(uri: String): Boolean = repository.epubExists(uri)

    fun deleteBook(book: LibraryBookEntity) {
        viewModelScope.launch { repository.deleteLibraryBook(book) }
    }

    fun checkForNewChapters(book: LibraryBookEntity) {
        if (_checkingBookId.value != null) return
        viewModelScope.launch {
            _checkingBookId.value = book.id
            try {
                val remoteTotal = repository.checkForNewChapters(book)
                val newCount = remoteTotal - book.toChapter
                _updateEvent.value = if (newCount > 0) {
                    UpdateCheckEvent.NewChaptersFound(
                        book = book,
                        newCount = newCount,
                        fromChapter = book.toChapter + 1,
                        toChapter = remoteTotal,
                    )
                } else {
                    UpdateCheckEvent.UpToDate(book.title, remoteTotal)
                }
            } catch (e: ChallengeException) {
                _updateEvent.value = UpdateCheckEvent.ChallengeNeeded(book, e.url)
            } catch (_: NoInternetException) {
                _updateEvent.value = UpdateCheckEvent.NoInternet
            } catch (e: Exception) {
                _updateEvent.value = UpdateCheckEvent.Failed(e.message ?: "Unknown error")
            } finally {
                _checkingBookId.value = null
            }
        }
    }

    fun downloadNewChapters(book: LibraryBookEntity, fromChapter: Int, toChapter: Int) {
        viewModelScope.launch {
            repository.enqueueRangeFromBook(book, fromChapter, toChapter)
        }
    }

    fun consumeUpdateEvent() {
        _updateEvent.value = null
    }

    class Factory(private val repository: DownloadRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LibraryViewModel(repository) as T
    }
}
