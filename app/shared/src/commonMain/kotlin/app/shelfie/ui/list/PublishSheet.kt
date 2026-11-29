package app.shelfie.ui.list

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelfie.data.account.AccountRepository
import app.shelfie.data.account.PublicListDto
import app.shelfie.data.account.PublicListRepository
import app.shelfie.data.account.PublicOptions
import app.shelfie.ui.platform.rememberTextSharer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

data class PublishUi(
    val signedIn: Boolean = false,
    val published: PublicListDto? = null,
    val options: PublicOptions = PublicOptions(),
    val busy: Boolean = false,
    val message: String? = null,
)

/** Publishing one list to the web (needs sign-in; the page is built from the synced copy). */
class PublishViewModel(
    private val listId: String,
    private val publicLists: PublicListRepository,
    account: AccountRepository,
) : ViewModel() {
    private val local = MutableStateFlow(PublishUi())
    private var optionsTouched = false

    val published: StateFlow<PublicListDto?> = publicLists.observe()
        .combine(MutableStateFlow(Unit)) { map, _ -> map[listId] }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val state: StateFlow<PublishUi> = combine(local, published, account.state) { ui, pub, acc ->
        ui.copy(signedIn = acc.user != null, published = pub, options = if (optionsTouched || pub == null) ui.options else pub.options)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, PublishUi())

    /** Picks up links published from another device. */
    fun refresh() {
        viewModelScope.launch { runCatching { publicLists.refresh() } }
    }

    fun setOptions(change: (PublicOptions) -> PublicOptions) {
        val base = if (optionsTouched) local.value.options else (published.value?.options ?: local.value.options)
        optionsTouched = true
        local.update { it.copy(options = change(base)) }
    }

    fun publish() = act { publicLists.publish(listId, state.value.options); optionsTouched = false; "Published" }
    fun unpublish() = act { publicLists.unpublish(listId); optionsTouched = false; "The link no longer works." }
    fun note(text: String) = local.update { it.copy(message = text) }

    private fun act(block: suspend () -> String) {
        if (local.value.busy) return
        viewModelScope.launch {
            local.update { it.copy(busy = true, message = null) }
            val msg = runCatching { block() }.getOrElse { it.message ?: "Something went wrong" }
            local.update { it.copy(busy = false, message = msg) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PublishSheet(listId: String, listName: String, onDismiss: () -> Unit) {
    val viewModel: PublishViewModel = koinViewModel(key = "publish-$listId") { parametersOf(listId) }
    val state by viewModel.state.collectAsState()
    @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
    val share = rememberTextSharer()
    LaunchedEffect(state.signedIn) { if (state.signedIn) viewModel.refresh() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Public, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(12.dp))
                Text("Publish to web", style = MaterialTheme.typography.headlineSmall)
            }
            Text(
                "Anyone with the link can see “$listName” in a browser, read-only, without an account. " +
                    "Your first name is shown. Edits appear after the next sync.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!state.signedIn) {
                Text("Sign in under Settings first: public pages are built from your synced lists.", color = MaterialTheme.colorScheme.error)
            } else {
                val pub = state.published
                if (pub != null) {
                    Card(shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Public", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Text(pub.url, style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onClick = { clipboard.setText(AnnotatedString(pub.url)); viewModel.note("Link copied") }) { Text("Copy link") }
                                if (share != null) OutlinedButton(onClick = { share(pub.url, listName) }) { Text("Share") }
                            }
                        }
                    }
                }
                Option("Show statuses", state.options.showStatuses) { v -> viewModel.setOptions { it.copy(showStatuses = v) } }
                Option("Show ratings", state.options.showRatings) { v -> viewModel.setOptions { it.copy(showRatings = v) } }
                Option("Show notes", state.options.showNotes) { v -> viewModel.setOptions { it.copy(showNotes = v) } }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (state.busy) CircularProgressIndicator(Modifier.size(24.dp))
                    if (pub != null) TextButton(onClick = viewModel::unpublish, enabled = !state.busy) {
                        Text("Make private", color = MaterialTheme.colorScheme.error)
                    }
                    Button(onClick = viewModel::publish, enabled = !state.busy) { Text(if (pub == null) "Publish" else "Update") }
                }
            }
            state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun Option(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
