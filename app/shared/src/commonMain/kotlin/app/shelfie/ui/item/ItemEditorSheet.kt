package app.shelfie.ui.item

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.shelfie.model.Category
import app.shelfie.model.ItemDraft
import app.shelfie.ui.home.rememberExpandedSheetState

/**
 * Manual add / edit. [categoryChoice] is true for mixed lists, where each item picks its category.
 */
@Composable
fun ItemEditorSheet(
    title: String,
    initial: ItemDraft,
    categoryChoice: Boolean,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onSave: (ItemDraft) -> Unit,
) {
    var name by remember { mutableStateOf(initial.title) }
    var subtitle by remember { mutableStateOf(initial.subtitle.orEmpty()) }
    var year by remember { mutableStateOf(initial.year?.toString().orEmpty()) }
    var imageUrl by remember { mutableStateOf(initial.imageUrl.orEmpty()) }
    var link by remember { mutableStateOf(initial.link.orEmpty()) }
    var category by remember { mutableStateOf(initial.category) }
    val yearValid = year.isBlank() || year.toIntOrNull()?.let { it in 0..9999 } == true
    val canSave = name.isNotBlank() && yearValid

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberExpandedSheetState()) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            if (categoryChoice) {
                Text("Category", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Category.entries.forEach { c ->
                        FilterChip(selected = c == category, onClick = { category = c }, label = { Text(c.label) })
                    }
                }
            }
            OutlinedTextField(
                value = name, onValueChange = { name = it }, label = { Text("Title") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = subtitle, onValueChange = { subtitle = it }, label = { Text(category.creatorLabel) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = year, onValueChange = { year = it.filter(Char::isDigit).take(4) }, label = { Text("Year") },
                singleLine = true, isError = !yearValid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = imageUrl, onValueChange = { imageUrl = it }, label = { Text("Image URL (optional)") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = link, onValueChange = { link = it }, label = { Text("Link (optional)") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Button(
                    onClick = {
                        onSave(
                            initial.copy(
                                title = name, category = category, subtitle = subtitle,
                                year = year.toIntOrNull(), imageUrl = imageUrl, link = link,
                            ),
                        )
                    },
                    enabled = canSave,
                ) { Text(confirmLabel) }
            }
        }
    }
}
