package app.shelfie.data

import app.shelfie.model.CatalogItem
import app.shelfie.model.Category
import app.shelfie.model.Item
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface AddOutcome {
    data class Added(val itemId: String) : AddOutcome
    data class Duplicate(val existing: Item) : AddOutcome
}

/**
 * Adds catalog results to lists and keeps their details fresh through the Worker. Background fetches run
 * in an app-wide scope so they finish even when the search sheet that started them is closed.
 */
class MetadataService(
    private val catalog: CatalogRepository,
    private val items: ItemRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val _refreshing = MutableStateFlow<Set<String>>(emptySet())

    /** Item ids whose details are being fetched right now. */
    val refreshing: StateFlow<Set<String>> = _refreshing

    /** Adds [result] unless the list already has it, then fetches full details in the background. */
    suspend fun add(listId: String, result: CatalogItem): AddOutcome {
        val draft = result.toDraft()
        items.findDuplicate(listId, draft)?.let { return AddOutcome.Duplicate(it) }
        val id = items.addItem(listId, draft)
        scope.launch { runCatching { refresh(id, result.source, result.externalId, result.category) } }
        return AddOutcome.Added(id)
    }

    fun canRefresh(item: Item): Boolean = item.source != null && item.externalId != null

    /** Re-fetches [item]'s details (server, or the device cache when offline). Throws when neither has it. */
    suspend fun refresh(item: Item) {
        refresh(item.id, item.source ?: return, item.externalId ?: return, item.category)
    }

    private suspend fun refresh(itemId: String, source: String, externalId: String, category: Category) {
        _refreshing.update { it + itemId }
        try {
            items.applyProviderDetails(itemId, catalog.item(source, externalId, category).value)
        } finally {
            _refreshing.update { it - itemId }
        }
    }

    companion object {
        private val NAMES = mapOf(
            "tmdb" to "TMDB", "tvmaze" to "TVmaze", "openlibrary" to "Open Library", "anilist" to "AniList",
            "kitsu" to "Kitsu", "jikan" to "MyAnimeList", "applebooks" to "Apple Books",
            "itunes" to "Apple Music", "rawg" to "RAWG", "photon" to "OpenStreetMap",
        )

        /** Display name for an item's `source`. */
        fun providerName(source: String): String? = NAMES[source] ?: source.takeIf { it.isNotBlank() }
    }
}
