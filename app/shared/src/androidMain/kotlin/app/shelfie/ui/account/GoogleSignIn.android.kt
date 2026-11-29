package app.shelfie.ui.account

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import app.shelfie.config.AppConfig
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.launch

/** Credential Manager's Google account picker; the ID token's audience is the web client ID. */
@Composable
actual fun rememberGoogleSignIn(apiBaseUrl: String, onIdToken: (String) -> Unit, onError: (String) -> Unit): (() -> Unit)? {
    if (AppConfig.GOOGLE_WEB_CLIENT_ID.isBlank()) return null
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return {
        scope.launch {
            try {
                val option = GetGoogleIdOption.Builder()
                    .setServerClientId(AppConfig.GOOGLE_WEB_CLIENT_ID)
                    .setFilterByAuthorizedAccounts(false)
                    .setAutoSelectEnabled(false)
                    .build()
                val result = CredentialManager.create(context)
                    .getCredential(context, GetCredentialRequest.Builder().addCredentialOption(option).build())
                val credential = result.credential
                if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    onIdToken(GoogleIdTokenCredential.createFrom(credential.data).idToken)
                } else {
                    onError("Unexpected credential type")
                }
            } catch (e: GetCredentialCancellationException) {
                // The user closed the picker.
            } catch (e: Exception) {
                onError(e.message ?: "Google sign-in failed")
            }
        }
    }
}
