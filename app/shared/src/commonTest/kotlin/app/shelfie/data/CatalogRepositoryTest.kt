package app.shelfie.data

import app.shelfie.data.remote.ApiException
import app.shelfie.model.CatalogItem
import app.shelfie.model.Category
import app.shelfie.model.ItemMetadata
import app.shelfie.model.SearchResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatalogRepositoryTest {

    private fun withEnv(block: suspend TestEnv.() -> Unit) = runTest {
        val driver = createTestDriver() ?: return@runTest
        try {
            TestEnv(driver).block()
        } finally {
            driver.close()
        }
    }

    private val dune = CatalogItem(
        source = "tmdb", externalId = "438631", category = Category.MOVIES, title = "Dune", year = 2021,
        imageUrl = "https://image.tmdb.org/t/p/w500/d5NX.jpg", metadata = ItemMetadata(providerRating = 7.8),
    )

    @Test
    fun searchParsesServerResponseAndCacheHeader() = withEnv {
        val server = FakeServer(clock).apply {
            search = SearchResponse(Category.MOVIES, "dune", 1, "tmdb", "TMDB", results = listOf(dune))
            cacheHeader = "edge"
        }
        val loaded = server.catalog(databases).search(Category.MOVIES, "  Dune ")
        assertEquals(listOf("Dune"), loaded.value.results.map { it.title })
        assertEquals(Origin.Server("edge"), loaded.origin)
        val url = server.requests.single().url
        assertEquals("/v1/search", url.encodedPath)
        assertEquals("movies", url.parameters["category"])
        assertEquals("Dune", url.parameters["q"])
        assertEquals("1", url.parameters["page"])
    }

    @Test
    fun offlineSearchFallsBackToTheDeviceCache() = withEnv {
        val server = FakeServer(clock).apply { search = SearchResponse(Category.MOVIES, "dune", 1, "tmdb", "TMDB", results = listOf(dune)) }
        val catalog = server.catalog(databases)
        assertNull(catalog.cachedSearch(Category.MOVIES, "dune"))
        catalog.search(Category.MOVIES, "Dune")

        server.online = false
        // Same normalized query: served from the device, marked as such.
        val offline = catalog.search(Category.MOVIES, "  DUNE ")
        assertIs<Origin.Device>(offline.origin)
        assertEquals("Dune", offline.value.results.single().title)
        assertEquals("Dune", catalog.cachedSearch(Category.MOVIES, "dune")!!.value.results.single().title)
        // Never searched before: offline error, so the UI can offer "Add manually".
        assertFailsWith<ApiException.Offline> { catalog.search(Category.MOVIES, "arrival") }
    }

    @Test
    fun itemDetailsAreCachedForOfflineUse() = withEnv {
        val server = FakeServer(clock).apply { item = dune.copy(description = "Spice.") }
        val catalog = server.catalog(databases)
        assertEquals("Spice.", catalog.item("tmdb", "438631", Category.MOVIES).value.description)
        assertEquals("/v1/items/tmdb/438631", server.requests.last().url.encodedPath)
        assertEquals("movies", server.requests.last().url.parameters["category"])
        server.online = false
        val offline = catalog.item("tmdb", "438631", Category.MOVIES)
        assertIs<Origin.Device>(offline.origin)
        assertEquals("Spice.", offline.value.description)
    }

    @Test
    fun serverErrorsCarryTheirMessage() = withEnv {
        val server = FakeServer(clock).apply { errorStatus = 503 }
        val e = assertFailsWith<ApiException.Http> { server.catalog(databases).search(Category.MOVIES, "dune") }
        assertEquals(503, e.status)
        assertEquals("provider_unavailable", e.code)
        assertTrue(e.message!!.contains("TMDB is not configured"))
    }

    @Test
    fun categoriesFallBackToCachedThenDefaults() = withEnv {
        val server = FakeServer(clock)
        server.categories = CatalogRepository.DEFAULT_CATEGORIES.copy(
            categories = CatalogRepository.DEFAULT_CATEGORIES.categories.map {
                if (it.category == Category.GAMES) it.copy(searchable = false, notice = "RAWG is not configured on the server. Add items manually.") else it
            },
        )
        val catalog = server.catalog(databases)
        assertEquals(false, catalog.categories()[Category.GAMES]!!.searchable)
        server.online = false
        assertEquals(false, catalog.categories()[Category.GAMES]!!.searchable, "last known answer is kept")

        val fresh = FakeServer(clock).apply { online = false }.catalog(TestEnv(createTestDriver()!!).databases)
        val defaults = fresh.categories()
        assertEquals(true, defaults[Category.BOOKS]!!.searchable)
        assertEquals(false, defaults[Category.WINES]!!.searchable)
        assertEquals(3, defaults[Category.PLACES]!!.minQueryLength)
    }
}
