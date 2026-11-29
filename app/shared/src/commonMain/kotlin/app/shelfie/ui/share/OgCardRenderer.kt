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
import androidx.compose.ui.graphics.drawscope.clipRect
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
 * on Shelfie", item count and a fan of up to four covers, in the brand colors. Drawn straight onto an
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
        val covers = loadCovers(ctx, coverUrls.take(MAX_COVERS))
        val bitmap = ImageBitmap(WIDTH, HEIGHT)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(WIDTH.toFloat(), HEIGHT.toFloat())) {
            drawRect(BACKGROUND)
            val n = covers.size
            // Two columns: text on the left, covers on the right. The cover column is clipped so a cover
            // can never reach the text, whatever the title length.
            val textLeft = PADDING
            val textWidth = if (n > 0) TEXT_COLUMN else WIDTH - 2 * PADDING.toInt()
            if (n > 0) {
                clipRect(left = COVER_COLUMN_LEFT, top = 0f, right = WIDTH.toFloat(), bottom = HEIGHT.toFloat()) {
                    val columnCenter = (COVER_COLUMN_LEFT + WIDTH) / 2f
                    // A soft brand circle behind the covers.
                    drawCircle(CONTAINER, radius = 290f, center = Offset(columnCenter + 20f, HEIGHT / 2f))
                    val coverSize = Size(200f, 300f)
                    covers.forEachIndexed { i, painter ->
                        val fromCenter = i - (n - 1) / 2f
                        val cx = columnCenter + fromCenter * 66f
                        val cy = HEIGHT / 2f + kotlin.math.abs(fromCenter) * 10f
                        rotate(degrees = fromCenter * 6f, pivot = Offset(cx, cy + 420f)) {
                            translate(cx - coverSize.width / 2, cy - coverSize.height / 2) {
                                drawRoundRect(SHADOW, topLeft = Offset(6f, 10f), size = coverSize, cornerRadius = CornerRadius(20f))
                                val clip = Path().apply {
                                    addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, coverSize.width, coverSize.height, CornerRadius(20f)))
                                }
                                clipPath(clip) {
                                    drawRect(PLACEHOLDER, size = coverSize)
                                    if (painter != null) with(painter) { draw(coverSize) }
                                }
                            }
                        }
                    }
                }
            }

            // The app's typography (Material 3, default family): wordmark, display title, title byline, body count.
            val brand = textMeasurer.measure(AppConfig.APP_NAME, TextStyle(color = PRIMARY, fontSize = 34.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Default, letterSpacing = 0.5.sp))
            drawText(brand, topLeft = Offset(textLeft, 56f))
            val top = 56f + brand.size.height + 32f
            val bottom = HEIGHT - 56f

            val bylineLayout = textMeasurer.measure(
                byline, TextStyle(color = ON_CONTAINER, fontSize = 34.sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.Default),
                overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = textWidth),
            )
            val countLayout = textMeasurer.measure(
                count, TextStyle(color = MUTED, fontSize = 28.sp, fontFamily = FontFamily.Default),
                maxLines = 1, constraints = Constraints(maxWidth = textWidth),
            )
            val below = 20 + bylineLayout.size.height + 8 + countLayout.size.height
            val titleRoom = (bottom - top - below).toInt()
            // Largest display size whose title fits in three lines and the room left; the smallest ellipsizes.
            val titleLayout = TITLE_SIZES.asSequence().map { size ->
                textMeasurer.measure(
                    title,
                    TextStyle(color = ON_CONTAINER, fontSize = size.sp, fontWeight = FontWeight.SemiBold, lineHeight = (size * 1.12f).sp, letterSpacing = (-0.5).sp, fontFamily = FontFamily.Default),
                    overflow = TextOverflow.Ellipsis, maxLines = 3, constraints = Constraints(maxWidth = textWidth),
                )
            }.firstOrNull { !it.hasVisualOverflow && it.size.height <= titleRoom }
                ?: textMeasurer.measure(
                    title,
                    TextStyle(color = ON_CONTAINER, fontSize = TITLE_SIZES.last().sp, fontWeight = FontWeight.SemiBold, lineHeight = (TITLE_SIZES.last() * 1.12f).sp, fontFamily = FontFamily.Default),
                    overflow = TextOverflow.Ellipsis, maxLines = 3, constraints = Constraints(maxWidth = textWidth, maxHeight = titleRoom.coerceAtLeast(1)),
                )
            // Title block centered in the space under the wordmark.
            val block = titleLayout.size.height + below
            var y = (top + (bottom - top - block) / 2f).coerceAtLeast(top)
            drawText(titleLayout, topLeft = Offset(textLeft, y))
            y += titleLayout.size.height + 20
            drawText(bylineLayout, topLeft = Offset(textLeft, y))
            y += bylineLayout.size.height + 8
            drawText(countLayout, topLeft = Offset(textLeft, y))
        }
        return bitmap.encodeJpeg(85)
    }

    private suspend fun loadCovers(ctx: PlatformContext, urls: List<String>): List<Painter?> = coroutineScope {
        val loader = SingletonImageLoader.get(ctx)
        urls.map { url ->
            async {
                runCatching {
                    val request = ImageRequest.Builder(ctx).data(url).size(300, 450).softwareBitmaps().build()
                    (loader.execute(request) as? SuccessResult)?.image?.asPainter(ctx)
                }.getOrNull()
            }
        }.awaitAll()
    }

    companion object {
        const val WIDTH = 1200
        const val HEIGHT = 630
        /** Bump when the card's look changes, so published lists re-render and re-upload. */
        const val VERSION = 2
        private const val MAX_COVERS = 4
        private const val PADDING = 64f
        private const val TEXT_COLUMN = 560
        private const val COVER_COLUMN_LEFT = 648f
        private val TITLE_SIZES = listOf(72, 64, 56, 50, 44)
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
