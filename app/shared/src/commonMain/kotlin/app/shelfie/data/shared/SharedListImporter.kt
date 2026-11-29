package app.shelfie.data.shared

import app.cash.sqldelight.async.coroutines.awaitAsOneOrNull
import app.shelfie.data.ItemRepository
import app.shelfie.data.ListRepository
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.data.remote.ShelfieApi
import app.shelfie.model.Category
import app.shelfie.model.ItemDraft
import app.shelfie.model.ListType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Add to my shelf": copies someone's public list (/l/<slug>) into a new local list with fresh ids. Works
 * signed out; when signed in, the new rows are dirty and sync like any local edit. Each slug is imported once
 * per device: tapping the button again opens the copy made earlier (unless it was deleted).
 */
class SharedListImporter(
    private val api: ShelfieApi,
    private val lists: ListRepository,
    private val items: ItemRepository,
    private val databases: DatabaseProvider,
) {
    data class Result(val listId: String, val name: String, val count: Int, val alreadyAdded: Boolean)

    suspend fun import(slug: String): Result {
        val db = databases.get()
        val key = "imported:$slug"
        db.syncQueries.getMeta(key).awaitAsOneOrNull()?.let { existingId ->
            val existing = db.shelfListQueries.selectById(existingId).awaitAsOneOrNull()
            if (existing != null && !existing.deleted) return Result(existingId, existing.name, 0, alreadyAdded = true)
        }
        val shared = api.sharedList(slug).value
        val listId = lists.createList(shared.name, ListType.fromKey(shared.category))
        shared.items.forEach { item ->
            items.addItem(
                listId,
                ItemDraft(
                    title = item.title,
                    category = Category.fromKey(item.category),
                    subtitle = item.subtitle,
                    year = item.year,
                    imageUrl = item.imageUrl,
                    link = item.link,
                    externalId = item.externalId,
                    source = item.source,
                ),
            )
        }
        db.syncQueries.setMeta(key, listId)
        return Result(listId, shared.name, shared.items.size, alreadyAdded = false)
    }
}

/**
 * Links that open the app on a shared list: https://<worker>/add/<slug> (Android App Link) or the web app's
 * /?add=<slug>. The platform entry points feed them in; the app shows the import and then opens the list.
 */
object DeepLinks {
    private val _pendingImport = MutableStateFlow<String?>(null)
    val pendingImport: StateFlow<String?> = _pendingImport.asStateFlow()

    private val SLUG = Regex("^[0-9A-Za-z]{10}$")
    private val ADD_PATH = Regex("/add/([0-9A-Za-z]{10})/?(?:[?#].*)?$")

    /** A full URL from an Android intent. True if it was an import link. */
    fun handleUrl(url: String?): Boolean {
        val slug = url?.let { ADD_PATH.find(it)?.groupValues?.get(1) } ?: return false
        _pendingImport.value = slug
        return true
    }

    /** The web app's `?add=<slug>` query value. */
    fun handleSlug(slug: String?): Boolean {
        if (slug == null || !SLUG.matches(slug)) return false
        _pendingImport.value = slug
        return true
    }

    fun consume() {
        _pendingImport.value = null
    }
}
