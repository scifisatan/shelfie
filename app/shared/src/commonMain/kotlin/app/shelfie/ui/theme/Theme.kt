package app.shelfie.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

/** Platform dynamic color (Material You on Android 12+); `null` where unsupported. */
@Composable
expect fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme?

/** Category accents; fixed brand colors, even with wallpaper colors on. */
val LocalCategoryColors = staticCompositionLocalOf { LightCategoryColors }

val ShelfieShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun ShelfieTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    /** Wallpaper colors (Android 12+): the Settings toggle, off by default so the brand shows. */
    dynamicColor: Boolean = org.koin.compose.koinInject<app.shelfie.data.AppearanceSettings>().useWallpaperColors.collectAsState().value,
    content: @Composable () -> Unit,
) {
    val colorScheme = (if (dynamicColor) platformDynamicColorScheme(darkTheme) else null)
        ?: if (darkTheme) DarkBrandColors else LightBrandColors

    CompositionLocalProvider(LocalCategoryColors provides if (darkTheme) DarkCategoryColors else LightCategoryColors) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            typography = shelfieTypography(),
            shapes = ShelfieShapes,
            motionScheme = MotionScheme.expressive(),
            content = content,
        )
    }
}
