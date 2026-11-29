package app.shelfie.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import app.shelfie.resources.Res
import app.shelfie.resources.figtree_extrabold
import app.shelfie.resources.figtree_regular
import app.shelfie.resources.figtree_semibold
import app.shelfie.resources.unbounded_extrabold
import org.jetbrains.compose.resources.Font

/** Unbounded (display, headlines). Only ExtraBold is bundled; Bold requests resolve to it. */
@Composable
fun unboundedFamily(): FontFamily = FontFamily(
    Font(Res.font.unbounded_extrabold, FontWeight.ExtraBold),
)

/** Figtree (titles, body, labels). */
@Composable
fun figtreeFamily(): FontFamily = FontFamily(
    Font(Res.font.figtree_regular, FontWeight.Normal),
    Font(Res.font.figtree_semibold, FontWeight.SemiBold),
    Font(Res.font.figtree_extrabold, FontWeight.ExtraBold),
)

/**
 * Brand type on the Material 3 scale: Unbounded ExtraBold for display, Bold for headlines (tight
 * tracking); Figtree for titles (ExtraBold large, SemiBold medium/small), body (Regular) and labels (SemiBold).
 */
@Composable
fun shelfieTypography(): Typography {
    val display = unboundedFamily()
    val text = figtreeFamily()
    return remember(display, text) {
        val base = Typography()
        fun TextStyle.unbounded(weight: FontWeight) = copy(fontFamily = display, fontWeight = weight, letterSpacing = (-0.02).em)
        fun TextStyle.figtree(weight: FontWeight) = copy(fontFamily = text, fontWeight = weight)
        Typography(
            displayLarge = base.displayLarge.unbounded(FontWeight.ExtraBold),
            displayMedium = base.displayMedium.unbounded(FontWeight.ExtraBold),
            displaySmall = base.displaySmall.unbounded(FontWeight.ExtraBold),
            headlineLarge = base.headlineLarge.unbounded(FontWeight.Bold),
            headlineMedium = base.headlineMedium.unbounded(FontWeight.Bold),
            headlineSmall = base.headlineSmall.unbounded(FontWeight.Bold),
            titleLarge = base.titleLarge.figtree(FontWeight.ExtraBold),
            titleMedium = base.titleMedium.figtree(FontWeight.SemiBold),
            titleSmall = base.titleSmall.figtree(FontWeight.SemiBold),
            bodyLarge = base.bodyLarge.figtree(FontWeight.Normal),
            bodyMedium = base.bodyMedium.figtree(FontWeight.Normal),
            bodySmall = base.bodySmall.figtree(FontWeight.Normal),
            labelLarge = base.labelLarge.figtree(FontWeight.SemiBold),
            labelMedium = base.labelMedium.figtree(FontWeight.SemiBold),
            labelSmall = base.labelSmall.figtree(FontWeight.SemiBold),
        )
    }
}
