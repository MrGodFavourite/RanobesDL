package app.ranobesdl.ui.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * QuickNovel-style thin footer overlay at the bottom of the reading area:
 * - Left: clock (11sp, bold, tabular)
 * - Center: optional chapter title (10sp, ellipsized)
 * - Right: reading progress % and/or battery % (11sp, bold, tabular)
 * Each element is individually toggleable in Reader Settings.
 */
@Composable
fun ReaderFooterOverlay(
    chapterTitle: String,
    progressPercent: Int,
    showClock: Boolean,
    showProgress: Boolean,
    showBattery: Boolean,
    showChapterName: Boolean,
    palette: ReaderColors,
    modifier: Modifier = Modifier,
) {
    if (!showClock && !showProgress && !showBattery && !showChapterName) return

    val context = LocalContext.current
    var clockText by remember { mutableStateOf(formatCurrentTime(context)) }
    var batteryPercent by remember { mutableIntStateOf(readBatteryPercent(context)) }

    if (showClock) {
        LaunchedEffect(Unit) {
            while (true) {
                clockText = formatCurrentTime(context)
                delay(15_000L)
            }
        }
    }

    if (showBattery) {
        DisposableEffect(context) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    batteryPercent = extractBatteryPercent(intent) ?: batteryPercent
                }
            }
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            val sticky = context.registerReceiver(receiver, filter)
            extractBatteryPercent(sticky)?.let { batteryPercent = it }
            onDispose {
                runCatching { context.unregisterReceiver(receiver) }
            }
        }
    }

    val footerColor = palette.muted.copy(alpha = 0.78f)
    val infoStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .height(26.dp)
            .padding(horizontal = 20.dp),
    ) {
        if (showClock) {
            Text(
                text = clockText,
                style = infoStyle,
                color = footerColor,
                maxLines = 1,
                modifier = Modifier.align(Alignment.CenterStart),
            )
        }

        if (showChapterName && chapterTitle.isNotBlank()) {
            Text(
                text = chapterTitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = footerColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 64.dp),
            )
        }

        if (showProgress || showBattery) {
            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showBattery && batteryPercent >= 0) {
                    Text(
                        text = "$batteryPercent%",
                        style = infoStyle,
                        color = footerColor,
                        maxLines = 1,
                    )
                }
                if (showProgress) {
                    Text(
                        text = "${progressPercent.coerceIn(0, 100)}%",
                        style = infoStyle,
                        color = footerColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun formatCurrentTime(context: Context): String {
    val is24Hour = DateFormat.is24HourFormat(context)
    val pattern = if (is24Hour) "HH:mm" else "h:mm a"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date())
}

private fun readBatteryPercent(context: Context): Int {
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    return extractBatteryPercent(intent) ?: -1
}

private fun extractBatteryPercent(intent: Intent?): Int? {
    if (intent == null) return null
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    if (level < 0 || scale <= 0) return null
    return ((level * 100f) / scale).toInt().coerceIn(0, 100)
}
