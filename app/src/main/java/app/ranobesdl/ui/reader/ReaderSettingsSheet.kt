package app.ranobesdl.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ranobesdl.R
import app.ranobesdl.data.db.ReaderBookmarkEntity
import app.ranobesdl.data.db.TrackedChapterEntity
import app.ranobesdl.data.preferences.ReaderFont
import app.ranobesdl.data.preferences.ReaderMode
import app.ranobesdl.data.preferences.ReaderTheme
import app.ranobesdl.data.preferences.UserSettings
import app.ranobesdl.service.TtsPlaybackState
import app.ranobesdl.service.TtsSleepMode
import app.ranobesdl.service.TtsVoiceOption
import java.util.Locale
import kotlin.math.roundToInt

enum class ReaderSettingsTab {
    TEXT,
    GENERAL,
    VOICE,
}

/**
 * QuickNovel-style tabbed Reader Settings bottom sheet (Text | General | Voice).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderSettingsSheet(
    settings: UserSettings,
    ttsState: TtsPlaybackState,
    initialTab: ReaderSettingsTab = ReaderSettingsTab.TEXT,
    onThemeChange: (ReaderTheme) -> Unit,
    onFontChange: (ReaderFont) -> Unit,
    onFontSizeChange: (Int) -> Unit,
    onLineSpacingChange: (Float) -> Unit,
    onMarginChange: (Int) -> Unit,
    onParagraphSpacingChange: (Int) -> Unit,
    onBoldTextChange: (Boolean) -> Unit,
    onJustifyTextChange: (Boolean) -> Unit,
    onModeChange: (ReaderMode) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onImmersiveModeChange: (Boolean) -> Unit,
    onTextSelectableChange: (Boolean) -> Unit,
    onVolumeKeyScrollChange: (Boolean) -> Unit,
    onShowClockChange: (Boolean) -> Unit,
    onShowProgressChange: (Boolean) -> Unit,
    onShowBatteryChange: (Boolean) -> Unit,
    onShowChapterNameChange: (Boolean) -> Unit,
    onReloadChapter: () -> Unit,
    onTtsSpeedChange: (Float) -> Unit,
    onTtsPitchChange: (Float) -> Unit,
    onTtsSelectLanguage: (String) -> Unit,
    onTtsSelectVoice: (TtsVoiceOption) -> Unit,
    onTtsSleepModeChange: (TtsSleepMode) -> Unit,
    onTtsAutoContinueChange: (Boolean) -> Unit,
    onInstallGoogleTts: () -> Unit,
    onInstallVoiceData: () -> Unit,
) {
    var selectedTabIndex by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.ordinal) }
    val tabs = listOf(
        stringResource(R.string.reader_tab_text),
        stringResource(R.string.reader_tab_general),
        stringResource(R.string.reader_tab_voice),
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        PrimaryTabRow(
            selectedTabIndex = selectedTabIndex,
            containerColor = Color.Transparent,
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTabIndex == index,
                    onClick = { selectedTabIndex = index },
                    text = { Text(text = title, maxLines = 1) },
                )
            }
        }

        when (selectedTabIndex) {
            0 -> ReaderTextTab(
                settings = settings,
                onThemeChange = onThemeChange,
                onFontChange = onFontChange,
                onFontSizeChange = onFontSizeChange,
                onLineSpacingChange = onLineSpacingChange,
                onMarginChange = onMarginChange,
                onParagraphSpacingChange = onParagraphSpacingChange,
                onBoldTextChange = onBoldTextChange,
                onJustifyTextChange = onJustifyTextChange,
            )
            1 -> ReaderGeneralTab(
                settings = settings,
                onModeChange = onModeChange,
                onKeepScreenOnChange = onKeepScreenOnChange,
                onImmersiveModeChange = onImmersiveModeChange,
                onTextSelectableChange = onTextSelectableChange,
                onVolumeKeyScrollChange = onVolumeKeyScrollChange,
                onShowClockChange = onShowClockChange,
                onShowProgressChange = onShowProgressChange,
                onShowBatteryChange = onShowBatteryChange,
                onShowChapterNameChange = onShowChapterNameChange,
                onReloadChapter = onReloadChapter,
            )
            else -> TtsSettingsSheet(
                settings = settings,
                ttsState = ttsState,
                onSpeedChange = onTtsSpeedChange,
                onPitchChange = onTtsPitchChange,
                onSelectLanguage = onTtsSelectLanguage,
                onSelectVoice = onTtsSelectVoice,
                onSleepModeChange = onTtsSleepModeChange,
                onAutoContinueChange = onTtsAutoContinueChange,
                onInstallGoogleTts = onInstallGoogleTts,
                onInstallVoiceData = onInstallVoiceData,
            )
        }
    }
}

private data class ReaderColorSwatch(
    val theme: ReaderTheme,
    val labelRes: Int,
    val bg: Color,
    val fg: Color,
)

@Composable
private fun ReaderTextTab(
    settings: UserSettings,
    onThemeChange: (ReaderTheme) -> Unit,
    onFontChange: (ReaderFont) -> Unit,
    onFontSizeChange: (Int) -> Unit,
    onLineSpacingChange: (Float) -> Unit,
    onMarginChange: (Int) -> Unit,
    onParagraphSpacingChange: (Int) -> Unit,
    onBoldTextChange: (Boolean) -> Unit,
    onJustifyTextChange: (Boolean) -> Unit,
) {
    val swatches = remember {
        listOf(
            ReaderColorSwatch(ReaderTheme.OLED_BLACK, R.string.reader_theme_black, Color(0xFF000000), Color(0xFFD6D6DB)),
            ReaderColorSwatch(ReaderTheme.DARK, R.string.reader_theme_dark, Color(0xFF0E1015), Color(0xFFDCDFE6)),
            ReaderColorSwatch(ReaderTheme.SEPIA, R.string.reader_theme_sepia, Color(0xFFF4ECD8), Color(0xFF3B2E1E)),
            ReaderColorSwatch(ReaderTheme.LIGHT, R.string.reader_theme_light, Color(0xFFFAF8F5), Color(0xFF1A1B22)),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Color presets
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            swatches.forEach { swatch ->
                val selected = settings.readerTheme == swatch.theme
                Surface(
                    onClick = { onThemeChange(swatch.theme) },
                    shape = RoundedCornerShape(12.dp),
                    color = swatch.bg,
                    border = BorderStroke(
                        width = if (selected) 2.dp else 1.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(
                            text = stringResource(swatch.labelRes),
                            style = MaterialTheme.typography.labelMedium,
                            color = swatch.fg,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Font family
        val fonts = listOf(
            ReaderFont.SERIF to stringResource(R.string.reader_font_serif),
            ReaderFont.SANS to stringResource(R.string.reader_font_sans),
            ReaderFont.MONOSPACE to stringResource(R.string.reader_font_mono),
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            fonts.forEachIndexed { idx, (font, label) ->
                SegmentedButton(
                    selected = settings.readerFont == font,
                    onClick = { onFontChange(font) },
                    shape = SegmentedButtonDefaults.itemShape(idx, fonts.size),
                    label = { Text(label) },
                )
            }
        }

        // Font size
        SliderRow(
            label = stringResource(R.string.reader_font_size),
            valueLabel = "${settings.readerFontSizeSp} sp",
            value = settings.readerFontSizeSp.toFloat(),
            valueRange = 13f..32f,
            onValueChange = { onFontSizeChange(it.roundToInt()) },
        )

        // Line spacing
        SliderRow(
            label = stringResource(R.string.reader_line_spacing),
            valueLabel = String.format(Locale.US, "%.1fx", settings.readerLineSpacing),
            value = settings.readerLineSpacing,
            valueRange = 1.2f..2.2f,
            onValueChange = { onLineSpacingChange((it * 10f).roundToInt() / 10f) },
        )

        // Side margins
        SliderRow(
            label = stringResource(R.string.reader_margins),
            valueLabel = "${settings.readerMarginDp} dp",
            value = settings.readerMarginDp.toFloat(),
            valueRange = 8f..40f,
            onValueChange = { onMarginChange(it.roundToInt()) },
        )

        // Paragraph spacing
        SliderRow(
            label = stringResource(R.string.reader_paragraph_spacing),
            valueLabel = "${settings.readerParagraphSpacingDp} dp",
            value = settings.readerParagraphSpacingDp.toFloat(),
            valueRange = 4f..28f,
            onValueChange = { onParagraphSpacingChange(it.roundToInt()) },
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        ToggleRow(
            label = stringResource(R.string.reader_bold_text),
            checked = settings.readerBoldText,
            onCheckedChange = onBoldTextChange,
        )
        ToggleRow(
            label = stringResource(R.string.reader_justify_text),
            checked = settings.readerJustifyText,
            onCheckedChange = onJustifyTextChange,
        )
    }
}

@Composable
private fun ReaderGeneralTab(
    settings: UserSettings,
    onModeChange: (ReaderMode) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onImmersiveModeChange: (Boolean) -> Unit,
    onTextSelectableChange: (Boolean) -> Unit,
    onVolumeKeyScrollChange: (Boolean) -> Unit,
    onShowClockChange: (Boolean) -> Unit,
    onShowProgressChange: (Boolean) -> Unit,
    onShowBatteryChange: (Boolean) -> Unit,
    onShowChapterNameChange: (Boolean) -> Unit,
    onReloadChapter: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val modes = listOf(
            ReaderMode.SCROLL to stringResource(R.string.reader_mode_scroll),
            ReaderMode.PAGE to stringResource(R.string.reader_mode_page),
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            modes.forEachIndexed { idx, (mode, label) ->
                SegmentedButton(
                    selected = settings.readerMode == mode,
                    onClick = { onModeChange(mode) },
                    shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                    label = { Text(label, maxLines = 1) },
                )
            }
        }

        FilledTonalButton(
            onClick = onReloadChapter,
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.reader_reload_chapter))
        }

        ToggleRow(
            label = stringResource(R.string.reader_keep_screen_on),
            checked = settings.readerKeepScreenOn,
            onCheckedChange = onKeepScreenOnChange,
        )
        ToggleRow(
            label = stringResource(R.string.reader_immersive_mode),
            checked = settings.readerImmersiveMode,
            onCheckedChange = onImmersiveModeChange,
        )
        ToggleRow(
            label = stringResource(R.string.reader_text_selectable),
            checked = settings.readerTextSelectable,
            onCheckedChange = onTextSelectableChange,
        )
        ToggleRow(
            label = stringResource(R.string.reader_volume_key_scroll),
            checked = settings.readerVolumeKeyScroll,
            onCheckedChange = onVolumeKeyScrollChange,
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Text(
            text = stringResource(R.string.reader_footer_section),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        ToggleRow(
            label = stringResource(R.string.reader_show_clock),
            checked = settings.readerShowClock,
            onCheckedChange = onShowClockChange,
        )
        ToggleRow(
            label = stringResource(R.string.reader_show_progress),
            checked = settings.readerShowProgress,
            onCheckedChange = onShowProgressChange,
        )
        ToggleRow(
            label = stringResource(R.string.reader_show_battery),
            checked = settings.readerShowBattery,
            onCheckedChange = onShowBatteryChange,
        )
        ToggleRow(
            label = stringResource(R.string.reader_show_chapter_name),
            checked = settings.readerShowChapterName,
            onCheckedChange = onShowChapterNameChange,
        )
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
        )
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * Combined Chapters + Bookmarks bottom sheet opened from the 4-icon bottom bar's chapter list icon.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChaptersAndBookmarksSheet(
    chapters: List<TrackedChapterEntity>,
    currentChapterUrl: String,
    bookmarks: List<ReaderBookmarkEntity>,
    canBookmark: Boolean,
    onSelectChapter: (TrackedChapterEntity) -> Unit,
    onAddBookmark: () -> Unit,
    onSelectBookmark: (ReaderBookmarkEntity) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(
        stringResource(R.string.reader_chapters),
        stringResource(R.string.reader_bookmarks),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 24.dp),
    ) {
        PrimaryTabRow(
            selectedTabIndex = selectedTab,
            containerColor = Color.Transparent,
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = { Text(text = title, maxLines = 1) },
                )
            }
        }

        if (selectedTab == 0) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(400.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                items(chapters, key = { it.chapterUrl }) { item ->
                    val isCurrent = item.chapterUrl == currentChapterUrl
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                else Color.Transparent
                            )
                            .clickable { onSelectChapter(item) }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = item.title.ifBlank { stringResource(R.string.reader_chapter_number, item.chapterNumber) },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (item.isDownloaded) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (canBookmark) {
                    Button(
                        onClick = onAddBookmark,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.reader_add_bookmark))
                    }
                }
                if (bookmarks.isEmpty()) {
                    Text(
                        text = stringResource(R.string.reader_bookmarks_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                } else {
                    LazyColumn(modifier = Modifier.height(320.dp)) {
                        items(bookmarks, key = { it.id }) { bm ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectBookmark(bm) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = bm.chapterTitle.ifBlank {
                                            stringResource(R.string.reader_chapter_number, bm.chapterNumber)
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = bm.excerpt,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { onDeleteBookmark(bm.id) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = stringResource(R.string.library_delete),
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}
