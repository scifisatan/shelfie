package app.shelfie.data.remote.providers

import app.shelfie.data.remote.MetadataProvider
import app.shelfie.data.remote.ProviderAuth
import app.shelfie.data.remote.ProviderHttp
import app.shelfie.data.remote.ProviderResult
import app.shelfie.data.remote.ProviderUnavailableException
import app.shelfie.data.remote.nonBlank
import app.shelfie.data.remote.plainText
import app.shelfie.data.remote.providerJson
import app.shelfie.data.remote.roundTo1
import app.shelfie.data.remote.yearOf
import app.shelfie.model.Category
import app.shelfie.model.EpisodeInfo
import app.shelfie.model.ItemMetadata
import app.shelfie.model.SeasonInfo
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.http.HttpHeaders
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Movies and TV from TMDB ([ProviderAuth.APP_KEY]). [apiKey] is either a v3 API key (sent as `api_key`)
 * or a v4 read access token (a JWT, sent as a Bearer header). External id: TMDB id.
 * This product uses the TMDB API but is not endorsed or certified by TMDB.
 */
class TmdbProvider(
    private val http: ProviderHttp,
    private val apiKey: String,
    /** ISO 3166-1 region used for "where to watch". */
    private val watchRegion: String = "US",
) : MetadataProvider {
    override val id = ID
    override val displayName = "TMDB"
    override val categories = setOf(Category.MOVIES, Category.TV)
    override val auth = ProviderAuth.APP_KEY
    override val available get() = apiKey.isNotBlank()
    override val unavailableReason get() = if (available) null else "TMDB needs an API key (tmdb.key in app/local.properties)"

    override suspend fun search(query: String, category: Category): List<ProviderResult> {
        val path = if (category == Category.TV) "/3/search/tv" else "/3/search/movie"
        val page: TmdbPage = get(path) {
            parameter("query", query)
            parameter("include_adult", false)
        }
        return page.results.map { it.toResult(category) }
    }

    override suspend fun details(externalId: String, category: Category): ProviderResult? =
        if (category == Category.TV) tvDetails(externalId) else movieDetails(externalId)

    private suspend fun movieDetails(id: String): ProviderResult {
        val m: TmdbMovie = get("/3/movie/$id") { parameter("append_to_response", "credits,watch/providers") }
        val directors = m.credits?.crew.orEmpty().filter { it.job == "Director" }.mapNotNull { it.name }
        return ProviderResult(
            provider = ID,
            externalId = m.id.toString(),
            category = Category.MOVIES,
            title = m.title ?: m.originalTitle ?: "Untitled",
            creator = directors.take(2).joinToString(", ").nonBlank(),
            year = yearOf(m.releaseDate),
            imageUrl = posterUrl(m.posterPath),
            link = "https://www.themoviedb.org/movie/${m.id}",
            description = m.overview.plainText(),
            metadata = ItemMetadata(
                runtimeMinutes = m.runtime?.takeIf { it > 0 },
                genres = m.genres.mapNotNull { it.name },
                providerRating = m.voteAverage?.takeIf { (m.voteCount ?: 0) > 0 }?.roundTo1(),
                releaseDate = m.releaseDate.nonBlank(),
                status = m.status,
                watchProviders = m.watchProviders?.flatrateIn(watchRegion).orEmpty(),
                extras = buildMap {
                    m.tagline.nonBlank()?.let { put("Tagline", it) }
                    m.imdbId.nonBlank()?.let { put("IMDb", "https://www.imdb.com/title/$it") }
                },
            ),
        )
    }

    private suspend fun tvDetails(id: String): ProviderResult {
        val t: TmdbTv = get("/3/tv/$id") { parameter("append_to_response", "watch/providers") }
        val seasonNumbers = t.seasons.map { it.seasonNumber }
        // Episodes come per season; TMDB allows up to 20 appended sub-requests per call.
        val episodesBySeason = mutableMapOf<Int, List<EpisodeInfo>>()
        seasonNumbers.chunked(20).forEach { chunk ->
            val obj: JsonObject = get("/3/tv/$id") {
                parameter("append_to_response", chunk.joinToString(",") { "season/$it" })
            }
            chunk.forEach { n ->
                val season = obj["season/$n"] ?: return@forEach
                val parsed = providerJson.decodeFromJsonElement(TmdbSeasonDetails.serializer(), season)
                episodesBySeason[n] = parsed.episodes.map { e ->
                    EpisodeInfo(e.seasonNumber ?: n, e.episodeNumber, e.name.nonBlank(), e.airDate.nonBlank(), e.runtime)
                }
            }
        }
        val seasons = t.seasons.map { s ->
            SeasonInfo(
                number = s.seasonNumber,
                name = s.name.nonBlank(),
                episodeCount = s.episodeCount,
                airDate = s.airDate.nonBlank(),
                episodes = episodesBySeason[s.seasonNumber].orEmpty(),
            )
        }
        val network = t.networks.firstOrNull()?.name
        return ProviderResult(
            provider = ID,
            externalId = t.id.toString(),
            category = Category.TV,
            title = t.name ?: t.originalName ?: "Untitled",
            creator = t.createdBy.mapNotNull { it.name }.take(2).joinToString(", ").nonBlank() ?: network,
            year = yearOf(t.firstAirDate),
            imageUrl = posterUrl(t.posterPath),
            link = "https://www.themoviedb.org/tv/${t.id}",
            description = t.overview.plainText(),
            metadata = ItemMetadata(
                runtimeMinutes = t.episodeRunTime.firstOrNull(),
                seasonCount = t.numberOfSeasons,
                episodeCount = t.numberOfEpisodes,
                genres = t.genres.mapNotNull { it.name },
                providerRating = t.voteAverage?.takeIf { (t.voteCount ?: 0) > 0 }?.roundTo1(),
                status = t.status,
                network = network,
                releaseDate = t.firstAirDate.nonBlank(),
                watchProviders = t.watchProviders?.flatrateIn(watchRegion).orEmpty(),
            ),
            seasons = seasons,
        )
    }

    private fun TmdbSearchResult.toResult(category: Category): ProviderResult {
        val isTv = category == Category.TV
        val date = if (isTv) firstAirDate else releaseDate
        return ProviderResult(
            provider = ID,
            externalId = id.toString(),
            category = if (isTv) Category.TV else Category.MOVIES,
            title = (if (isTv) name else title) ?: originalTitle ?: originalName ?: "Untitled",
            year = yearOf(date),
            imageUrl = posterUrl(posterPath),
            link = "https://www.themoviedb.org/${if (isTv) "tv" else "movie"}/$id",
            description = overview.plainText(),
            metadata = ItemMetadata(
                providerRating = voteAverage?.takeIf { (voteCount ?: 0) > 0 }?.roundTo1(),
                releaseDate = date.nonBlank(),
            ),
        )
    }

    private suspend inline fun <reified T> get(path: String, noinline block: HttpRequestBuilder.() -> Unit): T {
        if (!available) throw ProviderUnavailableException(unavailableReason!!)
        return http.getJson(ID, ORIGIN, path) {
            if (apiKey.startsWith("eyJ")) header(HttpHeaders.Authorization, "Bearer $apiKey")
            else parameter("api_key", apiKey)
            block()
        }
    }

    companion object {
        const val ID = "tmdb"
        const val ORIGIN = "https://api.themoviedb.org"
        fun posterUrl(path: String?) = path?.takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/w500$it" }
    }
}

private fun TmdbWatchProviders.flatrateIn(region: String): List<String> =
    results[region]?.flatrate.orEmpty().mapNotNull { it.providerName }.distinct()

@Serializable private data class TmdbPage(val results: List<TmdbSearchResult> = emptyList())

@Serializable
private data class TmdbSearchResult(
    val id: Long,
    val title: String? = null,
    val name: String? = null,
    @SerialName("original_title") val originalTitle: String? = null,
    @SerialName("original_name") val originalName: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    val overview: String? = null,
    @SerialName("vote_average") val voteAverage: Double? = null,
    @SerialName("vote_count") val voteCount: Int? = null,
)

@Serializable private data class TmdbNamed(val name: String? = null)

@Serializable
private data class TmdbMovie(
    val id: Long,
    val title: String? = null,
    @SerialName("original_title") val originalTitle: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    val overview: String? = null,
    val tagline: String? = null,
    val runtime: Int? = null,
    val status: String? = null,
    @SerialName("imdb_id") val imdbId: String? = null,
    val genres: List<TmdbNamed> = emptyList(),
    @SerialName("vote_average") val voteAverage: Double? = null,
    @SerialName("vote_count") val voteCount: Int? = null,
    val credits: TmdbCredits? = null,
    @SerialName("watch/providers") val watchProviders: TmdbWatchProviders? = null,
)

@Serializable private data class TmdbCredits(val crew: List<TmdbCrew> = emptyList())
@Serializable private data class TmdbCrew(val name: String? = null, val job: String? = null)

@Serializable
private data class TmdbWatchProviders(val results: Map<String, TmdbRegionProviders> = emptyMap())

@Serializable
private data class TmdbRegionProviders(val flatrate: List<TmdbWatchProvider> = emptyList())

@Serializable
private data class TmdbWatchProvider(@SerialName("provider_name") val providerName: String? = null)

@Serializable
private data class TmdbTv(
    val id: Long,
    val name: String? = null,
    @SerialName("original_name") val originalName: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    val overview: String? = null,
    val status: String? = null,
    @SerialName("number_of_seasons") val numberOfSeasons: Int? = null,
    @SerialName("number_of_episodes") val numberOfEpisodes: Int? = null,
    @SerialName("episode_run_time") val episodeRunTime: List<Int> = emptyList(),
    val genres: List<TmdbNamed> = emptyList(),
    val networks: List<TmdbNamed> = emptyList(),
    @SerialName("created_by") val createdBy: List<TmdbNamed> = emptyList(),
    val seasons: List<TmdbSeason> = emptyList(),
    @SerialName("vote_average") val voteAverage: Double? = null,
    @SerialName("vote_count") val voteCount: Int? = null,
    @SerialName("watch/providers") val watchProviders: TmdbWatchProviders? = null,
)

@Serializable
private data class TmdbSeason(
    @SerialName("season_number") val seasonNumber: Int,
    val name: String? = null,
    @SerialName("episode_count") val episodeCount: Int? = null,
    @SerialName("air_date") val airDate: String? = null,
)

@Serializable
private data class TmdbSeasonDetails(val episodes: List<TmdbEpisode> = emptyList())

@Serializable
private data class TmdbEpisode(
    @SerialName("season_number") val seasonNumber: Int? = null,
    @SerialName("episode_number") val episodeNumber: Int,
    val name: String? = null,
    @SerialName("air_date") val airDate: String? = null,
    val runtime: Int? = null,
)
