package app.shelfie.ui.account

import androidx.compose.runtime.Composable

/** Not built for iOS yet. */
@Composable
actual fun rememberGoogleSignIn(apiBaseUrl: String, onIdToken: (String) -> Unit, onError: (String) -> Unit): (() -> Unit)? = null
