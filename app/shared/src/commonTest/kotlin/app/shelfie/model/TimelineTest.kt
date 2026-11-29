package app.shelfie.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TimelineTest {
    private val zone = TimeZone.UTC

    @Test
    fun timestampRules() {
        val fresh = TimelineDates(null, null)
        assertEquals(TimelineDates(5, null), TimelineDates.after(ItemStatus.IN_PROGRESS, fresh, 5))
        assertEquals(TimelineDates(5, null), TimelineDates.after(ItemStatus.IN_PROGRESS, TimelineDates(5, null), 9)) // kept
        assertEquals(TimelineDates(5, 9), TimelineDates.after(ItemStatus.COMPLETED, TimelineDates(5, null), 9))
        assertEquals(TimelineDates(null, 9), TimelineDates.after(ItemStatus.COMPLETED, fresh, 9)) // straight to done
        assertEquals(TimelineDates(5, 12), TimelineDates.after(ItemStatus.COMPLETED, TimelineDates(5, 9), 12)) // overwrite
        assertEquals(TimelineDates(5, null), TimelineDates.after(ItemStatus.PLANNED, TimelineDates(5, 9), 12))
        assertEquals(TimelineDates(5, null), TimelineDates.after(ItemStatus.DROPPED, TimelineDates(5, 9), 12))
    }

    private fun done(id: String, category: Category, date: LocalDate, rating: Double? = null) =
        testItem(id, category, ItemStatus.COMPLETED, completedAt = noon(date), rating = rating)

    private val items = listOf(
        done("dune", Category.MOVIES, LocalDate(2026, 11, 2), rating = 5.0),
        done("arrival", Category.MOVIES, LocalDate(2026, 11, 20), rating = 4.0),
        done("piranesi", Category.BOOKS, LocalDate(2026, 3, 14), rating = 4.5),
        done("hades", Category.GAMES, LocalDate(2026, 3, 1)),
        done("old", Category.BOOKS, LocalDate(2025, 12, 31)),
        testItem("severance", Category.TV, ItemStatus.IN_PROGRESS, startedAt = 100),
        testItem("frieren", Category.ANIME, ItemStatus.IN_PROGRESS, startedAt = 200),
    )

    @Test
    fun groupsTheNewestYearByMonth() {
        val view = Timeline.build(items, category = null, year = null, zone = zone)
        assertEquals(listOf("frieren", "severance"), view.current.map { it.id }) // most recently started first
        assertEquals(listOf(2026, 2025), view.years)
        assertEquals(2026, view.year)
        assertEquals(listOf(TimelineMonth(2026, 11), TimelineMonth(2026, 3)), view.sections.map { it.month })
        assertEquals(listOf("arrival", "dune"), view.sections[0].entries.map { it.item.id }) // newest first
        assertEquals(listOf("piranesi", "hades"), view.sections[1].entries.map { it.item.id })
        assertEquals(listOf(Category.MOVIES, Category.TV, Category.BOOKS, Category.GAMES, Category.ANIME), view.categories)
    }

    @Test
    fun yearSummary() {
        val summary = Timeline.build(items, null, 2026, zone).summary!!
        assertEquals(4, summary.total)
        assertEquals(listOf(Category.MOVIES to 2, Category.BOOKS to 1, Category.GAMES to 1), summary.byCategory)
        assertEquals(4.5, summary.averageRating) // (5 + 4 + 4.5) / 3, unrated items left out
        assertEquals("2 movies", Category.MOVIES.count(2))
        assertEquals("1 TV show", Category.TV.count(1))

        val old = Timeline.build(items, null, 2025, zone)
        assertEquals(2025, old.year)
        assertNull(old.summary!!.averageRating)

        // Averages round half up to one decimal: (4.5 + 4) / 2 = 4.25 shows as 4.3.
        val pair = listOf(
            testItem("a", Category.MOVIES, ItemStatus.COMPLETED, completedAt = noon(LocalDate(2026, 5, 1)), rating = 4.5),
            testItem("b", Category.WINES, ItemStatus.COMPLETED, completedAt = noon(LocalDate(2026, 5, 2)), rating = 4.0),
        )
        assertEquals(4.3, Timeline.build(pair, null, 2026, zone).summary!!.averageRating)
        assertEquals("5.0", app.shelfie.ui.components.averageText(5.0))
        assertEquals("4.3", app.shelfie.ui.components.averageText(4.25))
    }

    @Test
    fun categoryFilterAndUnknownYear() {
        val books = Timeline.build(items, Category.BOOKS, year = 1999, zone = zone) // unknown year -> newest
        assertEquals(2026, books.year)
        assertEquals(listOf("piranesi"), books.sections.flatMap { s -> s.entries.map { it.item.id } })
        assertEquals(emptyList(), books.current)
        assertEquals(listOf(2026, 2025), books.years)

        val tv = Timeline.build(items, Category.TV, null, zone)
        assertNull(tv.year) // nothing finished, only "Currently"
        assertEquals(listOf("severance"), tv.current.map { it.id })
    }
}
