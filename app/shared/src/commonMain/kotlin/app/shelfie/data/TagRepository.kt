package app.shelfie.data

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.async.coroutines.awaitAsOneOrNull
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.model.ItemWithList
import app.shelfie.model.Tag
import app.shelfie.util.WallClock
import app.shelfie.util.itemTagId
import app.shelfie.util.newId
import kotlinx.coroutines.flow.Flow

class TagRepository(
    private val databases: DatabaseProvider,
    private val clock: WallClock = WallClock.System,
) {
    fun observeTags(): Flow<List<Tag>> =
        databases.observeList({ it.tagQueries.selectAllWithCounts() }) { it.toModel() }

    fun observeTag(id: String): Flow<Tag?> =
        databases.observeOne({ it.tagQueries.selectById(id) }) { row -> row.takeUnless { it.deleted }?.toModel() }

    fun observeTagsForItem(itemId: String): Flow<List<Tag>> =
        databases.observeList({ it.tagQueries.selectTagsForItem(itemId) }) { it.toModel() }

    /** Items with this tag across all lists. */
    fun observeItemsForTag(tagId: String): Flow<List<ItemWithList>> =
        databases.observeList({ it.tagQueries.selectItemsForTag(tagId) }) { it.toModel() }

    /** Creates a tag, or returns the existing one with the same name (case-insensitive). */
    suspend fun createTag(name: String): String {
        val db = databases.get()
        val clean = name.trim()
        require(clean.isNotEmpty()) { "Tag name must not be blank" }
        db.tagQueries.selectAllWithCounts().awaitAsList()
            .firstOrNull { it.name.equals(clean, ignoreCase = true) }
            ?.let { return it.id }
        val id = newId()
        val now = clock.nowMillis()
        db.tagQueries.insertTag(id = id, name = clean, color = null, created_at = now, updated_at = now)
        return id
    }

    suspend fun renameTag(id: String, name: String) {
        databases.get().tagQueries.renameTag(name = name.trim(), updatedAt = clock.nowMillis(), id = id)
    }

    suspend fun deleteTag(id: String) {
        val db = databases.get()
        val now = clock.nowMillis()
        db.transaction {
            db.tagQueries.softDeleteLinksForTag(updatedAt = now, tagId = id)
            db.tagQueries.softDeleteTag(updatedAt = now, id = id)
        }
    }

    suspend fun addTag(itemId: String, tagId: String) = setTagged(itemId, tagId, tagged = true)

    suspend fun removeTag(itemId: String, tagId: String) = setTagged(itemId, tagId, tagged = false)

    /** Makes the item's tags exactly [tagIds]. */
    suspend fun setItemTags(itemId: String, tagIds: Set<String>) {
        val db = databases.get()
        val current = db.tagQueries.selectTagsForItem(itemId).awaitAsList().map { it.id }.toSet()
        db.transaction {
            (tagIds - current).forEach { setTagged(itemId, it, tagged = true) }
            (current - tagIds).forEach { setTagged(itemId, it, tagged = false) }
        }
    }

    /**
     * Links are unique per (item, tag): revive a tombstoned link instead of inserting a duplicate. The id is
     * derived from the pair, so tagging the same item with the same tag on two devices syncs as one row.
     */
    private suspend fun setTagged(itemId: String, tagId: String, tagged: Boolean) {
        val db = databases.get()
        val now = clock.nowMillis()
        val existing = db.tagQueries.selectLink(itemId, tagId).awaitAsOneOrNull()
        when {
            existing == null && tagged ->
                db.tagQueries.insertLink(id = itemTagId(itemId, tagId), item_id = itemId, tag_id = tagId, created_at = now, updated_at = now)
            existing != null && existing.deleted == tagged ->
                db.tagQueries.setLinkDeleted(deleted = !tagged, updatedAt = now, id = existing.id)
        }
    }
}
