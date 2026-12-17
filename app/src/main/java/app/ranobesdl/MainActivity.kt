package app.ranobesdl

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import app.ranobesdl.data.preferences.ThemeMode
import app.ranobesdl.data.preferences.UserSettings
import app.ranobesdl.ui.navigation.AppDestination
import app.ranobesdl.ui.navigation.RanobesNavHost
import app.ranobesdl.ui.theme.RanobesDLTheme

class MainActivity : ComponentActivity() {

    private var pendingSharedUrl by mutableStateOf<String?>(null)
    private var pendingDestination by mutableStateOf<String?>(null)

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        requestNotificationsPermissionIfNeeded()
        handleIntent(intent)

        val container = (application as RanobesApp).container

        setContent {
            val settings by container.settingsRepository.settingsFlow
                .collectAsState(initial = UserSettings())

            val systemDark = isSystemInDarkTheme()
            val useDarkBars = when (settings.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK, ThemeMode.RED_OLED, ThemeMode.PURPLE_OLED -> true
            }
            val isOled = settings.themeMode.isOled

            LaunchedEffect(useDarkBars, isOled) {
                val barScrim = when {
                    isOled -> AndroidColor.BLACK
                    useDarkBars -> AndroidColor.TRANSPARENT
                    else -> AndroidColor.TRANSPARENT
                }
                val barStyle = if (useDarkBars) {
                    SystemBarStyle.dark(barScrim)
                } else {
                    SystemBarStyle.light(barScrim, AndroidColor.argb(0x80, 0x1B, 0x1B, 0x1B))
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
            }

            RanobesDLTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor,
            ) {
                RanobesNavHost(
                    container = container,
                    sharedUrl = pendingSharedUrl,
                    onSharedUrlConsumed = { pendingSharedUrl = null },
                    requestedDestination = pendingDestination,
                    onDestinationConsumed = { pendingDestination = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!text.isNullOrBlank()) {
                pendingSharedUrl = text
            }
        }
        val dest = intent.getStringExtra(EXTRA_NAV_DEST)
        if (!dest.isNullOrBlank()) {
            pendingDestination = dest
        }
    }

    private fun requestNotificationsPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    companion object {
        const val EXTRA_NAV_DEST = "extra_nav_dest"
        val DEST_BROWSE: String = AppDestination.BROWSE.route
        val DEST_LIBRARY: String = AppDestination.LIBRARY.route
        val DEST_DOWNLOADS: String = AppDestination.DOWNLOADS.route
        val DEST_SETTINGS: String = AppDestination.SETTINGS.route
    }
}
