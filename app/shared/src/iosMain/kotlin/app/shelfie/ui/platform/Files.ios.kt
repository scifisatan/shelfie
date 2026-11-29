package app.shelfie.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

// No iOS app yet: file exchange and sharing are not wired up.
@Composable
actual fun rememberFileSaver(mimeType: String, onDone: (error: String?) -> Unit): ((String, ByteArray) -> Unit)? = null

@Composable
actual fun rememberTextFilePicker(onPicked: (text: String?) -> Unit): ((List<String>) -> Unit)? = null

@Composable
actual fun rememberImageSharer(): ((String, ByteArray, String) -> Unit)? = null

actual fun ImageBitmap.encodePng(): ByteArray =
    Image.makeFromBitmap(asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes

actual val appLockSupported: Boolean = false

@Composable
actual fun rememberTextSharer(): ((String, String) -> Unit)? = null

actual fun ImageBitmap.encodeJpeg(quality: Int): ByteArray =
    Image.makeFromBitmap(asSkiaBitmap()).encodeToData(EncodedImageFormat.JPEG, quality)!!.bytes

actual fun coil3.request.ImageRequest.Builder.softwareBitmaps(): coil3.request.ImageRequest.Builder = this
