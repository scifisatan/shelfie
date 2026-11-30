package app.shelfie.ui

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import app.shelfie.resources.Res
import app.shelfie.resources.figtree_extrabold
import app.shelfie.resources.figtree_regular
import app.shelfie.resources.figtree_semibold
import app.shelfie.resources.unbounded_extrabold
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.shelfie.data.account.AccountRepository
import app.shelfie.ui.account.AccountScreen
import app.shelfie.ui.navigation.AccountRoute
import org.koin.compose.koinInject
import app.shelfie.ui.home.HomeScreen
import app.shelfie.ui.item.ItemDetailPane
import app.shelfie.ui.list.ListScreen
import app.shelfie.ui.timeline.TimelineScreen
import app.shelfie.ui.navigation.FolderRoute
import app.shelfie.ui.navigation.HomeRoute
import app.shelfie.ui.navigation.ItemRoute
import app.shelfie.ui.navigation.ListRoute
import app.shelfie.ui.navigation.TimelineRoute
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
            .components {
                // The web app needs CORS for every image; hosts without it go through the Worker's /v1/img.
                add(app.shelfie.ui.platform.CorsSafeImageMapper(app.shelfie.ui.platform.imageProxyOrigin))
                add(KtorNetworkFetcherFactory())
            }
            // Explicit size so decoded artwork stays cached on every platform (the web decodes off-thread
            // and copies each bitmap back, so a cache miss there is expensive).
            .memoryCache { coil3.memory.MemoryCache.Builder().maxSizeBytes(64L * 1024 * 1024).build() }
            .build()
    }

    val account = koinInject<AccountRepository>()
    // The public-list preview card is drawn on the device; give its renderer a context and fonts.
    val cardRenderer = koinInject<app.shelfie.ui.share.OgCardRenderer>()
    val platformContext = coil3.compose.LocalPlatformContext.current
    val fonts = androidx.compose.ui.platform.LocalFontFamilyResolver.current
    // Brand fonts for the card. On the web they arrive asynchronously (null until then), so the renderer is
    // only attached once they are in and a card never goes out in a fallback font.
    val unbounded = app.shelfie.ui.platform.rememberLoadedFont(Res.font.unbounded_extrabold, FontWeight.ExtraBold)
    val figtree = app.shelfie.ui.platform.rememberLoadedFont(Res.font.figtree_regular, FontWeight.Normal)
    val figtreeSemi = app.shelfie.ui.platform.rememberLoadedFont(Res.font.figtree_semibold, FontWeight.SemiBold)
    val figtreeExtra = app.shelfie.ui.platform.rememberLoadedFont(Res.font.figtree_extrabold, FontWeight.ExtraBold)
    androidx.compose.runtime.LaunchedEffect(unbounded, figtree, figtreeSemi, figtreeExtra) {
        val display = unbounded ?: return@LaunchedEffect
        val body = listOfNotNull(figtree, figtreeSemi, figtreeExtra).takeIf { it.size == 3 } ?: return@LaunchedEffect
        cardRenderer.attach(platformContext, fonts, app.shelfie.ui.share.CardFonts(FontFamily(display), FontFamily(body)))
    }
    // Created eagerly so published lists keep their preview cards current in the background.
    koinInject<app.shelfie.data.account.PublicListRepository>()
    // App start and every return to the foreground: check the session and sync.
    LifecycleResumeEffect(Unit) {
        account.refresh()
        onPauseOrDispose { }
    }

    ShelfieTheme {
        val navController = rememberNavController()
        // The tab stays selected while drilling into folders, lists, items and tags.
        var currentTab by rememberSaveable { mutableStateOf(TopLevelDestination.LISTS) }

        // Navigation bar on compact widths, navigation rail on medium/expanded widths.
        NavigationSuiteScaffold(
            navigationSuiteItems = {
                TopLevelDestination.entries.forEach { dest ->
                    item(
                        selected = dest == currentTab,
                        onClick = {
                            currentTab = dest
                            // Each tap opens the tab at its root. (Saving per-tab stacks under the shared start
                            // destination restored the wrong tab's screens, e.g. an item under Timeline.)
                            navController.navigate(dest.route) {
                                popUpTo(navController.graph.findStartDestination().id)
                                launchSingleTop = true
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
                composable<TimelineRoute> { TimelineScreen(onOpenItem = openItem) }
                composable<AccountRoute> { AccountScreen() }
            }
            // "Add to my shelf" from a public list page: import, then open the new list on the Lists tab.
            app.shelfie.ui.shared.SharedListImportHost(onOpenList = { listId ->
                currentTab = TopLevelDestination.LISTS
                navController.navigate(ListRoute(listId)) { launchSingleTop = true }
            })
        }
    }
}
