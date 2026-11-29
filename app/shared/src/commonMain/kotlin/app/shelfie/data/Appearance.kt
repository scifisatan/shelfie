package app.shelfie.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** "Use wallpaper colors" (Material You). Off by default so the brand colors show; Android 12+ only. */
interface AppearanceSettings {
    val wallpaperColorsSupported: Boolean
    val useWallpaperColors: StateFlow<Boolean>
    fun setUseWallpaperColors(enabled: Boolean)
}

object BrandOnlyAppearance : AppearanceSettings {
    override val wallpaperColorsSupported = false
    override val useWallpaperColors: StateFlow<Boolean> = MutableStateFlow(false)
    override fun setUseWallpaperColors(enabled: Boolean) {}
}
