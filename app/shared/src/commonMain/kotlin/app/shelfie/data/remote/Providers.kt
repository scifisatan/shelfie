package app.shelfie.data.remote

import app.shelfie.model.Category
import app.shelfie.model.ItemDraft
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Metadata search runs on the device. Each provider adapter declares how it authenticates:
 * - [NONE]: public API, call directly (e.g. Open Library).
 * - [APP_KEY]: a key that may ship in the app (rate-limited, non-secret).
 * - [BROKERED_TOKEN]: needs a secret; the Worker mints a short-lived token at `/v1/tokens/:provider`.
 * On the web, providers without CORS go through the Worker's pass-through (later milestone).
 */
enum class ProviderAuth { NONE, APP_KEY, BROKERED_TOKEN }

interface MetadataProvider {
    val id: String
    val displayName: String
    val categories: Set<Category>
    val auth: ProviderAuth
    suspend fun search(query: String, category: Category): List<ProviderResult>
}

/** A search hit. Images are always the provider's URL; we never download or store them. */
@Serializable
data class ProviderResult(
    val provider: String,
    val externalId: String,
    val category: Category,
    val title: String,
    val subtitle: String? = null,
    val year: Int? = null,
    val imageUrl: String? = null,
    val link: String? = null,
) {
    fun toDraft() = ItemDraft(
        title = title, category = category, subtitle = subtitle, year = year,
        imageUrl = imageUrl, link = link, externalId = externalId, source = provider,
    )
}

/** Registry of on-device providers. Empty in M1 (manual add only). */
class ProviderRegistry(private val providers: List<MetadataProvider> = emptyList()) {
    fun forCategory(category: Category) = providers.filter { category in it.categories }
}

/** Where the Cloudflare Worker lives. Platform-specific default (see platformModule). */
data class ApiConfig(val baseUrl: String)

fun createHttpClient(): HttpClient = HttpClient {
    install(ContentNegotiation) {
        json(Json { ignoreUnknownKeys = true; explicitNulls = false })
    }
    expectSuccess = true
}

@Serializable
data class BrokeredToken(val provider: String, val token: String, val expiresAt: Long)

/** Fetches short-lived tokens for [ProviderAuth.BROKERED_TOKEN] providers. The Worker returns 501 for now. */
class TokenBrokerClient(private val client: HttpClient, private val config: ApiConfig) {
    suspend fun fetchToken(provider: String): BrokeredToken =
        client.get("${config.baseUrl}/v1/tokens/$provider").body()
}
