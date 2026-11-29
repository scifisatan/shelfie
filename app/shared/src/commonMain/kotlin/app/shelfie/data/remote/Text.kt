package app.shelfie.data.remote

private val breaks = Regex("(?i)<br\\s*/?>|</p>\\s*<p[^>]*>")
private val tags = Regex("<[^>]+>")
private val blankLines = Regex("\n{3,}")
private val entities = mapOf(
    "&amp;" to "&", "&quot;" to "\"", "&#39;" to "'", "&apos;" to "'", "&lt;" to "<", "&gt;" to ">",
    "&nbsp;" to " ", "&#8217;" to "’", "&mdash;" to "—", "&ndash;" to "–", "&hellip;" to "…",
)

/** Provider descriptions often contain light HTML (TVmaze, AniList, RAWG). Show them as plain text. */
internal fun String?.plainText(): String? {
    if (this.isNullOrBlank()) return null
    var s = replace("\r\n", "\n").replace(breaks, "\n")
    s = s.replace(tags, "")
    entities.forEach { (k, v) -> s = s.replace(k, v) }
    return s.lines().joinToString("\n") { it.trim() }.replace(blankLines, "\n\n").trim().ifEmpty { null }
}

/** "2022-02-18" or "2022-02-18T12:00:00Z" -> 2022. */
internal fun yearOf(date: String?): Int? =
    date?.takeIf { it.length >= 4 }?.substring(0, 4)?.toIntOrNull()?.takeIf { it in 1..9999 }

internal fun String?.nonBlank(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

internal fun Double.roundTo1(): Double = kotlin.math.round(this * 10.0) / 10.0
