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
    val loadedChapters: List<LoadedChapter> = emptyList(),
    val activeChapterIndex: Int = 0,
    val isLoadingNextChapter: Boolean = false,
    val nextChapterError: String? = null,
    val initialParagraphIndex: Int = 0,
    val initialScrollOffset: Int = 0,
    val currentParagraphIndex: Int = 0,
    val progressPercent: Int = 0,
    val error: ReaderError? = null,
    val bookmarks: List<ReaderBookmarkEntity> = emptyList(),
) {
    val chapter: LoadedChapter?
        get() = loadedChapters.getOrNull(activeChapterIndex) ?: loadedChapters.firstOrNull()
}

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
    private var nextChapterJob: Job? = null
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

        // If this chapter is already loaded in our continuous list, just switch active index
        val existingIdx = _uiState.value.loadedChapters.indexOfFirst { it.chapterUrl == chapterUrl }
        if (existingIdx >= 0 && startParagraphIndex == 0 && startScrollOffset == 0 && !_uiState.value.isLoading) {
            _uiState.update { it.copy(activeChapterIndex = existingIdx) }
            return
        }

        loadJob?.cancel()
        nextChapterJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    error = null,
                    isLoadingNextChapter = false,
                    nextChapterError = null,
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
                val initialProgress = if (loaded.blocks.isEmpty()) {
                    0
                } else {
                    (((startParagraphIndex + 1).toFloat() / loaded.blocks.size) * 100f).toInt().coerceIn(0, 100)
                }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        loadedChapters = listOf(loaded),
                        activeChapterIndex = 0,
                        progressPercent = initialProgress,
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

    /**
     * Appends the next chapter into [ReaderUiState.loadedChapters] for seamless QuickNovel-style
     * continuous vertical scrolling.
     */
    fun loadNextChapterContinuously() {
        val currentState = _uiState.value
        if (currentState.isLoading || currentState.isLoadingNextChapter) return
        val lastChapter = currentState.loadedChapters.lastOrNull() ?: return
        val nextUrl = lastChapter.nextChapterUrl ?: return
        if (currentState.loadedChapters.any { it.chapterUrl == nextUrl }) return

        nextChapterJob?.cancel()
        nextChapterJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingNextChapter = true, nextChapterError = null) }
            try {
                val nextLoaded = readerRepository.loadChapter(
                    novelId = activeNovelId,
                    chapterUrl = nextUrl,
                    fallbackNovelTitle = lastChapter.novelTitle.ifBlank { activeFallbackTitle },
                )
                _uiState.update { state ->
                    if (state.loadedChapters.any { it.chapterUrl == nextLoaded.chapterUrl }) {
                        state.copy(isLoadingNextChapter = false, nextChapterError = null)
                    } else {
                        state.copy(
                            loadedChapters = state.loadedChapters + nextLoaded,
                            isLoadingNextChapter = false,
                            nextChapterError = null,
                        )
                    }
                }
            } catch (e: ChallengeException) {
                _uiState.update {
                    it.copy(
                        isLoadingNextChapter = false,
                        nextChapterError = "Security check required for next chapter.",
                    )
                }
            } catch (_: NoInternetException) {
                _uiState.update {
                    it.copy(
                        isLoadingNextChapter = false,
                        nextChapterError = "No internet connection.",
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingNextChapter = false,
                        nextChapterError = e.message ?: "Could not load next chapter.",
                    )
                }
            }
        }
    }

    fun reloadCurrentChapter() {
        val currentUrl = _uiState.value.chapter?.chapterUrl ?: return
        val para = _uiState.value.currentParagraphIndex
        // Force full reload by clearing loadedChapters first
        _uiState.update { it.copy(loadedChapters = emptyList()) }
        openChapter(
            novelId = activeNovelId,
            chapterUrl = currentUrl,
            fallbackNovelTitle = activeFallbackTitle,
            startParagraphIndex = para,
        )
    }

    fun onScrollPositionChanged(
        chapterIndex: Int,
        paragraphIndex: Int,
        scrollOffset: Int,
        progressPercent: Int,
    ) {
        val chapters = _uiState.value.loadedChapters
        val chapter = chapters.getOrNull(chapterIndex) ?: return
        _uiState.update {
            it.copy(
                activeChapterIndex = chapterIndex,
                currentParagraphIndex = paragraphIndex,
                progressPercent = progressPercent,
            )
        }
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

    // Reader settings
    fun setTheme(theme: ReaderTheme) = viewModelScope.launch { settingsRepository.setReaderTheme(theme) }
    fun setFont(font: ReaderFont) = viewModelScope.launch { settingsRepository.setReaderFont(font) }
    fun setFontSize(sizeSp: Int) = viewModelScope.launch { settingsRepository.setReaderFontSizeSp(sizeSp) }
    fun setLineSpacing(spacing: Float) = viewModelScope.launch { settingsRepository.setReaderLineSpacing(spacing) }
    fun setMarginDp(marginDp: Int) = viewModelScope.launch { settingsRepository.setReaderMarginDp(marginDp) }
    fun setParagraphSpacingDp(spacingDp: Int) = viewModelScope.launch { settingsRepository.setReaderParagraphSpacingDp(spacingDp) }
    fun setBoldText(enabled: Boolean) = viewModelScope.launch { settingsRepository.setReaderBoldText(enabled) }
    fun setJustifyText(enabled: Boolean) = viewModelScope.launch { settingsRepository.setReaderJustifyText(enabled) }
    fun setMode(mode: ReaderMode) = viewModelScope.launch { settingsRepository.setReaderMode(mode) }
    fun setKeepScreenOn(enabled: Boolean) = viewModelScope.launch { settingsRepository.setReaderKeepScreenOn(enabled) }
    fun setImmersiveMode(enabled: Boolean) = viewModelScope.launch { settingsRepository.setReaderImmersiveMode(enabled) }
    fun setTextSelectable(enabled: Boolean) = viewModelScope.launch { settingsRepository.setReaderTextSelectable(enabled) }
    fun setVolumeKeyScroll(enabled: Boolean) = viewModelScope.launch { settingsRepository.setReaderVolumeKeyScroll(enabled) }
    fun setShowClock(enabled: Boolean) = viewModelScope.launch { settingsRepository.setReaderShowClock(enabled) }
    fun setShowProgress(enabled: Boolean) = viewModelScope.launch { settingsRepository.setReaderShowProgress(enabled) }
    fun setShowBattery(enabled: Boolean) = viewModelScope.launch { settingsRepository.setReaderShowBattery(enabled) }
    fun setShowChapterName(enabled: Boolean) = viewModelScope.launch { settingsRepository.setReaderShowChapterName(enabled) }

    // TTS controls
    fun startTtsFromCurrentPosition(context: Context, chapterIndex: Int? = null, blockIndex: Int? = null) {
        val state = _uiState.value
        val targetChapter = if (chapterIndex != null) {
            state.loadedChapters.getOrNull(chapterIndex)
        } else {
            state.chapter
        } ?: return

        TtsService.startAndPlay(
            context = context,
            novelId = targetChapter.novelId,
            novelTitle = targetChapter.novelTitle,
            chapterUrl = targetChapter.chapterUrl,
            chapterNumber = targetChapter.chapterNumber,
            chapterTitle = targetChapter.title,
            blocks = targetChapter.blocks,
            startBlockIndex = blockIndex ?: state.currentParagraphIndex,
            prevUrl = targetChapter.prevChapterUrl,
            nextUrl = targetChapter.nextChapterUrl,
        )
    }

    fun toggleTtsPlayPause(context: Context) {
        val st = ttsState.value
        val chapter = _uiState.value.chapter
        if (!st.isActive || (chapter != null && st.chapterUrl != chapter.chapterUrl && _uiState.value.loadedChapters.none { it.chapterUrl == st.chapterUrl })) {
            startTtsFromCurrentPosition(context)
        } else {
            TtsService.activeInstance?.togglePlayPause()
        }
    }

    fun ttsJumpToChapterBlock(context: Context, chapterIndex: Int, blockIndex: Int) {
        val targetChapter = _uiState.value.loadedChapters.getOrNull(chapterIndex) ?: return
        val st = ttsState.value
        if (st.isActive && st.chapterUrl == targetChapter.chapterUrl) {
            TtsService.activeInstance?.jumpToBlock(blockIndex)
        } else {
            startTtsFromCurrentPosition(context, chapterIndex = chapterIndex, blockIndex = blockIndex)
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
