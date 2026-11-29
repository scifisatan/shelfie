package app.shelfie.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shelfie.data.account.AccountApi
import app.shelfie.data.account.AccountRepository
import app.shelfie.data.account.AccountState
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Instant

class AccountViewModel(private val account: AccountRepository, api: AccountApi) : ViewModel() {
    val state: StateFlow<AccountState> = account.state
    val apiBaseUrl = api.baseUrl
    val message = MutableStateFlow<String?>(null)

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch {
            message.value = null
            runCatching { block() }.onFailure { message.value = it.message ?: "Something went wrong" }
        }
    }

    fun signInWithIdToken(token: String) = run { account.signInWithGoogleIdToken(token) }
    fun signInDev(email: String) = run { account.signInDev(email) }
    fun syncNow() = account.syncNow()
    fun signOut(removeData: Boolean) = run { account.signOut(removeData) }
    fun deleteAccount() = run { account.deleteAccount() }
    fun showError(text: String) { message.value = text }
}

/** Settings → Account: sync and backup are optional; everything works signed out. */
@Composable
fun AccountScreen(viewModel: AccountViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsState()
    val message by viewModel.message.collectAsState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var confirmSignOut by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val googleSignIn = rememberGoogleSignIn(viewModel.apiBaseUrl, viewModel::signInWithIdToken, viewModel::showError)

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = { LargeFlexibleTopAppBar(title = { Text("Settings") }, scrollBehavior = scrollBehavior) },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Account", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            val user = state.user
            if (user == null) {
                SignedOutCard(state, googleSignIn, viewModel::signInDev)
            } else {
                Card(shape = MaterialTheme.shapes.extraLarge, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (user.pictureUrl != null) {
                                AsyncImage(user.pictureUrl, null, Modifier.size(56.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                                Spacer(Modifier.width(16.dp))
                            }
                            Column {
                                Text(user.name ?: "Signed in", style = MaterialTheme.typography.titleLarge)
                                user.email?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                            }
                        }
                        Text(
                            when {
                                state.syncing -> "Syncing…"
                                state.error != null -> "Last sync failed: ${state.error}"
                                state.lastSyncedAt != null -> "Last synced ${formatTime(state.lastSyncedAt!!)}"
                                else -> "Not synced yet"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = viewModel::syncNow, enabled = !state.syncing) { Text("Sync now") }
                            OutlinedButton(onClick = { confirmSignOut = true }) { Text("Sign out") }
                            if (state.syncing) CircularProgressIndicator(Modifier.size(24.dp))
                        }
                    }
                }
                TextButton(onClick = { confirmDelete = true }) {
                    Text("Delete account", color = MaterialTheme.colorScheme.error)
                }
            }
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out?") },
            text = { Text("Your lists are backed up in your account. Keep a copy on this device, or remove it?") },
            confirmButton = { TextButton(onClick = { confirmSignOut = false; viewModel.signOut(removeData = false) }) { Text("Keep on device") } },
            dismissButton = { TextButton(onClick = { confirmSignOut = false; viewModel.signOut(removeData = true) }) { Text("Remove from device") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete account?") },
            text = { Text("This removes your account and its backup from the server. Lists on this device stay. This can't be undone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.deleteAccount() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SignedOutCard(state: AccountState, googleSignIn: (() -> Unit)?, onDevSignIn: (String) -> Unit) {
    Card(shape = MaterialTheme.shapes.extraLarge, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Filled.CloudSync, null, Modifier.size(40.dp))
            Text("Sync and backup", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Optional. Sign in to back up your lists and keep them in sync across your devices. " +
                    "Without an account everything stays on this device and works the same.",
                style = MaterialTheme.typography.bodyMedium,
            )
            val serverReady = state.config?.let { it.googleWeb || it.googleToken } == true
            val enabled = googleSignIn != null && serverReady
            Button(onClick = { googleSignIn?.invoke() }, enabled = enabled) { Text("Sign in with Google") }
            if (!enabled) {
                Text(
                    when {
                        !state.checked -> "Checking the server…"
                        state.config == null -> "Can't reach the server right now."
                        !serverReady -> "Google sign-in isn't set up on this server."
                        else -> "Google sign-in isn't available in this build."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (state.config?.dev == true) {
                var email by remember { mutableStateOf("dev@example.com") }
                OutlinedTextField(
                    email, { email = it }, label = { Text("Dev sign-in email (local only)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(),
                )
                FilledTonalButton(onClick = { onDevSignIn(email.trim()) }, enabled = email.contains('@')) { Text("Dev sign-in") }
            }
        }
    }
}

private fun formatTime(millis: Long): String {
    val t = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${t.date} ${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
}
