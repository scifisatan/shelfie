package app.shelfie.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelfie.data.FolderRepository
import app.shelfie.data.ListRepository
import app.shelfie.model.Folder
import app.shelfie.model.ListType
import app.shelfie.model.ShelfList
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val loading: Boolean = true,
    /** The folder being shown, or null for the top level. */
    val folder: Folder? = null,
    /** All folders (shown at the top level, and used for "Move to folder"). */
    val folders: List<Folder> = emptyList(),
    /** Lists directly in this level. */
    val lists: List<ShelfList> = emptyList(),
)

/** Home (folderId == null) or the inside of one folder. */
class HomeViewModel(
    private val folderId: String?,
    private val folderRepository: FolderRepository,
    private val listRepository: ListRepository,
) : ViewModel() {

    val state: StateFlow<HomeUiState> =
        combine(folderRepository.observeFolders(), listRepository.observeLists()) { folders, lists ->
            HomeUiState(
                loading = false,
                folder = folderId?.let { id -> folders.firstOrNull { it.id == id } },
                folders = folders,
                lists = lists.filter { it.folderId == folderId },
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun createFolder(name: String) = launch { if (name.isNotBlank()) folderRepository.createFolder(name) }
    fun renameFolder(id: String, name: String) = launch { if (name.isNotBlank()) folderRepository.renameFolder(id, name) }
    fun deleteFolder(id: String) = launch { folderRepository.deleteFolder(id) }
    fun reorderFolders(ids: List<String>) = launch { folderRepository.reorderFolders(ids) }

    fun createList(name: String, type: ListType) =
        launch { if (name.isNotBlank()) listRepository.createList(name, type, folderId) }

    fun renameList(id: String, name: String) = launch { if (name.isNotBlank()) listRepository.renameList(id, name) }
    fun deleteList(id: String) = launch { listRepository.deleteList(id) }
    fun moveList(id: String, folderId: String?) = launch { listRepository.moveListToFolder(id, folderId) }
    fun reorderLists(ids: List<String>) = launch { listRepository.reorderLists(ids) }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
