package app.ranobesdl.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ranobesdl.R
import app.ranobesdl.data.preferences.UserSettings
import app.ranobesdl.service.TtsPlaybackState
import app.ranobesdl.service.TtsSleepMode
import app.ranobesdl.service.TtsVoiceOption
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Voice / TTS tab content inside [ReaderSettingsSheet], mirroring QuickNovel's Voice tab:
 * speed (0.5x–4.0x, 0.1x steps), pitch (0.5x–2.0x), auto-continue, sleep timer,
 * language filter, and voice picker.
 */
@Composable
fun TtsSettingsSheet(
    settings: UserSettings,
    ttsState: TtsPlaybackState,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onSelectVoice: (TtsVoiceOption) -> Unit,
    onSleepModeChange: (TtsSleepMode) -> Unit,
    onAutoContinueChange: (Boolean) -> Unit,
    onInstallGoogleTts: () -> Unit,
    onInstallVoiceData: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeSpeed = if (ttsState.isActive) ttsState.speed else settings.ttsSpeed
    val activePitch = if (ttsState.isActive) ttsState.pitch else settings.ttsPitch
    val activeAutoContinue = if (ttsState.isActive) ttsState.autoContinue else settings.ttsAutoContinue
    val activeLangTag = ttsState.selectedLanguageTag ?: settings.ttsLanguageTag
    val activeVoiceName = ttsState.selectedVoiceName ?: settings.ttsVoiceName

    var selectedLangFilter by remember(activeLangTag) {
        mutableStateOf(activeLangTag)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!ttsState.googleTtsInstalled || ttsState.voiceDataMissing) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (!ttsState.googleTtsInstalled) {
                            stringResource(R.string.tts_google_missing_title)
                        } else {
                            stringResource(R.string.tts_voice_data_missing_title)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = stringResource(R.string.tts_install_guide_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!ttsState.googleTtsInstalled) {
                            Button(onClick = onInstallGoogleTts) {
                                Text(stringResource(R.string.tts_install_google))
                            }
                        }
                        OutlinedButton(onClick = onInstallVoiceData) {
                            Text(stringResource(R.string.tts_install_voice_data))
                        }
                    }
                }
            }
        }

        // Speed (0.5x to 4.0x in 0.1x steps)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.tts_speed), style = MaterialTheme.typography.titleSmall)
            Text(
                text = String.format(Locale.US, "%.1fx", activeSpeed),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = activeSpeed,
            onValueChange = { onSpeedChange((it * 10f).roundToInt() / 10f) },
            valueRange = 0.5f..4.0f,
            steps = 34,
        )

        // Pitch (0.5x to 2.0x in 0.1x steps)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.tts_pitch), style = MaterialTheme.typography.titleSmall)
            Text(
                text = String.format(Locale.US, "%.1fx", activePitch),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = activePitch,
            onValueChange = { onPitchChange((it * 10f).roundToInt() / 10f) },
            valueRange = 0.5f..2.0f,
            steps = 14,
        )

        // Auto-continue to next chapter
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(R.string.tts_auto_continue), style = MaterialTheme.typography.titleSmall)
            Switch(checked = activeAutoContinue, onCheckedChange = onAutoContinueChange)
        }

        // Sleep timer
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.tts_sleep_timer), style = MaterialTheme.typography.titleSmall)
            val remaining = ttsState.sleepRemainingMinutes
            if (remaining != null && remaining > 0) {
                Text(
                    text = stringResource(R.string.tts_stop_in_minutes, remaining),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(TtsSleepMode.entries) { mode ->
                val label = when (mode) {
                    TtsSleepMode.OFF -> stringResource(R.string.tts_sleep_off)
                    TtsSleepMode.MIN_15 -> "15m"
                    TtsSleepMode.MIN_30 -> "30m"
                    TtsSleepMode.MIN_45 -> "45m"
                    TtsSleepMode.MIN_60 -> "60m"
                    TtsSleepMode.END_OF_CHAPTER -> stringResource(R.string.tts_sleep_chapter_end)
                }
                FilterChip(
                    selected = ttsState.sleepMode == mode,
                    onClick = { onSleepModeChange(mode) },
                    label = { Text(label) },
                )
            }
        }

        // Language filter + Voice picker
        if (ttsState.availableLanguages.isNotEmpty()) {
            Text(stringResource(R.string.tts_voice_language), style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "lang_all") {
                    FilterChip(
                        selected = selectedLangFilter == null,
                        onClick = { selectedLangFilter = null },
                        label = { Text(stringResource(R.string.status_filter_all)) },
                    )
                }
                items(ttsState.availableLanguages, key = { it.first }) { (tag, label) ->
                    FilterChip(
                        selected = selectedLangFilter.equals(tag, ignoreCase = true),
                        onClick = {
                            selectedLangFilter = tag
                            onSelectLanguage(tag)
                        },
                        label = { Text(label) },
                    )
                }
            }
        }

        val filteredVoices = remember(ttsState.availableVoices, selectedLangFilter) {
            if (selectedLangFilter.isNullOrBlank()) {
                ttsState.availableVoices.take(60)
            } else {
                ttsState.availableVoices.filter { it.localeTag.equals(selectedLangFilter, ignoreCase = true) }
            }
        }

        if (filteredVoices.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                filteredVoices.forEach { voice ->
                    val selected = voice.name == activeVoiceName
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectVoice(voice) },
                    ) {
                        Text(
                            text = voice.displayLabel,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
