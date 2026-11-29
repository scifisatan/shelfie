package app.shelfie.ui

import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.shelfie.ui.home.HomeScreen
import app.shelfie.ui.item.ItemDetailPane
import app.shelfie.ui.list.ListScreen
import app.shelfie.ui.logbook.LogbookScreen
import app.shelfie.ui.navigation.FolderRoute
import app.shelfie.ui.navigation.HomeRoute
import app.shelfie.ui.navigation.ItemRoute
import app.shelfie.ui.navigation.ListRoute
import app.shelfie.ui.navigation.LogbookRoute
import app.shelfie.ui.navigation.SearchRoute
import app.shelfie.ui.navigation.TagRoute
import app.shelfie.ui.navigation.TagsRoute
import app.shelfie.ui.navigation.TopLevelDestination
import app.shelfie.ui.search.SearchScreen
import app.shelfie.ui.tags.TagItemsScreen
import app.shelfie.ui.tags.TagsScreen
import app.shelfie.ui.theme.ShelfieTheme
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.ktor3.KtorNetworkFetcherFactory

@Composable
fun App() {
    setSingletonImageLoaderFactory { context ->
        // Item artwork is loaded straight from provider URLs; images are never stored by us.
        ImageLoader.Builder(context)
            .components { add(KtorNetworkFetcherFactory()) }
            .build()
    }

    ShelfieTheme {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = backStackEntry?.destination

        // Navigation bar on compact widths, navigation rail on medium/expanded widths.
        NavigationSuiteScaffold(
            navigationSuiteItems = {
                TopLevelDestination.entries.forEach { dest ->
                    val selected = currentDestination?.hierarchy?.any { it.hasRoute(dest.route::class) } == true
                    item(
                        selected = selected,
                        onClick = {
                            navController.navigate(dest.route) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(dest.icon, contentDescription = null) },
                        label = { Text(dest.label) },
                    )
                }
            },
        ) {
            val openItem: (String) -> Unit = { navController.navigate(ItemRoute(it)) }
            NavHost(navController = navController, startDestination = HomeRoute) {
                composable<HomeRoute> {
                    HomeScreen(
                        folderId = null,
                        onOpenList = { navController.navigate(ListRoute(it)) },
                        onOpenFolder = { navController.navigate(FolderRoute(it)) },
                        onBack = {},
                    )
                }
                composable<FolderRoute> { entry ->
                    HomeScreen(
                        folderId = entry.toRoute<FolderRoute>().folderId,
                        onOpenList = { navController.navigate(ListRoute(it)) },
                        onOpenFolder = { navController.navigate(FolderRoute(it)) },
                        onBack = { navController.popBackStack() },
                    )
                }
                composable<ListRoute> { entry ->
                    ListScreen(listId = entry.toRoute<ListRoute>().listId, onBack = { navController.popBackStack() })
                }
                composable<ItemRoute> { entry ->
                    ItemDetailPane(
                        itemId = entry.toRoute<ItemRoute>().itemId,
                        showBack = true,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable<SearchRoute> { SearchScreen(onOpenItem = openItem) }
                composable<TagsRoute> { TagsScreen(onOpenTag = { navController.navigate(TagRoute(it)) }) }
                composable<TagRoute> { entry ->
                    TagItemsScreen(
                        tagId = entry.toRoute<TagRoute>().tagId,
                        onBack = { navController.popBackStack() },
                        onOpenItem = openItem,
                    )
                }
                composable<LogbookRoute> { LogbookScreen(onOpenItem = openItem) }
            }
        }
    }
}
