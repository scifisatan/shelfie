package app.shelfie.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.fragment.app.FragmentActivity
import app.shelfie.data.AndroidAppLock
import app.shelfie.ui.lock.AppLockGate
import app.shelfie.ui.lock.lockOnStop
import app.shelfie.ui.share.ShareSheet
import app.shelfie.ui.theme.ShelfieTheme
import org.koin.android.ext.android.inject

/** Receives text and links shared from other apps (ACTION_SEND text/plain) and shows the save sheet. */
class ShareActivity : FragmentActivity() {
    private val lock: AndroidAppLock by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent?.takeIf { it.action == Intent.ACTION_SEND }?.let {
            listOfNotNull(it.getStringExtra(Intent.EXTRA_SUBJECT), it.getStringExtra(Intent.EXTRA_TEXT))
                .distinct().joinToString("\n")
        }.orEmpty()
        if (text.isBlank()) {
            finish()
            return
        }
        setContent {
            AppLockGate(this) {
                ShelfieTheme { ShareSheet(text, onClose = ::finish) }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        lockOnStop(lock)
    }
}
