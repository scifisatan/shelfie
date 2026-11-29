package app.shelfie.ui.lock

import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import app.shelfie.data.AndroidAppLock
import app.shelfie.ui.theme.ShelfieTheme
import org.koin.compose.koinInject

/** Covers [content] with a lock screen while the app lock is engaged, and asks for biometrics / device PIN. */
@Composable
fun AppLockGate(activity: FragmentActivity, content: @Composable () -> Unit) {
    val lock = koinInject<AndroidAppLock>()
    val locked by lock.locked.collectAsState()
    if (!locked) {
        content()
        return
    }
    LaunchedEffect(Unit) { prompt(activity, lock) }
    ShelfieTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Filled.Lock, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(16.dp))
                Text("Shelfie is locked", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(24.dp))
                Button(onClick = { prompt(activity, lock) }) { Text("Unlock") }
            }
        }
    }
}

private fun prompt(activity: FragmentActivity, lock: AndroidAppLock) {
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Unlock Shelfie")
        .setAllowedAuthenticators(AndroidAppLock.AUTHENTICATORS)
        .build()
    BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = lock.unlock()
    }).authenticate(info)
}

/** Engage the lock when an activity leaves the screen (not for rotation and other config changes). */
fun FragmentActivity.lockOnStop(lock: AndroidAppLock) {
    if (!isChangingConfigurations) lock.lock()
}
