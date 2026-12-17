package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.ui.navigation.DetailRoute
import com.example.ui.navigation.DiscoverRoute
import com.example.ui.navigation.DownloadsRoute
import com.example.ui.navigation.ExtensionsRoute
import com.example.ui.navigation.PlayerRoute
import com.example.ui.navigation.SearchRoute
import com.example.ui.screens.DetailScreen
import com.example.ui.screens.DiscoverScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.ExtensionsScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.theme.CinemaCrimson
import com.example.ui.theme.CineStreamTheme
import com.example.ui.viewmodel.DetailViewModel
import com.example.ui.viewmodel.DiscoverViewModel
import com.example.ui.viewmodel.DownloadsViewModel
import com.example.ui.viewmodel.ExtensionsViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as CineStreamApp).container
        setContent {
            CineStreamTheme(darkTheme = true) {
                CineStreamRoot(container = container)
            }
        }
    }
}

private data class TopLevelTab(
    val label: String,
    val route: Any,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
private fun CineStreamRoot(container: AppContainer) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination

    // Request POST_NOTIFICATIONS on Android 13+ for foreground download progress
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val discoverViewModel: DiscoverViewModel = viewModel(
        factory = DiscoverViewModel.Factory(container.mediaRepository, container.settingsStore)
    )
    val extensionsViewModel: ExtensionsViewModel = viewModel(
        factory = ExtensionsViewModel.Factory(container.extensionRepository)
    )
    val downloadsViewModel: DownloadsViewModel = viewModel(
        factory = DownloadsViewModel.Factory(
            container.multiChunkDownloader,
            container.torrentEngine,
            container.settingsStore,
            container.mediaRepository
        )
    )

    val settings by downloadsViewModel.settings.collectAsStateWithLifecycle()

    val tabs = listOf(
        TopLevelTab("Discover", DiscoverRoute, Icons.Rounded.Explore, Icons.Outlined.Explore, "tab_discover"),
        TopLevelTab("Search", SearchRoute, Icons.Rounded.Search, Icons.Outlined.Search, "tab_search"),
        TopLevelTab("Extensions", ExtensionsRoute, Icons.Rounded.Extension, Icons.Outlined.Extension, "tab_extensions"),
        TopLevelTab("Downloads", DownloadsRoute, Icons.Rounded.Download, Icons.Outlined.Download, "tab_downloads")
    )

    val isTopLevel = currentDest?.let { dest ->
        dest.hasRoute<DiscoverRoute>() ||
            dest.hasRoute<SearchRoute>() ||
            dest.hasRoute<ExtensionsRoute>() ||
            dest.hasRoute<DownloadsRoute>()
    } ?: true

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 700.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = if (currentDest?.hasRoute<PlayerRoute>() == true) {
                WindowInsets(0, 0, 0, 0)
            } else {
                WindowInsets.safeDrawing
            },
            bottomBar = {
                if (isTopLevel && !useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        tabs.forEach { tab ->
                            val selected = when (tab.route) {
                                is DiscoverRoute -> currentDest?.hasRoute<DiscoverRoute>() == true
                                is SearchRoute -> currentDest?.hasRoute<SearchRoute>() == true
                                is ExtensionsRoute -> currentDest?.hasRoute<ExtensionsRoute>() == true
                                is DownloadsRoute -> currentDest?.hasRoute<DownloadsRoute>() == true
                                else -> false
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CinemaCrimson,
                                    selectedTextColor = CinemaCrimson,
                                    indicatorColor = CinemaCrimson.copy(alpha = 0.16f)
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isTopLevel && useNavRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        tabs.forEach { tab ->
                            val selected = when (tab.route) {
                                is DiscoverRoute -> currentDest?.hasRoute<DiscoverRoute>() == true
                                is SearchRoute -> currentDest?.hasRoute<SearchRoute>() == true
                                is ExtensionsRoute -> currentDest?.hasRoute<ExtensionsRoute>() == true
                                is DownloadsRoute -> currentDest?.hasRoute<DownloadsRoute>() == true
                                else -> false
                            }
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = DiscoverRoute,
                    modifier = Modifier.weight(1f)
                ) {
                    composable<DiscoverRoute> {
                        DiscoverScreen(
                            viewModel = discoverViewModel,
                            onOpenDetail = { id, type ->
                                navController.navigate(DetailRoute(id, type))
                            },
                            onOpenSearch = {
                                navController.navigate(SearchRoute) {
                                    launchSingleTop = true
                                }
                            }
                        )
                    }

                    composable<SearchRoute> {
                        SearchScreen(
                            viewModel = discoverViewModel,
                            onOpenDetail = { id, type ->
                                navController.navigate(DetailRoute(id, type))
                            },
                            onPlayDirect = { title, url, magnet, engine ->
                                navController.navigate(
                                    PlayerRoute(
                                        title = title,
                                        streamUrl = url,
                                        magnetUri = magnet,
                                        engine = engine
                                    )
                                )
                            },
                            onQueueMultiChunk = { title, url ->
                                downloadsViewModel.startNewDownload(title, url)
                                navController.navigate(DownloadsRoute)
                            }
                        )
                    }

                    composable<ExtensionsRoute> {
                        ExtensionsScreen(viewModel = extensionsViewModel)
                    }

                    composable<DownloadsRoute> {
                        DownloadsScreen(
                            viewModel = downloadsViewModel,
                            onPlayLocalFile = { title, fileUri, engine ->
                                navController.navigate(
                                    PlayerRoute(
                                        title = title,
                                        streamUrl = fileUri,
                                        engine = engine
                                    )
                                )
                            }
                        )
                    }

                    composable<DetailRoute> { entry ->
                        val route = entry.toRoute<DetailRoute>()
                        val detailVm: DetailViewModel = viewModel(
                            key = "${route.mediaId}_${route.mediaType}",
                            factory = DetailViewModel.Factory(
                                mediaId = route.mediaId,
                                mediaType = route.mediaType,
                                mediaRepository = container.mediaRepository,
                                extensionRepository = container.extensionRepository,
                                downloader = container.multiChunkDownloader,
                                settingsStore = container.settingsStore
                            )
                        )
                        DetailScreen(
                            viewModel = detailVm,
                            onBack = { navController.popBackStack() },
                            onPlayStream = { title, streamUrl, magnetUri, fileIdx, engine, subsJson, hdrsJson ->
                                navController.navigate(
                                    PlayerRoute(
                                        title = title,
                                        streamUrl = streamUrl,
                                        magnetUri = magnetUri,
                                        fileIdx = fileIdx,
                                        engine = engine,
                                        subtitleUrlsJson = subsJson,
                                        headersJson = hdrsJson
                                    )
                                )
                            }
                        )
                    }

                    composable<PlayerRoute> { entry ->
                        val route = entry.toRoute<PlayerRoute>()
                        PlayerScreen(
                            title = route.title,
                            initialStreamUrl = route.streamUrl,
                            magnetUri = route.magnetUri,
                            fileIdx = route.fileIdx,
                            initialEngine = route.engine,
                            subtitleUrlsJson = route.subtitleUrlsJson,
                            headersJson = route.headersJson,
                            torrentEngine = container.torrentEngine,
                            torrentBufferMb = settings.torrentSequentialBufferMb,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }
}
