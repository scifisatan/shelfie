package app.shelfie.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelfie.config.AppConfig
import app.shelfie.model.Category
import app.shelfie.model.ShelfList
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun ListsScreen(viewModel: ListsViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showCreate by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Lists") },
                subtitle = { Text(AppConfig.APP_NAME) },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreate = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New list") },
            )
        },
    ) { padding ->
        when (val s = state) {
            ListsUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                LoadingIndicator()
            }
            is ListsUiState.Error -> CenteredMessage(padding, "Something went wrong", s.message)
            is ListsUiState.Loaded ->
                if (s.lists.isEmpty()) {
                    CenteredMessage(padding, "No lists yet", "Create your first list to start tracking the things you love.")
                } else {
                    ListsGrid(s.lists, padding)
                }
        }
    }

    if (showCreate) {
        CreateListSheet(
            onDismiss = { showCreate = false },
            onCreate = { name, category ->
                viewModel.createList(name, category)
                showCreate = false
            },
        )
    }
}

@Composable
private fun ListsGrid(lists: List<ShelfList>, padding: PaddingValues) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 280.dp),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = padding.calculateTopPadding() + 8.dp,
            bottom = padding.calculateBottomPadding() + 96.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(lists, key = { it.id }) { list -> ListCard(list) }
    }
}

@Composable
private fun ListCard(list: ShelfList) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(list.category)
            Column(Modifier.padding(start = 16.dp).weight(1f)) {
                Text(
                    list.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${list.category.label} · ${list.itemCount} ${if (list.itemCount == 1L) "item" else "items"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Expressive shape per category, with the category initial (no emoji: web needs no extra fonts). */
@Composable
fun CategoryBadge(category: Category, modifier: Modifier = Modifier) {
    val shape = when (category) {
        Category.MOVIES -> MaterialShapes.Cookie9Sided
        Category.TV -> MaterialShapes.Square
        Category.ANIME -> MaterialShapes.Flower
        Category.BOOKS -> MaterialShapes.Slanted
        Category.GAMES -> MaterialShapes.Pill
        Category.BOARD_GAMES -> MaterialShapes.Diamond
        Category.MUSIC -> MaterialShapes.Sunny
        Category.PODCASTS -> MaterialShapes.Circle
        Category.CUSTOM -> MaterialShapes.Cookie4Sided
    }.toShape()
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            category.label.first().toString(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Composable
private fun CenteredMessage(padding: PaddingValues, title: String, body: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(padding).padding(32.dp),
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
