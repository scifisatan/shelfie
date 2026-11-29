package app.shelfie.ui.add

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelfie.data.AddOutcome
import app.shelfie.data.CatalogRepository
import app.shelfie.data.ItemRepository
import app.shelfie.data.ListRepository
import app.shelfie.data.MetadataService
import app.shelfie.data.Origin
import app.shelfie.data.remote.ApiException
import app.shelfie.model.CatalogItem
import app.shelfie.model.Category
import app.shelfie.model.CategoryInfo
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
    /** [cached] holds this device's earlier results for the query, shown while the server answers. */
    data class Loading(val cached: List<CatalogItem> = emptyList()) : SearchResults
    data class Loaded(val results: List<CatalogItem>, val origin: Origin, val sourceName: String?) : SearchResults
    /** The server can't be reached and nothing is cached for this query. */
    data object Offline : SearchResults
    data class Failed(val message: String) : SearchResults
}

data class ProviderSearchUiState(
    val list: ShelfList? = null,
    /** One entry for single-category lists; every category for mixed lists. */
    val categories: List<Category> = emptyList(),
    val category: Category = Category.MOVIES,
    val info: CategoryInfo? = null,
    val query: String = "",
    val results: SearchResults = SearchResults.Idle,
    /** Result key ("source:externalId") to the id of the item already in this list. */
    val inList: Map<String, String> = emptyMap(),
    val adding: Set<String> = emptySet(),
    val message: String? = null,
) {
    val searchable get() = info?.searchable != false
    val minQueryLength get() = info?.minQueryLength ?: 2
}

fun CatalogItem.key() = "$source:$externalId"

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class ProviderSearchViewModel(
    private val listId: String,
    listRepository: ListRepository,
    itemRepository: ItemRepository,
    private val catalog: CatalogRepository,
    private val metadata: MetadataService,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val chosenCategory = MutableStateFlow<Category?>(null)
    private val adding = MutableStateFlow<Set<String>>(emptySet())
    private val message = MutableStateFlow<String?>(null)
    private val retry = MutableStateFlow(0)
    private val categoryInfo = MutableStateFlow<Map<Category, CategoryInfo>>(emptyMap())

    init {
        viewModelScope.launch { categoryInfo.value = catalog.categories() }
    }

    private val selection = combine(listRepository.observeList(listId), chosenCategory, categoryInfo) { list, chosen, infos ->
        val categories = when (val type = list?.type) {
            is ListType.Single -> listOf(type.category)
            else -> Category.entries
        }
        val category = chosen?.takeIf { it in categories } ?: categories.firstOrNull() ?: Category.MOVIES
        Selection(list, categories, category, infos[category])
    }

    private val results = combine(
        query.debounce { if (it.isBlank()) 0L else DEBOUNCE_MS }.distinctUntilChanged(),
        selection,
        retry,
    ) { q, sel, attempt -> Request(q.trim(), sel.category, sel.info, attempt) }
        .distinctUntilChanged()
        .flatMapLatest { (q, category, info) ->
            val min = info?.minQueryLength ?: 2
            if (info?.searchable == false || q.length < min) {
                flowOf<SearchResults>(SearchResults.Idle)
            } else {
                flow {
                    emit(SearchResults.Loading(catalog.cachedSearch(category, q)?.value?.results.orEmpty()))
                    emit(
                        try {
                            val loaded = catalog.search(category, q)
                            SearchResults.Loaded(loaded.value.results, loaded.origin, loaded.value.sourceName)
                        } catch (e: ApiException.Offline) {
                            SearchResults.Offline
                        } catch (e: Exception) {
                            SearchResults.Failed(e.message?.take(160) ?: "Search failed")
                        },
                    )
                }
            }
        }

    val state: StateFlow<ProviderSearchUiState> = combine(
        selection, query, results, itemRepository.observeItems(listId), combine(adding, message) { a, m -> a to m },
    ) { sel, q, res, items, (addingIds, msg) ->
        val shown = when (res) {
            is SearchResults.Loaded -> res.results
            is SearchResults.Loading -> res.cached
            else -> emptyList()
        }
        ProviderSearchUiState(
            list = sel.list,
            categories = sel.categories,
            category = sel.category,
            info = sel.info,
            query = q,
            results = res,
            inList = shown.mapNotNull { r -> duplicateOf(r, items)?.let { r.key() to it.id } }.toMap(),
            adding = addingIds,
            message = msg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProviderSearchUiState())

    fun setQuery(value: String) = query.update { value }
    fun setCategory(category: Category) { chosenCategory.value = category }
    fun retry() = retry.update { it + 1 }
    fun consumeMessage() { message.value = null }

    fun add(result: CatalogItem) {
        val key = result.key()
        if (key in adding.value) return
        adding.update { it + key }
        viewModelScope.launch {
            try {
                message.value = when (val outcome = metadata.add(listId, result)) {
                    is AddOutcome.Added -> "Added “${result.title}”"
                    is AddOutcome.Duplicate -> "“${outcome.existing.title}” is already in this list"
                }
            } finally {
                adding.update { it - key }
            }
        }
    }

    private data class Selection(val list: ShelfList?, val categories: List<Category>, val category: Category, val info: CategoryInfo?)
    private data class Request(val query: String, val category: Category, val info: CategoryInfo?, val attempt: Int)

    companion object {
        private const val DEBOUNCE_MS = 450L

        /** Same rule as [ItemRepository.findDuplicate], applied to results already on screen. */
        fun duplicateOf(result: CatalogItem, items: List<Item>): Item? =
            items.firstOrNull { it.source == result.source && it.externalId == result.externalId }
                ?: items.firstOrNull {
                    it.category == result.category &&
                        it.title.trim().equals(result.title.trim(), ignoreCase = true) &&
                        (it.year == null || result.year == null || it.year == result.year)
                }
    }
}
