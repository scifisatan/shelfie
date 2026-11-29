package app.shelfie.model

import kotlinx.serialization.Serializable

/** Category-specific fields. Stored on the item as JSON (`item.metadata`). */
@Serializable
data class ItemMetadata(
    val runtimeMinutes: Int? = null,
    val seasonCount: Int? = null,
    val episodeCount: Int? = null,
    val pageCount: Int? = null,
    val trackCount: Int? = null,
    val chapters: Int? = null,
    val volumes: Int? = null,
    val platforms: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    /** Normalized to a 0-10 scale. */
    val providerRating: Double? = null,
    val format: String? = null,
    val status: String? = null,
    val network: String? = null,
    val releaseDate: String? = null,
    val watchProviders: List<String> = emptyList(),
    val address: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** Anything else worth a row, label to value (e.g. "Metacritic" to "93"). */
    val extras: Map<String, String> = emptyMap(),
) {
    /** Keeps this value's fields, filling the gaps from [older] (details may know less than search did). */
    fun mergedOver(older: ItemMetadata?): ItemMetadata {
        if (older == null) return this
        return ItemMetadata(
            runtimeMinutes = runtimeMinutes ?: older.runtimeMinutes,
            seasonCount = seasonCount ?: older.seasonCount,
            episodeCount = episodeCount ?: older.episodeCount,
            pageCount = pageCount ?: older.pageCount,
            trackCount = trackCount ?: older.trackCount,
            chapters = chapters ?: older.chapters,
            volumes = volumes ?: older.volumes,
            platforms = platforms.ifEmpty { older.platforms },
            genres = genres.ifEmpty { older.genres },
            providerRating = providerRating ?: older.providerRating,
            format = format ?: older.format,
            status = status ?: older.status,
            network = network ?: older.network,
            releaseDate = releaseDate ?: older.releaseDate,
            watchProviders = watchProviders.ifEmpty { older.watchProviders },
            address = address ?: older.address,
            latitude = latitude ?: older.latitude,
            longitude = longitude ?: older.longitude,
            extras = older.extras + extras,
        )
    }
}

@Serializable
data class SeasonInfo(
    val number: Int,
    val name: String? = null,
    val episodeCount: Int? = null,
    val airDate: String? = null,
    val episodes: List<EpisodeInfo> = emptyList(),
)

@Serializable
data class EpisodeInfo(
    val season: Int,
    val number: Int,
    val title: String? = null,
    val airDate: String? = null,
    val runtimeMinutes: Int? = null,
)
