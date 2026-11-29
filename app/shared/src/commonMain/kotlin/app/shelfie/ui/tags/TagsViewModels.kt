package app.shelfie.ui.tags

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelfie.data.TagRepository
import app.shelfie.model.ItemWithList
import app.shelfie.model.Tag
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TagsViewModel(private val tagRepository: TagRepository) : ViewModel() {
    /** null while loading. */
    val tags: StateFlow<List<Tag>?> = tagRepository.observeTags()
        .map<List<Tag>, List<Tag>?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun createTag(name: String) = viewModelScope.launch { if (name.isNotBlank()) tagRepository.createTag(name) }
    fun renameTag(id: String, name: String) = viewModelScope.launch { if (name.isNotBlank()) tagRepository.renameTag(id, name) }
    fun deleteTag(id: String) = viewModelScope.launch { tagRepository.deleteTag(id) }
}

data class TagItemsUiState(
    val loading: Boolean = true,
    val tag: Tag? = null,
    val items: List<ItemWithList> = emptyList(),
)

class TagItemsViewModel(tagId: String, tagRepository: TagRepository) : ViewModel() {
    val state: StateFlow<TagItemsUiState> = combine(
        tagRepository.observeTag(tagId),
        tagRepository.observeItemsForTag(tagId),
    ) { tag, items -> TagItemsUiState(false, tag, items) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TagItemsUiState())
}
