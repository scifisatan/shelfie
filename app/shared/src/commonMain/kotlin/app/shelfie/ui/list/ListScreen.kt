package app.shelfie.ui.list

import androidx.compose.animation.AnimatedVisibility
import app.shelfie.ui.share.ShareCard
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.filled.Public
import app.shelfie.data.account.PublicListRepository
import org.koin.compose.koinInject
import kotlinx.coroutines.flow.map
import app.shelfie.ui.share.ShareImageDialog
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffold
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelfie.model.Category
import app.shelfie.model.Item
import app.shelfie.model.ItemDraft
import app.shelfie.model.ItemStatus
import app.shelfie.model.ListType
import app.shelfie.model.SortMode
import app.shelfie.ui.components.ConfirmDialog
import app.shelfie.ui.components.EmptyState
import app.shelfie.ui.components.ItemArtwork
import app.shelfie.ui.components.StatusPill
import app.shelfie.ui.components.statusesFor
import app.shelfie.ui.components.RatingBar
import app.shelfie.ui.components.TextInputDialog
import app.shelfie.ui.components.statusLabel
import app.shelfie.ui.home.move
import app.shelfie.ui.home.rememberExpandedSheetState
import app.shelfie.ui.item.ItemDetailPane
import app.shelfie.ui.item.ItemEditorSheet
import app.shelfie.ui.add.AddFromSearchSheet
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** A list's items with adaptive list/detail: side by side on wide screens, stacked on phones. */
@Composable
fun ListScreen(listId: String, onBack: () -> Unit) {
    val navigator = rememberListDetailPaneScaffoldNavigator<String>()
    val scope = rememberCoroutineScope()
    val detailOnly = navigator.scaffoldValue[ListDetailPaneScaffoldRole.List] == PaneAdaptedValue.Hidden
    val openItemId = navigator.currentDestination?.contentKey

    // Back closes the detail pane first (phones), then leaves the list.
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = navigator.canNavigateBack(),
        onBackCompleted = { scope.launch { navigator.navigateBack() } },
    )

    ListDetailPaneScaffold(
        directive = navigator.scaffoldDirective,
        value = navigator.scaffoldValue,
        listPane = {
            AnimatedPane {
                ItemsPane(
                    listId = listId,
                    selectedItemId = openItemId,
                    onBack = onBack,
                    onOpenItem = { id -> scope.launch { navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, id) } },
                )
            }
        },
        detailPane = {
            AnimatedPane {
                if (openItemId != null) {
                    ItemDetailPane(
                        itemId = openItemId,
                        showBack = detailOnly,
                        onBack = { scope.launch { navigator.navigateBack() } },
                    )
                } else {
                    EmptyState("Nothing selected", "Pick an item to see its details.")
                }
            }
        },
    )
}

private sealed interface ListDialog {
    data object AddItem : ListDialog
    data class AddManually(val title: String, val category: Category) : ListDialog
    data class Duplicate(val draft: ItemDraft, val existing: Item) : ListDialog
    data object Filters : ListDialog
    data object Rename : ListDialog
    data object Delete : ListDialog
    data object Move : ListDialog
    data object BulkDelete : ListDialog
    data object ShareImage : ListDialog
    data object Publish : ListDialog
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ItemsPane(
    listId: String,
    selectedItemId: String?,
    onBack: () -> Unit,
    onOpenItem: (String) -> Unit,
) {
    val viewModel = koinViewModel<ListViewModel>(key = "list-$listId") { parametersOf(listId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<ListDialog?>(null) }
    val publicLists = koinInject<PublicListRepository>()
    val canShareImage = app.shelfie.ui.platform.rememberImageSharer() != null
    val published by remember(listId) { publicLists.observe().map { listId in it } }.collectAsState(false)
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val list = state.list
    val listCategory = (list?.type as? ListType.Single)?.category

    var items by remember(state.items) { mutableStateOf(state.items) }
    val lazyState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(lazyState) { from, to ->
        items = items.move(from.index, to.index)
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            if (state.selecting) {
                SelectionTopBar(
                    count = state.selection.size,
                    category = listCategory,
                    onClear = viewModel::clearSelection,
                    onSelectAll = viewModel::selectAll,
                    onStatus = viewModel::bulkSetStatus,
                    onMove = { dialog = ListDialog.Move },
                    onDelete = { dialog = ListDialog.BulkDelete },
                )
            } else {
                LargeFlexibleTopAppBar(
                    title = { Text(list?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    subtitle = {
                        Text("${list?.type?.label.orEmpty()} · ${state.totalCount} ${if (state.totalCount == 1) "item" else "items"}")
                    },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                    actions = {
                        if (published) {
                            IconButton(onClick = { dialog = ListDialog.Publish }) { Icon(Icons.Filled.Public, "Public list") }
                        }
                        SortMenu(state.sort, viewModel::setSort)
                        IconButton(onClick = { dialog = ListDialog.Filters }) {
                            Icon(Icons.Filled.FilterList, "Filter")
                        }
                        ListOverflow(onSelect = viewModel::startSelection, onPublish = { dialog = ListDialog.Publish }, onShare = if (canShareImage) ({ dialog = ListDialog.ShareImage }) else null, onRename = { dialog = ListDialog.Rename }, onDelete = { dialog = ListDialog.Delete })
                    },
                    scrollBehavior = scrollBehavior,
                )
            }
        },
        bottomBar = {
            // Footer with the active filters as removable chips.
            AnimatedVisibility(
                visible = state.filter.isActive,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                ActiveFiltersFooter(state, listCategory, viewModel)
            }
        },
        floatingActionButton = {
            if (!state.selecting) {
                ExtendedFloatingActionButton(
                    onClick = { dialog = ListDialog.AddItem },
                    icon = { Icon(Icons.Filled.Add, null) },
                    text = { Text("Add item") },
                )
            }
        },
    ) { padding ->
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { LoadingIndicator() }
            state.totalCount == 0 -> EmptyState("Empty list", "Add the first item with the button below.", padding = padding)
            items.isEmpty() -> EmptyState("No matches", "No items match the active filters.", padding = padding)
            else -> LazyColumn(
                state = lazyState,
                contentPadding = PaddingValues(
                    top = padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding() + 96.dp,
                ),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(items, key = { it.id }) { item ->
                    ReorderableItem(reorderState, key = item.id, enabled = state.canReorder) { dragging ->
                        val selected = item.id in state.selection
                        ItemRow(
                            item = item,
                            highlighted = dragging || item.id == selectedItemId,
                            selecting = state.selecting,
                            selected = selected,
                            tagNames = state.tagsByItem[item.id].orEmpty()
                                .mapNotNull { id -> state.tags.firstOrNull { it.id == id }?.name },
                            modifier = Modifier.combinedClickable(
                                onClick = {
                                    if (state.selecting) viewModel.toggleSelected(item.id) else onOpenItem(item.id)
                                },
                                onLongClick = { viewModel.toggleSelected(item.id) },
                            ),
                            trailing = {
                                if (state.canReorder) {
                                    IconButton(
                                        onClick = {},
                                        modifier = Modifier.draggableHandle(onDragStopped = {
                                            viewModel.reorder(items.map { it.id })
                                        }),
                                    ) { Icon(Icons.Filled.DragHandle, "Reorder") }
                                }
                            },
                            onToggleSelected = { viewModel.toggleSelected(item.id) },
                        )
                    }
                }
            }
        }
    }

    when (val d = dialog) {
        null -> Unit
        ListDialog.AddItem -> AddFromSearchSheet(
            listId = listId,
            onDismiss = { dialog = null },
            onAddManually = { title, category -> dialog = ListDialog.AddManually(title, category) },
            onOpenItem = { id -> dialog = null; onOpenItem(id) },
        )
        is ListDialog.AddManually -> ItemEditorSheet(
            title = "Add item",
            initial = ItemDraft(title = d.title, category = listCategory ?: d.category),
            categoryChoice = list?.type is ListType.Mixed,
            confirmLabel = "Add",
            onDismiss = { dialog = null },
        ) { draft ->
            dialog = null
            viewModel.addItem(draft) { existing -> dialog = ListDialog.Duplicate(draft, existing) }
        }
        is ListDialog.Duplicate -> ConfirmDialog(
            "Already in this list",
            "\u201c${d.existing.title}\u201d is already here. Add another copy anyway?",
            "Add anyway",
            onDismiss = { dialog = null },
        ) { viewModel.addItem(d.draft, force = true); dialog = null }
        ListDialog.Filters -> FilterSheet(state, listCategory, viewModel, onDismiss = { dialog = null })
        ListDialog.Publish -> PublishSheet(listId, list?.name.orEmpty(), onDismiss = { dialog = null })
        ListDialog.ShareImage -> list?.let { l ->
            val done = l.completedCount
            ShareImageDialog(
                ShareCard(
                    title = l.name,
                    subtitle = buildString {
                        append(if (l.itemCount == 1L) "1 item" else "${l.itemCount} items")
                        if (done > 0) append(" · $done done")
                    },
                    coverUrls = state.items.mapNotNull { it.imageUrl },
                    footer = l.type.label,
                ),
                onDismiss = { dialog = null },
            )
        }
        ListDialog.Rename -> TextInputDialog(
            "Rename list", "Name", "Save", initial = list?.name.orEmpty(), onDismiss = { dialog = null },
        ) { viewModel.renameList(it); dialog = null }
        ListDialog.Delete -> ConfirmDialog(
            "Delete \"${list?.name}\"?", "The list and its ${state.totalCount} items will be deleted.", "Delete",
            onDismiss = { dialog = null },
        ) { viewModel.deleteList(); dialog = null; onBack() }
        ListDialog.BulkDelete -> ConfirmDialog(
            "Delete ${state.selection.size} items?", "They will be removed from this list.", "Delete",
            onDismiss = { dialog = null },
        ) { viewModel.bulkDelete(); dialog = null }
        ListDialog.Move -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Move ${state.selection.size} items to") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (state.otherLists.isEmpty()) Text("There are no other lists yet.")
                    state.otherLists.forEach { target ->
                        ListItem(
                            headlineContent = { Text(target.name) },
                            supportingContent = { Text(target.type.label) },
                            leadingContent = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, null) },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                            modifier = Modifier.combinedClickable(onClick = { viewModel.bulkMove(target.id); dialog = null }),
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ItemRow(
    item: Item,
    highlighted: Boolean,
    selecting: Boolean,
    selected: Boolean,
    tagNames: List<String>,
    modifier: Modifier,
    trailing: @Composable () -> Unit,
    onToggleSelected: () -> Unit,
) {
    ListItem(
        modifier = modifier,
        colors = ListItemDefaults.colors(
            containerColor = when {
                selected -> MaterialTheme.colorScheme.secondaryContainer
                highlighted -> MaterialTheme.colorScheme.surfaceContainerHighest
                else -> MaterialTheme.colorScheme.surface
            },
        ),
        leadingContent = {
            if (selecting) {
                Checkbox(checked = selected, onCheckedChange = { onToggleSelected() })
            } else {
                ItemArtwork(item.imageUrl, item.category, size = 44.dp)
            }
        },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.pinned) {
                    Icon(
                        Icons.Filled.PushPin, "Pinned",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = 4.dp).size(16.dp),
                    )
                }
                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val meta = listOfNotNull(item.subtitle, item.year?.toString()).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(item.category, item.status)
                    if (item.rating != null) {
                        RatingBar(item.rating, starSize = 14.dp)
                    }
                    if (tagNames.isNotEmpty()) {
                        Text(
                            tagNames.joinToString(" ") { "#$it" },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        trailingContent = trailing,
    )
}

@Composable
private fun SortMenu(current: SortMode, onSort: (SortMode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Sort") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SortMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = { Text(mode.label) },
                    leadingIcon = { RadioButton(selected = mode == current, onClick = null) },
                    onClick = { onSort(mode); open = false },
                )
            }
        }
    }
}

@Composable
private fun ListOverflow(onSelect: () -> Unit, onPublish: () -> Unit, onShare: (() -> Unit)?, onRename: () -> Unit, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, "More") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Select items") }, onClick = { open = false; onSelect() })
            DropdownMenuItem(text = { Text("Publish to web") }, onClick = { open = false; onPublish() })
            if (onShare != null) DropdownMenuItem(text = { Text("Share as image") }, onClick = { open = false; onShare() })
            DropdownMenuItem(text = { Text("Rename list") }, onClick = { open = false; onRename() })
            DropdownMenuItem(text = { Text("Delete list") }, onClick = { open = false; onDelete() })
        }
    }
}

@Composable
private fun SelectionTopBar(
    count: Int,
    category: Category?,
    onClear: () -> Unit,
    onSelectAll: () -> Unit,
    onStatus: (ItemStatus) -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    var statusMenu by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text("$count selected") },
        navigationIcon = { IconButton(onClick = onClear) { Icon(Icons.Filled.Close, "Cancel selection") } },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        actions = {
            IconButton(onClick = onSelectAll) { Icon(Icons.Filled.SelectAll, "Select all") }
            Box {
                IconButton(onClick = { statusMenu = true }) { Icon(Icons.Filled.CheckCircle, "Set status") }
                DropdownMenu(expanded = statusMenu, onDismissRequest = { statusMenu = false }) {
                    statusesFor(category).forEach { status ->
                        DropdownMenuItem(
                            text = { Text(statusLabel(category, status)) },
                            onClick = { statusMenu = false; onStatus(status) },
                        )
                    }
                }
            }
            IconButton(onClick = onMove) { Icon(Icons.AutoMirrored.Filled.DriveFileMove, "Move to list") }
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Delete") }
        },
    )
}

@Composable
private fun ActiveFiltersFooter(state: ListUiState, category: Category?, viewModel: ListViewModel) {
    BottomAppBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.weight(1f).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${state.items.size}/${state.totalCount}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                Modifier.weight(1f).horizontalScrollCompat(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.filter.statuses.forEach { status ->
                    InputChip(
                        selected = true,
                        onClick = { viewModel.toggleStatusFilter(status) },
                        label = { Text(statusLabel(category, status)) },
                        trailingIcon = { Icon(Icons.Filled.Close, "Remove", Modifier.size(InputChipDefaults.IconSize)) },
                    )
                }
                state.filter.tagIds.forEach { tagId ->
                    val name = state.tags.firstOrNull { it.id == tagId }?.name ?: return@forEach
                    InputChip(
                        selected = true,
                        onClick = { viewModel.toggleTagFilter(tagId) },
                        label = { Text("#$name") },
                        trailingIcon = { Icon(Icons.Filled.Close, "Remove", Modifier.size(InputChipDefaults.IconSize)) },
                    )
                }
            }
            TextButton(onClick = viewModel::clearFilters) { Text("Clear") }
        }
    }
}

@Composable
private fun Modifier.horizontalScrollCompat(): Modifier =
    this.then(Modifier.horizontalScroll(rememberScrollState()))

@Composable
private fun FilterSheet(state: ListUiState, category: Category?, viewModel: ListViewModel, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberExpandedSheetState()) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Filter", style = MaterialTheme.typography.headlineSmall)
            Text("Status", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                statusesFor(category).forEach { status ->
                    val selected = status in state.filter.statuses
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.toggleStatusFilter(status) },
                        label = { Text(statusLabel(category, status)) },
                        leadingIcon = if (selected) ({ Icon(Icons.Filled.Check, null) }) else null,
                    )
                }
            }
            Text("Tags", style = MaterialTheme.typography.titleSmall)
            if (state.tags.isEmpty()) {
                Text("No tags yet. Add tags from an item's detail.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.tags.forEach { tag ->
                    val selected = tag.id in state.filter.tagIds
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.toggleTagFilter(tag.id) },
                        label = { Text("#${tag.name}") },
                        leadingIcon = if (selected) ({ Icon(Icons.Filled.Check, null) }) else null,
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = viewModel::clearFilters, enabled = state.filter.isActive) { Text("Clear all") }
                TextButton(onClick = onDismiss) { Text("Done") }
            }
        }
    }
}
