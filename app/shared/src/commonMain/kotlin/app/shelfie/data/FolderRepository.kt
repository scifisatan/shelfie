package app.shelfie.data

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.model.Folder
import app.shelfie.util.WallClock
import app.shelfie.util.newId
import kotlinx.coroutines.flow.Flow

class FolderRepository(
    private val databases: DatabaseProvider,
    private val clock: WallClock = WallClock.System,
) {
    fun observeFolders(): Flow<List<Folder>> =
        databases.observeList({ it.folderQueries.selectAllWithCounts() }) { it.toModel() }

    suspend fun createFolder(name: String): String {
        val db = databases.get()
        val id = newId()
        val now = clock.nowMillis()
        val nextPosition = (db.folderQueries.selectAllWithCounts().awaitAsList().maxOfOrNull { it.position } ?: -1) + 1
        db.folderQueries.insert(id, name.trim(), nextPosition, now, now)
        return id
    }

    suspend fun renameFolder(id: String, name: String) {
        databases.get().folderQueries.rename(name = name.trim(), updatedAt = clock.nowMillis(), id = id)
    }

    /** Tombstones the folder; its lists move back to the top level. */
    suspend fun deleteFolder(id: String) {
        val db = databases.get()
        val now = clock.nowMillis()
        db.transaction {
            db.shelfListQueries.clearFolder(updatedAt = now, folderId = id)
            db.folderQueries.softDelete(updatedAt = now, id = id)
        }
    }

    suspend fun reorderFolders(orderedIds: List<String>) {
        val db = databases.get()
        val now = clock.nowMillis()
        val current = db.folderQueries.selectAllWithCounts().awaitAsList().associate { it.id to it.position }
        db.transaction {
            orderedIds.forEachIndexed { index, id ->
                if (current[id] != index.toLong()) db.folderQueries.setPosition(index.toLong(), now, id)
            }
        }
    }
}
