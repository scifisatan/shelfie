package app.shelfie.data.remote.providers

import app.shelfie.data.remote.MetadataProvider
import app.shelfie.data.remote.ProviderAuth
import app.shelfie.data.remote.ProviderHttp
import app.shelfie.data.remote.ProviderResult
import app.shelfie.data.remote.nonBlank
import app.shelfie.model.Category
import app.shelfie.model.ItemMetadata
import io.ktor.client.request.parameter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Places from Photon by komoot (OpenStreetMap data, no key). Fair use: searches are debounced, need at
 * least [minQueryLength] characters, ask for few results, and native clients send the app name as
 * User-Agent. Photon has no lookup endpoint, so there is no details refresh. External id: OSM type + id, e.g. "W5013364".
 */
class PhotonProvider(private val http: ProviderHttp) : MetadataProvider {
    override val id = ID
    override val displayName = "Photon (OpenStreetMap)"
    override val categories = setOf(Category.PLACES)
    override val auth = ProviderAuth.NONE
    override val supportsDetails = false
    override val minQueryLength = 3

    override suspend fun search(query: String, category: Category): List<ProviderResult> =
        http.getJson<PhFeatureCollection>(ID, ORIGIN, "/api/") {
            parameter("q", query)
            parameter("limit", 10)
        }.features.mapNotNull { it.toResult() }
            .distinctBy { it.externalId }

    override suspend fun details(externalId: String, category: Category): ProviderResult? = null

    private fun PhFeature.toResult(): ProviderResult? {
        val p = properties
        val name = p.name.nonBlank() ?: listOfNotNull(p.street, p.housenumber).joinToString(" ").nonBlank() ?: return null
        val osmType = p.osmType ?: return null
        val osmId = p.osmId ?: return null
        val locality = listOfNotNull(p.city ?: p.county, p.country).distinct().joinToString(", ").nonBlank()
        val street = listOfNotNull(p.street, p.housenumber).joinToString(" ").nonBlank()
        val address = listOfNotNull(street, p.postcode, p.city, p.state, p.country).distinct().joinToString(", ").nonBlank()
        val osmPath = when (osmType) { "N" -> "node"; "W" -> "way"; else -> "relation" }
        return ProviderResult(
            provider = ID,
            externalId = "$osmType$osmId",
            category = Category.PLACES,
            title = name,
            creator = locality,
            link = "https://www.openstreetmap.org/$osmPath/$osmId",
            metadata = ItemMetadata(
                address = address,
                format = p.osmValue?.replace('_', ' ')?.replaceFirstChar { it.uppercase() },
                longitude = geometry?.coordinates?.getOrNull(0),
                latitude = geometry?.coordinates?.getOrNull(1),
            ),
        )
    }

    companion object {
        const val ID = "photon"
        const val ORIGIN = "https://photon.komoot.io"
    }
}

@Serializable private data class PhFeatureCollection(val features: List<PhFeature> = emptyList())

@Serializable
private data class PhFeature(val properties: PhProperties, val geometry: PhGeometry? = null)

@Serializable private data class PhGeometry(val coordinates: List<Double> = emptyList())

@Serializable
private data class PhProperties(
    @SerialName("osm_type") val osmType: String? = null,
    @SerialName("osm_id") val osmId: Long? = null,
    @SerialName("osm_value") val osmValue: String? = null,
    val name: String? = null,
    val street: String? = null,
    val housenumber: String? = null,
    val postcode: String? = null,
    val city: String? = null,
    val county: String? = null,
    val state: String? = null,
    val country: String? = null,
)
