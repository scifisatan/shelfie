package app.shelfie.ui.timeline

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.carousel.HorizontalUncontainedCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelfie.model.Category
import app.shelfie.model.Item
import app.shelfie.model.ListType
import app.shelfie.model.TimelineEntry
import app.shelfie.model.TimelineView
import app.shelfie.model.YearSummary
import app.shelfie.model.count
import app.shelfie.ui.components.CategoryBadge
import app.shelfie.ui.components.EmptyState
import app.shelfie.ui.components.ItemArtwork
import app.shelfie.ui.components.RatingBar
import app.shelfie.ui.components.formatDay
import app.shelfie.ui.components.monthName
import app.shelfie.ui.components.averageText
import app.shelfie.ui.components.today
import coil3.compose.SubcomposeAsyncImage
import org.koin.compose.viewmodel.koinViewModel

/** What you finished, month by month, with what you're in the middle of on top. */
@Composable
fun TimelineScreen(onOpenItem: (String) -> Unit) {
    val viewModel = koinViewModel<TimelineViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val view = state.view
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Timeline") },
                subtitle = { Text("What you finished, and what you're in the middle of") },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        when {
            state.loading || view == null -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { LoadingIndicator() }
            view.categories.isEmpty() -> EmptyState(
                "Your timeline is empty",
                "Start or finish something and it shows up here.",
                padding = padding,
            )
            else -> LazyColumn(
                contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 32.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "filters") { CategoryFilters(view.categories, state.category, viewModel::setCategory) }
                if (view.current.isNotEmpty()) {
                    item(key = "current-h") { SectionTitle("Currently") }
                    item(key = "current") { CurrentCarousel(view.current, onOpenItem) }
                }
                if (view.year != null) {
                    item(key = "year") { YearHeader(view, viewModel::setYear) }
                    view.summary?.let { summary -> item(key = "summary-${summary.year}") { SummaryCard(summary, Modifier.animateItem()) } }
                    view.sections.forEach { section ->
                        stickyHeader(key = "m:${section.month}") {
                            Text(
                                monthName(section.month.month),
                                style = MaterialTheme.typography.titleMediumEmphasized,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                                    .padding(horizontal = 24.dp, vertical = 10.dp),
                            )
                        }
                        val last = section.entries.lastIndex
                        items(section.entries.withIndex().toList(), key = { "e:${it.value.item.id}" }) { (index, entry) ->
                            TimelineRow(entry, isLast = index == last, onClick = { onOpenItem(entry.item.id) }, modifier = Modifier.animateItem())
                        }
                    }
                } else {
                    item(key = "nothing-done") {
                        Text(
                            "Nothing finished yet" + (state.category?.let { " in ${it.label.lowercase()}" } ?: "") + ".",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryFilters(categories: List<Category>, selected: Category?, onSelect: (Category?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text("All") })
        categories.forEach { c ->
            FilterChip(
                selected = selected == c,
                onClick = { onSelect(if (selected == c) null else c) },
                label = { Text(c.label) },
                leadingIcon = if (selected == c) ({ Icon(Icons.Filled.Check, null) }) else null,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp),
    )
}

/** In-progress items as a carousel of covers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CurrentCarousel(items: List<Item>, onOpenItem: (String) -> Unit) {
    HorizontalUncontainedCarousel(
        state = rememberCarouselState { items.size },
        itemWidth = 150.dp,
        itemSpacing = 12.dp,
        contentPadding = PaddingValues(horizontal = 24.dp),
        modifier = Modifier.fillMaxWidth().height(220.dp),
    ) { index ->
        val item = items[index]
        Box(
            Modifier.fillMaxSize().maskClip(MaterialTheme.shapes.extraLarge)
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .clickable { onOpenItem(item.id) },
        ) {
            if (!item.imageUrl.isNullOrBlank()) {
                SubcomposeAsyncImage(
                    model = item.imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                CategoryBadge(ListType.Single(item.category), Modifier.align(Alignment.Center), size = 64.dp)
            }
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                    .padding(12.dp),
            ) {
                Text(
                    item.category.statusLabel(item.status),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.85f),
                )
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun YearHeader(view: TimelineView, onYear: (Int) -> Unit) {
    val year = view.year ?: return
    val index = view.years.indexOf(year)
    val older = view.years.getOrNull(index + 1)
    val newer = view.years.getOrNull(index - 1)
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { older?.let(onYear) }, enabled = older != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous year")
        }
        AnimatedContent(
            targetState = year,
            transitionSpec = {
                val forward = targetState > initialState
                (slideInHorizontally { if (forward) it else -it } + fadeIn()) togetherWith
                    (slideOutHorizontally { if (forward) -it else it } + fadeOut())
            },
            modifier = Modifier.weight(1f),
            label = "year",
        ) { y ->
            Text(
                y.toString(),
                style = MaterialTheme.typography.displaySmallEmphasized,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            )
        }
        IconButton(onClick = { newer?.let(onYear) }, enabled = newer != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next year")
        }
    }
}

/** "32 movies · 12 books · 5 games" and the average rating, around an expressive total badge. */
@Composable
private fun SummaryCard(summary: YearSummary, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth().widthIn(max = 840.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(84.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    summary.total.toString(),
                    style = MaterialTheme.typography.headlineMediumEmphasized,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
            Column(Modifier.padding(start = 20.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Finished in ${summary.year}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    summary.byCategory.joinToString(" · ") { (category, n) -> category.count(n) },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                summary.averageRating?.let { avg ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Star, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
                        Text(
                            "${averageText(avg)} average rating",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/** One finished item: a dot on the rail and a card with cover, verb, date and rating. */
@Composable
private fun TimelineRow(entry: TimelineEntry, isLast: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val item = entry.item
    Row(modifier.fillMaxWidth().widthIn(max = 840.dp).height(IntrinsicSize.Min).padding(start = 24.dp, end = 16.dp)) {
        Box(Modifier.width(24.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            Box(
                Modifier.width(2.dp).fillMaxHeight(if (isLast) 0.5f else 1f)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
            Box(
                Modifier.padding(top = 36.dp).size(12.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
            )
        }
        Card(
            onClick = onClick,
            modifier = Modifier.weight(1f).padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ItemArtwork(item.imageUrl, item.category, size = 56.dp)
                Column(Modifier.padding(start = 14.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CategoryBadge(ListType.Single(item.category), size = 20.dp)
                        Text(
                            "${item.category.completedLabel} · ${formatDay(entry.date, today())}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    if (item.rating != null) RatingBar(item.rating, starSize = 16.dp)
                }
            }
        }
    }
    if (isLast) Spacer(Modifier.height(8.dp))
}
