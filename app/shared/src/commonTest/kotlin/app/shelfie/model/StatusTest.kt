package app.shelfie.model

import kotlin.test.Test
import kotlin.test.assertEquals

class StatusTest {
    @Test
    fun categoriesWithoutInBetweenStateOfferOnlyTwoStatuses() {
        for (c in listOf(Category.WINES, Category.BEERS, Category.PLACES, Category.LINKS)) {
            assertEquals(listOf(ItemStatus.PLANNED, ItemStatus.COMPLETED), c.statuses, c.key)
        }
        for (c in listOf(Category.MOVIES, Category.TV, Category.ANIME, Category.BOOKS, Category.MANGA, Category.GAMES, Category.PODCASTS, Category.ALBUMS)) {
            assertEquals(ItemStatus.entries, c.statuses, c.key)
            assertEquals("Dropped", c.statusLabel(ItemStatus.DROPPED))
        }
    }

    @Test
    fun categoryLabels() {
        fun labels(c: Category) = c.statuses.map(c::statusLabel)
        assertEquals(listOf("Not started", "Watching", "Watched", "Dropped"), labels(Category.TV))
        assertEquals(listOf("Not started", "Reading", "Read", "Dropped"), labels(Category.MANGA))
        assertEquals(listOf("Not started", "Playing", "Played", "Dropped"), labels(Category.GAMES))
        assertEquals(listOf("Not started", "Listening", "Listened", "Dropped"), labels(Category.PODCASTS))
        assertEquals(listOf("Not tried", "Tasted"), labels(Category.WINES))
        assertEquals(listOf("Want to go", "Visited"), labels(Category.PLACES))
        assertEquals(listOf("Unread", "Read"), labels(Category.LINKS))
    }

    @Test
    fun listProgressLeavesDroppedOut() {
        val list = ShelfList("l", null, "Films", ListType.Single(Category.MOVIES), SortMode.MANUAL, 0,
            itemCount = 10, completedCount = 4, droppedCount = 2)
        assertEquals(8, list.activeCount)
        assertEquals(0.5f, list.progress)
        val allDropped = list.copy(itemCount = 2, completedCount = 0, droppedCount = 2)
        assertEquals(0f, allDropped.progress)
    }

    @Test
    fun completionSortPutsDroppedAfterCompleted() {
        val items = listOf(
            testItem("planned"), testItem("dropped", status = ItemStatus.DROPPED),
            testItem("watching", status = ItemStatus.IN_PROGRESS), testItem("done", status = ItemStatus.COMPLETED, completedAt = 5),
        )
        assertEquals(listOf("done", "dropped", "watching", "planned"), ItemOrdering.apply(items, SortMode.COMPLETION).map { it.id })
    }

    @Test
    fun statusFilterCanSelectDropped() {
        val items = listOf(testItem("a"), testItem("b", status = ItemStatus.DROPPED))
        val filtered = ItemOrdering.apply(items, SortMode.TITLE, ItemFilter(statuses = setOf(ItemStatus.DROPPED)))
        assertEquals(listOf("b"), filtered.map { it.id })
    }
}
