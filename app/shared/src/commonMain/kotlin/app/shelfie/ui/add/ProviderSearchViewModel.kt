package app.shelfie.ui.add

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelfie.data.AddOutcome
import app.shelfie.data.ItemRepository
import app.shelfie.data.ListRepository
import app.shelfie.data.MetadataService
import app.shelfie.data.remote.MetadataProvider
import app.shelfie.data.remote.ProviderRegistry
import app.shelfie.data.remote.ProviderResult
import app.shelfie.model.Category
import app.shelfie.model.Item
import app.shelfie.model.ListType
import app.shelfie.model.ShelfList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SearchResults {
    data object Idle : SearchResults
    data object Loading : SearchResults
    data class Loaded(val results: List<ProviderResult>) : SearchResults
    data class Failed(val message: String) : SearchResults
}

data class ProviderSearchUiState(
    val list: ShelfList? = null,
    /** One entry for single-category lists; every category for mixed lists. */
    val categories: List<Category> = emptyList(),
    val category: Category = Category.MOVIES,
    val providers: List<MetadataProvider> = emptyList(),
    val provider: MetadataProvider? = null,
    /** Why search is limited or missing for this category (no key, no provider...). */
    val note: String? = null,
    val query: String = "",
    val results: SearchResults = SearchResults.Idle,
    /** Result key ("provider:externalId") to the id of the item already in this list. */
    val inList: Map<String, String> = emptyMap(),
    val adding: Set<String> = emptySet(),
    val message: String? = null,
)

fun ProviderResult.key() = "$provider:$externalId"

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class ProviderSearchViewModel(
    private val listId: String,
    listRepository: ListRepository,
    itemRepository: ItemRepository,
    private val registry: ProviderRegistry,
    private val metadata: MetadataService,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val chosenCategory = MutableStateFlow<Category?>(null)
    private val chosenProvider = MutableStateFlow<String?>(null)
    private val adding = MutableStateFlow<Set<String>>(emptySet())
    private val message = MutableStateFlow<String?>(null)
    private val retry = MutableStateFlow(0)

    private val listFlow = listRepository.observeList(listId)
    private val itemsFlow = itemRepository.observeItems(listId)

    private val selection = combine(listFlow, chosenCategory, chosenProvider) { list, chosen, providerId ->
        val categories = when (val type = list?.type) {
            is ListType.Single -> listOf(type.category)
            else -> Category.entries
        }
        val category = chosen?.takeIf { it in categories } ?: categories.firstOrNull() ?: Category.MOVIES
        val available = registry.forCategory(category)
        val provider = available.firstOrNull { it.id == providerId } ?: available.firstOrNull()
        Selection(list, categories, category, available, provider, noteFor(category, available))
    }

    private val results = combine(
        query.debounce { if (it.isBlank()) 0L else DEBOUNCE_MS }.distinctUntilChanged(),
        selection,
        retry,
    ) { q, sel, _ -> Triple(q.trim(), sel.category, sel.provider) }
        .distinctUntilChanged()
        .flatMapLatest { (q, category, provider) ->
            if (provider == null || q.length < provider.minQueryLength) {
                flowOf<SearchResults>(SearchResults.Idle)
            } else {
                flow<SearchResults> {
                    emit(SearchResults.Loading)
                    val outcome = runCatching { provider.search(q, category) }
                    emit(
                        outcome.fold(
                            onSuccess = { SearchResults.Loaded(it) },
                            onFailure = { SearchResults.Failed(it.message?.take(160) ?: "Search failed") },
                        ),
                    )
                }
            }
        }

    val state: StateFlow<ProviderSearchUiState> = combine(
        selection, query, results, itemsFlow, combine(adding, message) { a, m -> a to m },
    ) { sel, q, res, items, (addingIds, msg) ->
        ProviderSearchUiState(
            list = sel.list,
            categories = sel.categories,
            category = sel.category,
            providers = sel.providers,
            provider = sel.provider,
            note = sel.note,
            query = q,
            results = res,
            inList = (res as? SearchResults.Loaded)?.results.orEmpty()
                .mapNotNull { r -> duplicateOf(r, items)?.let { r.key() to it.id } }
                .toMap(),
            adding = addingIds,
            message = msg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProviderSearchUiState())

    fun setQuery(value: String) = query.update { value }
    fun setCategory(category: Category) {
        chosenCategory.value = category
        chosenProvider.value = null
    }
    fun setProvider(id: String) { chosenProvider.value = id }
    fun retry() = retry.update { it + 1 }
    fun consumeMessage() { message.value = null }

    fun add(result: ProviderResult) {
        val key = result.key()
        if (key in adding.value) return
        adding.update { it + key }
        viewModelScope.launch {
            try {
                when (val outcome = metadata.add(listId, result)) {
                    is AddOutcome.Added -> message.value = "Added “${result.title}”"
                    is AddOutcome.Duplicate -> message.value = "“${outcome.existing.title}” is already in this list"
                }
            } finally {
                adding.update { it - key }
            }
        }
    }

    private fun noteFor(category: Category, available: List<MetadataProvider>): String? {
        val missing = registry.allFor(category).filterNot { it.available }
        return when {
            available.isEmpty() && missing.isNotEmpty() -> "${missing.first().unavailableReason}. Add items manually for now."
            available.isEmpty() -> "There is no search for ${category.label.lowercase()} yet. Add items manually."
            missing.isNotEmpty() -> "${missing.first().unavailableReason}. Searching ${available.first().displayName} instead."
            else -> null
        }
    }

    private data class Selection(
        val list: ShelfList?,
        val categories: List<Category>,
        val category: Category,
        val providers: List<MetadataProvider>,
        val provider: MetadataProvider?,
        val note: String?,
    )

    companion object {
        private const val DEBOUNCE_MS = 450L

        /** Same rule as [ItemRepository.findDuplicate], applied to results already on screen. */
        fun duplicateOf(result: ProviderResult, items: List<Item>): Item? =
            items.firstOrNull { it.source == result.provider && it.externalId == result.externalId }
                ?: items.firstOrNull {
                    it.category == result.category &&
                        it.title.trim().equals(result.title.trim(), ignoreCase = true) &&
                        (it.year == null || result.year == null || it.year == result.year)
                }
    }
}
