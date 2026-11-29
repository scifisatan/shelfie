package app.shelfie.data

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The lock setting plus whether the app is currently locked. It starts locked when enabled, and the
 * activities call [lock] when they go to the background. The prompt itself lives in the app module.
 */
class AndroidAppLock(private val context: Context) : AppLock {
    private val prefs = context.getSharedPreferences("shelfie_settings", Context.MODE_PRIVATE)
    override val supported = true
    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY, false))
    override val enabled: StateFlow<Boolean> = _enabled.asStateFlow()
    private val _locked = MutableStateFlow(_enabled.value)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    override fun setEnabled(enabled: Boolean): String? {
        if (enabled) {
            val status = BiometricManager.from(context).canAuthenticate(AUTHENTICATORS)
            if (status != BiometricManager.BIOMETRIC_SUCCESS) return "Set up a screen lock (PIN, pattern or fingerprint) on this device first."
        }
        prefs.edit().putBoolean(KEY, enabled).apply()
        _enabled.value = enabled
        if (!enabled) _locked.value = false
        return null
    }

    fun lock() { if (_enabled.value) _locked.value = true }
    fun unlock() { _locked.value = false }

    companion object {
        private const val KEY = "app_lock"
        /** Biometric or the device PIN/pattern/password; this combination works on every supported Android version. */
        const val AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
    }
}
