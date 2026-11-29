package app.shelfie.data.remote

import app.shelfie.data.remote.providers.AniListProvider
import app.shelfie.data.remote.providers.BoardGameGeekProvider
import app.shelfie.data.remote.providers.ITunesProvider
import app.shelfie.data.remote.providers.OpenLibraryProvider
import app.shelfie.data.remote.providers.PhotonProvider
import app.shelfie.data.remote.providers.RawgProvider
import app.shelfie.data.remote.providers.TmdbProvider
import app.shelfie.data.remote.providers.TvMazeProvider
import app.shelfie.model.Category
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Adapter parsing against recorded responses. No live network: every request goes to a MockEngine. */
class ProviderAdapterTest {

    private val requests = mutableListOf<HttpRequestData>()

    private fun http(
        routing: ProviderRouting = ProviderRouting(),
        contentType: String = "application/json",
        respond: (HttpRequestData) -> String,
    ): ProviderHttp {
        val engine = MockEngine { request ->
            requests += request
            respond(respond(request), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, contentType))
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(providerJson) }
            expectSuccess = true
        }
        return ProviderHttp(client, routing)
    }

    @Test
    fun openLibrarySearchAndRedirectedDetails() = runTest {
        val provider = OpenLibraryProvider(
            http { req ->
                when {
                    req.url.encodedPath == "/search.json" -> Fixtures.OPEN_LIBRARY_SEARCH
                    req.url.encodedPath == "/works/OL893415W.json" -> Fixtures.OPEN_LIBRARY_REDIRECT
                    req.url.encodedPath == "/works/OL893414W.json" -> Fixtures.OPEN_LIBRARY_WORK
                    else -> error("unexpected ${req.url}")
                }
            },
        )
        val hits = provider.search("dune", Category.BOOKS)
        assertEquals(2, hits.size)
        val dune = hits.first()
        assertEquals("OL893414W", dune.externalId)
        assertEquals("Dune", dune.title)
        assertEquals("Frank Herbert", dune.creator)
        assertEquals(1965, dune.year)
        assertEquals("https://covers.openlibrary.org/b/id/11481354-L.jpg", dune.imageUrl)
        assertEquals(592, dune.metadata.pageCount)
        assertTrue(dune.metadata.genres.none { ':' in it }, "list markers like nyt:... are dropped")
        assertEquals("dune", requests.first().url.parameters["q"])

        // The old work id answers with a redirect record; details follow it to the surviving work.
        val details = provider.details("OL893415W", Category.BOOKS)!!
        assertEquals("OL893414W", details.externalId)
        assertTrue(details.description!!.startsWith("Set on the desert planet Arrakis"))
        assertEquals("key:/works/OL893414W", requests.last().url.parameters["q"])
        assertEquals(592, details.metadata.pageCount)
    }

    @Test
    fun aniListSearchAndDetails() = runTest {
        val provider = AniListProvider(
            http { req ->
                val body = (req.body as TextContent).text
                if ("Page(perPage" in body) Fixtures.ANILIST_SEARCH else Fixtures.ANILIST_DETAILS
            },
        )
        val hits = provider.search("frieren", Category.ANIME)
        val first = hits.first()
        assertEquals("154587", first.externalId)
        assertEquals("Frieren: Beyond Journey’s End", first.title, "English title preferred")
        assertEquals("MADHOUSE", first.creator)
        assertEquals(2023, first.year)
        assertEquals(28, first.metadata.episodeCount)
        assertEquals("TV series", first.metadata.format)
        assertTrue("\"type\":\"ANIME\"" in (requests.first().body as TextContent).text)
        assertEquals("Sousou no Frieren 3rd Season", hits[1].title, "falls back to romaji")

        val details = provider.details("154587", Category.ANIME)!!
        assertEquals(9.0, details.metadata.providerRating)
        assertEquals(24, details.metadata.runtimeMinutes)
        assertEquals(listOf("Adventure", "Drama", "Fantasy"), details.metadata.genres)
        assertFalse(details.description!!.contains("<br>"), "HTML is stripped")
        assertEquals("https://anilist.co/anime/154587", details.link)
    }

    @Test
    fun tvMazeSearchAndSeasons() = runTest {
        val provider = TvMazeProvider(
            http { req -> if (req.url.encodedPath == "/search/shows") Fixtures.TVMAZE_SEARCH else Fixtures.TVMAZE_SHOW },
        )
        val hit = provider.search("severance", Category.TV).first()
        assertEquals("44933", hit.externalId)
        assertEquals(2022, hit.year)
        assertEquals("Apple TV", hit.creator)
        assertEquals("https://static.tvmaze.com/uploads/images/original_untouched/548/1371406.jpg", hit.imageUrl)

        val details = provider.details("44933", Category.TV)!!
        assertEquals(listOf("seasons", "episodes"), requests.last().url.parameters.getAll("embed[]"))
        assertEquals(2, details.seasons.size)
        assertEquals(3, details.seasons[0].episodes.size)
        assertEquals("Good News About Hell", details.seasons[0].episodes[0].title)
        assertEquals(2, details.seasons[1].episodes.size, "specials without a number are skipped")
        assertEquals(2, details.metadata.seasonCount)
        assertFalse(details.description!!.contains("<p>"))
    }

    @Test
    fun iTunesAlbumsAndPodcasts() = runTest {
        // iTunes serves JSON as text/javascript.
        val provider = ITunesProvider(
            http(contentType = "text/javascript; charset=utf-8") { req ->
                if (req.url.parameters["entity"] == "podcast") Fixtures.ITUNES_PODCASTS else Fixtures.ITUNES_ALBUMS
            },
        )
        val album = provider.search("rumours", Category.ALBUMS).first()
        assertEquals("594061854", album.externalId)
        assertEquals("Rumours", album.title)
        assertEquals("Fleetwood Mac", album.creator)
        assertEquals(1977, album.year)
        assertTrue(album.imageUrl!!.endsWith("/600x600bb.jpg"))
        assertEquals(11, album.metadata.trackCount)
        assertEquals("https://music.apple.com/us/album/rumours/594061854", album.link)

        val podcast = provider.search("serial", Category.PODCASTS).first()
        assertEquals(Category.PODCASTS, podcast.category)
        assertEquals("Serial", podcast.title)
        assertEquals(128, podcast.metadata.episodeCount)
        assertNull(podcast.metadata.trackCount)
        assertEquals("podcast", requests.last().url.parameters["media"])
    }

    @Test
    fun photonPlaces() = runTest {
        val provider = PhotonProvider(http { Fixtures.PHOTON })
        val places = provider.search("eiffel tower", Category.PLACES)
        val first = places.first()
        assertEquals("W909515324", first.externalId)
        assertEquals("Eiffel Tower", first.title)
        assertEquals("Hanover, United States", first.creator)
        assertEquals(37.8399146, first.metadata.latitude)
        assertEquals("https://www.openstreetmap.org/way/909515324", first.link)
        assertNull(first.imageUrl)
        assertEquals("10", requests.first().url.parameters["limit"])
        assertFalse(provider.supportsDetails)
        assertEquals(3, provider.minQueryLength)
    }

    @Test
    fun tmdbMoviesWithV3Key() = runTest {
        val provider = TmdbProvider(
            http { req -> if (req.url.encodedPath.startsWith("/3/search")) Fixtures.TMDB_SEARCH_MOVIE else Fixtures.TMDB_MOVIE },
            apiKey = "test-v3-key",
        )
        val hits = provider.search("dune", Category.MOVIES)
        assertEquals("438631", hits[0].externalId)
        assertEquals(2021, hits[0].year)
        assertEquals("https://image.tmdb.org/t/p/w500/d5NXSklXo0qyIYkgV94XAgMIckC.jpg", hits[0].imageUrl)
        assertNull(hits[1].imageUrl)
        assertNull(hits[1].metadata.providerRating, "no votes, no rating")
        assertEquals("test-v3-key", requests.first().url.parameters["api_key"])
        assertNull(requests.first().headers[HttpHeaders.Authorization])

        val movie = provider.details("438631", Category.MOVIES)!!
        assertEquals("Denis Villeneuve", movie.creator)
        assertEquals(155, movie.metadata.runtimeMinutes)
        assertEquals(7.8, movie.metadata.providerRating)
        assertEquals(listOf("Max"), movie.metadata.watchProviders)
        assertEquals("Paul Atreides & family travel to Arrakis.", movie.description)
        assertEquals("credits,watch/providers", requests.last().url.parameters["append_to_response"])
    }

    @Test
    fun tmdbTvWithBearerTokenFetchesSeasons() = runTest {
        val provider = TmdbProvider(
            http { req ->
                val append = req.url.parameters["append_to_response"].orEmpty()
                when {
                    req.url.encodedPath.startsWith("/3/search") -> Fixtures.TMDB_SEARCH_TV
                    append.startsWith("season/") -> Fixtures.TMDB_TV_SEASONS
                    else -> Fixtures.TMDB_TV
                }
            },
            apiKey = "eyJ-test-token",
        )
        val hit = provider.search("severance", Category.TV).single()
        assertEquals("Severance", hit.title)
        assertEquals("Bearer eyJ-test-token", requests.first().headers[HttpHeaders.Authorization])
        assertNull(requests.first().url.parameters["api_key"])

        val tv = provider.details("95396", Category.TV)!!
        assertEquals("season/1,season/2", requests.last().url.parameters["append_to_response"])
        assertEquals("Dan Erickson", tv.creator)
        assertEquals("Apple TV+", tv.metadata.network)
        assertEquals(2, tv.metadata.seasonCount)
        assertEquals(19, tv.metadata.episodeCount)
        assertEquals(listOf(2, 1), tv.seasons.map { it.episodes.size })
        assertEquals("Half Loop", tv.seasons[0].episodes[1].title)
        assertEquals(9, tv.seasons[0].episodeCount)
    }

    @Test
    fun keyedProvidersAreUnavailableWithoutKeys() = runTest {
        val tmdb = TmdbProvider(http { error("no request expected") }, apiKey = "")
        val rawg = RawgProvider(http { error("no request expected") }, apiKey = "  ")
        assertFalse(tmdb.available)
        assertFalse(rawg.available)
        assertFailsWith<ProviderUnavailableException> { tmdb.search("dune", Category.MOVIES) }
        assertFailsWith<ProviderUnavailableException> { rawg.search("hades", Category.GAMES) }
        assertTrue(requests.isEmpty())

        val bgg = BoardGameGeekProvider()
        assertEquals(ProviderAuth.BROKERED_TOKEN, bgg.auth)
        assertFalse(bgg.available)

        // TV falls back to TVmaze when TMDB has no key; movies have no provider left.
        val registry = ProviderRegistry(listOf(tmdb, TvMazeProvider(http { "[]" }), bgg))
        assertEquals(listOf("tvmaze"), registry.forCategory(Category.TV).map { it.id })
        assertTrue(registry.forCategory(Category.MOVIES).isEmpty())
        assertEquals(listOf("tmdb"), registry.allFor(Category.MOVIES).map { it.id })
    }

    @Test
    fun rawgGoesThroughTheProxyOnlyWhenRouted() = runTest {
        val direct = RawgProvider(http { Fixtures.RAWG_SEARCH }, apiKey = "test-rawg")
        val games = direct.search("hades", Category.GAMES)
        assertEquals("https://api.rawg.io/api/games", requests.last().url.toString().substringBefore('?'))
        assertEquals("test-rawg", requests.last().url.parameters["key"])
        val hades = games.first()
        assertEquals("274755", hades.externalId)
        assertEquals(8.8, hades.metadata.providerRating, "RAWG rates out of 5")
        assertEquals(listOf("PC", "Nintendo Switch"), hades.metadata.platforms)
        assertEquals("93", hades.metadata.extras["Metacritic"])
        assertNull(games[1].metadata.providerRating)

        val web = RawgProvider(
            http(ProviderRouting("http://localhost:8787", setOf(RawgProvider.ID))) { Fixtures.RAWG_GAME },
            apiKey = "test-rawg",
        )
        val game = web.details("274755", Category.GAMES)!!
        assertEquals("http://localhost:8787/v1/proxy/rawg/api/games/274755", requests.last().url.toString().substringBefore('?'))
        assertEquals("Supergiant Games", game.creator)
        assertEquals("Defy the god of the dead.", game.description)
        assertEquals("Supergiant Games", game.metadata.extras["Publisher"])

        // Other providers stay direct even when the proxy is configured.
        val routing = ProviderRouting("http://localhost:8787", setOf(RawgProvider.ID))
        assertEquals("https://api.tvmaze.com/search/shows", routing.url(TvMazeProvider.ID, TvMazeProvider.ORIGIN, "/search/shows"))
    }

    @Test
    fun htmlToPlainText() {
        assertEquals("One\nTwo & three", "<p>One<br/>Two &amp; three</p>".plainText())
        assertNull("<p> </p>".plainText())
        assertEquals(2022, yearOf("2022-02-18T12:00:00Z"))
        assertNull(yearOf(""))
    }
}
