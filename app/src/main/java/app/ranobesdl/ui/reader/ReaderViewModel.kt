package app.ranobesdl.ui.reader

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.ranobesdl.core.network.ChallengeException
import app.ranobesdl.core.network.NoInternetException
import app.ranobesdl.core.reader.ReaderBlock
import app.ranobesdl.data.db.ReaderBookmarkEntity
import app.ranobesdl.data.preferences.ReaderFont
import app.ranobesdl.data.preferences.ReaderMode
import app.ranobesdl.data.preferences.ReaderTheme
import app.ranobesdl.data.preferences.SettingsRepository
import app.ranobesdl.data.preferences.UserSettings
import app.ranobesdl.data.repository.LoadedChapter
import app.ranobesdl.data.repository.ReaderRepository
import app.ranobesdl.service.TtsPlaybackState
import app.ranobesdl.service.TtsService
import app.ranobesdl.service.TtsSleepMode
import app.ranobesdl.service.TtsVoiceOption
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ReaderError {
    data object NoInternet : ReaderError
    data class ChallengeRequired(val url: String) : ReaderError
    data class Generic(val message: String) : ReaderError
}

data class ReaderUiState(
    val isLoading: Boolean = true,
    val chapter: LoadedChapter? = null,
    val initialParagraphIndex: Int = 0,
    val initialScrollOffset: Int = 0,
    val currentParagraphIndex: Int = 0,
    val error: ReaderError? = null,
    val bookmarks: List<ReaderBookmarkEntity> = emptyList(),
)

class ReaderViewModel(
    private val readerRepository: ReaderRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    val settings: StateFlow<UserSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    val ttsState: StateFlow<TtsPlaybackState> = TtsService.state

    private var loadJob: Job? = null
    private var bookmarksJob: Job? = null
    private var activeNovelId: Long? = null
    private var activeFallbackTitle: String = ""

    fun openChapter(
        novelId: Long?,
        chapterUrl: String,
        fallbackNovelTitle: String = "",
        startParagraphIndex: Int = 0,
        startScrollOffset: Int = 0,
    ) {
        activeNovelId = novelId
        activeFallbackTitle = fallbackNovelTitle

        if (novelId != null && bookmarksJob == null) {
            bookmarksJob = viewModelScope.launch {
                readerRepository.observeBookmarks(novelId).collect { list ->
                    _uiState.update { it.copy(bookmarks = list) }
                }
            }
        }

        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    error = null,
                    initialParagraphIndex = startParagraphIndex,
                    initialScrollOffset = startScrollOffset,
                    currentParagraphIndex = startParagraphIndex,
                )
            }
            try {
                val loaded = readerRepository.loadChapter(
                    novelId = novelId,
                    chapterUrl = chapterUrl,
                    fallbackNovelTitle = fallbackNovelTitle,
                )
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        chapter = loaded,
                        error = null,
                    )
                }
                if (loaded.novelId != null) {
                    readerRepository.saveReadingPosition(
                        novelId = loaded.novelId,
                        chapterUrl = loaded.chapterUrl,
                        chapterNumber = loaded.chapterNumber,
                        paragraphIndex = startParagraphIndex,
                        scrollOffset = startScrollOffset,
                    )
                }
            } catch (e: ChallengeException) {
                _uiState.update { it.copy(isLoading = false, error = ReaderError.ChallengeRequired(e.url)) }
            } catch (_: NoInternetException) {
                _uiState.update { it.copy(isLoading = false, error = ReaderError.NoInternet) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, error = ReaderError.Generic(e.message ?: "Could not load chapter"))
                }
            }
        }
    }

    fun reloadCurrentChapter() {
        val currentUrl = _uiState.value.chapter?.chapterUrl ?: return
        openChapter(
            novelId = activeNovelId,
            chapterUrl = currentUrl,
            fallbackNovelTitle = activeFallbackTitle,
            startParagraphIndex = _uiState.value.currentParagraphIndex,
        )
    }

    fun goToPreviousChapter() {
        val prev = _uiState.value.chapter?.prevChapterUrl ?: return
        openChapter(activeNovelId, prev, activeFallbackTitle)
    }

    fun goToNextChapter() {
        val next = _uiState.value.chapter?.nextChapterUrl ?: return
        openChapter(activeNovelId, next, activeFallbackTitle)
    }

    fun onScrollPositionChanged(paragraphIndex: Int, scrollOffset: Int) {
        _uiState.update { it.copy(currentParagraphIndex = paragraphIndex) }
        val chapter = _uiState.value.chapter ?: return
        val novelId = chapter.novelId ?: return
        viewModelScope.launch {
            readerRepository.saveReadingPosition(
                novelId = novelId,
                chapterUrl = chapter.chapterUrl,
                chapterNumber = chapter.chapterNumber,
                paragraphIndex = paragraphIndex,
                scrollOffset = scrollOffset,
            )
        }
    }

    fun addBookmarkAtCurrentPosition(onAdded: () -> Unit) {
        val chapter = _uiState.value.chapter ?: return
        val novelId = chapter.novelId ?: return
        val paraIdx = _uiState.value.currentParagraphIndex
        val excerpt = chapter.blocks
            .filterIsInstance<ReaderBlock.Paragraph>()
            .firstOrNull { it.index >= paraIdx }
            ?.plainText
            ?.take(140)
            ?: chapter.title

        viewModelScope.launch {
            readerRepository.addBookmark(
                novelId = novelId,
                chapterUrl = chapter.chapterUrl,
                chapterNumber = chapter.chapterNumber,
                chapterTitle = chapter.title,
                paragraphIndex = paraIdx,
                excerpt = excerpt,
            )
            onAdded()
        }
    }

    fun deleteBookmark(bookmarkId: Long) {
        viewModelScope.launch { readerRepository.removeBookmark(bookmarkId) }
    }

    // Appearance settings
    fun setTheme(theme: ReaderTheme) = viewModelScope.launch { settingsRepository.setReaderTheme(theme) }
    fun setFont(font: ReaderFont) = viewModelScope.launch { settingsRepository.setReaderFont(font) }
    fun setFontSize(sizeSp: Int) = viewModelScope.launch { settingsRepository.setReaderFontSizeSp(sizeSp) }
    fun setLineSpacing(spacing: Float) = viewModelScope.launch { settingsRepository.setReaderLineSpacing(spacing) }
    fun setMarginDp(marginDp: Int) = viewModelScope.launch { settingsRepository.setReaderMarginDp(marginDp) }
    fun setMode(mode: ReaderMode) = viewModelScope.launch { settingsRepository.setReaderMode(mode) }

    // TTS controls
    fun startTtsFromCurrentPosition(context: Context, blockIndex: Int? = null) {
        val chapter = _uiState.value.chapter ?: return
        TtsService.startAndPlay(
            context = context,
            novelId = chapter.novelId,
            novelTitle = chapter.novelTitle,
            chapterUrl = chapter.chapterUrl,
            chapterNumber = chapter.chapterNumber,
            chapterTitle = chapter.title,
            blocks = chapter.blocks,
            startBlockIndex = blockIndex ?: _uiState.value.currentParagraphIndex,
            prevUrl = chapter.prevChapterUrl,
            nextUrl = chapter.nextChapterUrl,
        )
    }

    fun toggleTtsPlayPause(context: Context) {
        val st = ttsState.value
        val chapter = _uiState.value.chapter
        if (!st.isActive || (chapter != null && st.chapterUrl != chapter.chapterUrl)) {
            startTtsFromCurrentPosition(context)
        } else {
            TtsService.activeInstance?.togglePlayPause()
        }
    }

    fun ttsJumpToBlock(context: Context, blockIndex: Int) {
        val st = ttsState.value
        val chapter = _uiState.value.chapter ?: return
        if (st.isActive && st.chapterUrl == chapter.chapterUrl) {
            TtsService.activeInstance?.jumpToBlock(blockIndex)
        } else {
            startTtsFromCurrentPosition(context, blockIndex = blockIndex)
        }
    }

    fun ttsPreviousSentence() {
        TtsService.activeInstance?.previousSentence()
    }

    fun ttsNextSentence() {
        TtsService.activeInstance?.nextSentence()
    }

    fun ttsPreviousChapter() {
        TtsService.activeInstance?.previousChapter()
    }

    fun ttsNextChapter() {
        TtsService.activeInstance?.nextChapter()
    }

    fun ttsStop() {
        TtsService.activeInstance?.stopPlayback()
    }

    fun ttsSetSpeed(speed: Float) {
        TtsService.activeInstance?.updateSpeed(speed)
            ?: viewModelScope.launch { settingsRepository.setTtsSpeed(speed) }
    }

    fun ttsSetPitch(pitch: Float) {
        TtsService.activeInstance?.updatePitch(pitch)
            ?: viewModelScope.launch { settingsRepository.setTtsPitch(pitch) }
    }

    fun ttsSelectLanguage(localeTag: String) {
        TtsService.activeInstance?.selectLanguage(localeTag)
            ?: viewModelScope.launch { settingsRepository.setTtsVoice(null, localeTag) }
    }

    fun ttsSelectVoice(option: TtsVoiceOption) {
        TtsService.activeInstance?.selectVoice(option)
            ?: viewModelScope.launch { settingsRepository.setTtsVoice(option.name, option.localeTag) }
    }

    fun ttsSetAutoContinue(enabled: Boolean) {
        TtsService.activeInstance?.setAutoContinue(enabled)
            ?: viewModelScope.launch { settingsRepository.setTtsAutoContinue(enabled) }
    }

    fun ttsSetSleepMode(mode: TtsSleepMode) {
        TtsService.activeInstance?.setSleepMode(mode)
    }

    class Factory(
        private val readerRepository: ReaderRepository,
        private val settingsRepository: SettingsRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ReaderViewModel(readerRepository, settingsRepository) as T
    }
}
