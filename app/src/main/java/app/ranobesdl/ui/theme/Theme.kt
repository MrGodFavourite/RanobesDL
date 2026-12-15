package app.ranobesdl.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.ranobesdl.data.preferences.ThemeMode

private val LightColorScheme = lightColorScheme(
    primary = IndigoPrimaryLight,
    onPrimary = OnIndigoPrimaryLight,
    primaryContainer = IndigoContainerLight,
    onPrimaryContainer = OnIndigoContainerLight,
    secondary = AmberSecondaryLight,
    onSecondary = OnAmberSecondaryLight,
    secondaryContainer = AmberContainerLight,
    onSecondaryContainer = OnAmberContainerLight,
    tertiary = SlateTertiaryLight,
    onTertiary = OnSlateTertiaryLight,
    tertiaryContainer = SlateContainerLight,
    onTertiaryContainer = OnSlateTertiaryContainerLight,
    background = PaperBackgroundLight,
    onBackground = InkOnSurfaceLight,
    surface = PaperSurfaceLight,
    onSurface = InkOnSurfaceLight,
    surfaceVariant = PaperSurfaceVariantLight,
    onSurfaceVariant = InkMutedLight,
    surfaceContainerLowest = PaperSurfaceLight,
    surfaceContainerLow = PaperBackgroundLight,
    surfaceContainer = PaperSurfaceVariantLight,
    surfaceContainerHigh = PaperSurfaceVariantLight,
    surfaceContainerHighest = HairlineOutlineVariantLight,
    outline = HairlineOutlineLight,
    outlineVariant = HairlineOutlineVariantLight,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
)

private val DarkColorScheme = darkColorScheme(
    primary = IndigoPrimaryDark,
    onPrimary = OnIndigoPrimaryDark,
    primaryContainer = IndigoContainerDark,
    onPrimaryContainer = OnIndigoContainerDark,
    secondary = AmberSecondaryDark,
    onSecondary = OnAmberSecondaryDark,
    secondaryContainer = AmberContainerDark,
    onSecondaryContainer = OnAmberContainerDark,
    tertiary = SlateTertiaryDark,
    onTertiary = OnSlateTertiaryDark,
    tertiaryContainer = SlateContainerDark,
    onTertiaryContainer = OnSlateTertiaryContainerDark,
    background = TrueDarkBackground,
    onBackground = InkOnSurfaceDark,
    surface = TrueDarkSurface,
    onSurface = InkOnSurfaceDark,
    surfaceVariant = TrueDarkSurfaceVariant,
    onSurfaceVariant = InkMutedDark,
    surfaceContainerLowest = TrueDarkBackground,
    surfaceContainerLow = TrueDarkSurface,
    surfaceContainer = TrueDarkSurfaceVariant,
    surfaceContainerHigh = TrueDarkSurfaceHigh,
    surfaceContainerHighest = HairlineOutlineDark,
    outline = HairlineOutlineDark,
    outlineVariant = HairlineOutlineVariantDark,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
)

private val RedOledColorScheme = darkColorScheme(
    primary = RedOledPrimary,
    onPrimary = RedOledOnPrimary,
    primaryContainer = RedOledPrimaryContainer,
    onPrimaryContainer = RedOledOnPrimaryContainer,
    secondary = RedOledSecondary,
    onSecondary = RedOledOnSecondary,
    secondaryContainer = RedOledSecondaryContainer,
    onSecondaryContainer = RedOledOnSecondaryContainer,
    tertiary = RedOledTertiary,
    onTertiary = RedOledOnTertiary,
    tertiaryContainer = RedOledTertiaryContainer,
    onTertiaryContainer = RedOledOnTertiaryContainer,
    background = OledBlack,
    onBackground = OledOnSurface,
    surface = OledBlack,
    onSurface = OledOnSurface,
    surfaceVariant = OledSurfaceHigh,
    onSurfaceVariant = OledOnSurfaceMuted,
    surfaceTint = RedOledPrimary,
    surfaceContainerLowest = OledBlack,
    surfaceContainerLow = OledSurfaceLow,
    surfaceContainer = OledSurface,
    surfaceContainerHigh = OledSurfaceHigh,
    surfaceContainerHighest = OledSurfaceHighest,
    outline = RedOledOutline,
    outlineVariant = RedOledOutlineVariant,
    error = RedOledError,
    onError = RedOledOnError,
    errorContainer = RedOledErrorContainer,
    onErrorContainer = RedOledOnErrorContainer,
)

private val PurpleOledColorScheme = darkColorScheme(
    primary = PurpleOledPrimary,
    onPrimary = PurpleOledOnPrimary,
    primaryContainer = PurpleOledPrimaryContainer,
    onPrimaryContainer = PurpleOledOnPrimaryContainer,
    secondary = PurpleOledSecondary,
    onSecondary = PurpleOledOnSecondary,
    secondaryContainer = PurpleOledSecondaryContainer,
    onSecondaryContainer = PurpleOledOnSecondaryContainer,
    tertiary = PurpleOledTertiary,
    onTertiary = PurpleOledOnTertiary,
    tertiaryContainer = PurpleOledTertiaryContainer,
    onTertiaryContainer = PurpleOledOnTertiaryContainer,
    background = OledBlack,
    onBackground = OledOnSurface,
    surface = OledBlack,
    onSurface = OledOnSurface,
    surfaceVariant = OledSurfaceHigh,
    onSurfaceVariant = OledOnSurfaceMuted,
    surfaceTint = PurpleOledPrimary,
    surfaceContainerLowest = OledBlack,
    surfaceContainerLow = OledSurfaceLow,
    surfaceContainer = OledSurface,
    surfaceContainerHigh = OledSurfaceHigh,
    surfaceContainerHighest = OledSurfaceHighest,
    outline = PurpleOledOutline,
    outlineVariant = PurpleOledOutlineVariant,
    error = PurpleOledError,
    onError = PurpleOledOnError,
    errorContainer = PurpleOledErrorContainer,
    onErrorContainer = PurpleOledOnErrorContainer,
)

@Composable
fun RanobesDLTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.RED_OLED, ThemeMode.PURPLE_OLED -> true
    }

    // Dynamic color is intentionally disabled for OLED themes so accent colors are never overridden.
    val colorScheme = when {
        themeMode == ThemeMode.RED_OLED -> RedOledColorScheme
        themeMode == ThemeMode.PURPLE_OLED -> PurpleOledColorScheme
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) {
                dynamicDarkColorScheme(context).copy(
                    background = TrueDarkBackground,
                    surface = TrueDarkSurface,
                )
            } else {
                dynamicLightColorScheme(context)
            }
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = RanobesTypography,
        content = content,
    )
}
