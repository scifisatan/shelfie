package app.shelfie.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Brand schemes: Material 3 "Vibrant", seeded from Lilac #C9B8FF. Used unless the person turns on
// wallpaper colors (Android 12+).

val LightBrandColors = lightColorScheme(
    primary = Color(0xFF6649BD),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE8DEFF),
    onPrimaryContainer = Color(0xFF4E2EA4),
    secondary = Color(0xFF006C50),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFF9CF4D0),
    onSecondaryContainer = Color(0xFF00513C),
    tertiary = Color(0xFF964169),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFD8E5),
    onTertiaryContainer = Color(0xFF792951),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),
    background = Color(0xFFFDF7FF),
    onBackground = Color(0xFF1C1B20),
    surface = Color(0xFFFDF7FF),
    onSurface = Color(0xFF1C1B20),
    surfaceVariant = Color(0xFFE6E0EF),
    onSurfaceVariant = Color(0xFF484551),
    outline = Color(0xFF797582),
    outlineVariant = Color(0xFFCAC4D2),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFF312F35),
    inverseOnSurface = Color(0xFFF4EFF7),
    inversePrimary = Color(0xFFCDBDFF),
    surfaceDim = Color(0xFFDDD8E0),
    surfaceBright = Color(0xFFFDF7FF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F2FA),
    surfaceContainer = Color(0xFFF2ECF4),
    surfaceContainerHigh = Color(0xFFECE6EE),
    surfaceContainerHighest = Color(0xFFE6E1E9),
)

val DarkBrandColors = darkColorScheme(
    primary = Color(0xFFCDBDFF),
    onPrimary = Color(0xFF370C8D),
    primaryContainer = Color(0xFF4E2EA4),
    onPrimaryContainer = Color(0xFFE8DEFF),
    secondary = Color(0xFF80D7B5),
    onSecondary = Color(0xFF003828),
    secondaryContainer = Color(0xFF00513C),
    onSecondaryContainer = Color(0xFF9CF4D0),
    tertiary = Color(0xFFFFB0CF),
    onTertiary = Color(0xFF5C113A),
    tertiaryContainer = Color(0xFF792951),
    onTertiaryContainer = Color(0xFFFFD8E5),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF141318),
    onBackground = Color(0xFFE6E1E9),
    surface = Color(0xFF141318),
    onSurface = Color(0xFFE6E1E9),
    surfaceVariant = Color(0xFF484551),
    onSurfaceVariant = Color(0xFFCAC4D2),
    outline = Color(0xFF938E9C),
    outlineVariant = Color(0xFF484551),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFFE6E1E9),
    inverseOnSurface = Color(0xFF312F35),
    inversePrimary = Color(0xFF6649BD),
    surfaceDim = Color(0xFF141318),
    surfaceBright = Color(0xFF3A383E),
    surfaceContainerLowest = Color(0xFF0F0D13),
    surfaceContainerLow = Color(0xFF1C1B20),
    surfaceContainer = Color(0xFF201F24),
    surfaceContainerHigh = Color(0xFF2B292F),
    surfaceContainerHighest = Color(0xFF36343A),
)

/** Brand art colors (icon, illustrations, the preview card). */
object BrandColors {
    val Lilac = Color(0xFFC9B8FF)
    val Pink = Color(0xFFFFB3D1)
    val Mint = Color(0xFF9EEBCB)
    val Butter = Color(0xFFFFE38A)
    val Sky = Color(0xFFA8D8FF)
    val Ink = Color(0xFF1F1048)
}

/** One category accent: [color] for icons and text, [container] behind them, [onContainer] on the container. */
@Immutable
data class CategoryAccent(val color: Color, val container: Color, val onContainer: Color)

@Immutable
data class CategoryColors(
    val movies: CategoryAccent,
    val shows: CategoryAccent,
    val books: CategoryAccent,
    val music: CategoryAccent,
    val games: CategoryAccent,
    val places: CategoryAccent,
    val other: CategoryAccent,
)

// Fixed brand accents (they stay the same with wallpaper colors on).
val LightCategoryColors = CategoryColors(
    movies = CategoryAccent(Color(0xFF9A4059), Color(0xFFFFD9DF), Color(0xFF7C2942)),
    shows = CategoryAccent(Color(0xFF6251A6), Color(0xFFE6DEFF), Color(0xFF4A398C)),
    books = CategoryAccent(Color(0xFF795900), Color(0xFFFFDEA0), Color(0xFF5C4300)),
    music = CategoryAccent(Color(0xFF006C4A), Color(0xFF8BF8C4), Color(0xFF005237)),
    games = CategoryAccent(Color(0xFF006496), Color(0xFFCCE5FF), Color(0xFF004B72)),
    places = CategoryAccent(Color(0xFF984717), Color(0xFFFFDBCB), Color(0xFF793000)),
    other = CategoryAccent(Color(0xFF6649BD), Color(0xFFE8DEFF), Color(0xFF4E2EA4)),
)

val DarkCategoryColors = CategoryColors(
    movies = CategoryAccent(Color(0xFFFFB1C2), Color(0xFF7C2942), Color(0xFFFFD9DF)),
    shows = CategoryAccent(Color(0xFFCBBEFF), Color(0xFF4A398C), Color(0xFFE6DEFF)),
    books = CategoryAccent(Color(0xFFF3BF48), Color(0xFF5C4300), Color(0xFFFFDEA0)),
    music = CategoryAccent(Color(0xFF6EDBA9), Color(0xFF005237), Color(0xFF8BF8C4)),
    games = CategoryAccent(Color(0xFF91CDFF), Color(0xFF004B72), Color(0xFFCCE5FF)),
    places = CategoryAccent(Color(0xFFFFB692), Color(0xFF793000), Color(0xFFFFDBCB)),
    other = CategoryAccent(Color(0xFFCDBDFF), Color(0xFF4E2EA4), Color(0xFFE8DEFF)),
)
