package app.shelfie.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.resources.FontResource

/** [resource] as a font once its bytes are loaded: right away on Android and iOS; on the web, null until fetched. */
@Composable
expect fun rememberLoadedFont(resource: FontResource, weight: FontWeight): Font?
