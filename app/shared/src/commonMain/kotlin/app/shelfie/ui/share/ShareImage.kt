package app.shelfie.ui.share

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.shelfie.config.AppConfig
import app.shelfie.ui.platform.encodePng
import app.shelfie.ui.platform.rememberImageSharer
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/** What goes on a shareable card: a list (title, counts, covers) or a single item. */
data class ShareCard(val title: String, val subtitle: String, val coverUrls: List<String>, val footer: String? = null)

/**
 * Previews the card, then renders it to a PNG and shares it (Android share sheet; a download on the web).
 * The preview is what gets captured, so covers are loaded before sharing.
 */
@Composable
fun ShareImageDialog(card: ShareCard, onDismiss: () -> Unit) {
    val share = rememberImageSharer()
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share as image") },
        text = {
            Column {
                Box(
                    Modifier.drawWithContent {
                        layer.record { this@drawWithContent.drawContent() }
                        drawLayer(layer)
                    },
                ) { CardContent(card) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = share != null,
                onClick = {
                    scope.launch {
                        runCatching {
                            val png = layer.toImageBitmap().encodePng()
                            val name = card.title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "shelfie" }
                            share!!("$name.png", png, "${card.title} on ${AppConfig.APP_NAME}")
                        }.onSuccess { onDismiss() }.onFailure { error = it.message ?: "Couldn't create the image" }
                    }
                },
            ) { Text("Share") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun CardContent(card: ShareCard) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(scheme.primaryContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val covers = card.coverUrls.take(9)
        if (covers.size == 1) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                AsyncImage(
                    covers[0], null,
                    Modifier.width(160.dp).aspectRatio(2f / 3f).clip(MaterialTheme.shapes.medium).background(scheme.surfaceVariant),
                    contentScale = ContentScale.Crop,
                )
            }
        } else if (covers.isNotEmpty()) {
            val columns = 3
            covers.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { url ->
                        AsyncImage(
                            url, null,
                            Modifier.weight(1f).aspectRatio(2f / 3f).clip(MaterialTheme.shapes.small).background(scheme.surfaceVariant),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    repeat(columns - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
        Column {
            Text(card.title, style = MaterialTheme.typography.headlineSmall, color = scheme.onPrimaryContainer, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(card.subtitle, style = MaterialTheme.typography.bodyMedium, color = scheme.onPrimaryContainer)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            card.footer?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onPrimaryContainer, modifier = Modifier.weight(1f)) }
                ?: Box(Modifier.weight(1f))
            Box(Modifier.width(8.dp))
            Text(AppConfig.APP_NAME, style = MaterialTheme.typography.labelLarge, color = scheme.primary)
        }
    }
}
