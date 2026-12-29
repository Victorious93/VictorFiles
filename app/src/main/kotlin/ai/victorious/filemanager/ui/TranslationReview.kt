package ai.victorious.filemanager.ui

import ai.victorious.filemanager.core.apk.mtnp.ArscTranslate
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*

@Composable
internal fun TranslationReview(rows: List<ArscTranslate.Row>, locales: List<String>, source: String, destination: String,
    close: () -> Unit, stage: (String, String, String) -> Unit) {
    var src by remember { mutableStateOf(source) }
    var dst by remember { mutableStateOf(destination) }
    var query by remember { mutableStateOf("") }
    var xml by remember { mutableStateOf("") }
    var missing by remember { mutableStateOf(false) }
    var imported by remember { mutableStateOf(emptyMap<String,String>()) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val shown = remember(rows,src,dst,query,missing,imported) {
        rows.filter { row ->
            (imported.isEmpty() || row.name in imported) &&
            (!missing || row.values[dst].isNullOrBlank()) &&
            listOf(row.name,row.values[src],row.values[dst],imported[row.name]).any { it?.contains(query,true) == true }
        }
    }
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(12.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton(close) { Text("Close") }
                    TextButton(enabled = !busy && dst.isNotBlank() && src != dst, onClick = {
                        stage(src,dst,imported.entries.joinToString("\n") { "${it.key}\t${it.value}" })
                    }) { Text(if (imported.isEmpty()) "Use locales" else "Stage all ${imported.size}") }
                    TextButton({ missing = !missing }) { Text(if (missing) "Show all" else "Missing only") }
                }
                for (from in listOf(true,false)) {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        Text(if (from) "From" else "To",Modifier.padding(12.dp))
                        locales.forEach { loc ->
                            TextButton(enabled = !busy && loc != (if (from) src else dst), onClick = {
                                if (from) src = loc else dst = loc
                                imported = emptyMap()
                                error = ""
                            }) { Text(if (loc == (if (from) src else dst)) "✓ $loc" else loc) }
                        }
                    }
                }
                OutlinedTextField(query,{ query = it }, singleLine = true, label = { Text("Search keys and text · ${shown.size} rows") })
                OutlinedTextField(xml,{ xml = it; imported = emptyMap(); error = "" }, enabled = !busy,
                    maxLines = 3, label = { Text("Paste plain strings XML") })
                TextButton(enabled = !busy && xml.isNotBlank() && src != dst && dst.isNotBlank(), onClick = {
                    busy = true
                    error = ""
                    scope.launch {
                        try {
                            imported = withContext(Dispatchers.Default) {
                                val byName = rows.groupBy { it.name }
                                TranslationXml.read(xml).also { entries ->
                                    entries.forEach { (key,text) ->
                                        val row = byName[key]?.singleOrNull() ?: error("Unknown or ambiguous key: $key")
                                        val original = row.values[src].orEmpty()
                                        require(original.isNotBlank() && !row.values[dst].isNullOrBlank()) { "Missing source or target for $key" }
                                        require(TranslationXml.compatible(original,text)) { "Check placeholders for $key" }
                                    }
                                }
                            }
                            missing = false
                            query = ""
                        } catch (e: Exception) { error = e.message ?: "Invalid XML" }
                        finally { busy = false }
                    }
                }) { Text(if (busy) "Checking…" else "Review XML") }
                if (error.isNotEmpty()) Text(error,color = MaterialTheme.colorScheme.error)
                LazyColumn(Modifier.weight(1f)) {
                    items(shown) { row ->
                        HorizontalDivider()
                        Text(row.name,style = MaterialTheme.typography.labelLarge)
                        Text("$src · ${row.values[src].orEmpty()}")
                        Text("$dst · ${row.values[dst].orEmpty().ifBlank { "Missing" }}")
                        imported[row.name]?.let { Text("Draft · $it",color = MaterialTheme.colorScheme.primary) }
                    }
                }
            }
        }
    }
}
