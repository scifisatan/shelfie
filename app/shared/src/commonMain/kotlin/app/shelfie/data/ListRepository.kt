package app.shelfie.data

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.model.ListType
import app.shelfie.model.ShelfList
import app.shelfie.model.SortMode
import app.shelfie.util.WallClock
import app.shelfie.util.newId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ListRepository(
    private val databases: DatabaseProvider,
    private val clock: WallClock = WallClock.System,
) {
    /** All lists (any folder) with item counts, ordered by position. */
    fun observeLists(): Flow<List<ShelfList>> =
        databases.observeList({ it.shelfListQueries.selectAllWithCounts() }) { it.toModel() }

    fun observeList(id: String): Flow<ShelfList?> = observeLists().map { lists -> lists.firstOrNull { it.id == id } }

    suspend fun createList(name: String, type: ListType, folderId: String? = null): String {
        val db = databases.get()
        val id = newId()
        val now = clock.nowMillis()
        db.shelfListQueries.insert(
            id = id,
            folder_id = folderId,
            name = name.trim(),
            category = type.key,
            sort = SortMode.MANUAL.key,
            position = nextPosition(folderId),
            created_at = now,
            updated_at = now,
        )
        return id
    }

    suspend fun renameList(id: String, name: String) {
        databases.get().shelfListQueries.rename(name = name.trim(), updatedAt = clock.nowMillis(), id = id)
    }

    /** Tombstones the list and every item in it. */
    suspend fun deleteList(id: String) {
        val db = databases.get()
        val now = clock.nowMillis()
        db.transaction {
            db.itemQueries.softDeleteByList(updatedAt = now, listId = id)
            db.shelfListQueries.softDelete(updatedAt = now, id = id)
        }
    }

    /** Moves a list into [folderId] (or to the top level when null), at the end. */
    suspend fun moveListToFolder(id: String, folderId: String?) {
        val db = databases.get()
        db.shelfListQueries.setFolder(
            folderId = folderId,
            position = nextPosition(folderId),
            updatedAt = clock.nowMillis(),
            id = id,
        )
    }

    /** Persists a manual order for the given lists (positions become their indexes). */
    suspend fun reorderLists(orderedIds: List<String>) {
        val db = databases.get()
        val now = clock.nowMillis()
        val current = db.shelfListQueries.selectAllWithCounts().awaitAsList().associate { it.id to it.position }
        db.transaction {
            orderedIds.forEachIndexed { index, id ->
                if (current[id] != index.toLong()) db.shelfListQueries.setPosition(index.toLong(), now, id)
            }
        }
    }

    suspend fun setSort(id: String, sort: SortMode) {
        databases.get().shelfListQueries.setSort(sort = sort.key, updatedAt = clock.nowMillis(), id = id)
    }

    private suspend fun nextPosition(folderId: String?): Long =
        (databases.get().shelfListQueries.selectAllWithCounts().awaitAsList()
            .filter { it.folder_id == folderId }
            .maxOfOrNull { it.position } ?: -1) + 1
}
