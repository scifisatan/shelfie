package app.shelfie.ui.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.shelfie.data.remote.ApiException
import app.shelfie.data.shared.DeepLinks
import app.shelfie.data.shared.SharedListImporter
import kotlinx.coroutines.CancellationException
import org.koin.compose.koinInject

/**
 * Runs a pending "Add to my shelf" import (see [DeepLinks]): a small progress dialog, then [onOpenList] with
 * the new list. Failures stay in the dialog with Try again.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SharedListImportHost(onOpenList: (listId: String) -> Unit) {
    val slug by DeepLinks.pendingImport.collectAsState()
    val current = slug ?: return
    val importer = koinInject<SharedListImporter>()
    var attempt by remember(current) { mutableIntStateOf(0) }
    var error by remember(current) { mutableStateOf<String?>(null) }

    LaunchedEffect(current, attempt) {
        error = null
        try {
            val result = importer.import(current)
            DeepLinks.consume()
            onOpenList(result.listId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = when {
                e is ApiException.Http && e.status == 404 -> "This list isn't available anymore. The owner may have made it private."
                e is ApiException.Offline -> "Can't reach the server. Check your connection and try again."
                else -> "Something went wrong: ${e.message ?: "unknown error"}"
            }
        }
    }

    val message = error
    if (message == null) {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text("Adding to your shelf") },
            text = { Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) { LoadingIndicator() } },
        )
    } else {
        AlertDialog(
            onDismissRequest = { DeepLinks.consume() },
            confirmButton = { TextButton(onClick = { attempt++ }) { Text("Try again") } },
            dismissButton = { TextButton(onClick = { DeepLinks.consume() }) { Text("Close") } },
            title = { Text("Couldn't add this list") },
            text = { Text(message) },
        )
    }
}
