package app.shelfie.android

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import app.shelfie.data.AndroidAppLock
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
        setContent { AppLockGate(this) { App() } }
    }

    override fun onStop() {
        super.onStop()
        lockOnStop(lock)
    }
}
