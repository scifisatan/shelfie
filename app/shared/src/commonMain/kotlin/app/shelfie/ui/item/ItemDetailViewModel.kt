package app.shelfie.ui.item

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelfie.data.ItemRepository
import app.shelfie.data.ListRepository
import app.shelfie.data.TagRepository
import app.shelfie.model.Item
import app.shelfie.model.ItemDraft
import app.shelfie.model.ItemStatus
import app.shelfie.model.ShelfList
import app.shelfie.model.Tag
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ItemDetailUiState(
    val loading: Boolean = true,
    val item: Item? = null,
    val list: ShelfList? = null,
    val itemTags: List<Tag> = emptyList(),
    val allTags: List<Tag> = emptyList(),
)

class ItemDetailViewModel(
    private val itemId: String,
    private val itemRepository: ItemRepository,
    private val tagRepository: TagRepository,
    listRepository: ListRepository,
) : ViewModel() {

    val state: StateFlow<ItemDetailUiState> = combine(
        itemRepository.observeItem(itemId),
        listRepository.observeLists(),
        tagRepository.observeTagsForItem(itemId),
        tagRepository.observeTags(),
    ) { item, lists, itemTags, allTags ->
        ItemDetailUiState(
            loading = false,
            item = item,
            list = item?.let { i -> lists.firstOrNull { it.id == i.listId } },
            itemTags = itemTags,
            allTags = allTags,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ItemDetailUiState())

    fun setStatus(status: ItemStatus) = launch { itemRepository.setStatus(itemId, status) }
    fun setRating(rating: Double?) = launch { itemRepository.setRating(itemId, rating) }
    fun saveNotes(notes: String) = launch { itemRepository.setNotes(itemId, notes) }
    fun setPinned(pinned: Boolean) = launch { itemRepository.setPinned(itemId, pinned) }
    fun updateDetails(draft: ItemDraft) = launch { if (draft.title.isNotBlank()) itemRepository.updateDetails(itemId, draft) }
    fun delete() = launch { itemRepository.deleteItems(listOf(itemId)) }

    fun toggleTag(tagId: String) = launch {
        if (state.value.itemTags.any { it.id == tagId }) tagRepository.removeTag(itemId, tagId)
        else tagRepository.addTag(itemId, tagId)
    }

    fun createAndAddTag(name: String) = launch {
        if (name.isBlank()) return@launch
        tagRepository.addTag(itemId, tagRepository.createTag(name))
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
