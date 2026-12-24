package ai.victorious.filemanager.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.gson.stream.JsonReader
import com.victorious.extensions.Content
import com.victorious.extensions.Manifest
import com.victorious.extensions.publisherControls
import com.victorious.extensions.PackageSource
import com.victorious.extensions.VictorExtensions
import java.io.File
import java.io.IOException
import kotlinx.coroutines.*

private val suffixes = setOf("vext", "vflow", "vtheme")
internal fun extensionPackage(name: String) = name.substringAfterLast('.', "").lowercase() in suffixes

// The host hint is for inspection only. The SDK validates the same bytes before display.
internal fun inspectPackages(primary: PackageSource, extra: List<PackageSource>): List<Manifest> {
    require(extra.size < 128)
    val buffer = ByteArray(65537)
    var used = 0
    primary.open().use { input ->
        while (used < buffer.size) {
            val n = input.read(buffer, used, buffer.size - used)
            if (n < 0) break
            if (n == 0) throw IOException()
            used += n
        }
    }
    require(used in 1..65536) { "Package must contain 1–65536 bytes" }
    val host = JsonReader(buffer.decodeToString(0, used, throwOnInvalidSequence = true).reader()).use { reader ->
        reader.beginObject()
        var value = ""
        while (reader.hasNext()) {
            if (reader.nextName() == "host") value = reader.nextString() else reader.skipValue()
        }
        value
    }
    val source = PackageSource(primary.filename.lowercase()) { buffer.inputStream(0, used) }
    return VictorExtensions.review(host, listOf(source) + extra)
}

private fun document(context: Context, uri: Uri): PackageSource {
    require(uri.scheme == "content")
    val resolver = context.contentResolver
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: throw IOException()
    require(extensionPackage(name))
    return PackageSource(name.lowercase()) { resolver.openInputStream(uri) ?: throw IOException() }
}

class ExtensionReviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data
        val suffix = intent.type?.substringAfterLast('.')
        if (intent.action != Intent.ACTION_VIEW || uri == null || uri.scheme != "content" ||
            suffix !in suffixes || intent.type != "application/vnd.victorious.$suffix" ||
            checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) !=
                PackageManager.PERMISSION_GRANTED) {
            finish()
            return
        }
        setContent { MaterialTheme { Surface { ExtensionPreview("document.$suffix", uri) { finish() } } } }
    }
}

@Composable
internal fun ExtensionPreview(path: String, uri: Uri?, close: () -> Unit) {
    val context = LocalContext.current
    var extras by remember(path, uri) { mutableStateOf(emptyList<Uri>()) }
    var notice by remember(path, uri) { mutableStateOf("") }
    var result by remember(path, uri, extras) { mutableStateOf<List<Manifest>?>(null) }
    var failure by remember(path, uri, extras) { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (it.isNotEmpty()) {
            notice = if (it.size > 127) "Choose up to 127 supporting files." else ""
            if (it.size <= 127) extras = it
        }
    }
    LaunchedEffect(path, uri, extras) {
        try {
            result = runInterruptible(Dispatchers.IO) {
                val primary = if (uri != null) {
                    PackageSource(path) { context.contentResolver.openInputStream(uri) ?: throw IOException() }
                } else {
                    val file = File(path)
                    require(file.isFile)
                    PackageSource(file.name) { file.inputStream() }
                }
                inspectPackages(primary, extras.map { document(context, it) })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            failure = e.message?.takeIf { msg ->
                listOf("Missing dependency ", "Dependency cycle at ", "Version mismatch for ",
                    "Duplicate package ID", "Package must contain ", "Schema or host mismatch",
                    "Unsupported capability").any { msg.startsWith(it) }
            } ?: "Invalid package, unsupported host or incompatible files."
        } catch (_: IOException) {
            failure = "Unreadable document or invalid JSON. Check access and file contents."
        } catch (_: RuntimeException) {
            failure = "Unable to review this selection. Check the file format and access."
        }
    }
    val publisher = publisherControls(result.orEmpty())
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
        item {
            TextButton(onClick = close) { Text("Close review") }
            Text("VictorExtensions", style = MaterialTheme.typography.headlineSmall)
            Text("Read-only preview • Check publisher below")
            Text("No permissions granted. Nothing runs or installs.")
        }
        item {
            if (failure.isNotEmpty()) Text(failure, color = MaterialTheme.colorScheme.error)
            else if (result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else Text("Validated ${result?.size} package(s) in dependency order")
            OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) {
                Text(if (extras.isEmpty()) "Select dependency files" else "Replace dependencies (${extras.size})")
            }
            if (extras.isNotEmpty()) TextButton(onClick = { extras = emptyList(); notice = "" }) { Text("Clear dependencies") }
            if (notice.isNotBlank()) Text(notice)
        }
        if (!result.isNullOrEmpty()) item { publisher() }
        items(result.orEmpty(), key = { it.id }) { info ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(info.name, style = MaterialTheme.typography.titleLarge)
                    Text("${info.id} • ${info.version}")
                    Text("Declared host · ${info.host}")
                    Text(when (val c = info.content) {
                        is Content.Card -> "Card · ${c.title}\nSource · ${c.source}"
                        is Content.Flow -> "Diagnostic steps\n" + c.steps.joinToString(" → ")
                        is Content.Theme -> "Theme\nBackground ${c.background}\nForeground ${c.foreground}\nAccent ${c.accent}"
                    })
                    Text("Requested access · " + info.requests.joinToString().ifEmpty { "None" })
                    Text("Requires · " + info.requires.entries.joinToString { "${it.key} @ ${it.value}" }.ifEmpty { "None" })
                    Text("SHA-256 · Compare with a trusted source")
                    SelectionContainer { Text(info.sha256) }
                }
            }
        }
    }
}
