package app.ranobesdl.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.ranobesdl.data.preferences.SettingsRepository
import app.ranobesdl.data.preferences.ThemeMode
import app.ranobesdl.data.preferences.UserSettings
import app.ranobesdl.data.repository.DownloadRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val downloadRepository: DownloadRepository,
) : ViewModel() {

    val settings: StateFlow<UserSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    private val _cacheBytes = MutableStateFlow(0L)
    val cacheBytes: StateFlow<Long> = _cacheBytes.asStateFlow()

    init {
        refreshCacheSize()
    }

    fun refreshCacheSize() {
        viewModelScope.launch {
            _cacheBytes.value = downloadRepository.getCacheSizeBytes()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDynamicColor(enabled) }
    }

    fun setRequestDelayMs(delayMs: Long) {
        viewModelScope.launch { settingsRepository.setRequestDelayMs(delayMs) }
    }

    fun setSaveFolder(uri: String?, label: String?) {
        viewModelScope.launch { settingsRepository.setSaveFolder(uri, label) }
    }

    fun clearCache(onCleared: () -> Unit) {
        viewModelScope.launch {
            downloadRepository.clearCache()
            _cacheBytes.value = 0L
            onCleared()
        }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val downloadRepository: DownloadRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SettingsViewModel(settingsRepository, downloadRepository) as T
    }
}
