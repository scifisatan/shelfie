package app.shelfie.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/*
 * Mirrors of the Worker's normalized catalog shapes (backend/src/schema.ts, Zod). Keep the two in sync.
 * Images are always provider URLs; nothing here is ever downloaded or stored by us.
 */

/** A normalized provider item: a search hit, or full details (then TV items carry [seasons]). */
@Serializable
data class CatalogItem(
    /** Provider id, e.g. "tmdb"; saved on the item as `source`. */
    val source: String,
    val externalId: String,
    val category: Category,
    val title: String,
    /** Director, author, studio, developer, artist, host, or locality for places. */
    val creator: String? = null,
    val year: Int? = null,
    val imageUrl: String? = null,
    val link: String? = null,
    val description: String? = null,
    val metadata: ItemMetadata = ItemMetadata(),
    val seasons: List<SeasonInfo> = emptyList(),
) {
    fun toDraft() = ItemDraft(
        title = title, category = category, subtitle = creator, year = year,
        imageUrl = imageUrl, link = link, externalId = externalId, source = source,
        description = description, metadata = metadata,
    )
}

@Serializable
data class SearchResponse(
    val category: Category,
    val query: String,
    val page: Int,
    val source: String,
    val sourceName: String,
    val notice: String? = null,
    val results: List<CatalogItem> = emptyList(),
)

@Serializable
data class CategoryInfo(
    val category: Category,
    val searchable: Boolean,
    val source: String? = null,
    val sourceName: String? = null,
    val notice: String? = null,
    val minQueryLength: Int = 2,
)

@Serializable
data class CategoriesResponse(val categories: List<CategoryInfo> = emptyList())

/** Categories travel as their stable [Category.key] ("movies", "board_games"...). */
object CategorySerializer : KSerializer<Category> {
    override val descriptor = PrimitiveSerialDescriptor("app.shelfie.model.Category", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Category) = encoder.encodeString(value.key)
    override fun deserialize(decoder: Decoder): Category = Category.fromKey(decoder.decodeString())
}
