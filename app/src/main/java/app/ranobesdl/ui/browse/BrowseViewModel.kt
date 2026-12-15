package app.ranobesdl.ui.browse

import android.app.Application
import android.webkit.CookieManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.ranobesdl.core.network.RanobesClient
import app.ranobesdl.core.network.RanobesPageType
import app.ranobesdl.core.network.RanobesUrlClassifier
import app.ranobesdl.data.preferences.SettingsRepository
import app.ranobesdl.data.preferences.UserSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BrowseUiState(
    val currentUrl: String = UserSettings.DEFAULT_BROWSER_URL,
    val pageType: RanobesPageType = RanobesPageType.SITE,
    val progress: Int = 0,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val pullProgress: Float = 0f,
    val canGoBack: Boolean = false,
    val errorMessage: String? = null,
)

class BrowseViewModel(
    application: Application,
    private val settingsRepository: SettingsRepository,
    private val ranobesClient: RanobesClient,
) : ViewModel() {

    val webViewHolder = BrowseWebViewHolder(application)

    val settings: StateFlow<UserSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    private val _uiState = MutableStateFlow(BrowseUiState())
    val uiState: StateFlow<BrowseUiState> = _uiState.asStateFlow()

    init {
        // When the user toggles Airplane Mode to get a new IP, clear cached block pages
        // and reload the current URL with the fresh session.
        viewModelScope.launch {
            ranobesClient.networkGeneration.drop(1).collect {
                if (webViewHolder.hasLoadedInitialUrl) {
                    delay(1200L)
                    webViewHolder.webView.clearCache(true)
                    val target = _uiState.value.currentUrl.ifBlank { UserSettings.DEFAULT_BROWSER_URL }
                    _uiState.update { it.copy(errorMessage = null, isLoading = true) }
                    webViewHolder.webView.loadUrl(target)
                }
            }
        }
    }

    fun ensureInitialLoad() {
        if (webViewHolder.hasLoadedInitialUrl) return
        webViewHolder.hasLoadedInitialUrl = true
        viewModelScope.launch {
            val saved = settingsRepository.settingsFlow.first().lastBrowserUrl
            val startUrl = if (RanobesUrlClassifier.classify(saved) != RanobesPageType.EXTERNAL) {
                saved
            } else {
                UserSettings.DEFAULT_BROWSER_URL
            }
            _uiState.update {
                it.copy(
                    currentUrl = startUrl,
                    pageType = RanobesUrlClassifier.classify(startUrl),
                    isLoading = true,
                    errorMessage = null,
                )
            }
            webViewHolder.webView.loadUrl(startUrl)
        }
    }

    fun onPageStarted(url: String?) {
        val safeUrl = url ?: return
        _uiState.update {
            it.copy(
                currentUrl = safeUrl,
                pageType = RanobesUrlClassifier.classify(safeUrl),
                isLoading = true,
                errorMessage = null,
                canGoBack = webViewHolder.webView.canGoBack(),
            )
        }
    }

    fun onProgressChanged(newProgress: Int) {
        _uiState.update {
            it.copy(
                progress = newProgress,
                isLoading = newProgress in 1..99,
            )
        }
    }

    fun onPageFinished(url: String?) {
        val safeUrl = url ?: _uiState.value.currentUrl
        CookieManager.getInstance().flush()
        _uiState.update {
            it.copy(
                currentUrl = safeUrl,
                pageType = RanobesUrlClassifier.classify(safeUrl),
                progress = 100,
                isLoading = false,
                isRefreshing = false,
                pullProgress = 0f,
                canGoBack = webViewHolder.webView.canGoBack(),
            )
        }
        if (RanobesUrlClassifier.classify(safeUrl) != RanobesPageType.EXTERNAL) {
            viewModelScope.launch { settingsRepository.setLastBrowserUrl(safeUrl) }
        }
    }

    fun onMainFrameError(description: String?) {
        _uiState.update {
            it.copy(
                isLoading = false,
                isRefreshing = false,
                pullProgress = 0f,
                errorMessage = description ?: "Could not load page",
            )
        }
    }

    fun onPullProgress(fraction: Float) {
        _uiState.update { it.copy(pullProgress = fraction) }
    }

    fun refresh() {
        ranobesClient.evictConnections()
        webViewHolder.webView.clearCache(true)
        _uiState.update { it.copy(isRefreshing = true, errorMessage = null) }
        webViewHolder.webView.reload()
    }

    fun retry() {
        ranobesClient.evictConnections()
        webViewHolder.webView.clearCache(true)
        _uiState.update { it.copy(errorMessage = null, isLoading = true) }
        val target = _uiState.value.currentUrl.ifBlank { UserSettings.DEFAULT_BROWSER_URL }
        webViewHolder.webView.loadUrl(target)
    }

    fun goBack(): Boolean {
        val wv = webViewHolder.webView
        return if (wv.canGoBack()) {
            wv.goBack()
            _uiState.update { it.copy(canGoBack = wv.canGoBack()) }
            true
        } else {
            false
        }
    }

    override fun onCleared() {
        webViewHolder.destroy()
        super.onCleared()
    }

    class Factory(
        private val application: Application,
        private val settingsRepository: SettingsRepository,
        private val ranobesClient: RanobesClient,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            BrowseViewModel(application, settingsRepository, ranobesClient) as T
    }
}
