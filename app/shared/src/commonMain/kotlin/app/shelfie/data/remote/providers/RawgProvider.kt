package app.shelfie.data.remote.providers

import app.shelfie.data.remote.MetadataProvider
import app.shelfie.data.remote.ProviderAuth
import app.shelfie.data.remote.ProviderHttp
import app.shelfie.data.remote.ProviderResult
import app.shelfie.data.remote.ProviderUnavailableException
import app.shelfie.data.remote.nonBlank
import app.shelfie.data.remote.plainText
import app.shelfie.data.remote.roundTo1
import app.shelfie.data.remote.yearOf
import app.shelfie.model.Category
import app.shelfie.model.ItemMetadata
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.parameter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Video games from RAWG ([ProviderAuth.APP_KEY]). RAWG sends no CORS headers, so the web build reaches it
 * through the Worker's pass-through (see ProviderRouting); Android and iOS call it directly.
 * External id: RAWG game id.
 */
class RawgProvider(private val http: ProviderHttp, private val apiKey: String) : MetadataProvider {
    override val id = ID
    override val displayName = "RAWG"
    override val categories = setOf(Category.GAMES)
    override val auth = ProviderAuth.APP_KEY
    override val available get() = apiKey.isNotBlank()
    override val unavailableReason get() = if (available) null else "RAWG needs an API key (rawg.key in app/local.properties)"

    override suspend fun search(query: String, category: Category): List<ProviderResult> =
        get<RawgPage>("/api/games") {
            parameter("search", query)
            parameter("page_size", 20)
        }.results.map { it.toResult(withDetails = false) }

    override suspend fun details(externalId: String, category: Category): ProviderResult? =
        get<RawgGame>("/api/games/$externalId").toResult(withDetails = true)

    private fun RawgGame.toResult(withDetails: Boolean) = ProviderResult(
        provider = ID,
        externalId = id.toString(),
        category = Category.GAMES,
        title = name,
        creator = developers.mapNotNull { it.name }.take(2).joinToString(", ").nonBlank(),
        year = yearOf(released),
        imageUrl = backgroundImage,
        link = "https://rawg.io/games/${slug ?: id}",
        description = if (withDetails) (descriptionRaw ?: description).plainText() else null,
        metadata = ItemMetadata(
            platforms = platforms.mapNotNull { it.platform?.name },
            genres = genres.mapNotNull { it.name },
            // RAWG ratings are out of 5.
            providerRating = rating?.takeIf { it > 0 }?.let { (it * 2).roundTo1() },
            releaseDate = released.nonBlank(),
            runtimeMinutes = playtime?.takeIf { it > 0 }?.let { it * 60 },
            extras = buildMap {
                metacritic?.let { put("Metacritic", it.toString()) }
                publishers.mapNotNull { it.name }.takeIf { it.isNotEmpty() }?.let { put("Publisher", it.joinToString(", ")) }
                website.nonBlank()?.let { put("Website", it) }
            },
        ),
    )

    private suspend inline fun <reified T> get(path: String, noinline block: HttpRequestBuilder.() -> Unit = {}): T {
        if (!available) throw ProviderUnavailableException(unavailableReason!!)
        return http.getJson(ID, ORIGIN, path) {
            parameter("key", apiKey)
            block()
        }
    }

    companion object {
        const val ID = "rawg"
        const val ORIGIN = "https://api.rawg.io"
    }
}

@Serializable private data class RawgPage(val results: List<RawgGame> = emptyList())

@Serializable
private data class RawgGame(
    val id: Long,
    val slug: String? = null,
    val name: String,
    val released: String? = null,
    @SerialName("background_image") val backgroundImage: String? = null,
    val rating: Double? = null,
    val metacritic: Int? = null,
    /** Average playtime in hours. */
    val playtime: Int? = null,
    val description: String? = null,
    @SerialName("description_raw") val descriptionRaw: String? = null,
    val website: String? = null,
    val platforms: List<RawgPlatformEntry> = emptyList(),
    val genres: List<RawgNamed> = emptyList(),
    val developers: List<RawgNamed> = emptyList(),
    val publishers: List<RawgNamed> = emptyList(),
)

@Serializable private data class RawgPlatformEntry(val platform: RawgNamed? = null)
@Serializable private data class RawgNamed(val name: String? = null)
