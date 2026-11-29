package app.shelfie

import androidx.compose.ui.window.ComposeUIViewController
import app.shelfie.di.initKoin
import app.shelfie.ui.App
import platform.UIKit.UIViewController

private val koin by lazy { initKoin() }

/** Entry point for a future SwiftUI/UIKit host app (no Xcode project yet). */
@Suppress("FunctionName", "unused")
fun MainViewController(): UIViewController {
    koin
    return ComposeUIViewController { App() }
}
