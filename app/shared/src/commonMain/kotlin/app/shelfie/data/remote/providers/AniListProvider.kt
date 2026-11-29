package app.shelfie.data.remote.providers

import app.shelfie.data.remote.MetadataProvider
import app.shelfie.data.remote.ProviderAuth
import app.shelfie.data.remote.ProviderHttp
import app.shelfie.data.remote.ProviderResult
import app.shelfie.data.remote.nonBlank
import app.shelfie.data.remote.plainText
import app.shelfie.data.remote.roundTo1
import app.shelfie.model.Category
import app.shelfie.model.ItemMetadata
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

/** Anime and manga from the AniList GraphQL API (no key; 90 requests/minute). External id: AniList media id. */
class AniListProvider(private val http: ProviderHttp) : MetadataProvider {
    override val id = ID
    override val displayName = "AniList"
    override val categories = setOf(Category.ANIME, Category.MANGA)
    override val auth = ProviderAuth.NONE

    override suspend fun search(query: String, category: Category): List<ProviderResult> {
        val data: AlResponse<AlPage> = graphql(
            SEARCH_QUERY,
            mapOf("q" to JsonPrimitive(query), "type" to JsonPrimitive(category.mediaType())),
        )
        return data.data?.page?.media.orEmpty().map { it.toResult(category, withDetails = false) }
    }

    override suspend fun details(externalId: String, category: Category): ProviderResult? {
        val id = externalId.toIntOrNull() ?: return null
        val data: AlResponse<AlMediaData> = graphql(DETAILS_QUERY, mapOf("id" to JsonPrimitive(id)))
        return data.data?.media?.toResult(category, withDetails = true)
    }

    private suspend inline fun <reified T> graphql(query: String, variables: Map<String, JsonPrimitive>): T =
        http.client.post(http.routing.url(ID, ORIGIN, "/")) {
            contentType(ContentType.Application.Json)
            setBody(AlRequest(query, variables))
        }.body()

    private fun AlMedia.toResult(category: Category, withDetails: Boolean): ProviderResult {
        val isManga = type == "MANGA"
        val creator = if (isManga) {
            staff?.edges.orEmpty().firstOrNull { it.role?.startsWith("Story") == true }?.node?.name?.full
        } else {
            studios?.nodes.orEmpty().firstOrNull()?.name
        }
        return ProviderResult(
            provider = ID,
            externalId = id.toString(),
            category = if (isManga) Category.MANGA else if (type == "ANIME") Category.ANIME else category,
            title = title?.english.nonBlank() ?: title?.romaji.nonBlank() ?: "Untitled",
            creator = creator.nonBlank(),
            year = startDate?.year,
            imageUrl = coverImage?.extraLarge ?: coverImage?.large,
            link = siteUrl ?: "https://anilist.co/${if (isManga) "manga" else "anime"}/$id",
            description = if (withDetails) description.plainText() else null,
            metadata = ItemMetadata(
                episodeCount = episodes,
                runtimeMinutes = duration,
                chapters = chapters,
                volumes = volumes,
                genres = genres,
                providerRating = averageScore?.let { (it / 10.0).roundTo1() },
                format = format?.let(::formatLabel),
                status = status?.let(::statusLabel),
                extras = buildMap {
                    title?.romaji?.takeIf { it != title.english && title.english != null }?.let { put("Romaji title", it) }
                },
            ),
        )
    }

    companion object {
        const val ID = "anilist"
        const val ORIGIN = "https://graphql.anilist.co"

        private fun Category.mediaType() = if (this == Category.MANGA) "MANGA" else "ANIME"

        private const val FIELDS = """
            id type format title { romaji english } startDate { year } coverImage { extraLarge large }
            episodes duration chapters volumes genres averageScore status siteUrl
            studios(isMain: true) { nodes { name } }
            staff(perPage: 4, sort: RELEVANCE) { edges { role node { name { full } } } }
        """

        private const val SEARCH_QUERY =
            "query (${'$'}q: String, ${'$'}type: MediaType) { Page(perPage: 20) { media(search: ${'$'}q, type: ${'$'}type, sort: SEARCH_MATCH) { $FIELDS } } }"

        private const val DETAILS_QUERY =
            "query (${'$'}id: Int) { Media(id: ${'$'}id) { $FIELDS description(asHtml: false) } }"

        private fun formatLabel(format: String) = when (format) {
            "TV" -> "TV series"
            "TV_SHORT" -> "TV short"
            "MOVIE" -> "Movie"
            "OVA", "ONA" -> format
            "ONE_SHOT" -> "One-shot"
            "NOVEL" -> "Light novel"
            else -> format.lowercase().replaceFirstChar { it.uppercase() }.replace('_', ' ')
        }

        private fun statusLabel(status: String) = when (status) {
            "FINISHED" -> "Finished"
            "RELEASING" -> "Releasing"
            "NOT_YET_RELEASED" -> "Not yet released"
            "CANCELLED" -> "Cancelled"
            "HIATUS" -> "On hiatus"
            else -> status
        }
    }
}

@Serializable
private data class AlRequest(val query: String, val variables: Map<String, JsonPrimitive>)

@Serializable
private data class AlResponse<T>(val data: T? = null)

@Serializable
private data class AlPage(@kotlinx.serialization.SerialName("Page") val page: AlMediaList? = null)

@Serializable
private data class AlMediaList(val media: List<AlMedia> = emptyList())

@Serializable
private data class AlMediaData(@kotlinx.serialization.SerialName("Media") val media: AlMedia? = null)

@Serializable
private data class AlMedia(
    val id: Int,
    val type: String? = null,
    val format: String? = null,
    val title: AlTitle? = null,
    val startDate: AlDate? = null,
    val coverImage: AlCover? = null,
    val description: String? = null,
    val episodes: Int? = null,
    val duration: Int? = null,
    val chapters: Int? = null,
    val volumes: Int? = null,
    val genres: List<String> = emptyList(),
    val averageScore: Int? = null,
    val status: String? = null,
    val siteUrl: String? = null,
    val studios: AlStudios? = null,
    val staff: AlStaff? = null,
)

@Serializable private data class AlTitle(val romaji: String? = null, val english: String? = null)
@Serializable private data class AlDate(val year: Int? = null)
@Serializable private data class AlCover(val extraLarge: String? = null, val large: String? = null)
@Serializable private data class AlStudios(val nodes: List<AlName> = emptyList())
@Serializable private data class AlName(val name: String? = null)
@Serializable private data class AlStaff(val edges: List<AlStaffEdge> = emptyList())
@Serializable private data class AlStaffEdge(val role: String? = null, val node: AlPerson? = null)
@Serializable private data class AlPerson(val name: AlFullName? = null)
@Serializable private data class AlFullName(val full: String? = null)
