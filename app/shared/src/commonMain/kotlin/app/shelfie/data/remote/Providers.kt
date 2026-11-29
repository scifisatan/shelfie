package app.shelfie.data.remote

import app.shelfie.config.AppConfig
import app.shelfie.model.Category
import app.shelfie.model.ItemDraft
import app.shelfie.model.ItemMetadata
import app.shelfie.model.SeasonInfo
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Metadata search runs on the device. Each provider adapter declares how it authenticates:
 * - [NONE]: public API, called directly (Open Library, AniList, TVmaze, iTunes, Photon).
 * - [APP_KEY]: a non-secret, rate-limited key that ships in the app (TMDB, RAWG), read from
 *   `app/local.properties` at build time. Without a key the adapter reports itself unavailable.
 * - [BROKERED_TOKEN]: needs a secret, so the Worker would mint a short-lived token at
 *   `/v1/tokens/:provider`. Nothing uses it yet.
 */
enum class ProviderAuth { NONE, APP_KEY, BROKERED_TOKEN }

interface MetadataProvider {
    val id: String
    val displayName: String
    val categories: Set<Category>
    val auth: ProviderAuth

    /** False when a required key/token is missing; the UI then falls back or offers manual add. */
    val available: Boolean get() = true

    /** Why [available] is false, shown to the user. */
    val unavailableReason: String? get() = null

    /** Whether [details] returns more than the search hit (Photon has no lookup endpoint). */
    val supportsDetails: Boolean get() = true

    /** Shorter queries are not sent (fair use, and they rarely help). */
    val minQueryLength: Int get() = 2

    suspend fun search(query: String, category: Category): List<ProviderResult>

    /** Full metadata for a previously found item. Null when the provider no longer knows it. */
    suspend fun details(externalId: String, category: Category): ProviderResult?
}

/**
 * A normalized provider result, used both for search hits and for details.
 * Images are always the provider's URL; we never download or store them.
 */
@Serializable
data class ProviderResult(
    val provider: String,
    val externalId: String,
    val category: Category,
    val title: String,
    /** Director, author, studio, developer, artist, host, or locality for places. */
    val creator: String? = null,
    val year: Int? = null,
    val imageUrl: String? = null,
    /** The item's page on the provider's site. */
    val link: String? = null,
    val description: String? = null,
    val metadata: ItemMetadata = ItemMetadata(),
    /** TV only, from details: season and episode structure. */
    val seasons: List<SeasonInfo> = emptyList(),
) {
    fun toDraft() = ItemDraft(
        title = title, category = category, subtitle = creator, year = year,
        imageUrl = imageUrl, link = link, externalId = externalId, source = provider,
        description = description, metadata = metadata,
    )
}

class ProviderUnavailableException(message: String) : Exception(message)

/** Providers per category, in order of preference (TV: TMDB first, TVmaze as the fallback). */
class ProviderRegistry(private val providers: List<MetadataProvider> = emptyList()) {
    /** Every provider for [category], including unavailable ones (for explaining why). */
    fun allFor(category: Category) = providers.filter { category in it.categories }

    /** Providers that can search [category] right now. */
    fun forCategory(category: Category) = allFor(category).filter { it.available }

    fun byId(id: String?) = providers.firstOrNull { it.id == id }
}

/** Where the Cloudflare Worker lives. Platform-specific default (see platformModule). */
data class ApiConfig(val baseUrl: String)

/**
 * How provider requests leave the device. Android and iOS always call providers directly.
 * The web build sends providers without CORS support through the Worker's allowlisted
 * pass-through at `/v1/proxy/:provider/...`.
 */
class ProviderRouting(
    private val proxyBaseUrl: String? = null,
    private val proxiedProviders: Set<String> = emptySet(),
) {
    fun isProxied(provider: String) = proxyBaseUrl != null && provider in proxiedProviders

    /** [origin] is e.g. `https://api.rawg.io`, [path] starts with `/`. */
    fun url(provider: String, origin: String, path: String): String =
        if (isProxied(provider)) "${proxyBaseUrl!!.trimEnd('/')}/v1/proxy/$provider$path" else origin + path
}

/** The HTTP client plus routing, shared by all adapters. */
class ProviderHttp(val client: HttpClient, val routing: ProviderRouting = ProviderRouting()) {
    suspend inline fun <reified T> getJson(
        provider: String,
        origin: String,
        path: String,
        noinline block: HttpRequestBuilder.() -> Unit = {},
    ): T = client.get(routing.url(provider, origin, path), block).body()
}

val providerJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    isLenient = true
}

/**
 * [sendUserAgent] is false on the web: browsers set their own User-Agent, and a custom one would
 * force a CORS preflight. Native clients identify themselves with the app name only.
 */
fun createHttpClient(sendUserAgent: Boolean = true): HttpClient = HttpClient {
    install(ContentNegotiation) { json(providerJson) }
    install(HttpTimeout) {
        requestTimeoutMillis = 20_000
        connectTimeoutMillis = 10_000
    }
    if (sendUserAgent) install(UserAgent) { agent = AppConfig.APP_NAME }
    expectSuccess = true
}

@Serializable
data class BrokeredToken(val provider: String, val token: String, val expiresAt: Long)

/** Fetches short-lived tokens for [ProviderAuth.BROKERED_TOKEN] providers. The Worker returns 501 for now. */
class TokenBrokerClient(private val client: HttpClient, private val config: ApiConfig) {
    suspend fun fetchToken(provider: String): BrokeredToken =
        client.get("${config.baseUrl}/v1/tokens/$provider").body()
}
