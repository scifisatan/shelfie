package app.shelfie.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** started_at / completed_at of an item, and how a status change moves them. */
data class TimelineDates(val startedAt: Long?, val completedAt: Long?) {
    companion object {
        /**
         * - In progress: started_at is set the first time (kept if already set).
         * - Completed: completed_at is set to now, overwriting an earlier completion.
         * - Anything else (not started, dropped): completed_at is cleared; started_at is kept.
         */
        fun after(status: ItemStatus, current: TimelineDates, now: Long): TimelineDates = when (status) {
            ItemStatus.IN_PROGRESS -> TimelineDates(current.startedAt ?: now, null)
            ItemStatus.COMPLETED -> TimelineDates(current.startedAt, now)
            ItemStatus.PLANNED, ItemStatus.DROPPED -> TimelineDates(current.startedAt, null)
        }
    }
}

/** A calendar month on the timeline. [month] is 1..12. */
data class TimelineMonth(val year: Int, val month: Int)

data class TimelineEntry(val item: Item, val date: LocalDate)

data class TimelineSection(val month: TimelineMonth, val entries: List<TimelineEntry>)

/** "2026: 32 movies · 12 books", plus the average of the ratings given. */
data class YearSummary(val year: Int, val total: Int, val byCategory: List<Pair<Category, Int>>, val averageRating: Double?)

data class TimelineView(
    /** In progress, most recently started first. */
    val current: List<Item>,
    /** Years with completions, newest first. */
    val years: List<Int>,
    val year: Int?,
    val summary: YearSummary?,
    /** The year's completions by month, newest first; entries newest first within a month. */
    val sections: List<TimelineSection>,
    /** Categories that have anything on the timeline, for the filter chips. */
    val categories: List<Category>,
)

object Timeline {
    /**
     * Builds the timeline from [items] (completed with a date, or in progress). [category] narrows everything;
     * [year] picks the year to show, defaulting to the newest year with completions.
     */
    fun build(items: List<Item>, category: Category?, year: Int?, zone: TimeZone): TimelineView {
        val categories = Category.entries.filter { c -> items.any { it.category == c } }
        val scoped = items.filter { category == null || it.category == category }
        val current = scoped.filter { it.status == ItemStatus.IN_PROGRESS }
            .sortedByDescending { it.startedAt ?: it.lastInteractionAt }
        val done = scoped.mapNotNull { item ->
            val at = item.completedAt
            if (item.status == ItemStatus.COMPLETED && at != null) TimelineEntry(item, dateOf(at, zone)) else null
        }
        val years = done.map { it.date.year }.distinct().sortedDescending()
        val shownYear = year?.takeIf { it in years } ?: years.firstOrNull()
        val inYear = done.filter { it.date.year == shownYear }
            .sortedWith(compareByDescending<TimelineEntry> { it.item.completedAt }.thenBy { it.item.title.lowercase() })
        val sections = inYear.groupBy { TimelineMonth(it.date.year, it.date.month.ordinal + 1) }
            .map { (month, entries) -> TimelineSection(month, entries) }
        return TimelineView(
            current = current,
            years = years,
            year = shownYear,
            summary = shownYear?.let { summary(it, inYear) },
            sections = sections,
            categories = categories,
        )
    }

    fun summary(year: Int, entries: List<TimelineEntry>): YearSummary {
        val byCategory = entries.groupingBy { it.item.category }.eachCount().toList()
            .sortedWith(compareByDescending<Pair<Category, Int>> { it.second }.thenBy { it.first.ordinal })
        val ratings = entries.mapNotNull { it.item.rating }
        return YearSummary(
            year = year,
            total = entries.size,
            byCategory = byCategory,
            averageRating = if (ratings.isEmpty()) null else kotlin.math.floor(ratings.average() * 10 + 0.5) / 10, // half up: 4.25 shows as 4.3
        )
    }

    fun dateOf(millis: Long, zone: TimeZone): LocalDate = Instant.fromEpochMilliseconds(millis).toLocalDateTime(zone).date
}

/** "1 movie", "32 movies", "3 TV shows", "2 anime". */
fun Category.count(n: Int): String {
    val (one, many) = when (this) {
        Category.MOVIES -> "movie" to "movies"
        Category.TV -> "TV show" to "TV shows"
        Category.BOOKS -> "book" to "books"
        Category.GAMES -> "game" to "games"
        Category.BOARD_GAMES -> "board game" to "board games"
        Category.ANIME -> "anime" to "anime"
        Category.MANGA -> "manga" to "manga"
        Category.PODCASTS -> "podcast" to "podcasts"
        Category.ALBUMS -> "album" to "albums"
        Category.WINES -> "wine" to "wines"
        Category.BEERS -> "beer" to "beers"
        Category.LINKS -> "link" to "links"
        Category.PLACES -> "place" to "places"
    }
    return "$n ${if (n == 1) one else many}"
}
