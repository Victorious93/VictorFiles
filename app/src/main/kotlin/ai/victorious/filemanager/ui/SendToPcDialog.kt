package ai.victorious.filemanager.ui

import ai.victorious.filemanager.FileManagerApplication
import ai.victorious.filemanager.core.mypc.HostKeyUnpinnedException
import ai.victorious.filemanager.core.mypc.PcKinds
import ai.victorious.filemanager.core.mypc.PcProfile
import ai.victorious.filemanager.core.mypc.SendFolders
import ai.victorious.filemanager.core.mypc.SendSummary
import ai.victorious.filemanager.core.net.RemotePaths
import ai.victorious.filemanager.mypc.MyPcErrors
import ai.victorious.filemanager.mypc.MyPcTransferWorker
import ai.victorious.filemanager.mypc.MyPcTransfers
import ai.victorious.filemanager.ui.theme.FleetDark
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface SendStage {
    data object Pick : SendStage
    data class Checking(val pc: PcProfile) : SendStage
    data class Ready(val pc: PcProfile, val folder: SendFolders.Resolved) : SendStage
    data class Queuing(val pc: PcProfile) : SendStage
}

/**
 * "Send to PC": copies phone files or folders into a saved My PC (a plain Linux PC, VictorLinux or
 * VictorCloud) with the same background transfer as dual-pane copy: resumable `.partial` files,
 * size and SHA-256 check before the name is kept, `name (1)` on a clash, host key pinned. Files go
 * as they are, so encrypted backups (VictorAuth, VictorVault) stay encrypted. Nothing is sent
 * until the user taps Send on the confirm step, which names the PC, the folder, the count and size.
 */
@Composable
fun SendToPcDialog(
    sources: List<String>,
    focusedPane: Int,
    onDismiss: () -> Unit,
    onQueued: () -> Unit,
    onEvent: (UiEvent) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as FileManagerApplication
    val repo = app.myPc
    val profiles by repo.profiles.collectAsState()
    val scope = rememberCoroutineScope()
    var stage by remember { mutableStateOf<SendStage>(SendStage.Pick) }
    var problem by remember { mutableStateOf<String?>(null) }
    var summary by remember { mutableStateOf<SendSummary.Summary?>(null) }

    LaunchedEffect(sources) { summary = withContext(Dispatchers.IO) { SendSummary.of(sources) } }

    fun check(pc: PcProfile) {
        problem = null
        stage = SendStage.Checking(pc)
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val b = repo.connect(pc.profileId)
                    val fresh = repo.get(pc.profileId) ?: throw IllegalStateException("This PC was removed")
                    SendFolders.resolve(fresh, b.home()) { b.isDirectory(it) }
                }
            }
            r.onSuccess { stage = SendStage.Ready(pc, it) }
                .onFailure { t ->
                    stage = SendStage.Pick
                    problem = when (t) {
                        is HostKeyUnpinnedException ->
                            "First connection to ${pc.name}: open Tools → My PC and tap Open in pane once to check and pin its host key."
                        else -> MyPcErrors.explain(t)
                    }
                }
        }
    }

    fun send(pc: PcProfile, folder: SendFolders.Resolved) {
        stage = SendStage.Queuing(pc)
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val dest = RemotePaths.toVirtual(pc.connectionId, folder.path)
                    val jobs = MyPcTransfers.plan(sources, dest, move = false, repo)
                        ?: throw IllegalStateException("Only files on this phone can be sent.")
                    jobs.forEach { MyPcTransfers.enqueue(app, it) }
                    jobs.size
                }
            }
            r.onSuccess { n ->
                onEvent(UiEvent.ShowMessage("Sending $n item(s) to ${pc.name}. Progress is in the notification and Tools → My PC."))
                onQueued()
            }.onFailure { t ->
                stage = SendStage.Ready(pc, folder)
                problem = MyPcErrors.explain(t)
            }
        }
    }

    val s = summary
    val what = when {
        s == null -> "${sources.size} item(s)"
        else -> buildString {
            append("${s.files} file(s)")
            if (s.folders > 0) append(" in ${s.folders} folder(s)")
            append(", ${MyPcTransferWorker.human(s.bytes)}")
        }
    }

    AlertDialog(
        onDismissRequest = { if (stage !is SendStage.Queuing) onDismiss() },
        modifier = Modifier.testTag("send-to-pc"),
        title = {
            Text(
                when (val st = stage) {
                    is SendStage.Ready -> "Send to ${st.pc.name}?"
                    else -> "Send to PC"
                },
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(what, style = MaterialTheme.typography.bodyMedium)
                s?.names?.takeIf { it.isNotEmpty() }?.let { names ->
                    Text(
                        names.joinToString(", ") + if (s.items > names.size) ", …" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                when (val st = stage) {
                    SendStage.Pick -> {
                        if (profiles.isEmpty()) {
                            Text(
                                "No PCs saved yet. Add your VictorLinux PC, VictorCloud server or any Linux PC in Tools → My PC.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            Text("Pick where to send:", style = MaterialTheme.typography.bodySmall)
                            profiles.forEach { pc -> TargetRow(pc) { check(pc) } }
                        }
                    }
                    is SendStage.Checking -> {
                        Text("Connecting to ${st.pc.name}…", style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    is SendStage.Ready -> {
                        Text("Folder (${SendFolders.describe(st.folder)}):", style = MaterialTheme.typography.bodySmall)
                        Text(st.folder.path, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = FleetDark.Cyan)
                        Text(
                            "Files are copied as they are: the originals stay on this phone, encrypted backups stay encrypted, " +
                                "and a name that is already taken gets (1) added. Each file is checked by size and SHA-256 before it is kept.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is SendStage.Queuing -> LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                problem?.let { Text(it, color = FleetDark.Magenta, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            when (val st = stage) {
                is SendStage.Ready -> Button(onClick = { send(st.pc, st.folder) }) { Text("Send") }
                SendStage.Pick -> if (profiles.isEmpty()) {
                    Button(onClick = { onDismiss(); onEvent(UiEvent.OpenTool(ToolRequest.MyPc(focusedPane))) }) { Text("Open My PC") }
                }
                else -> Unit
            }
        },
        dismissButton = {
            when (stage) {
                is SendStage.Ready -> TextButton(onClick = { problem = null; stage = SendStage.Pick }) { Text("Back") }
                is SendStage.Queuing -> Unit
                else -> TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun TargetRow(pc: PcProfile, onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("${pc.name} · ${PcKinds.label(pc.kind)}", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${pc.user}@${pc.hosts.firstOrNull().orEmpty()}",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "Send folder: " + pc.sendFolder.ifBlank { "automatic" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
