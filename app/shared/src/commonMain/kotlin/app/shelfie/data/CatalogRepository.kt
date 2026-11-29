package app.shelfie.data

import app.cash.sqldelight.async.coroutines.awaitAsOneOrNull
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.data.remote.ApiException
import app.shelfie.data.remote.ShelfieApi
import app.shelfie.data.remote.apiJson
import app.shelfie.model.CatalogItem
import app.shelfie.model.CategoriesResponse
import app.shelfie.model.Category
import app.shelfie.model.CategoryInfo
import app.shelfie.model.SearchResponse
import app.shelfie.util.WallClock
import kotlinx.serialization.KSerializer

/** Where the data on screen came from. */
sealed interface Origin {
    /** Fresh from the Worker; [serverCache] is its `x-shelfie-cache` (edge, d1, miss, stale). */
    data class Server(val serverCache: String?) : Origin
    /** From this device's cache because the server could not be reached. */
    data class Device(val fetchedAt: Long) : Origin
}

data class Loaded<T>(val value: T, val origin: Origin)

/**
 * Catalog data through the Worker, with a device cache in `remote_cache`: every successful response is
 * stored, and when the server is unreachable the stored copy is served instead.
 */
class CatalogRepository(
    private val api: ShelfieApi,
    private val databases: DatabaseProvider,
    private val clock: WallClock = WallClock.System,
) {
    /** The last stored results for this query, for instant display while the network call runs. */
    suspend fun cachedSearch(category: Category, query: String, page: Int = 1): Loaded<SearchResponse>? =
        read(searchKey(category, query, page), SearchResponse.serializer())

    /** Server search; if the server is unreachable, the stored results for this query (or [ApiException.Offline]). */
    suspend fun search(category: Category, query: String, page: Int = 1): Loaded<SearchResponse> {
        val key = searchKey(category, query, page)
        return try {
            val result = api.search(category, query.trim(), page)
            write(key, KIND_SEARCH, result.value, SearchResponse.serializer(), keep = 200)
            Loaded(result.value, Origin.Server(result.serverCache))
        } catch (e: ApiException.Offline) {
            read(key, SearchResponse.serializer()) ?: throw e
        }
    }

    suspend fun cachedItem(source: String, externalId: String): Loaded<CatalogItem>? =
        read(itemKey(source, externalId), CatalogItem.serializer())

    /** Full details from the server, or the stored copy when offline. */
    suspend fun item(source: String, externalId: String, category: Category): Loaded<CatalogItem> {
        val key = itemKey(source, externalId)
        return try {
            val result = api.item(source, externalId, category)
            write(key, KIND_ITEM, result.value, CatalogItem.serializer(), keep = 500)
            Loaded(result.value, Origin.Server(result.serverCache))
        } catch (e: ApiException.Offline) {
            read(key, CatalogItem.serializer()) ?: throw e
        }
    }

    /** Which categories the server can search. Offline with nothing stored: assume the usual set. */
    suspend fun categories(): Map<Category, CategoryInfo> {
        val list = try {
            api.categories().value.also { write(KEY_CATEGORIES, KIND_CATEGORIES, it, CategoriesResponse.serializer(), keep = 1) }
        } catch (e: ApiException) {
            read(KEY_CATEGORIES, CategoriesResponse.serializer())?.value ?: DEFAULT_CATEGORIES
        }
        return list.categories.associateBy { it.category }
    }

    private suspend fun <T> read(key: String, serializer: KSerializer<T>): Loaded<T>? {
        val row = databases.get().remoteCacheQueries.get(key).awaitAsOneOrNull() ?: return null
        val value = runCatching { apiJson.decodeFromString(serializer, row.json) }.getOrNull() ?: return null
        return Loaded(value, Origin.Device(row.fetched_at))
    }

    private suspend fun <T> write(key: String, kind: String, value: T, serializer: KSerializer<T>, keep: Long) {
        val db = databases.get()
        db.remoteCacheQueries.put(key, kind, apiJson.encodeToString(serializer, value), clock.nowMillis())
        db.remoteCacheQueries.trim(kind, keep)
    }

    companion object {
        private const val KIND_SEARCH = "search"
        private const val KIND_ITEM = "item"
        private const val KIND_CATEGORIES = "categories"
        private const val KEY_CATEGORIES = "categories"

        /** Same normalization as the Worker: trimmed, lowercased, inner whitespace collapsed. */
        fun normalizeQuery(q: String) = q.trim().lowercase().replace(Regex("\\s+"), " ")
        fun searchKey(category: Category, query: String, page: Int) = "search:${category.key}:$page:${normalizeQuery(query)}"
        fun itemKey(source: String, externalId: String) = "item:$source:$externalId"

        private val SEARCHABLE = mapOf(
            Category.MOVIES to "TMDB", Category.TV to "TMDB", Category.BOOKS to "Open Library",
            Category.GAMES to "RAWG", Category.ANIME to "AniList", Category.MANGA to "AniList",
            Category.PODCASTS to "Apple (iTunes Search)", Category.ALBUMS to "Apple (iTunes Search)",
            Category.PLACES to "Photon (OpenStreetMap)",
        )
        val DEFAULT_CATEGORIES = CategoriesResponse(
            Category.entries.map { c ->
                CategoryInfo(c, searchable = c in SEARCHABLE, sourceName = SEARCHABLE[c], minQueryLength = if (c == Category.PLACES) 3 else 2)
            },
        )
    }
}
