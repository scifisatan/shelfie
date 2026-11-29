package app.shelfie.ui.lists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelfie.data.ListsRepository
import app.shelfie.model.Category
import app.shelfie.model.ShelfList
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface ListsUiState {
    data object Loading : ListsUiState
    data class Loaded(val lists: List<ShelfList>) : ListsUiState
    data class Error(val message: String) : ListsUiState
}

class ListsViewModel(private val repository: ListsRepository) : ViewModel() {

    val state: StateFlow<ListsUiState> = repository.observeLists()
        .map<List<ShelfList>, ListsUiState> { ListsUiState.Loaded(it) }
        .catch { emit(ListsUiState.Error(it.message ?: "Could not open the database")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ListsUiState.Loading)

    fun createList(name: String, category: Category) {
        if (name.isBlank()) return
        viewModelScope.launch { repository.createList(name, category) }
    }

    fun deleteList(id: String) {
        viewModelScope.launch { repository.deleteList(id) }
    }
}
