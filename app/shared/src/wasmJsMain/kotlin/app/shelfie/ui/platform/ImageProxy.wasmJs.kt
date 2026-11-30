package app.shelfie.ui.platform

import kotlinx.browser.window

/** The web app is served by the Worker, so the proxy is on the page's own origin. */
actual val imageProxyOrigin: String? get() = window.location.origin
