package app.shelfie.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.shelfie.model.Category
import app.shelfie.model.ItemStatus
import app.shelfie.model.ListType
import coil3.compose.SubcomposeAsyncImage

/** Expressive shape per category, with the category initial (no emoji: web needs no extra fonts). */
@Composable
fun CategoryBadge(type: ListType, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val polygon = when (type) {
        ListType.Mixed -> MaterialShapes.Clover4Leaf
        is ListType.Single -> when (type.category) {
            Category.MOVIES -> MaterialShapes.Cookie9Sided
            Category.TV -> MaterialShapes.Square
            Category.BOOKS -> MaterialShapes.Slanted
            Category.GAMES -> MaterialShapes.Pill
            Category.BOARD_GAMES -> MaterialShapes.Diamond
            Category.ANIME -> MaterialShapes.Flower
            Category.MANGA -> MaterialShapes.Gem
            Category.PODCASTS -> MaterialShapes.Circle
            Category.ALBUMS -> MaterialShapes.Sunny
            Category.WINES -> MaterialShapes.Arch
            Category.BEERS -> MaterialShapes.Bun
            Category.LINKS -> MaterialShapes.Ghostish
            Category.PLACES -> MaterialShapes.Pentagon
        }
    }
    val accent = categoryAccent((type as? ListType.Single)?.category)
    Box(
        modifier = modifier
            .size(size)
            .clip(polygon.toShape())
            .background(accent.container),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            type.label.first().toString(),
            style = if (size >= 48.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = accent.onContainer,
        )
    }
}

/** Provider/user image URL if present (loaded remotely, never stored), else the category badge. */
@Composable
fun ItemArtwork(imageUrl: String?, category: Category, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    if (imageUrl.isNullOrBlank()) {
        CategoryBadge(ListType.Single(category), modifier, size)
    } else {
        SubcomposeAsyncImage(
            model = imageUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.size(width = size, height = size * 1.4f).clip(RoundedCornerShape(8.dp)),
            error = { CategoryBadge(ListType.Single(category), size = size) },
            loading = { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) },
        )
    }
}

/** [category]'s label for [status]; mixed lists (null category) use the generic labels. */
fun statusLabel(category: Category?, status: ItemStatus): String =
    category?.statusLabel(status) ?: status.genericLabel

/** Statuses to offer for [category]; mixed lists offer every status. */
fun statusesFor(category: Category?): List<ItemStatus> = category?.statuses ?: ItemStatus.entries

fun ratingText(rating: Double): String =
    if (rating % 1.0 == 0.0) rating.toInt().toString() else rating.toString()

/** Averages always show one decimal: 5 -> "5.0", 4.25 -> "4.3" (half up). */
fun averageText(average: Double): String {
    val tenths = kotlin.math.floor(average * 10 + 0.5).toLong()
    return "${tenths / 10}.${tenths % 10}"
}

/**
 * Five stars in 0.5 steps. Tapping the left half of a star gives n - 0.5, the right half n.
 * Tapping the current value clears it.
 */
@Composable
fun RatingBar(
    rating: Double?,
    modifier: Modifier = Modifier,
    starSize: Dp = 20.dp,
    onRate: ((Double?) -> Unit)? = null,
) {
    val value = rating ?: 0.0
    val filled = MaterialTheme.colorScheme.tertiary
    val empty = MaterialTheme.colorScheme.outlineVariant
    Row(
        modifier.semantics { contentDescription = if (rating == null) "Not rated" else "Rated ${ratingText(rating)} of 5" },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (i in 1..5) {
            val fraction = (value - (i - 1)).coerceIn(0.0, 1.0).toFloat()
            Box(Modifier.size(starSize)) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = null,
                    tint = empty,
                    modifier = Modifier.size(starSize),
                )
                if (fraction > 0f) {
                    Icon(
                        Icons.Filled.Star,
                        contentDescription = null,
                        tint = filled,
                        modifier = Modifier.size(starSize).drawWithContent {
                            clipRect(right = size.width * fraction) { this@drawWithContent.drawContent() }
                        },
                    )
                }
                if (onRate != null) {
                    Row(Modifier.matchParentSize()) {
                        for (half in listOf(i - 0.5, i.toDouble())) {
                            Box(
                                Modifier.weight(1f).fillMaxSize().clickable {
                                    onRate(if (rating == half) null else half)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues()) {
    Column(
        modifier = modifier.fillMaxSize().padding(padding).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
fun TextInputDialog(
    title: String,
    label: String,
    confirmLabel: String,
    initial: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirmLabel, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Small tonal pill used for status / metadata. */
@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    content: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    border: Color? = null,
) {
    val shape = RoundedCornerShape(50)
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = content,
        modifier = modifier
            .clip(shape)
            .background(container)
            .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** Status chip with the category's label. Dropped is outlined, not filled: distinct but quiet. */
@Composable
fun StatusPill(category: Category?, status: ItemStatus, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    if (status == ItemStatus.DROPPED) {
        Pill(statusLabel(category, status), modifier, Color.Transparent, scheme.error.copy(alpha = 0.85f), border = scheme.error.copy(alpha = 0.45f))
        return
    }
    val (container, content) = when (status) {
        ItemStatus.COMPLETED -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        ItemStatus.IN_PROGRESS -> scheme.secondaryContainer to scheme.onSecondaryContainer
        else -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
    Pill(statusLabel(category, status), modifier, container, content)
}

/** The brand accent for [category]; mixed lists (null) and the rest use the primary accent. */
@Composable
fun categoryAccent(category: Category?): app.shelfie.ui.theme.CategoryAccent {
    val colors = app.shelfie.ui.theme.LocalCategoryColors.current
    return when (category) {
        Category.MOVIES -> colors.movies
        Category.TV, Category.ANIME -> colors.shows
        Category.BOOKS, Category.MANGA -> colors.books
        Category.ALBUMS, Category.PODCASTS -> colors.music
        Category.GAMES, Category.BOARD_GAMES -> colors.games
        Category.PLACES -> colors.places
        Category.WINES, Category.BEERS, Category.LINKS, null -> colors.other
    }
}
