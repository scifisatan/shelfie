package app.shelfie.ui.platform

import coil3.map.Mapper
import coil3.request.Options

/**
 * Image hosts that send no CORS headers. Keep in sync with NO_CORS_IMAGE_HOSTS in the backend
 * (backend/src/imageProxy.ts).
 */
val NO_CORS_IMAGE_HOSTS = setOf("media.kitsu.app", "media.kitsu.io")

/**
 * Origin of the Worker's `/v1/img` proxy when images are loaded with fetch() and need CORS (the web
 * app); null where images load directly (Android, iOS).
 */
expect val imageProxyOrigin: String?

/** [url] rewritten through [proxyOrigin]'s `/v1/img` when its host sends no CORS headers; else [url]. */
fun corsSafeImageUrl(url: String, proxyOrigin: String?): String {
    if (proxyOrigin == null || !url.startsWith("https://")) return url
    val host = url.removePrefix("https://").substringBefore('/').substringBefore('?').lowercase()
    if (host !in NO_CORS_IMAGE_HOSTS) return url
    return "$proxyOrigin/v1/img?url=${encodeQueryValue(url)}"
}

private fun encodeQueryValue(s: String): String = buildString {
    for (b in s.encodeToByteArray()) {
        val c = b.toInt() and 0xFF
        val ch = c.toChar()
        if (ch.isLetterOrDigit() && c < 0x80 || ch in "-_.~") append(ch)
        else append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 0xF])
    }
}

/** Coil mapper applying [corsSafeImageUrl] to every String image model. */
class CorsSafeImageMapper(private val proxyOrigin: String?) : Mapper<String, String> {
    override fun map(data: String, options: Options): String? =
        corsSafeImageUrl(data, proxyOrigin).takeIf { it != data }
}
