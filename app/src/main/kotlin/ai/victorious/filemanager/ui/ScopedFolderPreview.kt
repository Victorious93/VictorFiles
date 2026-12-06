package ai.victorious.filemanager.ui

import ai.victorious.filemanager.core.fleet.OwnerFolderPreview.Request
import ai.victorious.filemanager.core.fleet.ScopedFolderMetadata.Snapshot
import ai.victorious.filemanager.fleet.LocalMediaFolders
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.UUID

internal class ScopedFolderPreviewUi(
    val open: (UUID) -> Unit,
    val closeIf: (UUID) -> Unit,
)

@Composable
internal fun rememberScopedFolderPreview(
    folders: LocalMediaFolders,
    summaries: List<LocalMediaFolders.Summary>,
): ScopedFolderPreviewUi {
    var request by remember(folders) { mutableStateOf<Request?>(null) }
    val controller = folders.preview
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    fun show(grant: UUID, folder: UUID? = null) {
        request = controller.start(grant, folder)
    }

    fun close() {
        val previous = request
        request = null
        previous?.let(controller::stop)
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) close() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            close()
        }
    }

    val current = request
    if (current != null && summaries.any { it.id == current.grantId }) {
        var snapshot by remember(current) { mutableStateOf<Snapshot?>(null) }
        var finished by remember(current) { mutableStateOf(false) }
        DisposableEffect(current) { onDispose { controller.stop(current) } }
        LaunchedEffect(current) {
            val result = withContext(Dispatchers.IO) { controller.read(current) }
            if (controller.isCurrent(current) && request === current) {
                snapshot = result
                finished = true
            }
        }
        LaunchedEffect(current, finished) {
            while (finished && request === current) {
                val allowed = withContext(Dispatchers.IO) { controller.mayShow(current) }
                if (request === current && !allowed) {
                    close()
                    break
                }
                delay(1_000)
            }
        }
        AlertDialog(
            onDismissRequest = ::close,
            title = { Text("Local folder preview") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    val page = snapshot
                    when {
                        !finished -> Text("Checking folder access…")
                        page == null -> Text("Folder preview unavailable for this provider or grant.")
                        page.entries.isEmpty() -> Text("No verified entries on this page.")
                        else -> page.entries.forEach { entry ->
                            val nested = entry.folderHandle
                            if (nested == null) Text(entry.displayName, style = MaterialTheme.typography.bodyMedium)
                            else TextButton(onClick = { show(current.grantId, nested) }) {
                                Text("Folder: ${entry.displayName}")
                            }
                        }
                    }
                    if (page?.limited == true) Text("Only the first bounded page is shown.")
                }
            },
            confirmButton = { TextButton(onClick = ::close) { Text("Close") } },
            dismissButton = { TextButton(onClick = { show(current.grantId) }) { Text("Selected folder") } },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        )
    }
    return ScopedFolderPreviewUi(
        open = { id -> show(id) },
        closeIf = { id -> if (request?.grantId == id) close() },
    )
}
