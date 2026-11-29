package app.shelfie.model

data class Folder(
    val id: String,
    val name: String,
    val position: Long,
    val listCount: Long,
)

data class ShelfList(
    val id: String,
    val folderId: String?,
    val name: String,
    val type: ListType,
    val sort: SortMode,
    val position: Long,
    val itemCount: Long,
    val completedCount: Long,
)

data class Item(
    val id: String,
    val listId: String,
    val category: Category,
    val title: String,
    val subtitle: String?,
    val year: Int?,
    val imageUrl: String?,
    val link: String?,
    val externalId: String?,
    val source: String?,
    val status: ItemStatus,
    val rating: Double?,
    val notes: String?,
    val pinned: Boolean,
    val position: Long,
    val completedAt: Long?,
    val lastInteractionAt: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val description: String? = null,
    val metadata: ItemMetadata? = null,
    val detailsFetchedAt: Long? = null,
)

/** An item shown outside its list (tag view, search), with the list it lives in. */
data class ItemWithList(val item: Item, val listName: String)

data class Tag(
    val id: String,
    val name: String,
    val color: Long?,
    val itemCount: Long = 0,
)

enum class LogKind(val key: String) {
    STATUS("status"), RATING("rating");

    companion object {
        fun fromKey(key: String) = entries.firstOrNull { it.key == key } ?: STATUS
    }
}

data class LogEntry(
    val id: String,
    val itemId: String,
    val listId: String,
    val kind: LogKind,
    val status: ItemStatus?,
    val rating: Double?,
    val occurredAt: Long,
    val itemTitle: String,
    val itemCategory: Category,
    val itemImageUrl: String?,
)

/** Fields for a new item: typed by hand, or filled from a provider result. */
data class ItemDraft(
    val title: String,
    val category: Category,
    val subtitle: String? = null,
    val year: Int? = null,
    val imageUrl: String? = null,
    val link: String? = null,
    val externalId: String? = null,
    val source: String? = null,
    val description: String? = null,
    val metadata: ItemMetadata? = null,
)

/** A TV season stored locally with its episodes (episode watch toggles arrive in a later milestone). */
data class Season(
    val number: Int,
    val name: String?,
    val episodeCount: Int?,
    val airDate: String?,
    val episodes: List<Episode>,
)

data class Episode(
    val id: String,
    val season: Int,
    val number: Int,
    val title: String?,
    val airDate: String?,
    val runtimeMinutes: Int?,
    val watched: Boolean,
)

enum class SortMode(val key: String, val label: String) {
    MANUAL("manual", "Manual"),
    TITLE("title", "Title"),
    RECENTLY_ADDED("recent", "Recently added"),
    RATING("rating", "Rating"),
    RELEASE_YEAR("year", "Release year"),
    COMPLETION("completion", "Completion"),
    LAST_INTERACTION("interaction", "Last interaction"),
    ;

    companion object {
        fun fromKey(key: String) = entries.firstOrNull { it.key == key } ?: MANUAL
    }
}

data class ItemFilter(
    val statuses: Set<ItemStatus> = emptySet(),
    val tagIds: Set<String> = emptySet(),
) {
    val isActive get() = statuses.isNotEmpty() || tagIds.isNotEmpty()
}

/** Pure sort/filter logic, shared by the list screen and the tests. Pinned items always come first. */
object ItemOrdering {
    fun apply(
        items: List<Item>,
        sort: SortMode,
        filter: ItemFilter = ItemFilter(),
        tagsByItem: Map<String, Set<String>> = emptyMap(),
    ): List<Item> {
        val filtered = items.filter { item ->
            (filter.statuses.isEmpty() || item.status in filter.statuses) &&
                (filter.tagIds.isEmpty() || tagsByItem[item.id].orEmpty().any { it in filter.tagIds })
        }
        val comparator: Comparator<Item> = when (sort) {
            SortMode.MANUAL -> compareBy<Item> { it.position }.thenByDescending { it.createdAt }
            SortMode.TITLE -> compareBy { it.title.lowercase() }
            SortMode.RECENTLY_ADDED -> compareByDescending { it.createdAt }
            SortMode.RATING -> compareByDescending<Item> { it.rating ?: -1.0 }.thenBy { it.title.lowercase() }
            SortMode.RELEASE_YEAR -> compareByDescending<Item> { it.year ?: Int.MIN_VALUE }.thenBy { it.title.lowercase() }
            // Completed first (most recent completion first), then in progress, then planned.
            SortMode.COMPLETION -> compareByDescending<Item> { it.status.ordinal }
                .thenByDescending { it.completedAt ?: 0L }
                .thenBy { it.title.lowercase() }
            SortMode.LAST_INTERACTION -> compareByDescending { it.lastInteractionAt }
        }
        return filtered.sortedWith(compareByDescending<Item> { it.pinned }.then(comparator))
    }
}
