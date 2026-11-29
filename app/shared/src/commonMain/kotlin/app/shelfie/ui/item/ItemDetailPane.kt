package app.shelfie.ui.item

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Share
import app.shelfie.ui.share.ShareCard
import app.shelfie.ui.share.ShareImageDialog
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelfie.model.ItemDraft
import app.shelfie.model.ItemStatus
import app.shelfie.ui.components.ConfirmDialog
import app.shelfie.ui.components.EmptyState
import app.shelfie.ui.components.ItemArtwork
import app.shelfie.ui.components.RatingBar
import app.shelfie.ui.components.TextInputDialog
import app.shelfie.ui.components.ratingText
import kotlinx.coroutines.delay
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** Item detail. Used as the detail pane on wide screens and as a full screen on phones. */
@Composable
fun ItemDetailPane(
    itemId: String,
    showBack: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = koinViewModel<ItemDetailViewModel>(key = "item-$itemId") { parametersOf(itemId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    val canShareImage = app.shelfie.ui.platform.rememberImageSharer() != null
    var newTag by remember { mutableStateOf(false) }
    val item = state.item

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.list?.name.orEmpty()) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(if (showBack) Icons.AutoMirrored.Filled.ArrowBack else Icons.Filled.Close, "Close")
                    }
                },
                actions = {
                    if (item != null) {
                        IconToggleButton(checked = item.pinned, onCheckedChange = viewModel::setPinned) {
                            Icon(
                                if (item.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                contentDescription = if (item.pinned) "Unpin" else "Pin",
                            )
                        }
                        if (canShareImage) IconButton(onClick = { sharing = true }) { Icon(Icons.Filled.Share, "Share as image") }
                        IconButton(onClick = { editing = true }) { Icon(Icons.Filled.Edit, "Edit") }
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete") }
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { LoadingIndicator() }
            item == null -> EmptyState("Item not found", "It may have been deleted.", padding = padding)
            else -> Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                HeroHeader(item, state.providerName)
                ProviderActions(
                    item = item,
                    providerName = state.providerName,
                    canRefresh = state.canRefresh,
                    refreshing = state.refreshing,
                    error = state.refreshError,
                    onRefresh = viewModel::refreshDetails,
                )

                // Status: connected expressive toggle buttons with category-specific labels.
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Status", style = MaterialTheme.typography.titleSmall)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    ) {
                        val statuses = item.category.statuses
                        statuses.forEachIndexed { index, status ->
                            ToggleButton(
                                checked = item.status == status,
                                onCheckedChange = { viewModel.setStatus(status) },
                                shapes = when (index) {
                                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    statuses.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                            ) {
                                // Labels can be long ("Want to watch"): wrap rather than truncate on phones.
                                Text(
                                    item.category.statusLabel(status),
                                    maxLines = 2,
                                    textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }

                // Rating is asked for on completion; dropped items can still be rated by hand.
                AnimatedVisibility(
                    visible = item.status == ItemStatus.COMPLETED || item.status == ItemStatus.DROPPED,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Your rating", style = MaterialTheme.typography.titleSmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RatingBar(item.rating, starSize = 36.dp, onRate = viewModel::setRating)
                            Text(
                                item.rating?.let { ratingText(it) } ?: "Tap to rate",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }

                TimelineDatesCard(item, onStarted = viewModel::setStartedOn, onFinished = viewModel::setFinishedOn)

                NotesField(item.id, item.notes.orEmpty(), viewModel::saveNotes)

                item.description?.let { DescriptionBlock(it) }
                MetadataCard(metadataRows(item, state.providerName))
                SeasonsSection(state.seasons)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Tags", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val assigned = state.itemTags.map { it.id }.toSet()
                        state.allTags.forEach { tag ->
                            val selected = tag.id in assigned
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.toggleTag(tag.id) },
                                label = { Text(tag.name) },
                                leadingIcon = if (selected) {
                                    { Icon(Icons.Filled.Check, null, Modifier.padding(0.dp)) }
                                } else null,
                                colors = FilterChipDefaults.filterChipColors(),
                            )
                        }
                        AssistChip(
                            onClick = { newTag = true },
                            label = { Text("New tag") },
                            leadingIcon = { Icon(Icons.Filled.Add, null) },
                        )
                    }
                }
            }
        }
    }

    if (state.askRating && item != null) {
        RatingSheet(item, onDismiss = viewModel::dismissRating, onRate = viewModel::rateFromSheet)
    }
    if (editing && item != null) {
        ItemEditorSheet(
            title = "Edit item",
            initial = ItemDraft(
                title = item.title, category = item.category, subtitle = item.subtitle, year = item.year,
                imageUrl = item.imageUrl, link = item.link, externalId = item.externalId, source = item.source,
            ),
            categoryChoice = state.list?.type is app.shelfie.model.ListType.Mixed,
            confirmLabel = "Save",
            onDismiss = { editing = false },
        ) { viewModel.updateDetails(it); editing = false }
    }
    if (sharing && item != null) {
        ShareImageDialog(
            ShareCard(
                title = item.title,
                subtitle = listOfNotNull(
                    item.category.statusLabel(item.status),
                    item.rating?.let { "★ ${ratingText(it)}" },
                    item.year?.toString(),
                ).joinToString(" · "),
                coverUrls = listOfNotNull(item.imageUrl),
                footer = item.subtitle,
            ),
            onDismiss = { sharing = false },
        )
    }
    if (confirmDelete && item != null) {
        ConfirmDialog("Delete \"${item.title}\"?", "This removes it from the list.", "Delete", { confirmDelete = false }) {
            viewModel.delete(); confirmDelete = false; onBack()
        }
    }
    if (newTag) {
        TextInputDialog("New tag", "Name", "Add", onDismiss = { newTag = false }) {
            viewModel.createAndAddTag(it); newTag = false
        }
    }
}

/** Notes save automatically shortly after typing stops. */
@Composable
private fun NotesField(itemId: String, saved: String, onSave: (String) -> Unit) {
    var text by remember(itemId) { mutableStateOf(saved) }
    LaunchedEffect(itemId, text) {
        if (text != saved) {
            delay(600)
            onSave(text)
        }
    }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text("Notes") },
        minLines = 3,
        modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp),
    )
}
