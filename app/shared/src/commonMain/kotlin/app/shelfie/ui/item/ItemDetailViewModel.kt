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
import app.shelfie.data.MetadataService
import app.shelfie.model.Season
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import app.shelfie.ui.components.toNoonMillis

data class ItemDetailUiState(
    val loading: Boolean = true,
    val item: Item? = null,
    val list: ShelfList? = null,
    val itemTags: List<Tag> = emptyList(),
    val allTags: List<Tag> = emptyList(),
    val seasons: List<Season> = emptyList(),
    val canRefresh: Boolean = false,
    val refreshing: Boolean = false,
    /** Name of the provider the item came from, for "Open on ..." and attribution. */
    val providerName: String? = null,
    val refreshError: String? = null,
    /** Show the rating sheet: the item was just marked completed here. */
    val askRating: Boolean = false,
)

class ItemDetailViewModel(
    private val itemId: String,
    private val itemRepository: ItemRepository,
    private val tagRepository: TagRepository,
    listRepository: ListRepository,
    private val metadata: MetadataService,
) : ViewModel() {

    private val refreshError = MutableStateFlow<String?>(null)
    private val askRating = MutableStateFlow(false)

    private val base = combine(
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
            canRefresh = item != null && metadata.canRefresh(item),
            providerName = item?.source?.let { MetadataService.providerName(it) },
        )
    }

    val state: StateFlow<ItemDetailUiState> = combine(
        base,
        itemRepository.observeSeasons(itemId),
        combine(metadata.refreshing, refreshError, askRating) { r, e, a -> Triple(r, e, a) },
    ) { s, seasons, (refreshing, error, ask) ->
        s.copy(seasons = seasons, refreshing = itemId in refreshing, refreshError = error, askRating = ask && s.item != null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ItemDetailUiState())

    fun refreshDetails() = launch {
        val item = state.value.item ?: return@launch
        refreshError.value = null
        runCatching { metadata.refresh(item) }
            .onFailure { refreshError.value = "Couldn\u2019t refresh: ${it.message?.take(120) ?: "network error"}" }
    }

    /** Reaching the completed state ("Watched", "Read", "Visited"...) asks for a rating. */
    fun setStatus(status: ItemStatus) {
        val item = state.value.item
        if (status == ItemStatus.COMPLETED && item != null && item.status != ItemStatus.COMPLETED) {
            askRating.value = true
        }
        launch { itemRepository.setStatus(itemId, status) }
    }

    fun dismissRating() { askRating.value = false }
    fun setRating(rating: Double?) = launch { itemRepository.setRating(itemId, rating) }
    fun rateFromSheet(rating: Double) {
        askRating.value = false
        setRating(rating)
    }

    fun setStartedOn(date: LocalDate) = launch { itemRepository.setStartedAt(itemId, date.toNoonMillis()) }
    fun setFinishedOn(date: LocalDate) = launch { itemRepository.setCompletedAt(itemId, date.toNoonMillis()) }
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
