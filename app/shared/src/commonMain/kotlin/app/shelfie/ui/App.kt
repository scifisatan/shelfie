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
import app.shelfie.ui.lists.ListsScreen
import app.shelfie.ui.navigation.ListsRoute
import app.shelfie.ui.navigation.SearchRoute
import app.shelfie.ui.navigation.SettingsRoute
import app.shelfie.ui.navigation.TopLevelDestination
import app.shelfie.ui.placeholder.PlaceholderScreen
import app.shelfie.ui.theme.ShelfieTheme
import coil3.compose.setSingletonImageLoaderFactory
import coil3.ImageLoader
import coil3.network.ktor3.KtorNetworkFetcherFactory

@Composable
fun App() {
    setSingletonImageLoaderFactory { context ->
        // Item artwork is loaded straight from provider URLs (TMDB, Open Library, ...).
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
            NavHost(navController = navController, startDestination = ListsRoute) {
                composable<ListsRoute> { ListsScreen() }
                composable<SearchRoute> { PlaceholderScreen("Search", "Find movies, books, games and more. Coming in M2.") }
                composable<SettingsRoute> { PlaceholderScreen("Settings", "Account, sync and appearance. Coming soon.") }
            }
        }
    }
}
