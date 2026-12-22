package ai.victorious.filemanager.ui

import ai.victorious.filemanager.fleet.LocalMediaFolders
import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun LocalMediaFoldersSection(folders: LocalMediaFolders, onEvent: (UiEvent) -> Unit) {
    var pkg by remember { mutableStateOf(LocalMediaFolders.DCA_RELEASE) }
    var bot by remember { mutableStateOf("") }
    var conversation by remember { mutableStateOf("") }
    // Deliberately not saveable: a result after the owner review screen is destroyed grants nothing.
    var selection by remember(pkg, bot, conversation) { mutableStateOf(false) }
    var contentAllowed by remember(pkg, bot, conversation, selection) { mutableStateOf(false) }
    var pending by remember { mutableStateOf<LocalMediaFolders.Target?>(null) }
    val summaries by folders.summaries.collectAsState()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val target = pending
        pending = null
        val data = result.data
        val uri = data?.data
        if (target != null && result.resultCode == Activity.RESULT_OK && data != null && uri != null) {
            val ok = folders.acceptPickerResult(target, uri, data.flags)
            onEvent(UiEvent.ShowMessage(if (ok) "Folder access saved for this session." else "No folder access was granted."))
        }
    }

    LaunchedEffect(folders) {
        while (true) {
            withContext(Dispatchers.IO) { folders.refresh() }
            delay(10_000)
        }
    }

    Text("Scoped media folders", style = MaterialTheme.typography.titleSmall)
    Text(
        "Prepare an exact DroidCommand bot and conversation grant. It expires after 15 minutes or when the app loses access. " +
            "DroidCommand can browse names. Selection allows file handles for review. Sending requires separate approval.",
        style = MaterialTheme.typography.bodySmall,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = pkg == LocalMediaFolders.DCA_RELEASE, onClick = { pkg = LocalMediaFolders.DCA_RELEASE }, label = { Text("Release") })
        FilterChip(selected = pkg == LocalMediaFolders.DCA_DEBUG, onClick = { pkg = LocalMediaFolders.DCA_DEBUG }, label = { Text("Debug") })
    }
    OutlinedTextField(
        value = bot, onValueChange = { if (it.length <= 128) bot = it }, label = { Text("Bot ID") },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = conversation, onValueChange = { if (it.length <= 128) conversation = it }, label = { Text("Conversation ID") },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    FilterChip(
        selected = selection,
        enabled = pending == null,
        onClick = { selection = !selection },
        label = { Text("Allow attachment selection for review") },
    )
    if (selection) {
        FilterChip(
            selected = contentAllowed,
            enabled = pending == null,
            onClick = { contentAllowed = !contentAllowed },
            label = { Text("Allow file contents for review") },
        )
        Text("This lets the paired DroidCommand app read any file up to 128 KiB in this folder and subfolders for the selected bot and conversation.", style = MaterialTheme.typography.bodySmall)
    }
    OutlinedButton(
        enabled = pending == null && bot.isNotBlank() && conversation.isNotBlank(),
        onClick = {
            val target = folders.pickerTarget(pkg, bot, conversation, selection, selection && contentAllowed)
            contentAllowed = false
            selection = false
            if (target == null) {
                onEvent(UiEvent.ShowMessage("Use valid IDs and an installed DroidCommand build with a configured signing pin."))
            } else {
                pending = target
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (runCatching { picker.launch(intent) }.isFailure) {
                    pending = null
                    onEvent(UiEvent.ShowMessage("Android's folder picker is unavailable. No access changed."))
                }
            }
        },
    ) { Text("Choose a read-only folder") }
    val previewUi = rememberScopedFolderPreview(folders, summaries)
    for (summary in summaries) {
        Text("${summary.appPackage}: ${summary.scope.botId} / ${summary.scope.conversationId}", style = MaterialTheme.typography.bodySmall)
        Text(when {
            summary.contentAllowed -> "File contents allowed for review"
            summary.selection -> "Browse and select only"
            else -> "Browse only"
        })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { previewUi.open(summary.id) }) { Text("Preview folder") }
            OutlinedButton(onClick = {
                previewUi.closeIf(summary.id)
                folders.revoke(summary.id)
            }) { Text("Revoke access") }
        }
    }
}
