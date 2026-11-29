package app.shelfie.ui.item

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.shelfie.model.Item
import app.shelfie.ui.components.ItemArtwork
import app.shelfie.ui.components.RatingBar
import app.shelfie.ui.components.ratingText

/** Asked right after an item is marked completed: a half-star rating, or skip. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RatingSheet(item: Item, onDismiss: () -> Unit, onRate: (Double) -> Unit) {
    var rating by remember { mutableStateOf(item.rating) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ItemArtwork(item.imageUrl, item.category, size = 72.dp)
            Text(
                "${item.category.completedLabel}! How was it?",
                style = MaterialTheme.typography.headlineSmallEmphasized,
                textAlign = TextAlign.Center,
            )
            Text(item.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            RatingBar(rating, starSize = 48.dp, onRate = { rating = it })
            AnimatedContent(rating, label = "rating") { value ->
                Text(
                    value?.let { "${ratingText(it)} / 5" } ?: "Tap the left or right half of a star",
                    style = if (value != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Skip") }
                Button(onClick = { rating?.let(onRate) }, enabled = rating != null, modifier = Modifier.padding(start = 8.dp)) {
                    Text("Save rating")
                }
            }
        }
    }
}
