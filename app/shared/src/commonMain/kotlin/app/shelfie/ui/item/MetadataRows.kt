package app.shelfie.ui.item

import app.shelfie.model.Category
import app.shelfie.model.Item
import kotlin.math.roundToInt

data class MetadataRow(val label: String, val value: String, val isLink: Boolean = false)

/** Category-specific detail rows, from the item's columns plus its provider metadata. Pure, for tests. */
fun metadataRows(item: Item, providerName: String?): List<MetadataRow> {
    val m = item.metadata
    val rows = mutableListOf<MetadataRow>()
    fun add(label: String, value: String?) { if (!value.isNullOrBlank()) rows += MetadataRow(label, value) }
    fun addCount(label: String, n: Int?) { if (n != null && n > 0) add(label, n.toString()) }

    add(item.category.creatorLabel, item.subtitle.takeIf { item.category != Category.PLACES })
    when (item.category) {
        Category.MOVIES -> {
            add("Released", m?.releaseDate ?: item.year?.toString())
            add("Runtime", m?.runtimeMinutes?.let(::formatRuntime))
        }
        Category.TV -> {
            add("Network", m?.network?.takeIf { it != item.subtitle })
            add("First aired", m?.releaseDate ?: item.year?.toString())
            addCount("Seasons", m?.seasonCount)
            addCount("Episodes", m?.episodeCount)
            add("Episode length", m?.runtimeMinutes?.let(::formatRuntime))
            add("Status", m?.status)
        }
        Category.BOOKS -> {
            add("First published", m?.releaseDate ?: item.year?.toString())
            addCount("Pages", m?.pageCount)
        }
        Category.GAMES -> {
            add("Released", m?.releaseDate ?: item.year?.toString())
            add("Platforms", m?.platforms?.joinToString(", "))
            add("Average playtime", m?.runtimeMinutes?.let { "${(it / 60.0).roundToInt()} h" })
        }
        Category.ANIME -> {
            add("Format", m?.format)
            add("Year", item.year?.toString())
            addCount("Episodes", m?.episodeCount)
            add("Episode length", m?.runtimeMinutes?.let(::formatRuntime))
            add("Status", m?.status)
        }
        Category.MANGA -> {
            add("Format", m?.format)
            add("Year", item.year?.toString())
            addCount("Chapters", m?.chapters)
            addCount("Volumes", m?.volumes)
            add("Status", m?.status)
        }
        Category.ALBUMS -> {
            add("Released", m?.releaseDate ?: item.year?.toString())
            addCount("Tracks", m?.trackCount)
        }
        Category.PODCASTS -> addCount("Episodes", m?.episodeCount)
        Category.PLACES -> {
            add("Type", m?.format)
            add("Address", m?.address ?: item.subtitle)
            if (m?.latitude != null && m.longitude != null) {
                add("Coordinates", "${m.latitude.format5()}, ${m.longitude.format5()}")
            }
        }
        else -> add("Year", item.year?.toString())
    }
    add(if (item.category == Category.ALBUMS || item.category == Category.PODCASTS) "Genre" else "Genres", m?.genres?.joinToString(", "))
    m?.providerRating?.let { add("Rating", "${formatScore(it)}/10" + (providerName?.let { p -> " on $p" } ?: "")) }
    add("Where to watch", m?.watchProviders?.takeIf { it.isNotEmpty() }?.joinToString(", "))
    m?.extras?.forEach { (label, value) ->
        if (value.isNotBlank()) rows += MetadataRow(label, value, isLink = value.startsWith("https://"))
    }
    return rows
}

fun formatRuntime(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
}

private fun formatScore(value: Double): String {
    val tenths = (value * 10).roundToInt()
    return if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
}

private fun Double.format5(): String {
    val scaled = (this * 100_000).roundToInt()
    val sign = if (scaled < 0) "-" else ""
    val abs = kotlin.math.abs(scaled)
    return "$sign${abs / 100_000}.${(abs % 100_000).toString().padStart(5, '0')}"
}
