package app.shelfie.data

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.async.coroutines.awaitAsOneOrNull
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.db.ShelfieDatabase
import app.shelfie.model.Item
import app.shelfie.model.ItemDraft
import app.shelfie.model.ItemStatus
import app.shelfie.model.ItemWithList
import app.shelfie.model.LogKind
import app.shelfie.util.WallClock
import app.shelfie.util.newId
import app.shelfie.util.normalizeRating
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class ItemRepository(
    private val databases: DatabaseProvider,
    private val clock: WallClock = WallClock.System,
) {
    fun observeItems(listId: String): Flow<List<Item>> =
        databases.observeList({ it.itemQueries.selectByList(listId) }) { it.toModel() }

    fun observeItem(id: String): Flow<Item?> =
        databases.observeOne({ it.itemQueries.selectById(id) }) { row -> row.takeUnless { it.deleted }?.toModel() }

    /** item id -> tag ids, for filtering a list by tag. */
    fun observeTagLinks(listId: String): Flow<Map<String, Set<String>>> =
        databases.observeList({ it.tagQueries.selectLinksForList(listId) }) { it.item_id to it.tag_id }
            .map { pairs -> pairs.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() } }

    /** Searches titles, creators and notes across all lists. */
    fun search(query: String): Flow<List<ItemWithList>> {
        val q = query.trim()
        if (q.isEmpty()) return flowOf(emptyList())
        return databases.observeList({ it.itemQueries.search(q) }) { it.toModel() }
    }

    suspend fun addItem(listId: String, draft: ItemDraft): String {
        val db = databases.get()
        val id = newId()
        val now = clock.nowMillis()
        val position = (db.itemQueries.selectByList(listId).awaitAsList().maxOfOrNull { it.position } ?: -1) + 1
        db.itemQueries.insert(
            id = id,
            list_id = listId,
            category = draft.category.key,
            title = draft.title.trim(),
            subtitle = draft.subtitle.clean(),
            year = draft.year?.toLong(),
            image_url = draft.imageUrl.clean(),
            link = draft.link.clean(),
            external_id = draft.externalId,
            source = draft.source,
            status = ItemStatus.PLANNED.key,
            rating = null,
            notes = null,
            pinned = false,
            position = position,
            completed_at = null,
            last_interaction_at = now,
            created_at = now,
            updated_at = now,
        )
        return id
    }

    suspend fun updateDetails(id: String, draft: ItemDraft) {
        databases.get().itemQueries.updateDetails(
            title = draft.title.trim(),
            subtitle = draft.subtitle.clean(),
            year = draft.year?.toLong(),
            imageUrl = draft.imageUrl.clean(),
            link = draft.link.clean(),
            category = draft.category.key,
            updatedAt = clock.nowMillis(),
            id = id,
        )
    }

    suspend fun setStatus(id: String, status: ItemStatus) = setStatus(listOf(id), status)

    /** Changes status (bulk-capable) and writes one logbook entry per item that actually changed. */
    suspend fun setStatus(ids: Collection<String>, status: ItemStatus) {
        val db = databases.get()
        val now = clock.nowMillis()
        db.transaction {
            for (id in ids) {
                val row = db.itemQueries.selectById(id).awaitAsOneOrNull() ?: continue
                if (row.deleted || row.status == status.key) continue
                val completedAt = if (status == ItemStatus.COMPLETED) now else null
                db.itemQueries.setStatus(status = status.key, completedAt = completedAt, updatedAt = now, id = id)
                db.log(itemId = id, listId = row.list_id, kind = LogKind.STATUS, status = status, rating = null, now = now)
            }
        }
    }

    /** Sets a 0.5-step rating (null clears it) and logs the change. */
    suspend fun setRating(id: String, rating: Double?) {
        val db = databases.get()
        val now = clock.nowMillis()
        val value = normalizeRating(rating)
        db.transaction {
            val row = db.itemQueries.selectById(id).awaitAsOneOrNull() ?: return@transaction
            if (row.rating == value) return@transaction
            db.itemQueries.setRating(rating = value, updatedAt = now, id = id)
            db.log(itemId = id, listId = row.list_id, kind = LogKind.RATING, status = null, rating = value, now = now)
        }
    }

    suspend fun setNotes(id: String, notes: String?) {
        databases.get().itemQueries.setNotes(notes = notes.clean(), updatedAt = clock.nowMillis(), id = id)
    }

    suspend fun setPinned(id: String, pinned: Boolean) {
        databases.get().itemQueries.setPinned(pinned = pinned, updatedAt = clock.nowMillis(), id = id)
    }

    /** Moves items to the end of another list. */
    suspend fun moveItems(ids: Collection<String>, targetListId: String) {
        val db = databases.get()
        val now = clock.nowMillis()
        var position = (db.itemQueries.selectByList(targetListId).awaitAsList().maxOfOrNull { it.position } ?: -1) + 1
        db.transaction {
            for (id in ids) {
                db.itemQueries.moveToList(listId = targetListId, position = position++, updatedAt = now, id = id)
            }
        }
    }

    /** Tombstones the items together with their tag links and logbook entries. */
    suspend fun deleteItems(ids: Collection<String>) {
        val db = databases.get()
        val now = clock.nowMillis()
        db.transaction {
            for (id in ids) {
                db.tagQueries.softDeleteLinksForItem(updatedAt = now, itemId = id)
                db.logEntryQueries.softDeleteForItem(updatedAt = now, itemId = id)
                db.itemQueries.softDelete(updatedAt = now, id = id)
            }
        }
    }

    /** Persists a manual drag order: positions become the indexes in [orderedIds]. */
    suspend fun reorderItems(listId: String, orderedIds: List<String>) {
        val db = databases.get()
        val now = clock.nowMillis()
        val current = db.itemQueries.selectByList(listId).awaitAsList().associate { it.id to it.position }
        db.transaction {
            orderedIds.forEachIndexed { index, id ->
                if (current[id] != index.toLong()) db.itemQueries.setPosition(index.toLong(), now, id)
            }
        }
    }

    private suspend fun ShelfieDatabase.log(
        itemId: String,
        listId: String,
        kind: LogKind,
        status: ItemStatus?,
        rating: Double?,
        now: Long,
    ) {
        logEntryQueries.insert(
            id = newId(),
            item_id = itemId,
            list_id = listId,
            kind = kind.key,
            status = status?.key,
            rating = rating,
            occurred_at = now,
            created_at = now,
            updated_at = now,
        )
    }
}

private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
