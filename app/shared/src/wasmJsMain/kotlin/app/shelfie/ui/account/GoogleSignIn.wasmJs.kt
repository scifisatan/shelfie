package app.shelfie.ui.account

import androidx.compose.runtime.Composable
import kotlinx.browser.window

/** Full-page redirect through the Worker (`/v1/auth/google/start`), which sets the session cookie. */
@Composable
actual fun rememberGoogleSignIn(apiBaseUrl: String, onIdToken: (String) -> Unit, onError: (String) -> Unit): (() -> Unit)? =
    { window.location.href = "$apiBaseUrl/v1/auth/google/start?returnTo=/" }
