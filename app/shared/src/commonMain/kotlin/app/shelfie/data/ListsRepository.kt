package app.shelfie.data

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.db.SelectAllWithItemCount
import app.shelfie.model.Category
import app.shelfie.model.ShelfList
import app.shelfie.util.newId
import app.shelfie.util.nowMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

class ListsRepository(private val databases: DatabaseProvider) {

    fun observeLists(): Flow<List<ShelfList>> = flow {
        val db = databases.get()
        emitAll(
            db.shelfListQueries.selectAllWithItemCount()
                .asFlow()
                .mapToList(Dispatchers.Default)
                .map { rows -> rows.map { it.toModel() } },
        )
    }

    suspend fun getLists(): List<ShelfList> =
        databases.get().shelfListQueries.selectAllWithItemCount().awaitAsList().map { it.toModel() }

    suspend fun createList(name: String, category: Category, folderId: String? = null): String {
        val id = newId()
        val now = nowMillis()
        databases.get().shelfListQueries.insert(
            id = id,
            folder_id = folderId,
            name = name.trim(),
            category = category.key,
            emoji = null,
            position = 0,
            created_at = now,
            updated_at = now,
        )
        return id
    }

    suspend fun deleteList(id: String) {
        databases.get().shelfListQueries.softDelete(updatedAt = nowMillis(), id = id)
    }
}

private fun SelectAllWithItemCount.toModel() = ShelfList(
    id = id,
    name = name,
    category = Category.fromKey(category),
    folderId = folder_id,
    itemCount = item_count,
    createdAt = created_at,
    updatedAt = updated_at,
)
