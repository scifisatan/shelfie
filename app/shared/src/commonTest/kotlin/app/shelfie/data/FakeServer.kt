package app.shelfie.data

import app.shelfie.data.db.DatabaseProvider
import app.shelfie.data.remote.ApiConfig
import app.shelfie.data.remote.ShelfieApi
import app.shelfie.data.remote.apiJson
import app.shelfie.model.CatalogItem
import app.shelfie.model.CategoriesResponse
import app.shelfie.model.SearchResponse
import app.shelfie.util.WallClock
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json

/** A stand-in for the Shelfie Worker behind a Ktor MockEngine. No real network in tests. */
class FakeServer(private val clock: WallClock = WallClock.System) {
    var online = true
    var item: CatalogItem? = null
    var search: SearchResponse? = null
    var categories: CategoriesResponse = CatalogRepository.DEFAULT_CATEGORIES
    var cacheHeader = "miss"
    var errorStatus: Int? = null
    var itemCalls = 0
    val requests = mutableListOf<HttpRequestData>()

    val client = HttpClient(
        MockEngine { request ->
            requests += request
            if (!online) throw FetchFailed()
            errorStatus?.let {
                return@MockEngine respond(
                    """{"error":"provider_unavailable","message":"TMDB is not configured on the server. Add items manually."}""",
                    HttpStatusCode.fromValue(it), headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            val path = request.url.encodedPath
            val body = when {
                path == "/v1/categories" -> apiJson.encodeToString(CategoriesResponse.serializer(), categories)
                path == "/v1/search" -> apiJson.encodeToString(SearchResponse.serializer(), search!!)
                path.startsWith("/v1/items/") -> { itemCalls++; apiJson.encodeToString(CatalogItem.serializer(), item!!) }
                else -> error("unexpected $path")
            }
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType to listOf("application/json"), "x-shelfie-cache" to listOf(cacheHeader)))
        },
    ) {
        install(ContentNegotiation) { json(apiJson) }
    }

    val api = ShelfieApi(client, ApiConfig("http://worker.test"))
    fun catalog(databases: DatabaseProvider) = CatalogRepository(api, databases, clock)
}

/** What Ktor raises on the web when fetch() fails: a Throwable that is not an Exception (JsError). */
class FetchFailed : Throwable("Failed to fetch")
