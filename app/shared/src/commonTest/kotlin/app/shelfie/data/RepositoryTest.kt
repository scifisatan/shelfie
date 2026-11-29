package app.shelfie.data

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.async.coroutines.awaitAsOne
import app.shelfie.model.Category
import app.shelfie.model.ItemDraft
import app.shelfie.model.ItemFilter
import app.shelfie.model.ItemOrdering
import app.shelfie.model.ItemStatus
import app.shelfie.model.ListType
import app.shelfie.model.SortMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RepositoryTest {

    private fun withEnv(block: suspend TestEnv.() -> Unit) = runTest {
        val driver = createTestDriver() ?: return@runTest // no in-memory driver on this platform
        try {
            TestEnv(driver).block()
        } finally {
            driver.close()
        }
    }

    private suspend fun TestEnv.db() = databases.get()

    @Test
    fun foldersAndListsWithCounts() = withEnv {
        val folder = folders.createFolder("Watchlists")
        val movies = lists.createList("Movies 2026", ListType.Single(Category.MOVIES), folder)
        val mixed = lists.createList("Gifts", ListType.Mixed)
        items.addItem(movies, ItemDraft("Dune: Part Two", Category.MOVIES))
        items.addItem(movies, ItemDraft("Arrival", Category.MOVIES))

        val all = lists.observeLists().first()
        assertEquals(2L, all.first { it.id == movies }.itemCount)
        assertEquals(ListType.Mixed, all.first { it.id == mixed }.type)
        assertEquals(1L, folders.observeFolders().first().single().listCount)
    }

    @Test
    fun writesBumpUpdatedAtAndMarkDirty() = withEnv {
        val list = lists.createList("Books", ListType.Single(Category.BOOKS))
        val id = items.addItem(list, ItemDraft("Piranesi", Category.BOOKS))
        db().itemQueries.selectDirty().awaitAsList().forEach { /* all new rows start dirty */ assertTrue(it.dirty) }

        val before = db().itemQueries.selectById(id).awaitAsOne().updated_at
        items.setNotes(id, "Loved the house")
        val after = db().itemQueries.selectById(id).awaitAsOne()
        assertTrue(after.updated_at > before)
        assertTrue(after.dirty)
        assertEquals("Loved the house", after.notes)
    }

    @Test
    fun deletesAreTombstones() = withEnv {
        val folder = folders.createFolder("Old")
        val list = lists.createList("Games", ListType.Single(Category.GAMES), folder)
        val item = items.addItem(list, ItemDraft("Outer Wilds", Category.GAMES))
        val tag = tags.createTag("favorite")
        tags.addTag(item, tag)

        items.deleteItems(listOf(item))
        val row = db().itemQueries.selectById(item).awaitAsOne()
        assertTrue(row.deleted)
        assertTrue(row.dirty)
        assertNull(items.observeItem(item).first())
        assertTrue(db().tagQueries.selectLink(item, tag).awaitAsOne().deleted)

        folders.deleteFolder(folder)
        assertTrue(db().folderQueries.selectById(folder).awaitAsOne().deleted)
        // Lists in a deleted folder move back to the top level.
        assertNull(lists.observeList(list).first()!!.folderId)

        lists.deleteList(list)
        assertTrue(db().shelfListQueries.selectById(list).awaitAsOne().deleted)
        assertTrue(lists.observeLists().first().isEmpty())
    }

    @Test
    fun statusChangesKeepTimelineDates() = withEnv {
        val list = lists.createList("Films", ListType.Single(Category.MOVIES))
        val id = items.addItem(list, ItemDraft("Perfect Days", Category.MOVIES))
        suspend fun item() = items.observeItem(id).first()!!

        clock.now = 10_000
        items.setStatus(id, ItemStatus.IN_PROGRESS)
        assertEquals(10_000, item().startedAt)
        assertNull(item().completedAt)

        clock.now = 20_000
        items.setStatus(id, ItemStatus.COMPLETED)
        assertEquals(10_000, item().startedAt) // first start is kept
        assertEquals(20_000, item().completedAt)
        items.setStatus(id, ItemStatus.COMPLETED) // no-op: unchanged
        assertEquals(20_000, item().completedAt)

        clock.now = 30_000
        items.setStatus(id, ItemStatus.IN_PROGRESS) // reopened: off the finished part of the timeline
        assertNull(item().completedAt)
        assertEquals(10_000, item().startedAt)

        clock.now = 40_000
        items.setStatus(id, ItemStatus.COMPLETED) // re-completion overwrites
        assertEquals(40_000, item().completedAt)
        items.setRating(id, 4.4) // rounds to 4.5
        assertEquals(4.5, item().rating)

        items.setStatus(id, ItemStatus.DROPPED)
        assertNull(item().completedAt)
        assertEquals(10_000, item().startedAt)
        assertTrue(items.observeTimeline().first().isEmpty()) // dropped items aren't on the timeline

        // Hand edits from item detail.
        items.setStatus(id, ItemStatus.COMPLETED)
        items.setCompletedAt(id, 5_000)
        items.setStartedAt(id, 1_000)
        assertEquals(5_000, item().completedAt)
        assertEquals(1_000, item().startedAt)
        assertTrue(db().itemQueries.selectById(id).awaitAsOne().dirty)
        assertEquals(listOf(id), items.observeTimeline().first().map { it.id })
    }

    @Test
    fun tagsAcrossListsAndRevivedLinks() = withEnv {
        val a = lists.createList("Books", ListType.Single(Category.BOOKS))
        val b = lists.createList("Anime", ListType.Single(Category.ANIME))
        val book = items.addItem(a, ItemDraft("The Left Hand of Darkness", Category.BOOKS))
        val show = items.addItem(b, ItemDraft("Frieren", Category.ANIME))
        val tag = tags.createTag("Comfort")
        assertEquals(tag, tags.createTag("comfort")) // same name, same tag

        tags.setItemTags(book, setOf(tag))
        tags.addTag(show, tag)
        assertEquals(setOf(book, show), tags.observeItemsForTag(tag).first().map { it.item.id }.toSet())
        assertEquals(2L, tags.observeTags().first().single().itemCount)

        tags.removeTag(show, tag)
        tags.addTag(show, tag) // revives the tombstoned link instead of violating the unique index
        assertEquals(1, db().tagQueries.selectLinksForList(b).awaitAsList().size)
        assertEquals(mapOf(show to setOf(tag)), items.observeTagLinks(b).first())
    }

    @Test
    fun bulkMoveReorderAndSearch() = withEnv {
        val from = lists.createList("Inbox", ListType.Mixed)
        val to = lists.createList("Wines", ListType.Single(Category.WINES))
        val x = items.addItem(from, ItemDraft("Barolo", Category.WINES, subtitle = "Vietti"))
        val y = items.addItem(from, ItemDraft("Rioja", Category.WINES))
        val z = items.addItem(from, ItemDraft("Beaujolais", Category.WINES))
        items.setNotes(z, "Great with roast chicken")

        items.reorderItems(from, listOf(z, x, y))
        assertEquals(listOf(z, x, y), ItemOrdering.apply(items.observeItems(from).first(), SortMode.MANUAL).map { it.id })

        items.moveItems(listOf(x, y), to)
        assertEquals(listOf(z), items.observeItems(from).first().map { it.id })
        assertEquals(setOf(x, y), items.observeItems(to).first().map { it.id }.toSet())

        assertEquals(listOf(z), items.search("chicken").first().map { it.item.id }) // notes are searchable
        assertEquals(listOf(x), items.search("viett").first().map { it.item.id }) // creator too
    }

    @Test
    fun sortingAndFiltering() = withEnv {
        val list = lists.createList("Games", ListType.Single(Category.GAMES))
        val a = items.addItem(list, ItemDraft("Celeste", Category.GAMES, year = 2018))
        val b = items.addItem(list, ItemDraft("Hades", Category.GAMES, year = 2020))
        val c = items.addItem(list, ItemDraft("Animal Well", Category.GAMES, year = 2024))
        items.setStatus(b, ItemStatus.COMPLETED)
        items.setRating(b, 5.0)
        items.setStatus(a, ItemStatus.COMPLETED)
        items.setRating(a, 3.5)
        items.setPinned(c, true)
        val tag = tags.createTag("indie")
        tags.addTag(a, tag)

        val all = items.observeItems(list).first()
        val links = items.observeTagLinks(list).first()
        // Pinned first, then by the chosen sort.
        assertEquals(listOf(c, a, b), ItemOrdering.apply(all, SortMode.TITLE).map { it.id })
        assertEquals(listOf(c, b, a), ItemOrdering.apply(all, SortMode.RATING).map { it.id })
        assertEquals(listOf(c, b, a), ItemOrdering.apply(all, SortMode.RELEASE_YEAR).map { it.id })
        assertEquals(listOf(c, a, b), ItemOrdering.apply(all, SortMode.COMPLETION).map { it.id })
        assertEquals(
            listOf(a, b),
            ItemOrdering.apply(all, SortMode.TITLE, ItemFilter(statuses = setOf(ItemStatus.COMPLETED))).map { it.id },
        )
        assertEquals(listOf(a), ItemOrdering.apply(all, SortMode.TITLE, ItemFilter(tagIds = setOf(tag)), links).map { it.id })

        lists.setSort(list, SortMode.RATING)
        assertEquals(SortMode.RATING, lists.observeList(list).first()!!.sort)
    }

    @Test
    fun listCountsLeaveDroppedOutOfProgress() = withEnv {
        val list = lists.createList("Shows", ListType.Single(Category.TV))
        val ids = listOf("Severance", "Lost", "Dark", "Fargo").map { items.addItem(list, ItemDraft(it, Category.TV)) }
        items.setStatus(ids[0], ItemStatus.COMPLETED)
        items.setStatus(ids[1], ItemStatus.DROPPED)
        items.setStatus(ids[2], ItemStatus.IN_PROGRESS)

        val counts = lists.observeList(list).first()!!
        assertEquals(4L, counts.itemCount)
        assertEquals(1L, counts.completedCount)
        assertEquals(1L, counts.droppedCount)
        assertEquals(1f / 3f, counts.progress)

        // Dropping doesn't set a completion time.
        assertNull(items.observeItem(ids[1]).first()!!.completedAt)
    }

    @Test
    fun statusesACategoryDoesNotHaveAreIgnored() = withEnv {
        val list = lists.createList("Mixed", ListType.Mixed)
        val wine = items.addItem(list, ItemDraft("Barolo", Category.WINES))
        val film = items.addItem(list, ItemDraft("Arrival", Category.MOVIES))

        items.setStatus(listOf(wine, film), ItemStatus.DROPPED) // bulk change on a mixed list
        assertEquals(ItemStatus.PLANNED, items.observeItem(wine).first()!!.status)
        assertEquals(ItemStatus.DROPPED, items.observeItem(film).first()!!.status)
    }

}
