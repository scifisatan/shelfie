package app.shelfie.web

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import app.shelfie.config.AppConfig
import app.shelfie.di.initKoin
import app.shelfie.ui.App
import app.shelfie.data.shared.DeepLinks
import kotlinx.browser.document
import kotlinx.browser.window

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    document.title = AppConfig.APP_NAME
    initKoin()
    // "Add to my shelf": the Worker sends /add/<slug> here as /?add=<slug>. Drop the query so a reload doesn't re-import.
    if (DeepLinks.handleSlug(
            window.location.search.removePrefix("?").split("&").firstOrNull { it.startsWith("add=") }?.removePrefix("add="),
        )) {
        window.history.replaceState(null, "", window.location.pathname)
    }
    ComposeViewport(document.body!!) { App() }
}
