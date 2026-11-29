package app.shelfie.ui.tags

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelfie.model.Tag
import app.shelfie.ui.components.ConfirmDialog
import app.shelfie.ui.components.EmptyState
import app.shelfie.ui.components.ItemWithListRow
import app.shelfie.ui.components.TextInputDialog
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun TagsScreen(onOpenTag: (String) -> Unit) {
    val viewModel = koinViewModel<TagsViewModel>()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Tag?>(null) }
    var deleting by remember { mutableStateOf<Tag?>(null) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = { LargeFlexibleTopAppBar(title = { Text("Tags") }, scrollBehavior = scrollBehavior) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("New tag") },
            )
        },
    ) { padding ->
        val list = tags
        when {
            list == null -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { LoadingIndicator() }
            list.isEmpty() -> EmptyState("No tags yet", "Tags group items across all your lists.", padding = padding)
            else -> LazyColumn(
                contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 96.dp),
            ) {
                items(list, key = { it.id }) { tag ->
                    ListItem(
                        modifier = Modifier.clickable { onOpenTag(tag.id) },
                        leadingContent = { Icon(Icons.Filled.Tag, null) },
                        headlineContent = { Text(tag.name) },
                        supportingContent = { Text("${tag.itemCount} ${if (tag.itemCount == 1L) "item" else "items"}") },
                        trailingContent = {
                            androidx.compose.foundation.layout.Row {
                                IconButton(onClick = { renaming = tag }) { Icon(Icons.Filled.Edit, "Rename") }
                                IconButton(onClick = { deleting = tag }) { Icon(Icons.Filled.Delete, "Delete") }
                            }
                        },
                    )
                }
            }
        }
    }

    if (creating) {
        TextInputDialog("New tag", "Name", "Create", onDismiss = { creating = false }) {
            viewModel.createTag(it); creating = false
        }
    }
    renaming?.let { tag ->
        TextInputDialog("Rename tag", "Name", "Save", initial = tag.name, onDismiss = { renaming = null }) {
            viewModel.renameTag(tag.id, it); renaming = null
        }
    }
    deleting?.let { tag ->
        ConfirmDialog("Delete #${tag.name}?", "Items keep everything else; only the tag is removed.", "Delete", { deleting = null }) {
            viewModel.deleteTag(tag.id); deleting = null
        }
    }
}

/** Every item with this tag, across all lists. */
@Composable
fun TagItemsScreen(tagId: String, onBack: () -> Unit, onOpenItem: (String) -> Unit) {
    val viewModel = koinViewModel<TagItemsViewModel>(key = "tag-$tagId") { parametersOf(tagId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("#${state.tag?.name.orEmpty()}") },
                subtitle = { Text("${state.items.size} items across your lists") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { LoadingIndicator() }
            state.items.isEmpty() -> EmptyState("No items", "Nothing has this tag yet.", padding = padding)
            else -> LazyColumn(contentPadding = padding) {
                items(state.items, key = { it.item.id }) { entry ->
                    ItemWithListRow(entry) { onOpenItem(entry.item.id) }
                }
            }
        }
    }
}
