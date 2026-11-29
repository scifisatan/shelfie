package app.shelfie.data.remote.providers

import app.shelfie.data.remote.MetadataProvider
import app.shelfie.data.remote.ProviderAuth
import app.shelfie.data.remote.ProviderHttp
import app.shelfie.data.remote.ProviderResult
import app.shelfie.data.remote.nonBlank
import app.shelfie.data.remote.plainText
import app.shelfie.model.Category
import app.shelfie.model.ItemMetadata
import io.ktor.client.request.parameter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Books from Open Library (no key). Covers are covers.openlibrary.org URLs. External id: work key, e.g. "OL893414W". */
class OpenLibraryProvider(private val http: ProviderHttp) : MetadataProvider {
    override val id = ID
    override val displayName = "Open Library"
    override val categories = setOf(Category.BOOKS)
    override val auth = ProviderAuth.NONE

    override suspend fun search(query: String, category: Category): List<ProviderResult> =
        searchDocs(query, limit = 20).map { it.toResult() }

    override suspend fun details(externalId: String, category: Category): ProviderResult? {
        var work: OlWork = http.getJson(ID, ORIGIN, "/works/$externalId.json")
        // Merged works answer with a redirect record pointing at the surviving work.
        val redirect = work.location?.takeIf { work.type?.key == "/type/redirect" }
        if (redirect != null) work = http.getJson(ID, ORIGIN, "$redirect.json")
        val workId = work.key?.substringAfterLast('/') ?: externalId
        val doc = searchDocs("key:/works/$workId", limit = 1).firstOrNull()
        val base = doc?.toResult() ?: ProviderResult(
            provider = ID, externalId = workId, category = Category.BOOKS, title = work.title ?: return null,
            link = "$ORIGIN/works/$workId",
        )
        val cover = work.covers.firstOrNull { it > 0 }?.let(::coverUrl)
        return base.copy(
            externalId = workId,
            title = work.title ?: base.title,
            imageUrl = base.imageUrl ?: cover,
            description = work.description.text().plainText(),
            metadata = base.metadata.copy(
                genres = work.subjects.take(GENRE_LIMIT).ifEmpty { base.metadata.genres },
                releaseDate = work.firstPublishDate ?: base.metadata.releaseDate,
            ),
        )
    }

    private suspend fun searchDocs(query: String, limit: Int): List<OlDoc> =
        http.getJson<OlSearch>(ID, ORIGIN, "/search.json") {
            parameter("q", query)
            parameter("fields", "key,title,author_name,first_publish_year,cover_i,number_of_pages_median,subject")
            parameter("limit", limit)
        }.docs

    private fun OlDoc.toResult(): ProviderResult {
        val workId = key.substringAfterLast('/')
        return ProviderResult(
            provider = ID,
            externalId = workId,
            category = Category.BOOKS,
            title = title,
            creator = authorName.take(2).joinToString(", ").nonBlank(),
            year = firstPublishYear,
            imageUrl = coverId?.takeIf { it > 0 }?.let(::coverUrl),
            link = "$ORIGIN/works/$workId",
            metadata = ItemMetadata(
                pageCount = pages,
                // Subjects mix genres with list markers ("nyt:...", "award:..."); keep the readable ones.
                genres = subject.filterNot { ':' in it }.take(GENRE_LIMIT),
            ),
        )
    }

    companion object {
        const val ID = "openlibrary"
        const val ORIGIN = "https://openlibrary.org"
        private const val GENRE_LIMIT = 6
        fun coverUrl(coverId: Long) = "https://covers.openlibrary.org/b/id/$coverId-L.jpg"
    }
}

@Serializable
private data class OlSearch(val docs: List<OlDoc> = emptyList())

@Serializable
private data class OlDoc(
    val key: String,
    val title: String,
    @SerialName("author_name") val authorName: List<String> = emptyList(),
    @SerialName("first_publish_year") val firstPublishYear: Int? = null,
    @SerialName("cover_i") val coverId: Long? = null,
    @SerialName("number_of_pages_median") val pages: Int? = null,
    val subject: List<String> = emptyList(),
)

@Serializable
private data class OlWork(
    val key: String? = null,
    val title: String? = null,
    val type: OlKey? = null,
    val location: String? = null,
    /** Either a string or `{ "type": "/type/text", "value": "..." }`. */
    val description: JsonElement? = null,
    val covers: List<Long> = emptyList(),
    val subjects: List<String> = emptyList(),
    @SerialName("first_publish_date") val firstPublishDate: String? = null,
)

@Serializable
private data class OlKey(val key: String? = null)

private fun JsonElement?.text(): String? = when (this) {
    is JsonPrimitive -> contentOrNull
    is JsonObject -> this["value"]?.jsonPrimitive?.contentOrNull
    else -> null
}
