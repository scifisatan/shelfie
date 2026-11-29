package app.shelfie.ui.add

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelfie.data.Origin
import app.shelfie.model.CatalogItem
import app.shelfie.model.Category
import app.shelfie.ui.components.ItemArtwork
import app.shelfie.ui.components.Pill
import app.shelfie.ui.home.rememberExpandedSheetState
import kotlinx.coroutines.delay
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * The list's add flow: search the category through the Shelfie server, tap a result to add it (provider
 * fields and metadata saved, details fetched in the background). Results already in the list are marked
 * and open the existing item instead. "Add manually" opens the manual editor with the query as the title.
 * Offline, earlier results for the same query come from the device cache.
 */
@Composable
fun AddFromSearchSheet(
    listId: String,
    onDismiss: () -> Unit,
    onAddManually: (title: String, category: Category) -> Unit,
    onOpenItem: (String) -> Unit,
) {
    val viewModel = koinViewModel<ProviderSearchViewModel>(key = "add-$listId") { parametersOf(listId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val addManually = { onAddManually(state.query.trim(), state.category) }

    LaunchedEffect(Unit) {
        delay(250)
        runCatching { focus.requestFocus() }
    }
    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(2_500)
            viewModel.consumeMessage()
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberExpandedSheetState()) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f).imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Add to ${state.list?.name.orEmpty()}",
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    state.info?.sourceName?.takeIf { state.searchable }?.let {
                        Text(
                            "Search ${state.category.label.lowercase()} on $it",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Close") }
            }

            if (state.categories.size > 1) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    items(state.categories, key = { it.key }) { c ->
                        run {
                            val accent = app.shelfie.ui.components.categoryAccent(c)
                            FilterChip(
                                selected = c == state.category, onClick = { viewModel.setCategory(c) }, label = { Text(c.label) },
                                colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(selectedContainerColor = accent.container, selectedLabelColor = accent.onContainer),
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::setQuery,
                placeholder = { Text("Search ${state.category.label.lowercase()}") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) IconButton(onClick = { viewModel.setQuery("") }) { Icon(Icons.Filled.Clear, "Clear") }
                },
                singleLine = true,
                enabled = state.searchable,
                shape = MaterialTheme.shapes.extraLarge,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp).focusRequester(focus),
            )

            val results = state.results
            val notice = when {
                !state.searchable -> state.info?.notice ?: "There is no search for ${state.category.label.lowercase()} yet. Add items manually."
                results is SearchResults.Loaded && results.origin is Origin.Device -> "Offline: showing results saved on this device."
                else -> state.info?.notice
            }
            notice?.let { NoteCard(it) }

            val enterSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
            val exitSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AnimatedContent(
                    targetState = results,
                    // Cached results shown while loading and the final list share one slot (no flash).
                    contentKey = { if (it is SearchResults.Loading && it.cached.isNotEmpty()) SearchResults.Loaded::class else it::class },
                    transitionSpec = { fadeIn(enterSpec) togetherWith fadeOut(exitSpec) },
                    label = "results",
                ) { res ->
                    when (res) {
                        SearchResults.Idle -> Hint(
                            if (!state.searchable) "Use “Add manually” below."
                            else "Type at least ${state.minQueryLength} characters to search.",
                        )
                        is SearchResults.Loading -> if (res.cached.isEmpty()) {
                            Box(Modifier.fillMaxSize(), Alignment.Center) { LoadingIndicator() }
                        } else {
                            ResultList(res.cached, state, viewModel, onOpenItem)
                        }
                        is SearchResults.Loaded -> if (res.results.isEmpty()) {
                            Hint("No results. Try another spelling, or add it manually.")
                        } else {
                            ResultList(res.results, state, viewModel, onOpenItem)
                        }
                        SearchResults.Offline -> Message(
                            title = "You’re offline",
                            body = "Search needs the server, and nothing is saved on this device for this search yet.",
                            offline = true,
                        ) {
                            OutlinedButton(onClick = viewModel::retry) { Text("Try again") }
                            Button(onClick = addManually) { Text("Add manually") }
                        }
                        is SearchResults.Failed -> Message(title = "Search failed", body = res.message) {
                            OutlinedButton(onClick = viewModel::retry) { Text("Try again") }
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    state.message ?: footerText(state),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (state.message != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    maxLines = 2,
                )
                TextButton(onClick = addManually) {
                    Icon(Icons.Filled.Edit, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Add manually")
                }
            }
        }
    }
}

/** "Results from TMDB", plus where they came from when it wasn't a fresh provider call. */
private fun footerText(state: ProviderSearchUiState): String {
    val res = state.results as? SearchResults.Loaded
        ?: return state.info?.sourceName?.takeIf { state.searchable }?.let { "Results from $it" }.orEmpty()
    val from = res.sourceName?.let { "Results from $it" }.orEmpty()
    return when (val origin = res.origin) {
        is Origin.Device -> "$from · saved on this device"
        is Origin.Server -> if (origin.serverCache == null || origin.serverCache == "miss") from else "$from · cached"
    }
}

@Composable
private fun ResultList(
    results: List<CatalogItem>,
    state: ProviderSearchUiState,
    viewModel: ProviderSearchViewModel,
    onOpenItem: (String) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
        items(results, key = { it.key() }) { result ->
            val existingId = state.inList[result.key()]
            ResultRow(
                result = result,
                inList = existingId != null,
                adding = result.key() in state.adding,
                onClick = { if (existingId != null) onOpenItem(existingId) else viewModel.add(result) },
            )
        }
    }
}

@Composable
private fun ResultRow(result: CatalogItem, inList: Boolean, adding: Boolean, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { ItemArtwork(result.imageUrl, result.category, size = 56.dp) },
        headlineContent = { Text(result.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            val meta = listOfNotNull(result.year?.toString(), result.creator).joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = {
            when {
                inList -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(4.dp))
                    Pill("In list")
                }
                adding -> LoadingIndicator(Modifier.size(40.dp))
                else -> FilledTonalIconButton(onClick = onClick) { Icon(Icons.Filled.Add, "Add ${result.title}") }
            }
        },
    )
}

@Composable
private fun NoteCard(text: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 8.dp),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Info, null, Modifier.size(20.dp))
            Spacer(Modifier.size(12.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Message(title: String, body: String, offline: Boolean = false, actions: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        if (offline) Icon(Icons.Filled.CloudOff, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    }
}

@Composable
private fun Hint(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), Alignment.TopCenter) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 24.dp),
            textAlign = TextAlign.Center,
        )
    }
}
