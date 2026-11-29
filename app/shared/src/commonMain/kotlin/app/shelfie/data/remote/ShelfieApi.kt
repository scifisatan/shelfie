package app.shelfie.data.remote

import app.shelfie.model.Category
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Where the Cloudflare Worker lives. Platform-specific default (see platformModule). */
data class ApiConfig(val baseUrl: String)

fun createHttpClient(): HttpClient = HttpClient {
    install(ContentNegotiation) {
        json(Json { ignoreUnknownKeys = true; explicitNulls = false })
    }
    expectSuccess = true
}

class ShelfieApi(private val client: HttpClient, private val config: ApiConfig) {
    suspend fun search(category: Category, query: String): SearchResponse =
        client.get("${config.baseUrl}/v1/search") {
            parameter("category", category.key)
            parameter("q", query)
        }.body()
}

@Serializable
data class SearchResponse(
    val category: String,
    val query: String,
    val results: List<SearchResult>,
)

@Serializable
data class SearchResult(
    val externalId: String,
    val source: String,
    val title: String,
    val subtitle: String? = null,
    val imageUrl: String? = null,
    val year: Int? = null,
)
