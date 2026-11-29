package app.shelfie.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.shelfie.model.ItemStatus
import app.shelfie.model.ItemWithList

/** An item shown outside its list (tag view, search results). */
@Composable
fun ItemWithListRow(entry: ItemWithList, onClick: () -> Unit) {
    val item = entry.item
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { ItemArtwork(item.imageUrl, item.category, size = 44.dp) },
        headlineContent = { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill(item.category.statusLabel(item.status))
                if (item.status == ItemStatus.COMPLETED && item.rating != null) RatingBar(item.rating, starSize = 14.dp)
                Text("in ${entry.listName}", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
    )
}
