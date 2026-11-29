package app.shelfie.ui.item

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.shelfie.model.Category
import app.shelfie.model.Item
import app.shelfie.model.ListType
import app.shelfie.model.Season
import app.shelfie.ui.components.CategoryBadge
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import kotlinx.coroutines.launch

/** Cover shape per category: posters 2:3, music square, games landscape. */
private fun Category.coverRatio(): Float = when (this) {
    Category.ALBUMS, Category.PODCASTS -> 1f
    Category.GAMES -> 16f / 9f
    else -> 2f / 3f
}

/**
 * Hero header: the provider artwork blurred behind a large cover, which springs in with the expressive
 * motion scheme when the item opens.
 */
@Composable
fun HeroHeader(item: Item, providerName: String?) {
    val motion = MaterialTheme.motionScheme
    val scale = remember(item.id) { Animatable(0.86f) }
    val alpha = remember(item.id) { Animatable(0f) }
    LaunchedEffect(item.id) {
        launch { scale.animateTo(1f, motion.slowSpatialSpec()) }
        launch { alpha.animateTo(1f, motion.slowEffectsSpec()) }
    }
    val ratio = item.category.coverRatio()
    val coverWidth = if (ratio > 1f) 220.dp else if (ratio == 1f) 160.dp else 140.dp

    Box(Modifier.fillMaxWidth()) {
        if (!item.imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = item.imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().blur(28.dp).graphicsLayer { this.alpha = 0.45f * alpha.value },
            )
        }
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.surface)),
            ),
        )
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 16.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.width(coverWidth).aspectRatio(ratio).graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    this.alpha = alpha.value
                },
                contentAlignment = Alignment.Center,
            ) {
                if (item.imageUrl.isNullOrBlank()) {
                    CategoryBadge(ListType.Single(item.category), size = 96.dp)
                } else {
                    Card(elevation = CardDefaults.cardElevation(defaultElevation = 6.dp), shape = RoundedCornerShape(16.dp)) {
                        SubcomposeAsyncImage(
                            model = item.imageUrl,
                            contentDescription = "${item.title} artwork",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)),
                            loading = { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) },
                            error = { Box(Modifier.fillMaxSize(), Alignment.Center) { CategoryBadge(ListType.Single(item.category), size = 72.dp) } },
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(item.title, style = MaterialTheme.typography.headlineMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            val meta = listOfNotNull(item.subtitle, item.year?.toString()).joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(
                    meta,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            Text(
                listOfNotNull(item.category.label, providerName?.let { "via $it" }).joinToString(" · "),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** "Refresh details" and "Open on <provider>". */
@Composable
fun ProviderActions(
    item: Item,
    providerName: String?,
    canRefresh: Boolean,
    refreshing: Boolean,
    error: String?,
    onRefresh: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val link = item.link
    if (!canRefresh && link == null) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (link != null) {
                Button(onClick = { runCatching { uriHandler.openUri(link) } }) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                    Text(if (providerName != null && item.source != null) "Open on $providerName" else "Open link")
                }
            }
            if (canRefresh) {
                OutlinedButton(onClick = onRefresh, enabled = !refreshing) {
                    if (refreshing) LoadingIndicator(Modifier.size(ButtonDefaults.IconSize))
                    else Icon(Icons.Filled.Refresh, null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                    Text(if (refreshing) "Refreshing…" else "Refresh details")
                }
            }
        }
        if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

/** Provider description, collapsed to a few lines with an expressive expand. */
@Composable
fun DescriptionBlock(text: String) {
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    val long = text.length > 280
    Column(
        Modifier.fillMaxWidth().widthIn(max = 720.dp)
            .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
    ) {
        Text("About", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = if (expanded || !long) Int.MAX_VALUE else 5,
            overflow = TextOverflow.Ellipsis,
        )
        if (long) {
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Show less" else "Show more") }
        }
    }
}

@Composable
fun MetadataCard(rows: List<MetadataRow>) {
    if (rows.isEmpty()) return
    val uriHandler = LocalUriHandler.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp),
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            rows.forEachIndexed { index, row ->
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    Modifier.fillMaxWidth()
                        .then(if (row.isLink) Modifier.clickable { runCatching { uriHandler.openUri(row.value) } } else Modifier)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        row.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(128.dp),
                    )
                    Text(
                        if (row.isLink) row.value.removePrefix("https://").removePrefix("www.") else row.value,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (row.isLink) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** TV structure stored locally. Episode watch toggles arrive in M3; this lists what is there. */
@Composable
fun SeasonsSection(seasons: List<Season>) {
    if (seasons.isEmpty()) return
    Column(Modifier.fillMaxWidth().widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Seasons", style = MaterialTheme.typography.titleSmall)
        seasons.forEach { season -> SeasonCard(season) }
    }
}

@Composable
private fun SeasonCard(season: Season) {
    var expanded by rememberSaveable(season.number) { mutableStateOf(false) }
    val count = season.episodes.size.takeIf { it > 0 } ?: season.episodeCount
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = season.episodes.isNotEmpty()) { expanded = !expanded }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                val title = season.name?.takeIf { it.isNotBlank() && it != "Season ${season.number}" }
                Text(
                    if (season.number == 0) title ?: "Specials" else "Season ${season.number}" + (title?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(count?.let { if (it == 1) "1 episode" else "$it episodes" }, season.airDate?.take(4)).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (season.episodes.isNotEmpty()) {
                Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (expanded) "Collapse" else "Expand")
            }
        }
        AnimatedVisibility(visible = expanded, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column(Modifier.padding(bottom = 8.dp)) {
                season.episodes.forEach { ep ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "E${ep.number}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(44.dp),
                        )
                        Text(ep.title ?: "Episode ${ep.number}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        ep.airDate?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }
    }
}
