package app.shelfie.model

/**
 * What an item (and a single-category list) is about. [key] is the stable value stored in the DB
 * and sent over the wire. Each category names its statuses ("Not started" / "Watching" / "Watched");
 * a null [inProgressLabel] means the category has no in-between state (wines, places, links...), and
 * then it can't be dropped either.
 */
@kotlinx.serialization.Serializable(with = CategorySerializer::class)
enum class Category(
    val key: String,
    val label: String,
    /** Label for the subtitle field: who made it. */
    val creatorLabel: String,
    val plannedLabel: String,
    val inProgressLabel: String?,
    val completedLabel: String,
) {
    MOVIES("movies", "Movies", "Director", "Not started", "Watching", "Watched"),
    TV("tv", "TV shows", "Network / creator", "Not started", "Watching", "Watched"),
    BOOKS("books", "Books", "Author", "Not started", "Reading", "Read"),
    GAMES("games", "Video games", "Developer", "Not started", "Playing", "Played"),
    BOARD_GAMES("board_games", "Board games", "Designer", "Not started", "Playing", "Played"),
    ANIME("anime", "Anime", "Studio", "Not started", "Watching", "Watched"),
    MANGA("manga", "Manga", "Author", "Not started", "Reading", "Read"),
    PODCASTS("podcasts", "Podcasts", "Host", "Not started", "Listening", "Listened"),
    ALBUMS("albums", "Albums", "Artist", "Not started", "Listening", "Listened"),
    WINES("wines", "Wines", "Winery", "Not tried", null, "Tasted"),
    BEERS("beers", "Beers", "Brewery", "Not tried", null, "Tasted"),
    LINKS("links", "Links", "Site", "Unread", null, "Read"),
    PLACES("places", "Places", "Location", "Want to go", null, "Visited"),
    ;

    /** The statuses this category offers, in order. */
    val statuses: List<ItemStatus>
        get() = if (inProgressLabel == null) listOf(ItemStatus.PLANNED, ItemStatus.COMPLETED) else ItemStatus.entries

    fun statusLabel(status: ItemStatus): String = when (status) {
        ItemStatus.PLANNED -> plannedLabel
        ItemStatus.IN_PROGRESS -> inProgressLabel ?: status.genericLabel
        ItemStatus.COMPLETED -> completedLabel
        ItemStatus.DROPPED -> status.genericLabel
    }

    companion object {
        /** Unknown keys (e.g. from a newer app version) read as links, the most generic category. */
        fun fromKey(key: String): Category = entries.firstOrNull { it.key == key } ?: LINKS
    }
}

/** A list is either about one [Category] or "mixed" (each item carries its own category). */
sealed interface ListType {
    val key: String
    val label: String

    data class Single(val category: Category) : ListType {
        override val key get() = category.key
        override val label get() = category.label
    }

    data object Mixed : ListType {
        override val key = "mixed"
        override val label = "Mixed"
    }

    companion object {
        val all: List<ListType> = Category.entries.map { Single(it) } + Mixed
        fun fromKey(key: String): ListType = if (key == Mixed.key) Mixed else Single(Category.fromKey(key))
    }
}

enum class ItemStatus(val key: String, val genericLabel: String) {
    PLANNED("planned", "Not started"),
    IN_PROGRESS("in_progress", "In progress"),
    COMPLETED("completed", "Completed"),
    /** Given up on. Counts as neither done nor active in list progress. */
    DROPPED("dropped", "Dropped"),
    ;

    companion object {
        fun fromKey(key: String): ItemStatus = entries.firstOrNull { it.key == key } ?: PLANNED
    }
}
