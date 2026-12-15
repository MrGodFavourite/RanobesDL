package app.ranobesdl.ui.navigation

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Public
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.ranobesdl.AppContainer
import app.ranobesdl.R
import app.ranobesdl.ui.browse.AdBlockRulesScreen
import app.ranobesdl.ui.browse.BrowseScreen
import app.ranobesdl.ui.browse.BrowseViewModel
import app.ranobesdl.ui.downloads.DownloadsScreen
import app.ranobesdl.ui.downloads.DownloadsViewModel
import app.ranobesdl.ui.library.LibraryScreen
import app.ranobesdl.ui.library.LibraryViewModel
import app.ranobesdl.ui.library.NovelDetailScreen
import app.ranobesdl.ui.library.NovelDetailViewModel
import app.ranobesdl.ui.reader.ReaderScreen
import app.ranobesdl.ui.reader.ReaderViewModel
import app.ranobesdl.ui.settings.SettingsScreen
import app.ranobesdl.ui.settings.SettingsViewModel

enum class AppDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
) {
    BROWSE("browse", R.string.nav_browse, Icons.Rounded.Public),
    LIBRARY("library", R.string.nav_library, Icons.Rounded.AutoStories),
    DOWNLOADS("downloads", R.string.nav_downloads, Icons.Rounded.Download),
    SETTINGS("settings", R.string.nav_settings, Icons.Rounded.Settings),
}

private const val ROUTE_NOVEL_DETAIL = "novel_detail/{novelId}"
private const val ROUTE_READER = "reader?novelId={novelId}&url={url}&title={title}&para={para}"
private const val ROUTE_ADBLOCK_RULES = "adblock_rules"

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

    var pendingBrowseUrl by remember { mutableStateOf<String?>(null) }

    val browseViewModel: BrowseViewModel = viewModel(
        factory = BrowseViewModel.Factory(
            settingsRepository = container.settingsRepository,
            downloadRepository = container.downloadRepository,
            ranobesClient = container.ranobesClient,
        )
    )
    val libraryViewModel: LibraryViewModel = viewModel(
        factory = LibraryViewModel.Factory(container.trackerRepository)
    )
    val downloadsViewModel: DownloadsViewModel = viewModel(
        factory = DownloadsViewModel.Factory(container.downloadRepository)
    )
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.Factory(
            settingsRepository = container.settingsRepository,
            downloadRepository = container.downloadRepository,
            trackerRepository = container.trackerRepository,
        )
    )

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun openReader(novelId: Long?, chapterUrl: String, title: String, startParagraph: Int = 0) {
        val encodedUrl = Uri.encode(chapterUrl)
        val encodedTitle = Uri.encode(title)
        val idArg = novelId ?: -1L
        navController.navigate("reader?novelId=$idArg&url=$encodedUrl&title=$encodedTitle&para=$startParagraph")
    }

    LaunchedEffect(sharedUrl) {
        if (!sharedUrl.isNullOrBlank()) {
            browseViewModel.onSharedUrlReceived(sharedUrl)
            navigateTopLevel(AppDestination.BROWSE.route)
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
    val topLevelRoutes = remember { AppDestination.entries.map { it.route }.toSet() }
    val showBottomBar = currentDestination?.route in topLevelRoutes

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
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
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = AppDestination.BROWSE.route,
            modifier = if (showBottomBar) Modifier.padding(innerPadding) else Modifier,
            enterTransition = { fadeIn() },
            exitTransition = { fadeOut() },
        ) {
            composable(AppDestination.BROWSE.route) {
                BrowseScreen(
                    viewModel = browseViewModel,
                    adBlockEngine = container.adBlockEngine,
                    externalUrlToLoad = pendingBrowseUrl,
                    onExternalUrlConsumed = { pendingBrowseUrl = null },
                    onReadChapterHere = { chapterUrl, title ->
                        openReader(novelId = null, chapterUrl = chapterUrl, title = title)
                    },
                    onNavigateToDownloads = { navigateTopLevel(AppDestination.DOWNLOADS.route) },
                    onOpenAdBlockRules = { navController.navigate(ROUTE_ADBLOCK_RULES) },
                )
            }

            composable(AppDestination.LIBRARY.route) {
                LibraryScreen(
                    viewModel = libraryViewModel,
                    onOpenNovelDetail = { novelId ->
                        navController.navigate("novel_detail/$novelId")
                    },
                    onGoBrowse = { navigateTopLevel(AppDestination.BROWSE.route) },
                    onOpenUrlInBrowse = { url ->
                        pendingBrowseUrl = url
                        navigateTopLevel(AppDestination.BROWSE.route)
                    },
                )
            }

            composable(AppDestination.DOWNLOADS.route) {
                DownloadsScreen(
                    viewModel = downloadsViewModel,
                    onGoHome = { navigateTopLevel(AppDestination.BROWSE.route) },
                )
            }

            composable(AppDestination.SETTINGS.route) {
                SettingsScreen(
                    viewModel = settingsViewModel,
                    onOpenAdBlockRules = { navController.navigate(ROUTE_ADBLOCK_RULES) },
                )
            }

            composable(
                route = ROUTE_NOVEL_DETAIL,
                arguments = listOf(navArgument("novelId") { type = NavType.LongType }),
            ) { entry ->
                val novelId = entry.arguments?.getLong("novelId") ?: return@composable
                val detailViewModel: NovelDetailViewModel = viewModel(
                    key = "novel_detail_$novelId",
                    factory = NovelDetailViewModel.Factory(
                        novelId = novelId,
                        trackerRepository = container.trackerRepository,
                        downloadRepository = container.downloadRepository,
                    ),
                )
                NovelDetailScreen(
                    viewModel = detailViewModel,
                    epubStorage = container.epubStorage,
                    onBack = { navController.popBackStack() },
                    onOpenReader = { nId, chUrl, nTitle, para ->
                        openReader(nId, chUrl, nTitle, para)
                    },
                    onOpenInBrowse = { url ->
                        pendingBrowseUrl = url
                        navigateTopLevel(AppDestination.BROWSE.route)
                    },
                    onNavigateToDownloads = { navigateTopLevel(AppDestination.DOWNLOADS.route) },
                )
            }

            composable(
                route = ROUTE_READER,
                arguments = listOf(
                    navArgument("novelId") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("url") { type = NavType.StringType; defaultValue = "" },
                    navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    navArgument("para") { type = NavType.IntType; defaultValue = 0 },
                ),
            ) { entry ->
                val rawNovelId = entry.arguments?.getLong("novelId") ?: -1L
                val url = entry.arguments?.getString("url").orEmpty()
                val title = entry.arguments?.getString("title").orEmpty()
                val para = entry.arguments?.getInt("para") ?: 0
                val readerViewModel: ReaderViewModel = viewModel(
                    factory = ReaderViewModel.Factory(
                        readerRepository = container.readerRepository,
                        settingsRepository = container.settingsRepository,
                    )
                )
                ReaderScreen(
                    viewModel = readerViewModel,
                    novelId = rawNovelId.takeIf { it > 0L },
                    chapterUrl = url,
                    fallbackNovelTitle = title,
                    startParagraphIndex = para,
                    startScrollOffset = 0,
                    onBack = { navController.popBackStack() },
                )
            }

            composable(ROUTE_ADBLOCK_RULES) {
                AdBlockRulesScreen(
                    adBlockEngine = container.adBlockEngine,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
