package app.shelfie.data

import app.shelfie.data.remote.ProviderRegistry
import app.shelfie.data.remote.ProviderResult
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
 * Adds provider results to lists and keeps their details fresh. Background fetches run in an app-wide
 * scope so they finish even when the search sheet that started them is closed.
 */
class MetadataService(
    private val registry: ProviderRegistry,
    private val items: ItemRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val _refreshing = MutableStateFlow<Set<String>>(emptySet())

    /** Item ids whose details are being fetched right now. */
    val refreshing: StateFlow<Set<String>> = _refreshing

    /** Adds [result] unless the list already has it; then fetches full details in the background. */
    suspend fun add(listId: String, result: ProviderResult): AddOutcome {
        val draft = result.toDraft()
        items.findDuplicate(listId, draft)?.let { return AddOutcome.Duplicate(it) }
        val id = items.addItem(listId, draft)
        val provider = registry.byId(result.provider)
        if (provider != null && provider.available && provider.supportsDetails) {
            scope.launch { runCatching { refresh(id, result.provider, result.externalId, result.category) } }
        }
        return AddOutcome.Added(id)
    }

    fun canRefresh(item: Item): Boolean {
        val provider = registry.byId(item.source) ?: return false
        return item.externalId != null && provider.available && provider.supportsDetails
    }

    fun providerName(id: String): String? = registry.byId(id)?.displayName ?: id.takeIf { it.isNotBlank() }

    /** Re-fetches [item]'s details from its provider. Throws on network or provider errors. */
    suspend fun refresh(item: Item) {
        refresh(item.id, item.source ?: return, item.externalId ?: return, item.category)
    }

    private suspend fun refresh(itemId: String, providerId: String, externalId: String, category: app.shelfie.model.Category) {
        val provider = registry.byId(providerId)?.takeIf { it.available && it.supportsDetails } ?: return
        _refreshing.update { it + itemId }
        try {
            val details = provider.details(externalId, category) ?: return
            items.applyProviderDetails(itemId, details)
        } finally {
            _refreshing.update { it - itemId }
        }
    }
}
