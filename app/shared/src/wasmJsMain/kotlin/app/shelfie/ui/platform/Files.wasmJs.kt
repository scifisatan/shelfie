package app.shelfie.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import kotlinx.browser.document
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.khronos.webgl.Uint8Array
import org.khronos.webgl.set
import org.w3c.dom.HTMLAnchorElement
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.url.URL
import org.w3c.files.Blob
import org.w3c.files.BlobPropertyBag
import org.w3c.files.FileReader
import org.w3c.files.get

private fun download(fileName: String, mimeType: String, bytes: ByteArray) {
    val array = Uint8Array(bytes.size)
    for (i in bytes.indices) array[i] = bytes[i]
    val blob = Blob(listOf(array).toJsArray(), BlobPropertyBag(type = mimeType))
    val url = URL.createObjectURL(blob)
    val a = document.createElement("a") as HTMLAnchorElement
    a.href = url
    a.download = fileName
    document.body?.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
}

private fun <T : JsAny?> List<T>.toJsArray(): JsArray<T> {
    val out = JsArray<T>()
    forEachIndexed { i, v -> out[i] = v }
    return out
}

@Composable
actual fun rememberFileSaver(mimeType: String, onDone: (error: String?) -> Unit): ((String, ByteArray) -> Unit)? =
    remember(mimeType) {
        { name: String, bytes: ByteArray ->
            runCatching { download(name, mimeType, bytes) }.let { onDone(it.exceptionOrNull()?.message) }
        }
    }

@Composable
actual fun rememberTextFilePicker(onPicked: (text: String?) -> Unit): ((List<String>) -> Unit)? =
    remember {
        { types: List<String> ->
            val input = document.createElement("input") as HTMLInputElement
            input.type = "file"
            input.accept = types.joinToString(",")
            input.onchange = {
                val file = input.files?.get(0)
                if (file == null) onPicked(null) else {
                    val reader = FileReader()
                    reader.onload = { onPicked((reader.result as? JsString)?.toString()) }
                    reader.onerror = { onPicked(null) }
                    reader.readAsText(file)
                }
            }
            input.click()
        }
    }

/** "Share as image" is mobile-only. */
@Composable
actual fun rememberImageSharer(): ((String, ByteArray, String) -> Unit)? = null

actual fun ImageBitmap.encodePng(): ByteArray =
    Image.makeFromBitmap(asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes

actual val appLockSupported: Boolean = false

private fun canWebShare(): Boolean = js("typeof navigator.share === 'function'")
private fun webShare(url: String, title: String): Unit = js("{ navigator.share({ url: url, title: title }).catch(function () {}); }")

@Composable
actual fun rememberTextSharer(): ((String, String) -> Unit)? =
    remember { if (canWebShare()) { text: String, title: String -> webShare(text, title) } else null }

actual fun ImageBitmap.encodeJpeg(quality: Int): ByteArray =
    Image.makeFromBitmap(asSkiaBitmap()).encodeToData(EncodedImageFormat.JPEG, quality)!!.bytes

actual fun coil3.request.ImageRequest.Builder.softwareBitmaps(): coil3.request.ImageRequest.Builder = this
