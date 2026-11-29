package app.shelfie.ui.search

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelfie.ui.components.EmptyState
import app.shelfie.ui.components.ItemWithListRow
import org.koin.compose.viewmodel.koinViewModel

/** Searches your own items (titles, creators, notes). Provider search arrives in a later milestone. */
@Composable
fun SearchScreen(onOpenItem: (String) -> Unit) {
    val viewModel = koinViewModel<SearchViewModel>()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    Scaffold(topBar = { TopAppBar(title = { Text("Search") }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = query,
                onValueChange = viewModel::setQuery,
                placeholder = { Text("Titles, creators, notes...") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { viewModel.setQuery("") }) { Icon(Icons.Filled.Close, "Clear") }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            when {
                query.isBlank() -> EmptyState("Search your shelves", "Find anything you've added, including words in your notes.")
                results.isEmpty() -> EmptyState("No results", "Nothing matches \"$query\".")
                else -> LazyColumn {
                    items(results, key = { it.item.id }) { entry -> ItemWithListRow(entry) { onOpenItem(entry.item.id) } }
                }
            }
        }
    }
}
