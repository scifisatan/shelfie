package app.shelfie.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AndroidAppearance(context: Context) : AppearanceSettings {
    private val prefs = context.getSharedPreferences("shelfie_settings", Context.MODE_PRIVATE)
    override val wallpaperColorsSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    private val _use = MutableStateFlow(wallpaperColorsSupported && prefs.getBoolean(KEY, false))
    override val useWallpaperColors: StateFlow<Boolean> = _use.asStateFlow()

    override fun setUseWallpaperColors(enabled: Boolean) {
        prefs.edit().putBoolean(KEY, enabled).apply()
        _use.value = enabled && wallpaperColorsSupported
    }

    private companion object { const val KEY = "wallpaper_colors" }
}
