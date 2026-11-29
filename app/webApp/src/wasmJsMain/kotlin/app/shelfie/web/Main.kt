package app.shelfie.web

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import app.shelfie.config.AppConfig
import app.shelfie.di.initKoin
import app.shelfie.ui.App
import kotlinx.browser.document

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    document.title = AppConfig.APP_NAME
    initKoin()
    ComposeViewport(document.body!!) { App() }
}
