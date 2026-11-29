package app.shelfie.ui.item

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.shelfie.model.Item
import app.shelfie.model.ItemStatus
import app.shelfie.ui.components.DatePickDialog
import app.shelfie.ui.components.formatDay
import app.shelfie.ui.components.millisToDate
import app.shelfie.ui.components.today
import kotlinx.datetime.LocalDate

private enum class DateField { STARTED, FINISHED }

/** "Started on …" and "Finished on …", which place the item on the timeline. Both can be corrected. */
@Composable
fun TimelineDatesCard(item: Item, onStarted: (LocalDate) -> Unit, onFinished: (LocalDate) -> Unit) {
    val finished = item.completedAt?.takeIf { item.status == ItemStatus.COMPLETED }
    if (item.startedAt == null && finished == null && item.status != ItemStatus.IN_PROGRESS) return
    var editing by remember { mutableStateOf<DateField?>(null) }
    val today = today()

    Column(Modifier.fillMaxWidth().widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Timeline", style = MaterialTheme.typography.titleSmall)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            // Two-state categories (wines, places, links...) have no "started" moment unless one was set.
            val showStarted = item.category.inProgressLabel != null || item.startedAt != null
            if (showStarted) {
                DateRow("Started on", item.startedAt?.let { formatDay(millisToDate(it), today) } ?: "Not set") {
                    editing = DateField.STARTED
                }
            }
            if (finished != null) {
                if (showStarted) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                DateRow("Finished on", formatDay(millisToDate(finished), today)) { editing = DateField.FINISHED }
            }
        }
    }

    when (editing) {
        null -> Unit
        DateField.STARTED -> DatePickDialog(
            initial = item.startedAt?.let(::millisToDate) ?: today,
            onDismiss = { editing = null },
        ) { onStarted(it); editing = null }
        DateField.FINISHED -> DatePickDialog(
            initial = finished?.let(::millisToDate) ?: today,
            onDismiss = { editing = null },
        ) { onFinished(it); editing = null }
    }
}

@Composable
private fun DateRow(label: String, value: String, onEdit: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
        IconButton(onClick = onEdit) { Icon(Icons.Filled.EditCalendar, "Edit ${label.lowercase()}") }
    }
}
