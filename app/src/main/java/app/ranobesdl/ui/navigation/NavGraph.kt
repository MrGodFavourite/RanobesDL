package app.ranobesdl.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.ranobesdl.AppContainer
import app.ranobesdl.R
import app.ranobesdl.ui.downloads.DownloadsScreen
import app.ranobesdl.ui.downloads.DownloadsViewModel
import app.ranobesdl.ui.home.HomeScreen
import app.ranobesdl.ui.home.HomeViewModel
import app.ranobesdl.ui.library.LibraryScreen
import app.ranobesdl.ui.library.LibraryViewModel
import app.ranobesdl.ui.settings.SettingsScreen
import app.ranobesdl.ui.settings.SettingsViewModel

enum class AppDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
) {
    HOME("home", R.string.nav_home, Icons.Rounded.Home),
    DOWNLOADS("downloads", R.string.nav_downloads, Icons.Rounded.Download),
    LIBRARY("library", R.string.nav_library, Icons.Rounded.AutoStories),
    SETTINGS("settings", R.string.nav_settings, Icons.Rounded.Settings),
}

@Composable
fun RanobesNavHost(
    container: AppContainer,
    sharedUrl: String?,
    onSharedUrlConsumed: () -> Unit,
    requestedDestination: String?,
    onDestinationConsumed: () -> Unit,
) {
    val navController = rememberNavController()
    val activeCount by container.downloadRepository.activeDownloadCountFlow
        .collectAsStateWithLifecycle(initialValue = 0)

    val homeViewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.Factory(container.downloadRepository)
    )
    val downloadsViewModel: DownloadsViewModel = viewModel(
        factory = DownloadsViewModel.Factory(container.downloadRepository)
    )
    val libraryViewModel: LibraryViewModel = viewModel(
        factory = LibraryViewModel.Factory(container.downloadRepository)
    )
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.Factory(container.settingsRepository, container.downloadRepository)
    )

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(sharedUrl) {
        if (!sharedUrl.isNullOrBlank()) {
            homeViewModel.onSharedUrlReceived(sharedUrl)
            navigateTopLevel(AppDestination.HOME.route)
            onSharedUrlConsumed()
        }
    }

    LaunchedEffect(requestedDestination) {
        if (!requestedDestination.isNullOrBlank()) {
            navigateTopLevel(requestedDestination)
            onDestinationConsumed()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    Scaffold(
        bottomBar = {
            NavigationBar {
                AppDestination.entries.forEach { dest ->
                    val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                    val label = stringResource(dest.labelRes)
                    NavigationBarItem(
                        selected = selected,
                        onClick = { navigateTopLevel(dest.route) },
                        label = { Text(text = label, maxLines = 1) },
                        icon = {
                            if (dest == AppDestination.DOWNLOADS && activeCount > 0) {
                                BadgedBox(badge = { Badge { Text(activeCount.toString()) } }) {
                                    Icon(imageVector = dest.icon, contentDescription = label)
                                }
                            } else {
                                Icon(imageVector = dest.icon, contentDescription = label)
                            }
                        },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = AppDestination.HOME.route,
            modifier = Modifier.padding(innerPadding),
            enterTransition = { fadeIn() },
            exitTransition = { fadeOut() },
        ) {
            composable(AppDestination.HOME.route) {
                HomeScreen(
                    viewModel = homeViewModel,
                    onNavigateToDownloads = { navigateTopLevel(AppDestination.DOWNLOADS.route) },
                )
            }
            composable(AppDestination.DOWNLOADS.route) {
                DownloadsScreen(
                    viewModel = downloadsViewModel,
                    onGoHome = { navigateTopLevel(AppDestination.HOME.route) },
                )
            }
            composable(AppDestination.LIBRARY.route) {
                LibraryScreen(
                    viewModel = libraryViewModel,
                    epubStorage = container.epubStorage,
                    onNavigateToDownloads = { navigateTopLevel(AppDestination.DOWNLOADS.route) },
                    onGoHome = { navigateTopLevel(AppDestination.HOME.route) },
                )
            }
            composable(AppDestination.SETTINGS.route) {
                SettingsScreen(viewModel = settingsViewModel)
            }
        }
    }
}
