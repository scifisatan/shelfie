package app.shelfie.ui.logbook

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelfie.model.LogEntry
import app.shelfie.model.LogKind
import app.shelfie.ui.components.EmptyState
import app.shelfie.ui.components.ItemArtwork
import app.shelfie.ui.components.ratingText
import app.shelfie.ui.components.statusLabel
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Instant

@Composable
fun LogbookScreen(onOpenItem: (String) -> Unit) {
    val viewModel = koinViewModel<LogbookViewModel>()
    val days by viewModel.days.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Logbook") },
                subtitle = { Text("Everything you finished, started and rated") },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        val groups = days
        when {
            groups == null -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { LoadingIndicator() }
            groups.isEmpty() -> EmptyState("Nothing logged yet", "Status changes and ratings show up here.", padding = padding)
            else -> LazyColumn(contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 24.dp)) {
                groups.forEach { day ->
                    stickyHeader(key = "d:${day.date}") {
                        Text(
                            formatDate(day.date),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    items(day.entries, key = { it.id }) { entry ->
                        ListItem(
                            modifier = Modifier.clickable { onOpenItem(entry.itemId) },
                            leadingContent = { ItemArtwork(entry.itemImageUrl, entry.itemCategory, size = 40.dp) },
                            headlineContent = { Text(entry.itemTitle) },
                            supportingContent = { Text(describe(entry)) },
                            trailingContent = { Text(formatTime(entry.occurredAt), style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
            }
        }
    }
}

private fun describe(entry: LogEntry): String = when (entry.kind) {
    LogKind.STATUS -> entry.status?.let { "Marked as ${statusLabel(entry.itemCategory, it).lowercase()}" } ?: "Status changed"
    LogKind.RATING -> entry.rating?.let { "Rated ${ratingText(it)} / 5" } ?: "Rating cleared"
}

private fun formatDate(date: LocalDate): String {
    val dow = date.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }.take(3)
    val month = date.month.name.lowercase().replaceFirstChar { it.uppercase() }.take(3)
    return "$dow, $month ${date.day}, ${date.year}"
}

private fun formatTime(millis: Long): String {
    val t = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
}
