package app.shelfie.ui.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelfie.data.AddOutcome
import app.shelfie.data.CatalogRepository
import app.shelfie.data.ItemRepository
import app.shelfie.data.ListRepository
import app.shelfie.data.MetadataService
import app.shelfie.data.remote.LinkPreview
import app.shelfie.data.remote.ShelfieApi
import app.shelfie.model.CatalogItem
import app.shelfie.model.Category
import app.shelfie.model.ItemDraft
import app.shelfie.model.ListType
import app.shelfie.model.ShelfList
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

data class ShareState(
    val url: String? = null,
    val loading: Boolean = false,
    val preview: LinkPreview? = null,
    /** The catalog item, when the link is a provider page (TMDB, Open Library, AniList, ...). */
    val catalog: CatalogItem? = null,
    /** Shared text other than the link; saved as the note. */
    val note: String = "",
    val listId: String? = null,
    val newListName: String? = null,
    val saving: Boolean = false,
    val done: String? = null,
    val error: String? = null,
)

/** Saves text or a link shared from another app into a list. */
class ShareViewModel(
    private val api: ShelfieApi,
    private val catalog: CatalogRepository,
    private val metadata: MetadataService,
    private val items: ItemRepository,
    lists: ListRepository,
) : ViewModel() {
    val state = MutableStateFlow(ShareState())
    val lists: StateFlow<List<ShelfList>> = lists.observeLists().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val listRepo = lists
    private var started = false

    fun start(text: String) {
        if (started) return
        started = true
        val url = URL_REGEX.find(text)?.value?.trimEnd('.', ',', ')', ']', '!', '?')
        val rest = if (url == null) text.trim() else text.replace(url, "").trim()
        state.value = ShareState(url = url, note = rest, loading = url != null)
        if (url == null) return
        viewModelScope.launch {
            val preview = runCatching { api.preview(url).value }.getOrNull()
            val resolved = preview?.match?.let { m ->
                runCatching { catalog.item(m.source, m.externalId, Category.fromKey(m.category)).value }.getOrNull()
            }
            state.update { it.copy(loading = false, preview = preview, catalog = resolved) }
        }
    }

    fun setNote(note: String) = state.update { it.copy(note = note) }
    fun selectList(id: String) = state.update { it.copy(listId = id, newListName = null) }
    fun startNewList() = state.update { it.copy(listId = null, newListName = "") }
    fun setNewListName(name: String) = state.update { it.copy(newListName = name) }

    fun save() {
        val s = state.value
        if (s.saving) return
        viewModelScope.launch {
            state.update { it.copy(saving = true, error = null) }
            try {
                val category = s.catalog?.category ?: Category.LINKS
                val listId = when {
                    s.newListName != null -> {
                        val name = s.newListName.trim().ifEmpty { "Saved" }
                        listRepo.createList(name, if (s.catalog != null) ListType.Single(category) else ListType.Mixed)
                    }
                    s.listId != null -> s.listId
                    else -> error("Choose a list")
                }
                val list = lists.value.firstOrNull { it.id == listId }
                val type = list?.type
                if (type is ListType.Single && type.category != category) {
                    error("“${list.name}” only holds ${type.category.label.lowercase()}.")
                }
                val itemId = if (s.catalog != null) {
                    when (val outcome = metadata.add(listId, s.catalog)) {
                        is AddOutcome.Added -> outcome.itemId
                        is AddOutcome.Duplicate -> error("“${outcome.existing.title}” is already in this list.")
                    }
                } else {
                    val p = s.preview
                    items.addItem(
                        listId,
                        ItemDraft(
                            title = p?.title ?: s.url ?: s.note.take(80).ifBlank { "Shared note" },
                            category = Category.LINKS,
                            subtitle = p?.siteName ?: s.url?.let(::hostOf),
                            imageUrl = p?.imageUrl,
                            link = p?.url ?: s.url,
                            description = p?.description,
                        ),
                    )
                }
                // Plain text becomes the title; the full text is kept as the note when it's longer than that.
                if (s.note.isNotBlank() && (s.url != null || s.note.length > 80)) {
                    items.setNotes(itemId, s.note.trim())
                }
                state.update { it.copy(saving = false, done = "Saved to ${list?.name ?: s.newListName}") }
            } catch (e: Exception) {
                state.update { it.copy(saving = false, error = e.message ?: "Couldn't save") }
            }
        }
    }

    companion object {
        private val URL_REGEX = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)
        fun hostOf(url: String) = url.substringAfter("://").substringBefore('/').removePrefix("www.")
    }
}

/** Compact sheet shown over the app that shared something; [onClose] finishes it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSheet(text: String, onClose: () -> Unit, viewModel: ShareViewModel = koinViewModel()) {
    LaunchedEffect(text) { viewModel.start(text) }
    val state by viewModel.state.collectAsState()
    val lists by viewModel.lists.collectAsState()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LaunchedEffect(state.done) { if (state.done != null) { kotlinx.coroutines.delay(900); onClose() } }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Save to Shelfie", style = MaterialTheme.typography.headlineSmall)
            PreviewCard(state)
            OutlinedTextField(
                state.note, viewModel::setNote, label = { Text("Note (optional)") },
                modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5,
            )
            Text("List", style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = state.newListName != null, onClick = viewModel::startNewList,
                        label = { Text("New list") }, leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) },
                    )
                }
                items(lists, key = { it.id }) { list ->
                    FilterChip(
                        selected = state.listId == list.id, onClick = { viewModel.selectList(list.id) },
                        label = { Text(list.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = if (state.listId == list.id) ({ Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) }) else null,
                    )
                }
            }
            if (state.newListName != null) {
                OutlinedTextField(
                    state.newListName!!, viewModel::setNewListName, label = { Text("New list name") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            state.done?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = viewModel::save,
                    enabled = !state.saving && state.done == null && (state.listId != null || state.newListName != null) &&
                        (state.url != null || state.note.isNotBlank()),
                ) { Text(if (state.saving) "Saving…" else "Save") }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PreviewCard(state: ShareState) {
    val title = state.catalog?.title ?: state.preview?.title ?: state.url ?: state.note.take(80)
    val subtitle = state.catalog?.let { c -> listOfNotNull(c.category.label, c.year?.toString()).joinToString(" · ") }
        ?: state.preview?.siteName ?: state.url?.let(ShareViewModel::hostOf)
    val image = state.catalog?.imageUrl ?: state.preview?.imageUrl
    Card(shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (image != null) {
                AsyncImage(image, null, Modifier.size(64.dp).clip(MaterialTheme.shapes.medium), contentScale = ContentScale.Crop)
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (state.catalog != null) Text("Found in the catalog", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            if (state.loading) CircularProgressIndicator(Modifier.size(20.dp))
        }
    }
}
