package app.ranobesdl.ui.reader

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import app.ranobesdl.data.preferences.ReaderFont
import app.ranobesdl.data.preferences.ReaderTheme
import app.ranobesdl.data.preferences.ThemeMode

data class ReaderColors(
    val background: Color,
    val text: Color,
    val muted: Color,
    val highlight: Color,
    val barBg: Color,
    val barContent: Color,
    val barMuted: Color,
    val isDark: Boolean,
)

fun readerPalette(
    theme: ReaderTheme,
    appThemeMode: ThemeMode,
    colorScheme: ColorScheme,
): ReaderColors {
    val accent = colorScheme.primary
    return when (theme) {
        ReaderTheme.LIGHT -> ReaderColors(
            background = Color(0xFFFAF8F5),
            text = Color(0xFF1A1B22),
            muted = Color(0xFF60626E),
            highlight = accent.copy(alpha = 0.28f),
            barBg = Color(0xFFF2EFE9),
            barContent = Color(0xFF1A1B22),
            barMuted = Color(0xFF60626E),
            isDark = false,
        )
        ReaderTheme.SEPIA -> ReaderColors(
            background = Color(0xFFF4ECD8),
            text = Color(0xFF3B2E1E),
            muted = Color(0xFF75644E),
            highlight = accent.copy(alpha = 0.28f),
            barBg = Color(0xFFECE0C4),
            barContent = Color(0xFF3B2E1E),
            barMuted = Color(0xFF75644E),
            isDark = false,
        )
        ReaderTheme.DARK -> if (appThemeMode.isOled) {
            oledBlackPalette(accent)
        } else {
            ReaderColors(
                background = Color(0xFF0E1015),
                text = Color(0xFFDCDFE6),
                muted = Color(0xFF8C90A0),
                highlight = accent.copy(alpha = 0.34f),
                barBg = Color(0xFF161922),
                barContent = Color(0xFFF1F2F6),
                barMuted = Color(0xFF9DA1B3),
                isDark = true,
            )
        }
        ReaderTheme.OLED_BLACK -> oledBlackPalette(accent)
    }
}

private fun oledBlackPalette(accent: Color): ReaderColors = ReaderColors(
    background = Color(0xFF000000),
    text = Color(0xFFD6D6DB),
    muted = Color(0xFF888892),
    highlight = accent.copy(alpha = 0.36f),
    barBg = Color(0xFF121214),
    barContent = Color(0xFFF5F5F7),
    barMuted = Color(0xFF9E9EA8),
    isDark = true,
)

fun readerFontFamily(font: ReaderFont): FontFamily = when (font) {
    ReaderFont.SERIF -> FontFamily.Serif
    ReaderFont.SANS -> FontFamily.SansSerif
    ReaderFont.MONOSPACE -> FontFamily.Monospace
}
