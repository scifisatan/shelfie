package app.shelfie.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.resources.FontResource

@Composable
actual fun rememberLoadedFont(resource: FontResource, weight: FontWeight): Font? =
    org.jetbrains.compose.resources.Font(resource, weight)
