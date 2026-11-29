package app.shelfie.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelfie.config.AppConfig
import app.shelfie.model.Folder
import app.shelfie.model.ShelfList
import app.shelfie.ui.components.CategoryBadge
import app.shelfie.ui.components.ConfirmDialog
import app.shelfie.ui.components.EmptyState
import app.shelfie.ui.components.TextInputDialog
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private sealed interface HomeDialog {
    data object NewFolder : HomeDialog
    data object NewList : HomeDialog
    data class RenameFolder(val folder: Folder) : HomeDialog
    data class DeleteFolder(val folder: Folder) : HomeDialog
    data class RenameList(val list: ShelfList) : HomeDialog
    data class DeleteList(val list: ShelfList) : HomeDialog
    data class MoveList(val list: ShelfList) : HomeDialog
}

/** Top-level lists and folders (folderId == null), or the lists inside one folder. */
@Composable
fun HomeScreen(
    folderId: String?,
    onOpenList: (String) -> Unit,
    onOpenFolder: (String) -> Unit,
    onBack: () -> Unit,
) {
    val viewModel = koinViewModel<HomeViewModel>(key = "home-$folderId") { parametersOf(folderId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<HomeDialog?>(null) }
    var fabExpanded by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val inFolder = folderId != null

    // Local copies so drag reordering is instant; persisted when the drag stops.
    var folders by remember(state.folders) { mutableStateOf(state.folders) }
    var lists by remember(state.lists) { mutableStateOf(state.lists) }
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromKey = from.key as? String ?: return@rememberReorderableLazyListState
        val toKey = to.key as? String ?: return@rememberReorderableLazyListState
        when {
            fromKey.startsWith("f:") && toKey.startsWith("f:") -> folders = folders.move(
                folders.indexOfFirst { "f:${it.id}" == fromKey }, folders.indexOfFirst { "f:${it.id}" == toKey },
            )
            fromKey.startsWith("l:") && toKey.startsWith("l:") -> lists = lists.move(
                lists.indexOfFirst { "l:${it.id}" == fromKey }, lists.indexOfFirst { "l:${it.id}" == toKey },
            )
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(state.folder?.name ?: "Lists") },
                subtitle = {
                    Text(if (inFolder) "${lists.size} lists" else AppConfig.APP_NAME)
                },
                navigationIcon = {
                    if (inFolder) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    }
                },
                actions = {
                    state.folder?.let { folder ->
                        IconButton(onClick = { dialog = HomeDialog.RenameFolder(folder) }) {
                            Icon(Icons.Filled.Edit, "Rename folder")
                        }
                        IconButton(onClick = { dialog = HomeDialog.DeleteFolder(folder) }) {
                            Icon(Icons.Filled.Delete, "Delete folder")
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            if (inFolder) {
                ExtendedFloatingActionButton(
                    onClick = { dialog = HomeDialog.NewList },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("New list") },
                )
            } else {
                FloatingActionButtonMenu(
                    expanded = fabExpanded,
                    button = {
                        ToggleFloatingActionButton(
                            checked = fabExpanded,
                            onCheckedChange = { fabExpanded = it },
                            modifier = Modifier.semantics { contentDescription = "Create" },
                        ) {
                            val icon = if (checkedProgress > 0.5f) Icons.Filled.Close else Icons.Filled.Add
                            Icon(
                                painter = rememberVectorPainter(icon),
                                contentDescription = null,
                                modifier = Modifier.animateIcon({ checkedProgress }),
                            )
                        }
                    },
                ) {
                    FloatingActionButtonMenuItem(
                        onClick = { fabExpanded = false; dialog = HomeDialog.NewList },
                        icon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                        text = { Text("New list") },
                    )
                    FloatingActionButtonMenuItem(
                        onClick = { fabExpanded = false; dialog = HomeDialog.NewFolder },
                        icon = { Icon(Icons.Filled.CreateNewFolder, contentDescription = null) },
                        text = { Text("New folder") },
                    )
                }
            }
        },
    ) { padding ->
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { LoadingIndicator() }
            lists.isEmpty() && (inFolder || folders.isEmpty()) -> EmptyState(
                title = if (inFolder) "This folder is empty" else "No lists yet",
                body = "Create a list to start tracking the things you love.",
                padding = padding,
            )
            else -> LazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 112.dp,
                ),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (!inFolder && folders.isNotEmpty()) {
                    item(key = "h:folders") { SectionHeader("Folders") }
                    items(folders, key = { "f:${it.id}" }) { folder ->
                        ReorderableItem(reorderState, key = "f:${folder.id}") { dragging ->
                            FolderRow(
                                folder = folder,
                                dragging = dragging,
                                onClick = { onOpenFolder(folder.id) },
                                dragHandle = {
                                    DragHandle(Modifier.draggableHandle(onDragStopped = {
                                        viewModel.reorderFolders(folders.map { it.id })
                                    }))
                                },
                                onRename = { dialog = HomeDialog.RenameFolder(folder) },
                                onDelete = { dialog = HomeDialog.DeleteFolder(folder) },
                            )
                        }
                    }
                    item(key = "h:lists") { SectionHeader("Lists") }
                }
                items(lists, key = { "l:${it.id}" }) { list ->
                    ReorderableItem(reorderState, key = "l:${list.id}") { dragging ->
                        ListRow(
                            list = list,
                            dragging = dragging,
                            onClick = { onOpenList(list.id) },
                            dragHandle = {
                                DragHandle(Modifier.draggableHandle(onDragStopped = {
                                    viewModel.reorderLists(lists.map { it.id })
                                }))
                            },
                            onRename = { dialog = HomeDialog.RenameList(list) },
                            onMove = { dialog = HomeDialog.MoveList(list) },
                            onDelete = { dialog = HomeDialog.DeleteList(list) },
                        )
                    }
                }
            }
        }
    }

    when (val d = dialog) {
        null -> Unit
        HomeDialog.NewFolder -> TextInputDialog("New folder", "Name", "Create", onDismiss = { dialog = null }) {
            viewModel.createFolder(it); dialog = null
        }
        HomeDialog.NewList -> CreateListSheet(onDismiss = { dialog = null }) { name, type ->
            viewModel.createList(name, type); dialog = null
        }
        is HomeDialog.RenameFolder -> TextInputDialog(
            "Rename folder", "Name", "Save", initial = d.folder.name, onDismiss = { dialog = null },
        ) { viewModel.renameFolder(d.folder.id, it); dialog = null }
        is HomeDialog.DeleteFolder -> ConfirmDialog(
            "Delete \"${d.folder.name}\"?", "Its lists move back to the top level.", "Delete",
            onDismiss = { dialog = null },
        ) {
            viewModel.deleteFolder(d.folder.id); dialog = null
            if (inFolder) onBack()
        }
        is HomeDialog.RenameList -> TextInputDialog(
            "Rename list", "Name", "Save", initial = d.list.name, onDismiss = { dialog = null },
        ) { viewModel.renameList(d.list.id, it); dialog = null }
        is HomeDialog.DeleteList -> ConfirmDialog(
            "Delete \"${d.list.name}\"?", "The list and its ${d.list.itemCount} items will be deleted.", "Delete",
            onDismiss = { dialog = null },
        ) { viewModel.deleteList(d.list.id); dialog = null }
        is HomeDialog.MoveList -> MoveToFolderDialog(
            folders = state.folders,
            currentFolderId = d.list.folderId,
            onDismiss = { dialog = null },
        ) { target -> viewModel.moveList(d.list.id, target); dialog = null }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun DragHandle(modifier: Modifier) {
    IconButton(onClick = {}, modifier = modifier) {
        Icon(Icons.Filled.DragHandle, contentDescription = "Reorder")
    }
}

@Composable
private fun FolderRow(
    folder: Folder,
    dragging: Boolean,
    onClick: () -> Unit,
    dragHandle: @Composable () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (dragging) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.padding(start = 16.dp).weight(1f)) {
                Text(folder.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${folder.listCount} ${if (folder.listCount == 1L) "list" else "lists"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OverflowMenu(
                "Rename" to onRename,
                "Delete" to onDelete,
            )
            dragHandle()
        }
    }
}

@Composable
private fun ListRow(
    list: ShelfList,
    dragging: Boolean,
    onClick: () -> Unit,
    dragHandle: @Composable () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (dragging) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(list.type)
            Column(Modifier.padding(start = 16.dp).weight(1f)) {
                Text(list.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    buildString {
                        append("${list.type.label} · ${list.itemCount} ${if (list.itemCount == 1L) "item" else "items"}")
                        if (list.droppedCount > 0) append(" · ${list.droppedCount} dropped")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Dropped items count as neither done nor still to do.
                if (list.activeCount > 0) {
                    LinearWavyProgressIndicator(
                        progress = { list.progress },
                        modifier = Modifier.padding(top = 8.dp).fillMaxWidth(0.6f),
                    )
                }
            }
            OverflowMenu(
                "Rename" to onRename,
                "Move to folder" to onMove,
                "Delete" to onDelete,
            )
            dragHandle()
        }
    }
}

@Composable
private fun OverflowMenu(vararg actions: Pair<String, () -> Unit>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, "More") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; action() })
            }
        }
    }
}

@Composable
private fun MoveToFolderDialog(
    folders: List<Folder>,
    currentFolderId: String?,
    onDismiss: () -> Unit,
    onMove: (String?) -> Unit,
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Move to folder") },
        text = {
            Column {
                val targets = listOf<Folder?>(null) + folders
                targets.forEach { folder ->
                    val id = folder?.id
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = id != currentFolderId) { onMove(id) }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (folder == null) Icons.AutoMirrored.Filled.DriveFileMove else Icons.Filled.Folder,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            folder?.name ?: "Top level (no folder)",
                            modifier = Modifier.padding(start = 16.dp),
                            color = if (id == currentFolderId) MaterialTheme.colorScheme.outline
                            else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = {},
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

internal fun <T> List<T>.move(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices || from == to) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}
