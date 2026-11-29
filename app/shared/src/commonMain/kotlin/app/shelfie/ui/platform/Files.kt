package app.shelfie.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

/**
 * Saves a file the user names (Android: the system "create document" picker; web: a download), or null
 * where unsupported. [onDone] gets an error message, or null on success/cancel.
 */
@Composable
expect fun rememberFileSaver(mimeType: String, onDone: (error: String?) -> Unit): ((fileName: String, bytes: ByteArray) -> Unit)?

/** Lets the user pick a text file (Android: "open document"; web: a file input). Null where unsupported. */
@Composable
expect fun rememberTextFilePicker(onPicked: (text: String?) -> Unit): ((mimeTypes: List<String>) -> Unit)?

/** Shares a PNG: Android opens the share sheet; the web downloads it. Null where unsupported. */
@Composable
expect fun rememberImageSharer(): ((fileName: String, png: ByteArray, text: String) -> Unit)?

expect fun ImageBitmap.encodePng(): ByteArray

/** Whether this platform offers the biometric app lock (Android only). */
expect val appLockSupported: Boolean

/** Shares a link: Android's share sheet, the Web Share API where the browser has it. Null where unsupported. */
@Composable
expect fun rememberTextSharer(): ((text: String, title: String) -> Unit)?
