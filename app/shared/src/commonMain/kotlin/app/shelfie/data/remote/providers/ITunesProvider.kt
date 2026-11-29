package app.shelfie.data.remote.providers

import app.shelfie.data.remote.MetadataProvider
import app.shelfie.data.remote.ProviderAuth
import app.shelfie.data.remote.ProviderHttp
import app.shelfie.data.remote.ProviderResult
import app.shelfie.data.remote.nonBlank
import app.shelfie.data.remote.yearOf
import app.shelfie.model.Category
import app.shelfie.model.ItemMetadata
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.Serializable
import app.shelfie.data.remote.providerJson

/** Albums and podcasts from the iTunes Search API (no key). External id: collection id. */
class ITunesProvider(private val http: ProviderHttp) : MetadataProvider {
    override val id = ID
    override val displayName = "Apple (iTunes Search)"
    override val categories = setOf(Category.ALBUMS, Category.PODCASTS)
    override val auth = ProviderAuth.NONE

    override suspend fun search(query: String, category: Category): List<ProviderResult> =
        fetch("/search") {
            parameter("term", query)
            parameter("media", if (category == Category.PODCASTS) "podcast" else "music")
            parameter("entity", if (category == Category.PODCASTS) "podcast" else "album")
            parameter("limit", 25)
        }.results.mapNotNull { it.toResult(category) }

    override suspend fun details(externalId: String, category: Category): ProviderResult? =
        fetch("/lookup") { parameter("id", externalId) }.results.firstNotNullOfOrNull { it.toResult(category) }

    // iTunes answers with `text/javascript`, so decode the text ourselves instead of relying on content negotiation.
    private suspend fun fetch(path: String, block: io.ktor.client.request.HttpRequestBuilder.() -> Unit): ItSearch {
        val text = http.client.get(http.routing.url(ID, ORIGIN, path), block).bodyAsText()
        return providerJson.decodeFromString(ItSearch.serializer(), text)
    }

    private fun ItResult.toResult(category: Category): ProviderResult? {
        val id = collectionId ?: return null
        val title = collectionName.nonBlank() ?: return null
        val isPodcast = kind == "podcast" || category == Category.PODCASTS
        if (!isPodcast && wrapperType != "collection") return null
        return ProviderResult(
            provider = ID,
            externalId = id.toString(),
            category = if (isPodcast) Category.PODCASTS else Category.ALBUMS,
            title = title,
            creator = artistName.nonBlank(),
            year = yearOf(releaseDate),
            imageUrl = artworkUrl600 ?: artworkUrl100?.let(::largeArtwork),
            link = collectionViewUrl?.substringBefore("?uo="),
            metadata = ItemMetadata(
                trackCount = trackCount.takeIf { !isPodcast },
                episodeCount = trackCount.takeIf { isPodcast },
                genres = listOfNotNull(primaryGenreName),
                releaseDate = releaseDate?.take(10).takeIf { !isPodcast },
                extras = buildMap {
                    if (isPodcast) feedUrl?.let { put("Feed", it) }
                    copyright?.let { put("Label", it) }
                },
            ),
        )
    }

    companion object {
        const val ID = "itunes"
        const val ORIGIN = "https://itunes.apple.com"

        /** Artwork URLs end in `/100x100bb.jpg`; any size up to the original can be requested. */
        fun largeArtwork(url: String) = url.replace(Regex("/\\d+x\\d+bb\\."), "/600x600bb.")
    }
}

@Serializable private data class ItSearch(val results: List<ItResult> = emptyList())

@Serializable
private data class ItResult(
    val wrapperType: String? = null,
    val kind: String? = null,
    val collectionId: Long? = null,
    val collectionName: String? = null,
    val artistName: String? = null,
    val collectionViewUrl: String? = null,
    val artworkUrl100: String? = null,
    val artworkUrl600: String? = null,
    val trackCount: Int? = null,
    val releaseDate: String? = null,
    val primaryGenreName: String? = null,
    val feedUrl: String? = null,
    val copyright: String? = null,
)
