package app.shelfie.model

/** What a list (and its items) is about. [key] is the stable value stored in the DB and sent over the wire. */
enum class Category(val key: String, val label: String) {
    MOVIES("movies", "Movies"),
    TV("tv", "TV shows"),
    ANIME("anime", "Anime"),
    BOOKS("books", "Books"),
    GAMES("games", "Video games"),
    BOARD_GAMES("board_games", "Board games"),
    MUSIC("music", "Music"),
    PODCASTS("podcasts", "Podcasts"),
    CUSTOM("custom", "Custom"),
    ;

    companion object {
        fun fromKey(key: String): Category = entries.firstOrNull { it.key == key } ?: CUSTOM
    }
}

enum class ItemStatus(val key: String, val label: String) {
    PLANNED("planned", "Planned"),
    IN_PROGRESS("in_progress", "In progress"),
    COMPLETED("completed", "Completed"),
    DROPPED("dropped", "Dropped"),
    ;

    companion object {
        fun fromKey(key: String): ItemStatus = entries.firstOrNull { it.key == key } ?: PLANNED
    }
}
