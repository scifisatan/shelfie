package app.shelfie.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tag
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data class FolderRoute(val folderId: String)
@Serializable data class ListRoute(val listId: String)
@Serializable data class ItemRoute(val itemId: String)
@Serializable data object SearchRoute
@Serializable data object TagsRoute
@Serializable data class TagRoute(val tagId: String)
@Serializable data object TimelineRoute
@Serializable data object AccountRoute

enum class TopLevelDestination(val route: Any, val label: String, val icon: ImageVector) {
    LISTS(HomeRoute, "Lists", Icons.AutoMirrored.Filled.List),
    SEARCH(SearchRoute, "Search", Icons.Filled.Search),
    TAGS(TagsRoute, "Tags", Icons.Filled.Tag),
    TIMELINE(TimelineRoute, "Timeline", Icons.Filled.Timeline),
    SETTINGS(AccountRoute, "Settings", Icons.Filled.Settings),
}
