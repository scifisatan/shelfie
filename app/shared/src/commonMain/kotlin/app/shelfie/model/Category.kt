package app.shelfie.model

/**
 * What an item (and a single-category list) is about. [key] is the stable value stored in the DB
 * and sent over the wire. The verbs drive category-specific labels (watched / read / played ...).
 */
@kotlinx.serialization.Serializable(with = CategorySerializer::class)
enum class Category(
    val key: String,
    val label: String,
    /** Label for the subtitle field: who made it. */
    val creatorLabel: String,
    val plannedLabel: String,
    val inProgressLabel: String,
    val completedLabel: String,
) {
    MOVIES("movies", "Movies", "Director", "Want to watch", "Watching", "Watched"),
    TV("tv", "TV shows", "Network / creator", "Want to watch", "Watching", "Watched"),
    BOOKS("books", "Books", "Author", "Want to read", "Reading", "Read"),
    GAMES("games", "Video games", "Developer", "Want to play", "Playing", "Played"),
    BOARD_GAMES("board_games", "Board games", "Designer", "Want to play", "Playing", "Played"),
    ANIME("anime", "Anime", "Studio", "Want to watch", "Watching", "Watched"),
    MANGA("manga", "Manga", "Author", "Want to read", "Reading", "Read"),
    PODCASTS("podcasts", "Podcasts", "Host", "Want to listen", "Listening", "Listened"),
    ALBUMS("albums", "Albums", "Artist", "Want to listen", "Listening", "Listened"),
    WINES("wines", "Wines", "Winery", "Want to taste", "Tasting", "Tasted"),
    BEERS("beers", "Beers", "Brewery", "Want to taste", "Tasting", "Tasted"),
    LINKS("links", "Links", "Site", "To read", "Reading", "Read"),
    TODOS("todos", "To-dos", "Details", "To do", "Doing", "Done"),
    PLACES("places", "Places", "Location", "Want to visit", "Visiting", "Visited"),
    ;

    fun statusLabel(status: ItemStatus): String = when (status) {
        ItemStatus.PLANNED -> plannedLabel
        ItemStatus.IN_PROGRESS -> inProgressLabel
        ItemStatus.COMPLETED -> completedLabel
    }

    companion object {
        fun fromKey(key: String): Category = entries.firstOrNull { it.key == key } ?: TODOS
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

enum class ItemStatus(val key: String) {
    PLANNED("planned"),
    IN_PROGRESS("in_progress"),
    COMPLETED("completed"),
    ;

    companion object {
        fun fromKey(key: String): ItemStatus = entries.firstOrNull { it.key == key } ?: PLANNED
    }
}
