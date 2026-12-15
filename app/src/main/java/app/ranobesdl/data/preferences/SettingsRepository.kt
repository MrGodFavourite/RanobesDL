package app.ranobesdl.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "ranobes_settings")

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    RED_OLED,
    PURPLE_OLED;

    val isOled: Boolean
        get() = this == RED_OLED || this == PURPLE_OLED

    val isAlwaysDark: Boolean
        get() = this == DARK || isOled
}

enum class ReaderTheme {
    LIGHT,
    SEPIA,
    DARK,
}

enum class ReaderFont {
    SERIF,
    SANS,
    MONOSPACE,
}

enum class ReaderMode {
    SCROLL,
    PAGE,
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val requestDelayMs: Long = 1500L,
    val saveFolderUri: String? = null,
    val saveFolderLabel: String? = null,
    // Integrated Browse WebView
    val lastBrowserUrl: String = DEFAULT_BROWSER_URL,
    val adBlockEnabled: Boolean = true,
    val openNovelInApp: Boolean = true,
    // Reader
    val readerTheme: ReaderTheme = ReaderTheme.DARK,
    val readerFont: ReaderFont = ReaderFont.SERIF,
    val readerFontSizeSp: Int = 18,
    val readerLineSpacing: Float = 1.6f,
    val readerMarginDp: Int = 20,
    val readerMode: ReaderMode = ReaderMode.SCROLL,
    // TTS
    val ttsSpeed: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val ttsVoiceName: String? = null,
    val ttsLanguageTag: String? = null,
    val ttsAutoContinue: Boolean = true,
    // Updates
    val dailyUpdateCheckEnabled: Boolean = false,
    val lastBackgroundCheckAt: Long = 0L,
) {
    companion object {
        const val DEFAULT_BROWSER_URL = "https://ranobes.top/"
    }
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val REQUEST_DELAY_MS = longPreferencesKey("request_delay_ms")
        val SAVE_FOLDER_URI = stringPreferencesKey("save_folder_uri")
        val SAVE_FOLDER_LABEL = stringPreferencesKey("save_folder_label")

        val LAST_BROWSER_URL = stringPreferencesKey("last_browser_url")
        val ADBLOCK_ENABLED = booleanPreferencesKey("adblock_enabled")
        val OPEN_NOVEL_IN_APP = booleanPreferencesKey("open_novel_in_app")

        val READER_THEME = stringPreferencesKey("reader_theme")
        val READER_FONT = stringPreferencesKey("reader_font")
        val READER_FONT_SIZE_SP = intPreferencesKey("reader_font_size_sp")
        val READER_LINE_SPACING = floatPreferencesKey("reader_line_spacing")
        val READER_MARGIN_DP = intPreferencesKey("reader_margin_dp")
        val READER_MODE = stringPreferencesKey("reader_mode")

        val TTS_SPEED = floatPreferencesKey("tts_speed")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_VOICE_NAME = stringPreferencesKey("tts_voice_name")
        val TTS_LANGUAGE_TAG = stringPreferencesKey("tts_language_tag")
        val TTS_AUTO_CONTINUE = booleanPreferencesKey("tts_auto_continue")

        val DAILY_UPDATE_CHECK = booleanPreferencesKey("daily_update_check")
        val LAST_BG_CHECK_AT = longPreferencesKey("last_bg_check_at")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: false,
            requestDelayMs = (prefs[Keys.REQUEST_DELAY_MS] ?: 1500L).coerceIn(500L, 5000L),
            saveFolderUri = prefs[Keys.SAVE_FOLDER_URI],
            saveFolderLabel = prefs[Keys.SAVE_FOLDER_LABEL],
            lastBrowserUrl = prefs[Keys.LAST_BROWSER_URL]?.takeIf { it.startsWith("http") }
                ?: UserSettings.DEFAULT_BROWSER_URL,
            adBlockEnabled = prefs[Keys.ADBLOCK_ENABLED] ?: true,
            openNovelInApp = prefs[Keys.OPEN_NOVEL_IN_APP] ?: true,
            readerTheme = prefs[Keys.READER_THEME]?.let { runCatching { ReaderTheme.valueOf(it) }.getOrNull() }
                ?: ReaderTheme.DARK,
            readerFont = prefs[Keys.READER_FONT]?.let { runCatching { ReaderFont.valueOf(it) }.getOrNull() }
                ?: ReaderFont.SERIF,
            readerFontSizeSp = (prefs[Keys.READER_FONT_SIZE_SP] ?: 18).coerceIn(13, 32),
            readerLineSpacing = (prefs[Keys.READER_LINE_SPACING] ?: 1.6f).coerceIn(1.2f, 2.2f),
            readerMarginDp = (prefs[Keys.READER_MARGIN_DP] ?: 20).coerceIn(8, 40),
            readerMode = prefs[Keys.READER_MODE]?.let { runCatching { ReaderMode.valueOf(it) }.getOrNull() }
                ?: ReaderMode.SCROLL,
            ttsSpeed = (prefs[Keys.TTS_SPEED] ?: 1.0f).coerceIn(0.5f, 4.0f),
            ttsPitch = (prefs[Keys.TTS_PITCH] ?: 1.0f).coerceIn(0.5f, 2.0f),
            ttsVoiceName = prefs[Keys.TTS_VOICE_NAME],
            ttsLanguageTag = prefs[Keys.TTS_LANGUAGE_TAG],
            ttsAutoContinue = prefs[Keys.TTS_AUTO_CONTINUE] ?: true,
            dailyUpdateCheckEnabled = prefs[Keys.DAILY_UPDATE_CHECK] ?: false,
            lastBackgroundCheckAt = prefs[Keys.LAST_BG_CHECK_AT] ?: 0L,
        )
    }

    suspend fun current(): UserSettings = settingsFlow.first()

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setRequestDelayMs(delayMs: Long) {
        context.dataStore.edit { it[Keys.REQUEST_DELAY_MS] = delayMs.coerceIn(500L, 5000L) }
    }

    suspend fun setSaveFolder(uri: String?, label: String?) {
        context.dataStore.edit { prefs ->
            if (uri.isNullOrBlank()) {
                prefs.remove(Keys.SAVE_FOLDER_URI)
                prefs.remove(Keys.SAVE_FOLDER_LABEL)
            } else {
                prefs[Keys.SAVE_FOLDER_URI] = uri
                if (!label.isNullOrBlank()) {
                    prefs[Keys.SAVE_FOLDER_LABEL] = label
                } else {
                    prefs.remove(Keys.SAVE_FOLDER_LABEL)
                }
            }
        }
    }

    suspend fun setLastBrowserUrl(url: String) {
        if (!url.startsWith("http")) return
        context.dataStore.edit { it[Keys.LAST_BROWSER_URL] = url }
    }

    suspend fun setAdBlockEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ADBLOCK_ENABLED] = enabled }
    }

    suspend fun setOpenNovelInApp(enabled: Boolean) {
        context.dataStore.edit { it[Keys.OPEN_NOVEL_IN_APP] = enabled }
    }

    suspend fun setReaderTheme(theme: ReaderTheme) {
        context.dataStore.edit { it[Keys.READER_THEME] = theme.name }
    }

    suspend fun setReaderFont(font: ReaderFont) {
        context.dataStore.edit { it[Keys.READER_FONT] = font.name }
    }

    suspend fun setReaderFontSizeSp(sizeSp: Int) {
        context.dataStore.edit { it[Keys.READER_FONT_SIZE_SP] = sizeSp.coerceIn(13, 32) }
    }

    suspend fun setReaderLineSpacing(spacing: Float) {
        context.dataStore.edit { it[Keys.READER_LINE_SPACING] = spacing.coerceIn(1.2f, 2.2f) }
    }

    suspend fun setReaderMarginDp(marginDp: Int) {
        context.dataStore.edit { it[Keys.READER_MARGIN_DP] = marginDp.coerceIn(8, 40) }
    }

    suspend fun setReaderMode(mode: ReaderMode) {
        context.dataStore.edit { it[Keys.READER_MODE] = mode.name }
    }

    suspend fun setTtsSpeed(speed: Float) {
        context.dataStore.edit { it[Keys.TTS_SPEED] = speed.coerceIn(0.5f, 4.0f) }
    }

    suspend fun setTtsPitch(pitch: Float) {
        context.dataStore.edit { it[Keys.TTS_PITCH] = pitch.coerceIn(0.5f, 2.0f) }
    }

    suspend fun setTtsVoice(voiceName: String?, languageTag: String?) {
        context.dataStore.edit { prefs ->
            if (voiceName.isNullOrBlank()) prefs.remove(Keys.TTS_VOICE_NAME) else prefs[Keys.TTS_VOICE_NAME] = voiceName
            if (languageTag.isNullOrBlank()) prefs.remove(Keys.TTS_LANGUAGE_TAG) else prefs[Keys.TTS_LANGUAGE_TAG] = languageTag
        }
    }

    suspend fun setTtsAutoContinue(enabled: Boolean) {
        context.dataStore.edit { it[Keys.TTS_AUTO_CONTINUE] = enabled }
    }

    suspend fun setDailyUpdateCheckEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DAILY_UPDATE_CHECK] = enabled }
    }

    suspend fun setLastBackgroundCheckAt(timestamp: Long) {
        context.dataStore.edit { it[Keys.LAST_BG_CHECK_AT] = timestamp }
    }
}
