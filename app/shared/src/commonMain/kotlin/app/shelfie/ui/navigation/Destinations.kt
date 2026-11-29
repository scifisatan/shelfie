package app.shelfie.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.serialization.Serializable

@Serializable data object ListsRoute
@Serializable data object SearchRoute
@Serializable data object SettingsRoute

enum class TopLevelDestination(val route: Any, val label: String, val icon: ImageVector) {
    LISTS(ListsRoute, "Lists", Icons.AutoMirrored.Filled.List),
    SEARCH(SearchRoute, "Search", Icons.Filled.Search),
    SETTINGS(SettingsRoute, "Settings", Icons.Filled.Settings),
}
