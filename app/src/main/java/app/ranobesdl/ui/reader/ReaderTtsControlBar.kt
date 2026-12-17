package app.ranobesdl.ui.reader

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.ranobesdl.R
import app.ranobesdl.service.TtsPlaybackState
import app.ranobesdl.service.TtsSleepMode

/**
 * QuickNovel-style 4-button TTS media control bar that replaces the 4-icon bar when TTS is active:
 * rewind (back) | stop | pause/play | fast-forward
 *
 * - Tap rewind/forward = previous/next spoken line
 * - Long-press rewind/forward = previous/next chapter
 * - Optional sleep-timer status text sits directly above the bar (`tts_stop_time`)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReaderTtsControlBar(
    ttsState: TtsPlaybackState,
    palette: ReaderColors,
    onPreviousLine: () -> Unit,
    onPreviousChapter: () -> Unit,
    onStop: () -> Unit,
    onPlayPause: () -> Unit,
    onNextLine: () -> Unit,
    onNextChapter: () -> Unit,
    onOpenTtsSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rewindDesc = stringResource(R.string.tts_rewind)
    val forwardDesc = stringResource(R.string.tts_fast_forward)

    Surface(
        color = palette.barBg,
        contentColor = palette.barContent,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            val sleepBanner = when (ttsState.sleepMode) {
                TtsSleepMode.OFF -> null
                TtsSleepMode.END_OF_CHAPTER -> stringResource(R.string.tts_stop_at_chapter_end)
                else -> ttsState.sleepRemainingMinutes?.takeIf { it > 0 }?.let { mins ->
                    stringResource(R.string.tts_stop_in_minutes, mins)
                }
            }
            if (sleepBanner != null) {
                Text(
                    text = sleepBanner,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenTtsSettings)
                        .padding(top = 6.dp, bottom = 2.dp),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .semantics { contentDescription = rewindDesc }
                        .combinedClickable(
                            role = Role.Button,
                            onClick = onPreviousLine,
                            onLongClick = onPreviousChapter,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FastRewind,
                        contentDescription = null,
                        tint = palette.barContent,
                    )
                }

                IconButton(
                    onClick = onStop,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = stringResource(R.string.tts_stop),
                        tint = palette.barContent,
                    )
                }

                IconButton(
                    onClick = onPlayPause,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = if (ttsState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (ttsState.isPlaying) R.string.tts_pause else R.string.tts_play
                        ),
                        tint = palette.barContent,
                    )
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .semantics { contentDescription = forwardDesc }
                        .combinedClickable(
                            role = Role.Button,
                            onClick = onNextLine,
                            onLongClick = onNextChapter,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FastForward,
                        contentDescription = null,
                        tint = palette.barContent,
                    )
                }
            }
        }
    }
}
