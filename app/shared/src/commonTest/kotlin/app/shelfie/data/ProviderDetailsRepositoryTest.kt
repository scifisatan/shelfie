package app.shelfie.data

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.async.coroutines.awaitAsOne
import app.shelfie.data.remote.MetadataProvider
import app.shelfie.data.remote.ProviderAuth
import app.shelfie.data.remote.ProviderRegistry
import app.shelfie.data.remote.ProviderResult
import app.shelfie.model.Category
import app.shelfie.model.EpisodeInfo
import app.shelfie.model.ItemDraft
import app.shelfie.model.ItemMetadata
import app.shelfie.model.ItemStatus
import app.shelfie.model.ListType
import app.shelfie.model.SeasonInfo
import app.shelfie.ui.add.ProviderSearchViewModel
import app.shelfie.ui.item.metadataRows
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProviderDetailsRepositoryTest {

    private fun withEnv(block: suspend TestEnv.(TestScope) -> Unit) = runTest {
        val driver = createTestDriver() ?: return@runTest
        try {
            TestEnv(driver).block(this)
        } finally {
            driver.close()
        }
    }

    private fun show(seasons: List<SeasonInfo>) = ProviderResult(
        provider = "tvmaze", externalId = "44933", category = Category.TV, title = "Severance",
        creator = "Apple TV", year = 2022, imageUrl = "https://img/sev.jpg", link = "https://tvmaze/sev",
        description = "Office workers.", metadata = ItemMetadata(genres = listOf("Drama"), seasonCount = seasons.size),
        seasons = seasons,
    )

    private fun season(n: Int, vararg titles: String) = SeasonInfo(
        number = n, episodeCount = titles.size,
        episodes = titles.mapIndexed { i, t -> EpisodeInfo(n, i + 1, t, "2022-0$n-1${i}", 50) },
    )

    @Test
    fun duplicatesByProviderIdOrTitle() = withEnv {
        val list = lists.createList("Shows", ListType.Single(Category.TV))
        val other = lists.createList("Other", ListType.Single(Category.TV))
        items.addItem(list, show(emptyList()).toDraft())
        items.addItem(list, ItemDraft("Andor", Category.TV, year = 2022))

        assertNotNull(items.findDuplicate(list, show(emptyList()).toDraft().copy(title = "Renamed")), "same provider id")
        assertNotNull(items.findDuplicate(list, ItemDraft("  andor ", Category.TV)), "title match ignores case and spaces")
        assertNull(items.findDuplicate(list, ItemDraft("Andor", Category.TV, year = 2030)), "different year is a different item")
        assertNull(items.findDuplicate(other, show(emptyList()).toDraft()), "other lists don't count")
    }

    @Test
    fun providerAddStoresMetadataAndRefreshKeepsUserFields() = withEnv { scope ->
        val list = lists.createList("Shows", ListType.Single(Category.TV))
        val provider = FakeProvider(show(listOf(season(1, "Good News About Hell", "Half Loop"))))
        val service = MetadataService(ProviderRegistry(listOf(provider)), items, scope)

        val searchHit = show(emptyList()).copy(description = null, metadata = ItemMetadata(providerRating = 7.7))
        val added = service.add(list, searchHit)
        assertIs<AddOutcome.Added>(added)
        assertIs<AddOutcome.Duplicate>(service.add(list, searchHit), "adding twice is detected")
        scope.testScheduler.advanceUntilIdle() // background details fetch

        val id = added.itemId
        items.setStatus(id, ItemStatus.IN_PROGRESS)
        items.setNotes(id, "Season 2 next")
        var item = items.observeItem(id).first()!!
        assertEquals("Office workers.", item.description)
        assertEquals(listOf("Drama"), item.metadata!!.genres)
        assertEquals(7.7, item.metadata!!.providerRating, "search metadata survives a details merge")
        assertNotNull(item.detailsFetchedAt)
        assertEquals(1, provider.detailCalls)

        // Refresh: provider fields update, user fields stay, seasons upsert with stable episode ids.
        val firstIds = items.observeSeasons(id).first().single().episodes.map { it.id }
        provider.result = show(listOf(season(1, "Good News About Hell (Pilot)", "Half Loop"), season(2, "Hello, Ms. Cobel")))
        service.refresh(item)
        item = items.observeItem(id).first()!!
        assertEquals(ItemStatus.IN_PROGRESS, item.status)
        assertEquals("Season 2 next", item.notes)
        val seasons = items.observeSeasons(id).first()
        assertEquals(listOf(1, 2), seasons.map { it.number })
        assertEquals(firstIds, seasons[0].episodes.map { it.id })
        assertEquals("Good News About Hell (Pilot)", seasons[0].episodes[0].title)

        // A season the provider dropped becomes a tombstone (with its episodes), not a hard delete.
        provider.result = show(listOf(season(1, "Good News About Hell (Pilot)", "Half Loop")))
        service.refresh(item)
        assertEquals(listOf(1), items.observeSeasons(id).first().map { it.number })
        val db = databases.get()
        assertEquals(1L, db.tvSeasonQueries.selectAllSeasons(id).awaitAsList().count { it.deleted }.toLong())
        assertTrue(db.tvSeasonQueries.selectAllEpisodes(id).awaitAsList().filter { it.season_number == 2L }.all { it.deleted && it.dirty })

        // Deleting the item tombstones its TV structure too.
        items.deleteItems(listOf(id))
        assertTrue(db.tvSeasonQueries.selectAllEpisodes(id).awaitAsList().all { it.deleted })
        assertEquals(0L, db.itemQueries.selectByList(list).awaitAsList().size.toLong())
    }

    @Test
    fun searchResultsAreMarkedWhenAlreadyInList() = withEnv {
        val list = lists.createList("Shows", ListType.Single(Category.TV))
        items.addItem(list, show(emptyList()).toDraft())
        val current = items.observeItems(list).first()
        assertNotNull(ProviderSearchViewModel.duplicateOf(show(emptyList()), current))
        assertNull(ProviderSearchViewModel.duplicateOf(show(emptyList()).copy(externalId = "1", title = "Andor"), current))
    }

    @Test
    fun metadataRowsPerCategory() = withEnv {
        val list = lists.createList("Shows", ListType.Single(Category.TV))
        val id = items.addItem(list, show(emptyList()).toDraft())
        items.applyProviderDetails(id, show(listOf(season(1, "A"))).copy(metadata = ItemMetadata(seasonCount = 1, episodeCount = 9, runtimeMinutes = 50, providerRating = 8.4, network = "Apple TV+")))
        val rows = metadataRows(items.observeItem(id).first()!!, "TVmaze").associate { it.label to it.value }
        assertEquals("9", rows["Episodes"])
        assertEquals("50 min", rows["Episode length"])
        assertEquals("8.4/10 on TVmaze", rows["Rating"])
        assertEquals("Apple TV+", rows["Network"])
        assertEquals("Drama", rows["Genres"], "merged from the earlier metadata")
        assertEquals(1L, databases.get().tvSeasonQueries.selectSeasons(id).awaitAsList().size.toLong())
        assertEquals(0L, databases.get().itemQueries.selectById(id).awaitAsOne().let { if (it.metadata == null) 1L else 0L })
    }

    private class FakeProvider(var result: ProviderResult) : MetadataProvider {
        var detailCalls = 0
        override val id = "tvmaze"
        override val displayName = "TVmaze"
        override val categories = setOf(Category.TV)
        override val auth = ProviderAuth.NONE
        override suspend fun search(query: String, category: Category) = listOf(result)
        override suspend fun details(externalId: String, category: Category): ProviderResult {
            detailCalls++
            return result
        }
    }
}
