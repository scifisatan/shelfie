package app.shelfie.data.remote

import app.shelfie.model.CatalogItem
import app.shelfie.model.CategoriesResponse
import app.shelfie.model.Category
import app.shelfie.model.SearchResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable

/** A response plus where the Worker got it from (`x-shelfie-cache`: edge, d1, miss or stale). */
data class ApiResult<T>(val value: T, val serverCache: String?)

sealed class ApiException(message: String) : Exception(message) {
    /** The Worker could not be reached (offline, DNS, timeout). */
    class Offline(cause: Throwable) : ApiException("Can’t reach the server: ${cause.message ?: cause::class.simpleName}")
    /** The Worker answered with an error status. */
    class Http(val status: Int, val code: String?, message: String) : ApiException(message)
}

@Serializable
private data class ApiError(val error: String? = null, val message: String? = null)

/**
 * The app's only way to reach metadata: the Worker's public search routes. No provider is ever called
 * from the device, and the app holds no provider keys.
 */
class ShelfieApi(private val client: HttpClient, private val config: ApiConfig) {
    private val base get() = config.baseUrl.trimEnd('/')

    suspend fun categories(): ApiResult<CategoriesResponse> = call { client.get("$base/v1/categories") }

    suspend fun search(category: Category, query: String, page: Int = 1): ApiResult<SearchResponse> = call {
        client.get("$base/v1/search") {
            parameter("category", category.key)
            parameter("q", query)
            parameter("page", page)
        }
    }

    suspend fun item(source: String, externalId: String, category: Category): ApiResult<CatalogItem> = call {
        client.get("$base/v1/items/${source.encodeURLPathPart()}/${externalId.encodeURLPathPart()}") {
            parameter("category", category.key)
        }
    }

    /** Title, image and a provider match for a shared link (see backend/src/preview.ts). */
    suspend fun preview(url: String): ApiResult<LinkPreview> = call {
        client.get("$base/v1/preview") { parameter("url", url) }
    }

    /** A published list's name, type and items, for "Add to my shelf" (backend/src/publicLists.ts sharedListJson). */
    suspend fun sharedList(slug: String): ApiResult<SharedList> = call {
        client.get("$base/v1/shared/${slug.encodeURLPathPart()}")
    }

    private suspend inline fun <reified T> call(request: () -> HttpResponse): ApiResult<T> {
        val response = try {
            request()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Any transport failure. On the web Ktor raises JsError ("Failed to fetch"), which is not an Exception.
            throw ApiException.Offline(e)
        }
        if (!response.status.isSuccess()) {
            val err = runCatching { apiJson.decodeFromString(ApiError.serializer(), response.bodyAsText()) }.getOrNull()
            throw ApiException.Http(
                response.status.value,
                err?.error,
                err?.message ?: err?.error?.replace('_', ' ') ?: "Server error ${response.status.value}",
            )
        }
        return ApiResult(response.body(), response.headers["x-shelfie-cache"])
    }
}

@Serializable
data class SharedList(val name: String, val category: String, val owner: String? = null, val items: List<SharedItem> = emptyList())

@Serializable
data class SharedItem(
    val title: String,
    val category: String,
    val subtitle: String? = null,
    val year: Int? = null,
    val imageUrl: String? = null,
    val link: String? = null,
    val externalId: String? = null,
    val source: String? = null,
)

@Serializable
data class LinkMatch(val source: String, val externalId: String, val category: String)

@Serializable
data class LinkPreview(
    val url: String,
    val title: String? = null,
    val description: String? = null,
    val imageUrl: String? = null,
    val siteName: String? = null,
    val match: LinkMatch? = null,
)
