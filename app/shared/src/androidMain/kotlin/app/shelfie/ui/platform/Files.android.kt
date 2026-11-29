package app.shelfie.ui.platform

import android.content.Intent
import coil3.request.allowHardware
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File

@Composable
actual fun rememberFileSaver(mimeType: String, onDone: (error: String?) -> Unit): ((String, ByteArray) -> Unit)? {
    val context = LocalContext.current
    val pending = remember { arrayOfNulls<ByteArray>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mimeType)) { uri ->
        val bytes = pending[0]
        pending[0] = null
        if (uri == null || bytes == null) return@rememberLauncherForActivityResult onDone(null)
        onDone(runCatching {
            context.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
        }.exceptionOrNull()?.let { it.message ?: "Couldn't save the file" })
    }
    return remember(launcher) {
        { name: String, bytes: ByteArray ->
            pending[0] = bytes
            launcher.launch(name)
        }
    }
}

@Composable
actual fun rememberTextFilePicker(onPicked: (text: String?) -> Unit): ((List<String>) -> Unit)? {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        onPicked(uri?.let { u -> runCatching { context.contentResolver.openInputStream(u)!!.use { it.readBytes().decodeToString() } }.getOrNull() })
    }
    return remember(launcher) { { types: List<String> -> launcher.launch(types.toTypedArray()) } }
}

/** Writes the PNG to the app cache and opens the share sheet through the app's FileProvider. */
@Composable
actual fun rememberImageSharer(): ((String, ByteArray, String) -> Unit)? {
    val context = LocalContext.current
    return remember(context) {
        { name: String, png: ByteArray, text: String ->
            val dir = File(context.cacheDir, "shared").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() } // only the latest shared image is kept
            val file = File(dir, name).apply { writeBytes(png) }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

actual fun ImageBitmap.encodePng(): ByteArray =
    ByteArrayOutputStream().also { asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

actual val appLockSupported: Boolean = true

@Composable
actual fun rememberTextSharer(): ((String, String) -> Unit)? {
    val context = LocalContext.current
    return remember(context) {
        { text: String, title: String ->
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                putExtra(Intent.EXTRA_SUBJECT, title)
            }
            context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

actual fun ImageBitmap.encodeJpeg(quality: Int): ByteArray =
    ByteArrayOutputStream().also { asAndroidBitmap().compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

actual fun coil3.request.ImageRequest.Builder.softwareBitmaps(): coil3.request.ImageRequest.Builder =
    allowHardware(false)
