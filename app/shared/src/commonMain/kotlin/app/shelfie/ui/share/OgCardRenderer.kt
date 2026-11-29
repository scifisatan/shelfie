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
import androidx.compose.ui.unit.em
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
/** The card's brand faces: [display] Unbounded, [body] Figtree. */
class CardFonts(val display: FontFamily, val body: FontFamily)

class OgCardRenderer {
    private var context: PlatformContext? = null
    private var measurer: TextMeasurer? = null
    private var fonts: CardFonts? = null

    /** Ready once attached with the brand fonts loaded, so a card never goes out in a fallback font. */
    val ready: Boolean get() = context != null && fonts != null

    fun attach(context: PlatformContext, fontFamilyResolver: androidx.compose.ui.text.font.FontFamily.Resolver, fonts: CardFonts) {
        this.context = context
        this.fonts = fonts
        // Density 1: sizes below are pixels of the 1200×630 image.
        measurer = TextMeasurer(fontFamilyResolver, Density(1f), LayoutDirection.Ltr)
    }

    /** JPEG bytes, or null before [attach]. */
    suspend fun renderJpeg(title: String, byline: String, count: String, coverUrls: List<String>): ByteArray? {
        val ctx = context ?: return null
        val textMeasurer = measurer ?: return null
        val type = fonts ?: return null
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
                    drawCircle(LILAC, radius = 46f, center = Offset(columnCenter + 230f, 120f))
                    drawCircle(PINK, radius = 30f, center = Offset(columnCenter - 210f, HEIGHT - 110f))
                    drawCircle(MINT, radius = 22f, center = Offset(columnCenter + 250f, HEIGHT - 150f))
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

            // Brand type: Unbounded ExtraBold for the wordmark and title, Figtree for the byline and count.
            val brand = textMeasurer.measure(AppConfig.APP_NAME, TextStyle(color = PRIMARY, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, fontFamily = type.display, letterSpacing = (-0.02).em))
            drawText(brand, topLeft = Offset(textLeft, 56f))
            val top = 56f + brand.size.height + 32f
            val bottom = HEIGHT - 56f

            val bylineLayout = textMeasurer.measure(
                byline, TextStyle(color = ON_SURFACE, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, fontFamily = type.body),
                overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = textWidth),
            )
            val countLayout = textMeasurer.measure(
                count, TextStyle(color = MUTED, fontSize = 30.sp, fontWeight = FontWeight.Normal, fontFamily = type.body),
                maxLines = 1, constraints = Constraints(maxWidth = textWidth),
            )
            val below = 20 + bylineLayout.size.height + 8 + countLayout.size.height
            val titleRoom = (bottom - top - below).toInt()
            // Largest display size whose title fits in three lines and the room left; the smallest ellipsizes.
            val titleLayout = TITLE_SIZES.asSequence().map { size ->
                textMeasurer.measure(
                    title,
                    TextStyle(color = ON_SURFACE, fontSize = size.sp, fontWeight = FontWeight.ExtraBold, lineHeight = (size * 1.18f).sp, letterSpacing = (-0.02).em, fontFamily = type.display),
                    overflow = TextOverflow.Ellipsis, maxLines = 3, constraints = Constraints(maxWidth = textWidth),
                )
            }.firstOrNull { !it.hasVisualOverflow && it.size.height <= titleRoom }
                ?: textMeasurer.measure(
                    title,
                    TextStyle(color = ON_SURFACE, fontSize = TITLE_SIZES.last().sp, fontWeight = FontWeight.ExtraBold, lineHeight = (TITLE_SIZES.last() * 1.18f).sp, letterSpacing = (-0.02).em, fontFamily = type.display),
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
        const val VERSION = 3
        private const val MAX_COVERS = 4
        private const val PADDING = 64f
        private const val TEXT_COLUMN = 560
        private const val COVER_COLUMN_LEFT = 648f
        // Unbounded is wide, so it starts smaller than a typical display face.
        private val TITLE_SIZES = listOf(64, 58, 52, 46, 40, 36)
        // Brand palette (brand kit: primary, primaryContainer, surface, onSurface, pastel accents).
        private val BACKGROUND = Color(0xFFFDF7FF)
        private val CONTAINER = Color(0xFFE8DEFF)
        private val ON_SURFACE = Color(0xFF1C1B20)
        private val PRIMARY = Color(0xFF6649BD)
        private val MUTED = Color(0xFF48454E)
        private val PLACEHOLDER = Color(0xFFEFE9F7)
        private val LILAC = Color(0xFFC9B8FF)
        private val PINK = Color(0xFFFFB3D1)
        private val MINT = Color(0xFF9EEBCB)
        private val SHADOW = Color(0x33000000)
    }
}
