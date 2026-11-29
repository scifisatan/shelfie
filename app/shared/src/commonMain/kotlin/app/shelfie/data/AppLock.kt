package app.shelfie.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Optional lock (biometric or device PIN) shown when the app returns from the background. Android only. */
interface AppLock {
    val supported: Boolean
    val enabled: StateFlow<Boolean>
    /** Returns an error message if the lock can't be turned on (e.g. no screen lock set up). */
    fun setEnabled(enabled: Boolean): String?
}

object NoAppLock : AppLock {
    override val supported = false
    override val enabled: StateFlow<Boolean> = MutableStateFlow(false)
    override fun setEnabled(enabled: Boolean): String? = "App lock isn't available here."
}
