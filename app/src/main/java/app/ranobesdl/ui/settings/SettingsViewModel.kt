package app.ranobesdl.ui.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.ranobesdl.core.update.AppUpdateManager
import app.ranobesdl.core.update.AppUpdateState
import app.ranobesdl.data.preferences.SettingsRepository
import app.ranobesdl.data.preferences.ThemeMode
import app.ranobesdl.data.preferences.UserSettings
import app.ranobesdl.data.repository.BackupImportResult
import app.ranobesdl.data.repository.CacheImportResult
import app.ranobesdl.data.repository.DownloadRepository
import app.ranobesdl.data.repository.TrackerRepository
import app.ranobesdl.service.AppUpdateWorker
import app.ranobesdl.service.UpdateCheckWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val downloadRepository: DownloadRepository,
    private val trackerRepository: TrackerRepository,
    val appUpdateManager: AppUpdateManager,
) : ViewModel() {

    val settings: StateFlow<UserSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    val updateState: StateFlow<AppUpdateState> = appUpdateManager.state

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

    fun setOpenNovelInApp(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setOpenNovelInApp(enabled) }
    }

    fun setAdBlockEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAdBlockEnabled(enabled) }
    }

    fun setRequestDelayMs(delayMs: Long) {
        viewModelScope.launch { settingsRepository.setRequestDelayMs(delayMs) }
    }

    fun setSaveFolder(uri: String?, label: String?) {
        viewModelScope.launch { settingsRepository.setSaveFolder(uri, label) }
    }

    fun setDailyUpdateCheckEnabled(context: Context, enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setDailyUpdateCheckEnabled(enabled)
            UpdateCheckWorker.syncSchedule(context, enabled)
        }
    }

    fun setAppUpdateAutoCheck(context: Context, enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAppUpdateAutoCheck(enabled)
            AppUpdateWorker.syncSchedule(context, enabled)
        }
    }

    fun setAppUpdateIncludePrereleases(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAppUpdateIncludePrereleases(enabled) }
    }

    fun checkForAppUpdates() {
        appUpdateManager.checkForUpdates(manual = true)
    }

    fun importCachedChapters(onDone: (CacheImportResult) -> Unit) {
        viewModelScope.launch {
            val res = trackerRepository.importCachedChapters()
            onDone(res)
        }
    }

    fun exportBackup(uri: Uri, onDone: (Result<Int>) -> Unit) {
        viewModelScope.launch {
            onDone(trackerRepository.exportBackupToUri(uri))
        }
    }

    fun importBackup(uri: Uri, onDone: (Result<BackupImportResult>) -> Unit) {
        viewModelScope.launch {
            onDone(trackerRepository.importBackupFromUri(uri))
        }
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
        private val trackerRepository: TrackerRepository,
        private val appUpdateManager: AppUpdateManager,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SettingsViewModel(settingsRepository, downloadRepository, trackerRepository, appUpdateManager) as T
    }
}
