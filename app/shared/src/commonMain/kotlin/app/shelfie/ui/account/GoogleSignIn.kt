package app.shelfie.ui.account

import androidx.compose.runtime.Composable

/**
 * Starts Google sign-in on this platform, or null where it isn't available. Android gets an ID token from
 * Credential Manager and hands it to [onIdToken]; the web leaves the page for the Worker's OAuth redirect
 * and comes back signed in (the session is a cookie).
 */
@Composable
expect fun rememberGoogleSignIn(apiBaseUrl: String, onIdToken: (String) -> Unit, onError: (String) -> Unit): (() -> Unit)?
