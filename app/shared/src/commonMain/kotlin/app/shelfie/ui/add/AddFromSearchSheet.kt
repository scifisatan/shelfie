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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelfie.data.remote.ProviderResult
import app.shelfie.model.Category
import app.shelfie.ui.components.ItemArtwork
import app.shelfie.ui.components.Pill
import app.shelfie.ui.home.rememberExpandedSheetState
import kotlinx.coroutines.delay
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * The list's add flow: search the category's provider, tap a result to add it (provider fields and
 * metadata saved, details fetched in the background). Results already in the list are marked and open
 * the existing item instead. "Add manually" opens the manual editor with the query as the title.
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
                    Text("Add to ${state.list?.name.orEmpty()}", style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    state.provider?.let {
                        Text(
                            "Search ${state.category.label.lowercase()} on ${it.displayName}",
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
                        FilterChip(selected = c == state.category, onClick = { viewModel.setCategory(c) }, label = { Text(c.label) })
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
                enabled = state.provider != null,
                shape = MaterialTheme.shapes.extraLarge,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp).focusRequester(focus),
            )

            if (state.providers.size > 1) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                ) {
                    state.providers.forEachIndexed { index, p ->
                        ToggleButton(
                            checked = p.id == state.provider?.id,
                            onCheckedChange = { viewModel.setProvider(p.id) },
                            shapes = when (index) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                state.providers.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(p.displayName, maxLines = 1) }
                    }
                }
            }

            state.note?.let { NoteCard(it) }

            val enterSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
            val exitSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AnimatedContent(
                    targetState = state.results,
                    contentKey = { it::class },
                    transitionSpec = { fadeIn(enterSpec) togetherWith fadeOut(exitSpec) },
                    label = "results",
                ) { results ->
                    when (results) {
                        SearchResults.Idle -> Hint(
                            if (state.provider == null) "Use “Add manually” below."
                            else "Type at least ${state.provider?.minQueryLength ?: 2} characters to search.",
                        )
                        SearchResults.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { LoadingIndicator() }
                        is SearchResults.Failed -> Column(
                            Modifier.fillMaxSize().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                        ) {
                            Text("Search failed", style = MaterialTheme.typography.titleMedium)
                            Text(results.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OutlinedButton(onClick = viewModel::retry) { Text("Try again") }
                        }
                        is SearchResults.Loaded -> if (results.results.isEmpty()) {
                            Hint("No results. Try another spelling, or add it manually.")
                        } else {
                            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
                                items(results.results, key = { it.key() }) { result ->
                                    val existingId = state.inList[result.key()]
                                    ResultRow(
                                        result = result,
                                        inList = existingId != null,
                                        adding = result.key() in state.adding,
                                        onClick = {
                                            if (existingId != null) onOpenItem(existingId) else viewModel.add(result)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    state.message ?: state.provider?.let { "Results from ${it.displayName}" }.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (state.message != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    maxLines = 2,
                )
                TextButton(onClick = { onAddManually(state.query.trim(), state.category) }) {
                    Icon(Icons.Filled.Edit, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Add manually")
                }
            }
        }
    }
}

@Composable
private fun ResultRow(result: ProviderResult, inList: Boolean, adding: Boolean, onClick: () -> Unit) {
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
        colors = ListItemDefaults.colors(),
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
private fun Hint(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), Alignment.TopCenter) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 24.dp),
        )
    }
}
