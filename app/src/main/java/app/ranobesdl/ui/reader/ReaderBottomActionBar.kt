package app.ranobesdl.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ScreenLockRotation
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.ranobesdl.R

/**
 * QuickNovel-style 4-icon bottom bar shown when TTS is OFF:
 * 1. Screen rotation lock
 * 2. Volume/speaker (start TTS)
 * 3. Chapter list (and bookmarks)
 * 4. Settings (gear)
 */
@Composable
fun ReaderBottomActionBar(
    isRotationLocked: Boolean,
    palette: ReaderColors,
    onToggleRotationLock: () -> Unit,
    onStartTts: () -> Unit,
    onOpenChapters: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = palette.barBg,
        contentColor = palette.barContent,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(56.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onToggleRotationLock,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = if (isRotationLocked) Icons.Rounded.ScreenLockRotation else Icons.Rounded.ScreenRotation,
                    contentDescription = stringResource(
                        if (isRotationLocked) R.string.reader_action_rotate_unlock else R.string.reader_action_rotate_lock
                    ),
                    tint = if (isRotationLocked) MaterialTheme.colorScheme.primary else palette.barContent,
                )
            }

            IconButton(
                onClick = onStartTts,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = stringResource(R.string.reader_action_tts),
                    tint = palette.barContent,
                )
            }

            IconButton(
                onClick = onOpenChapters,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                    contentDescription = stringResource(R.string.reader_action_chapters),
                    tint = palette.barContent,
                )
            }

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = stringResource(R.string.reader_action_settings),
                    tint = palette.barContent,
                )
            }
        }
    }
}
