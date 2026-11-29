package app.shelfie.ui.share

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import app.shelfie.config.AppConfig
import app.shelfie.ui.platform.encodeJpeg
import app.shelfie.ui.platform.softwareBitmaps
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.asPainter
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Draws the 1200×630 preview card for a public list (the og:image chat apps show): list title, "by <name>
 * on Shelfie", item count and a fan of up to five covers, in the brand colors. Drawn straight onto an
 * offscreen canvas, so it works without a window and on every platform; the Worker only stores the result.
 * [attach] is called once from the UI with the platform context and fonts.
 */
class OgCardRenderer {
    private var context: PlatformContext? = null
    private var measurer: TextMeasurer? = null

    val ready: Boolean get() = context != null

    fun attach(context: PlatformContext, fontFamilyResolver: androidx.compose.ui.text.font.FontFamily.Resolver) {
        this.context = context
        // Density 1: sizes below are pixels of the 1200×630 image.
        measurer = TextMeasurer(fontFamilyResolver, Density(1f), LayoutDirection.Ltr)
    }

    /** JPEG bytes, or null before [attach]. */
    suspend fun renderJpeg(title: String, byline: String, count: String, coverUrls: List<String>): ByteArray? {
        val ctx = context ?: return null
        val textMeasurer = measurer ?: return null
        val covers = loadCovers(ctx, coverUrls.take(5))
        val bitmap = ImageBitmap(WIDTH, HEIGHT)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(WIDTH.toFloat(), HEIGHT.toFloat())) {
            drawRect(BACKGROUND)
            // A soft brand circle behind the covers.
            drawCircle(CONTAINER, radius = 420f, center = Offset(WIDTH - 230f, HEIGHT / 2f))

            // Covers fanned out on the right, back to front.
            val coverSize = Size(230f, 345f)
            val n = covers.size
            covers.forEachIndexed { i, painter ->
                val fromCenter = i - (n - 1) / 2f
                val cx = WIDTH - 290f + fromCenter * 92f
                val cy = HEIGHT / 2f + kotlin.math.abs(fromCenter) * 14f
                rotate(degrees = fromCenter * 7f, pivot = Offset(cx, cy + 400f)) {
                    translate(cx - coverSize.width / 2, cy - coverSize.height / 2) {
                        drawRoundRect(SHADOW, topLeft = Offset(6f, 10f), size = coverSize, cornerRadius = CornerRadius(22f))
                        val clip = Path().apply {
                            addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, coverSize.width, coverSize.height, CornerRadius(22f)))
                        }
                        clipPath(clip) {
                            drawRect(PLACEHOLDER, size = coverSize)
                            if (painter != null) with(painter) { draw(coverSize) }
                        }
                    }
                }
            }

            val left = 72f
            val textWidth = if (n > 0) 600 else WIDTH - 144
            val brand = textMeasurer.measure(AppConfig.APP_NAME, TextStyle(color = PRIMARY, fontSize = 34.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.SansSerif))
            drawText(brand, topLeft = Offset(left, 64f))

            val titleLayout = textMeasurer.measure(
                title,
                TextStyle(color = ON_CONTAINER, fontSize = 76.sp, fontWeight = FontWeight.Bold, lineHeight = 84.sp, fontFamily = FontFamily.SansSerif),
                overflow = TextOverflow.Ellipsis, maxLines = 2, constraints = Constraints(maxWidth = textWidth),
            )
            val bylineLayout = textMeasurer.measure(
                byline, TextStyle(color = ON_CONTAINER, fontSize = 38.sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.SansSerif),
                overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = textWidth),
            )
            val countLayout = textMeasurer.measure(
                count, TextStyle(color = MUTED, fontSize = 32.sp, fontFamily = FontFamily.SansSerif),
                maxLines = 1, constraints = Constraints(maxWidth = textWidth),
            )
            // Title block centered vertically between the wordmark and the bottom edge.
            val block = titleLayout.size.height + 24 + bylineLayout.size.height + 12 + countLayout.size.height
            var y = (140f + (HEIGHT - 140f - 56f - block) / 2f).coerceAtLeast(140f)
            drawText(titleLayout, topLeft = Offset(left, y))
            y += titleLayout.size.height + 24
            drawText(bylineLayout, topLeft = Offset(left, y))
            y += bylineLayout.size.height + 12
            drawText(countLayout, topLeft = Offset(left, y))
        }
        return bitmap.encodeJpeg(85)
    }

    private suspend fun loadCovers(ctx: PlatformContext, urls: List<String>): List<Painter?> = coroutineScope {
        val loader = SingletonImageLoader.get(ctx)
        urls.map { url ->
            async {
                runCatching {
                    val request = ImageRequest.Builder(ctx).data(url).size(460, 690).softwareBitmaps().build()
                    (loader.execute(request) as? SuccessResult)?.image?.asPainter(ctx)
                }.getOrNull()
            }
        }.awaitAll()
    }

    companion object {
        const val WIDTH = 1200
        const val HEIGHT = 630
        // Brand palette (same seed as the app theme and the public page).
        private val BACKGROUND = Color(0xFFFFDBD1)
        private val CONTAINER = Color(0xFFFFC7B7)
        private val ON_CONTAINER = Color(0xFF3A0B01)
        private val PRIMARY = Color(0xFF8F4C38)
        private val MUTED = Color(0xFF6F4A40)
        private val PLACEHOLDER = Color(0xFFEFE0DB)
        private val SHADOW = Color(0x33000000)
    }
}
