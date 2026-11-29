package app.shelfie.ui.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelfie.data.ItemRepository
import app.shelfie.data.ListRepository
import app.shelfie.data.TagRepository
import app.shelfie.model.Item
import app.shelfie.model.ItemDraft
import app.shelfie.model.ItemFilter
import app.shelfie.model.ItemOrdering
import app.shelfie.model.ItemStatus
import app.shelfie.model.ShelfList
import app.shelfie.model.SortMode
import app.shelfie.model.Tag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ListUiState(
    val loading: Boolean = true,
    val list: ShelfList? = null,
    /** Items after sort + filter (pinned first). */
    val items: List<Item> = emptyList(),
    val totalCount: Int = 0,
    val filter: ItemFilter = ItemFilter(),
    val tags: List<Tag> = emptyList(),
    val tagsByItem: Map<String, Set<String>> = emptyMap(),
    val selection: Set<String> = emptySet(),
    /** Selection mode entered explicitly (menu) even before anything is checked. */
    val selectionMode: Boolean = false,
    /** Other lists, as "Move to" targets. */
    val otherLists: List<ShelfList> = emptyList(),
) {
    val sort: SortMode get() = list?.sort ?: SortMode.MANUAL
    val selecting: Boolean get() = selectionMode || selection.isNotEmpty()
    /** Drag reordering only makes sense on the full, manually sorted list. */
    val canReorder: Boolean get() = sort == SortMode.MANUAL && !filter.isActive && !selecting
}

class ListViewModel(
    private val listId: String,
    private val listRepository: ListRepository,
    private val itemRepository: ItemRepository,
    private val tagRepository: TagRepository,
) : ViewModel() {

    private val filter = MutableStateFlow(ItemFilter())
    private val selection = MutableStateFlow(emptySet<String>())
    private val selectionMode = MutableStateFlow(false)

    private val data = combine(
        listRepository.observeLists(),
        itemRepository.observeItems(listId),
        tagRepository.observeTags(),
        itemRepository.observeTagLinks(listId),
    ) { lists, items, tags, links -> Data(lists, items, tags, links) }

    val state: StateFlow<ListUiState> = combine(data, filter, selection, selectionMode) { d, f, sel, mode ->
        val list = d.lists.firstOrNull { it.id == listId }
        val sort = list?.sort ?: SortMode.MANUAL
        val itemIds = d.items.map { it.id }.toSet()
        ListUiState(
            loading = false,
            list = list,
            items = ItemOrdering.apply(d.items, sort, f, d.links),
            totalCount = d.items.size,
            filter = f,
            tags = d.tags,
            tagsByItem = d.links,
            selection = sel intersect itemIds,
            selectionMode = mode,
            otherLists = d.lists.filter { it.id != listId },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ListUiState())

    fun setSort(sort: SortMode) = launch { listRepository.setSort(listId, sort) }
    fun renameList(name: String) = launch { if (name.isNotBlank()) listRepository.renameList(listId, name) }
    fun deleteList() = launch { listRepository.deleteList(listId) }

    fun toggleStatusFilter(status: ItemStatus) = filter.update {
        it.copy(statuses = if (status in it.statuses) it.statuses - status else it.statuses + status)
    }

    fun toggleTagFilter(tagId: String) = filter.update {
        it.copy(tagIds = if (tagId in it.tagIds) it.tagIds - tagId else it.tagIds + tagId)
    }

    fun clearFilters() = filter.update { ItemFilter() }

    /** Manual add. Unless [force], an existing match in this list is reported through [onDuplicate] instead. */
    fun addItem(draft: ItemDraft, force: Boolean = false, onDuplicate: (Item) -> Unit = {}) = launch {
        if (draft.title.isBlank()) return@launch
        if (!force) itemRepository.findDuplicate(listId, draft)?.let { onDuplicate(it); return@launch }
        itemRepository.addItem(listId, draft)
    }
    fun setStatus(itemId: String, status: ItemStatus) = launch { itemRepository.setStatus(itemId, status) }
    fun reorder(orderedIds: List<String>) = launch { itemRepository.reorderItems(listId, orderedIds) }

    // Multi-select
    fun toggleSelected(itemId: String) = selection.update { if (itemId in it) it - itemId else it + itemId }
    fun selectAll() = selection.update { state.value.items.map(Item::id).toSet() }
    fun startSelection() {
        selectionMode.value = true
    }

    fun clearSelection() {
        selection.value = emptySet()
        selectionMode.value = false
    }

    fun bulkSetStatus(status: ItemStatus) = bulk { itemRepository.setStatus(it, status) }
    fun bulkMove(targetListId: String) = bulk { itemRepository.moveItems(it, targetListId) }
    fun bulkDelete() = bulk { itemRepository.deleteItems(it) }

    private fun bulk(action: suspend (Set<String>) -> Unit) {
        val ids = selection.value
        if (ids.isEmpty()) return
        clearSelection()
        launch { action(ids) }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    private data class Data(
        val lists: List<ShelfList>,
        val items: List<Item>,
        val tags: List<Tag>,
        val links: Map<String, Set<String>>,
    )
}
