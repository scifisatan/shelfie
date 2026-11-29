package app.shelfie.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import app.shelfie.data.AndroidAppLock
import app.shelfie.data.shared.DeepLinks
import app.shelfie.ui.lock.AppLockGate
import app.shelfie.ui.lock.lockOnStop
import app.shelfie.ui.App
import org.koin.android.ext.android.inject

/** A FragmentActivity so the app lock can use BiometricPrompt. */
class MainActivity : FragmentActivity() {
    private val lock: AndroidAppLock by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // "Add to my shelf" App Link (https://<worker>/add/<slug>). Not on recreation, so it doesn't import twice.
        if (savedInstanceState == null) DeepLinks.handleUrl(intent?.dataString)
        setContent { AppLockGate(this) { App() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        DeepLinks.handleUrl(intent.dataString)
    }

    override fun onStop() {
        super.onStop()
        lockOnStop(lock)
    }
}
