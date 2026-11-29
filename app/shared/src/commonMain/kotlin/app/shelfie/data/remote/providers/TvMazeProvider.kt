package app.shelfie.data.remote.providers

import app.shelfie.data.remote.MetadataProvider
import app.shelfie.data.remote.ProviderAuth
import app.shelfie.data.remote.ProviderHttp
import app.shelfie.data.remote.ProviderResult
import app.shelfie.data.remote.nonBlank
import app.shelfie.data.remote.plainText
import app.shelfie.data.remote.yearOf
import app.shelfie.model.Category
import app.shelfie.model.EpisodeInfo
import app.shelfie.model.ItemMetadata
import app.shelfie.model.SeasonInfo
import io.ktor.client.request.parameter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** TV from TVmaze (no key). The fallback when TMDB has no key. Details include seasons and episodes. */
class TvMazeProvider(private val http: ProviderHttp) : MetadataProvider {
    override val id = ID
    override val displayName = "TVmaze"
    override val categories = setOf(Category.TV)
    override val auth = ProviderAuth.NONE

    override suspend fun search(query: String, category: Category): List<ProviderResult> =
        http.getJson<List<TmSearchHit>>(ID, ORIGIN, "/search/shows") { parameter("q", query) }
            .map { it.show.toResult(withDetails = false) }

    override suspend fun details(externalId: String, category: Category): ProviderResult? {
        val show: TmShow = http.getJson(ID, ORIGIN, "/shows/$externalId") {
            parameter("embed[]", "seasons")
            parameter("embed[]", "episodes")
        }
        return show.toResult(withDetails = true)
    }

    private fun TmShow.toResult(withDetails: Boolean): ProviderResult {
        val episodesBySeason = embedded?.episodes.orEmpty()
            .filter { it.number != null }
            .groupBy { it.season }
        val seasons = embedded?.seasons.orEmpty().map { s ->
            val episodes = episodesBySeason[s.number].orEmpty().map { e ->
                EpisodeInfo(e.season, e.number!!, e.name.nonBlank(), e.airdate.nonBlank(), e.runtime)
            }
            SeasonInfo(
                number = s.number,
                name = s.name.nonBlank(),
                episodeCount = s.episodeOrder ?: episodes.size.takeIf { it > 0 },
                airDate = s.premiereDate.nonBlank(),
                episodes = episodes,
            )
        }
        val channel = network?.name ?: webChannel?.name
        return ProviderResult(
            provider = ID,
            externalId = id.toString(),
            category = Category.TV,
            title = name,
            creator = channel,
            year = yearOf(premiered),
            imageUrl = image?.original ?: image?.medium,
            link = url,
            description = if (withDetails) summary.plainText() else null,
            metadata = ItemMetadata(
                runtimeMinutes = runtime ?: averageRuntime,
                genres = genres,
                providerRating = rating?.average,
                status = status,
                network = channel,
                releaseDate = premiered.nonBlank(),
                seasonCount = seasons.size.takeIf { withDetails && it > 0 },
                episodeCount = seasons.sumOf { it.episodes.size }.takeIf { withDetails && it > 0 },
            ),
            seasons = seasons,
        )
    }

    companion object {
        const val ID = "tvmaze"
        const val ORIGIN = "https://api.tvmaze.com"
    }
}

@Serializable private data class TmSearchHit(val show: TmShow)

@Serializable
private data class TmShow(
    val id: Long,
    val name: String,
    val url: String? = null,
    val genres: List<String> = emptyList(),
    val status: String? = null,
    val runtime: Int? = null,
    val averageRuntime: Int? = null,
    val premiered: String? = null,
    val rating: TmRating? = null,
    val network: TmNamed? = null,
    val webChannel: TmNamed? = null,
    val image: TmImage? = null,
    val summary: String? = null,
    @SerialName("_embedded") val embedded: TmEmbedded? = null,
)

@Serializable private data class TmRating(val average: Double? = null)
@Serializable private data class TmNamed(val name: String? = null)
@Serializable private data class TmImage(val medium: String? = null, val original: String? = null)

@Serializable
private data class TmEmbedded(val seasons: List<TmSeason> = emptyList(), val episodes: List<TmEpisode> = emptyList())

@Serializable
private data class TmSeason(
    val number: Int,
    val name: String? = null,
    val episodeOrder: Int? = null,
    val premiereDate: String? = null,
)

@Serializable
private data class TmEpisode(
    val season: Int,
    /** Null for specials. */
    val number: Int? = null,
    val name: String? = null,
    val airdate: String? = null,
    val runtime: Int? = null,
)
