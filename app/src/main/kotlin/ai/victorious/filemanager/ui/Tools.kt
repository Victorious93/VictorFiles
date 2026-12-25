package ai.victorious.filemanager.ui

import ai.victorious.filemanager.FileManagerApplication
import ai.victorious.filemanager.core.diff.DiffLine
import ai.victorious.filemanager.core.diff.DiffOp
import ai.victorious.filemanager.core.diff.LineDiff
import ai.victorious.filemanager.core.diff.WordDiff
import ai.victorious.filemanager.core.storage.StorageAnalyzer
import ai.victorious.filemanager.core.text.TextFiles
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ToolRequest {
    data class Compare(val left: String, val right: String) : ToolRequest
    /** Recursive two-folder compare (two selected folders, or the left and right pane folders). */
    data class CompareFolders(val left: String, val right: String) : ToolRequest
    data class Duplicates(val root: String) : ToolRequest
    data class Storage(val root: String) : ToolRequest
    data class ExtractApps(val dest: String) : ToolRequest
    data class Plugins(val selected: List<String>, val dir: String) : ToolRequest
    data class Scripts(val selected: List<String>, val dir: String) : ToolRequest
    data class SecureFolder(val selected: List<String>, val dir: String) : ToolRequest
    data class CompareApks(val left: String, val right: String, val dir: String) : ToolRequest
    data class SmaliTools(val target: String, val mapping: String?, val dir: String) : ToolRequest
    data class ApkMod(val path: String, val dir: String) : ToolRequest
    data class MtNpTools(val path: String, val dir: String) : ToolRequest
    data class FolderSync(val dir: String) : ToolRequest
    data class PhotoTools(val paths: List<String>, val dir: String) : ToolRequest
    data class PatchPresets(val path: String, val dir: String) : ToolRequest
    data class TranslateStrings(val paths: List<String>, val dir: String) : ToolRequest
    data class Utilities(val selected: List<String>) : ToolRequest
    /** In-app manual (docs/MANUAL.md) with search. */
    data object Help : ToolRequest
    data class CommandPalette(val selected: List<String>, val dir: String) : ToolRequest
    data class Organize(val selected: List<String>, val dir: String) : ToolRequest
    data class Snapshots(val selected: List<String>, val dir: String) : ToolRequest
    data object WifiQrShare : ToolRequest
    /** Local music/video library with YouTube-style home, plus YouTube link handoff to the official apps. */
    data object MediaLibrary : ToolRequest
    /** My PC: SFTP to Victorious's own PCs, pinned host keys, background transfers (docs/MYPC.md). */
    data class MyPc(val pane: Int) : ToolRequest
}

@Composable
fun ToolsPane(state: UiState, onEvent: (UiEvent) -> Unit) {
    val context = LocalContext.current
    val appCtx = context.applicationContext as FileManagerApplication
    val pane = if (state.focusedPane == 0) state.left else state.right
    val dir = pane.active.path
    val files = selectedFiles(state)
    var askZipPassword by remember { mutableStateOf(false) }
    var askCreateArchive by remember { mutableStateOf(false) }
    var converting by remember { mutableStateOf(false) }
    var patchFile by remember { mutableStateOf<File?>(null) }
    patchFile?.let { file ->
        PatchDialog(file, { patchFile = null }) { onEvent(UiEvent.ShowMessage(it)) }
    }
    var restorePassFor by remember { mutableStateOf<File?>(null) }
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(
                "Tools act on the focused pane: $dir",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            ToolItem(Icons.Outlined.Search, "Command palette", "Type a few letters to jump to any tool") {
                onEvent(UiEvent.OpenTool(ToolRequest.CommandPalette(files.map { it.absolutePath }, dir)))
            }
        }
        item {
            ToolItem(Icons.AutoMirrored.Outlined.Label, "Colour tags & smart collections", "Label files by colour; live saved searches (${files.size} selected)") {
                onEvent(UiEvent.OpenTool(ToolRequest.Organize(files.map { it.absolutePath }, dir)))
            }
        }
        item {
            ToolItem(Icons.Outlined.History, "File version snapshots", "Keep, diff and restore earlier versions (${files.size} selected)") {
                onEvent(UiEvent.OpenTool(ToolRequest.Snapshots(files.map { it.absolutePath }, dir)))
            }
        }
        item {
            ToolItem(Icons.Outlined.Computer, "My PC", "Browse your PC over SFTP in a pane; host-key pinned, resumable transfers") {
                onEvent(UiEvent.OpenTool(ToolRequest.MyPc(state.focusedPane)))
            }
        }
        item {
            ToolItem(Icons.Outlined.LibraryMusic, "Media library", "Music & videos on this phone: continue watching, artists, albums, playlists, YouTube links") {
                onEvent(UiEvent.OpenTool(ToolRequest.MediaLibrary))
            }
        }
        item {
            ToolItem(Icons.Outlined.QrCode, "Share Wi-Fi as QR", "Let another phone join a network by scanning") {
                onEvent(UiEvent.OpenTool(ToolRequest.WifiQrShare))
            }
        }
        item {
            ToolItem(Icons.AutoMirrored.Outlined.HelpOutline, "Help & manual", "The full user manual, searchable, works offline") {
                onEvent(UiEvent.OpenTool(ToolRequest.Help))
            }
        }
        item {
            ToolItem(Icons.Outlined.Terminal, "Terminal", "sh / su / Shizuku shell with extra keys") {
                onEvent(UiEvent.OpenTerminal)
            }
        }
        item {
            ToolItem(Icons.Outlined.Extension, "Plugins", "Declarative JSON plugins with declared capabilities") {
                onEvent(UiEvent.OpenTool(ToolRequest.Plugins(pane.selected.toList(), dir)))
            }
        }
        item {
            ToolItem(Icons.Outlined.Translate, "Translate strings.xml", "Side-by-side translation of decoded APK strings, CSV export/import") {
                onEvent(UiEvent.OpenTool(ToolRequest.TranslateStrings(files.map { it.absolutePath }, dir)))
            }
        }
        item {
            ToolItem(Icons.Outlined.Calculate, "Utilities", "Hash (MD5/SHA), Base64/hex, timestamp, color picker, regex tester") {
                onEvent(UiEvent.OpenTool(ToolRequest.Utilities(files.map { it.absolutePath })))
            }
        }
        item {
            ToolItem(Icons.Outlined.Code, "Scripts", "Saved sh scripts on the selection, with output log") {
                onEvent(UiEvent.OpenTool(ToolRequest.Scripts(files.map { it.absolutePath }, dir)))
            }
        }
        item {
            ToolItem(Icons.Outlined.Shield, "Secure folder", "Biometric-locked, encrypted at rest (${files.size} selected)") {
                onEvent(UiEvent.OpenTool(ToolRequest.SecureFolder(files.map { it.absolutePath }, dir)))
            }
        }
        items(2) { mode ->
            val multidex = mode == 1
            ToolItem(Icons.Outlined.Build, if (converting) "Converting…" else if (multidex) "JAR → multidex ZIP" else "DEX ↔ JAR",
                if (multidex) "One compatible JAR · numbered DEX files · splits as needed" else "1–32 DEX files → one JAR or one compatible JAR → DEX · 8 MiB total") convert@{
                if (converting) return@convert
                val input = files.toList()
                if (input.isEmpty()) {
                    onEvent(UiEvent.ShowMessage("Select DEX files or one JAR in Files first"))
                    return@convert
                }
                converting = true
                scope.launch {
                    try {
                        val output = withContext(Dispatchers.IO) {
                            BytecodeConversion.convert(input, context.cacheDir, if (multidex) 60000 else null)
                        }
                        onEvent(UiEvent.ShowMessage("Saved ${output.name}"))
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        onEvent(UiEvent.ShowMessage(e.message ?: "Unsupported bytecode"))
                    } catch (e: LinkageError) {
                        onEvent(UiEvent.ShowMessage("Converter unavailable on this Android version"))
                    } finally {
                        converting = false
                    }
                }
            }
        }
        item {
            ToolItem(Icons.Outlined.PhotoCamera, "NinePatch editor", "Stretch and content bounds · save a .9.png copy") {
                val png = files.singleOrNull()?.takeIf { it.extension.equals("png", true) }
                if (png == null) onEvent(UiEvent.ShowMessage("Select one PNG in Files first"))
                else patchFile = png
            }
        }
        item {
            ToolItem(Icons.Outlined.PhotoCamera, "Photo tools", "EXIF view/edit/strip, batch rename, resize/convert (${files.size} selected)") {
                if (files.isEmpty()) onEvent(UiEvent.ShowMessage("Select image files in Files first"))
                else onEvent(UiEvent.OpenTool(ToolRequest.PhotoTools(files.map { it.absolutePath }, dir)))
            }
        }
        item {
            ToolItem(Icons.Outlined.Compare, "Folder sync", "One-way / two-way sync, dry-run, conflicts, schedule") {
                onEvent(UiEvent.OpenTool(ToolRequest.FolderSync(dir)))
            }
        }
        item {
            ToolItem(Icons.Outlined.Cloud, "Network connections", "FTP / FTPS / SFTP / SMB / WebDAV") {
                onEvent(UiEvent.OpenNetwork)
            }
        }
        item {
            ToolItem(Icons.Outlined.Wifi, "Wi-Fi file transfer", "LAN web server + QR for the focused folder") {
                onEvent(UiEvent.OpenWifiTransfer)
            }
        }
        item {
            ToolItem(Icons.Outlined.Compare, "Compare two files", "Select exactly 2 text files (${files.size} selected)") {
                if (files.size == 2) onEvent(UiEvent.OpenTool(ToolRequest.Compare(files[0].path, files[1].path)))
                else onEvent(UiEvent.ShowMessage("Select exactly 2 files in Files, then come back"))
            }
        }
        item {
            val folders = pane.selected.map(::File).filter { it.isDirectory }
            val other = if (state.focusedPane == 0) state.right else state.left
            ToolItem(Icons.Outlined.Compare, "Compare two folders", "Select 2 folders, or compare the left and right pane folders") {
                when {
                    folders.size == 2 -> onEvent(UiEvent.OpenTool(ToolRequest.CompareFolders(folders[0].path, folders[1].path)))
                    pane.selected.isEmpty() && other.active.path != dir ->
                        onEvent(UiEvent.OpenTool(ToolRequest.CompareFolders(state.left.active.path, state.right.active.path)))
                    else -> onEvent(UiEvent.ShowMessage("Select exactly 2 folders, or open two different folders in the two panes with nothing selected"))
                }
            }
        }
        item {
            val apks = files.filter { isApk(it.path) }
            ToolItem(Icons.Outlined.Build, "APK mod", "Manifest / strings / smali → rebuild → sign → verify → install (${apks.size} APK)") {
                if (apks.size == 1) onEvent(UiEvent.OpenTool(ToolRequest.ApkMod(apks[0].path, dir)))
                else onEvent(UiEvent.ShowMessage("Select exactly 1 .apk in Files, then come back"))
            }
        }
        item {
            val apks = files.filter { isApk(it.path) }
            ToolItem(Icons.Outlined.Build, "APK patch presets", "One-tap static presets with ownership gate (${apks.size} APK)") {
                if (apks.size == 1) onEvent(UiEvent.OpenTool(ToolRequest.PatchPresets(apks[0].path, dir)))
                else onEvent(UiEvent.ShowMessage("Select exactly 1 .apk in Files, then come back"))
            }
        }
        item {
            val apks = files.filter { isApk(it.path) }
            ToolItem(Icons.Outlined.Compare, "Compare two APKs", "Manifest, permissions, DEX classes, resources (${apks.size} APK selected)") {
                if (apks.size == 2) onEvent(UiEvent.OpenTool(ToolRequest.CompareApks(apks[0].path, apks[1].path, dir)))
                else onEvent(UiEvent.ShowMessage("Select exactly 2 .apk files in Files, then come back"))
            }
        }
        item {
            ToolItem(Icons.Outlined.Build, "DEX / ARSC tools", "Repair, merge/split, string decrypt, edit, translation mode") {
                val target = files.filter { isApk(it.path) || it.extension.equals("dex", true) || it.name.equals("resources.arsc", true) }
                if (target.size == 1) onEvent(UiEvent.OpenTool(ToolRequest.MtNpTools(target[0].path, dir)))
                else onEvent(UiEvent.ShowMessage("Select one .apk, .dex, or resources.arsc"))
            }
        }
        item {
            ToolItem(Icons.Outlined.Code, "Smali tools", "Search classes/methods/strings, decryption hints, apply mapping.txt") {
                val target = files.filter { isApk(it.path) || it.extension.equals("dex", true) }
                val mapping = files.filter { it.extension.equals("txt", true) }
                when {
                    target.size != 1 -> onEvent(UiEvent.ShowMessage("Select one .apk or .dex (plus optionally its mapping.txt)"))
                    mapping.size > 1 -> onEvent(UiEvent.ShowMessage("Select at most one mapping.txt"))
                    else -> onEvent(UiEvent.OpenTool(ToolRequest.SmaliTools(target[0].path, mapping.firstOrNull()?.path, dir)))
                }
            }
        }
        item {
            ToolItem(Icons.Outlined.ContentCopy, "Find duplicates", "Scan this folder recursively") {
                onEvent(UiEvent.OpenTool(ToolRequest.Duplicates(dir)))
            }
        }
        item {
            ToolItem(Icons.Outlined.PieChart, "Storage analyzer", "Folder size breakdown") {
                onEvent(UiEvent.OpenTool(ToolRequest.Storage(dir)))
            }
        }
        item {
            ToolItem(Icons.Outlined.Archive, "Create archive", "ZIP, 7z, TAR, TAR.GZ, TAR.BZ2 or TAR.XZ from files and folders (${pane.selected.size} selected)") {
                if (pane.selected.isEmpty()) onEvent(UiEvent.ShowMessage("Select files or folders to compress"))
                else askCreateArchive = true
            }
        }
        item {
            ToolItem(Icons.Outlined.Lock, "Create password ZIP", "AES-256 from selection (${pane.selected.size} selected)") {
                if (pane.selected.isEmpty()) onEvent(UiEvent.ShowMessage("Select files to zip"))
                else askZipPassword = true
            }
        }
        item {
            ToolItem(Icons.Outlined.Folder, "Extract installed apps", "Copy base + split APKs into this folder") {
                onEvent(UiEvent.OpenTool(ToolRequest.ExtractApps(dir)))
            }
        }
        item {
            ToolItem(Icons.Outlined.Restore, "Restore app backup", "Select a backup folder (with manifest.json) in Files, then tap here") {
                val folders = (if (state.focusedPane == 0) state.left else state.right).selected.map(::File).filter { it.isDirectory }
                if (folders.size != 1) onEvent(UiEvent.ShowMessage("Select exactly one backup folder in Files"))
                else {
                    val svc = ai.victorious.filemanager.apps.AppBackupService(appCtx, appCtx.privilege)
                    // PackageInstaller session writes stream whole APKs: never on the main thread.
                    scope.launch {
                        val encrypted = withContext(Dispatchers.IO) { runCatching { svc.isEncrypted(folders.first()) }.getOrDefault(false) }
                        if (encrypted) { restorePassFor = folders.first(); return@launch }
                        withContext(Dispatchers.IO) { runCatching { svc.restoreApks(folders.first()) } }
                            .onSuccess { onEvent(UiEvent.ShowMessage(it)) }
                            .onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "Restore failed")) }
                    }
                }
            }
        }
    }
    restorePassFor?.let { folder ->
        PasswordDialog(
            title = "Backup passphrase",
            confirmLabel = "Restore",
            onConfirm = { pw ->
                restorePassFor = null
                val svc = ai.victorious.filemanager.apps.AppBackupService(appCtx, appCtx.privilege)
                scope.launch {
                    withContext(Dispatchers.IO) { try { runCatching { svc.restoreApks(folder, pw) } } finally { pw.fill(' ') } }
                        .onSuccess { onEvent(UiEvent.ShowMessage(it)) }
                        .onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "Restore failed")) }
                }
            },
            onDismiss = { restorePassFor = null },
        )
    }
    if (askCreateArchive) {
        val sources = pane.selected.map(::File)
        CreateArchiveDialog(
            suggestedBase = ai.victorious.filemanager.core.archive.ArchiveWriter.suggestedBase(sources),
            count = sources.size,
            onCreate = { f, l, name, pw -> askCreateArchive = false; onEvent(UiEvent.CreateArchive(f, l, name, pw)) },
            onDismiss = { askCreateArchive = false },
        )
    }
    if (askZipPassword) {
        PasswordDialog(
            title = "Encrypt ZIP",
            confirmLabel = "Create",
            onConfirm = { askZipPassword = false; onEvent(UiEvent.ZipSelectedEncrypted(it)) },
            onDismiss = { askZipPassword = false },
        )
    }
}

@Composable
private fun ToolItem(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        leadingContent = { Icon(icon, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
fun ToolHost(request: ToolRequest, onClose: () -> Unit, onEvent: (UiEvent) -> Unit) {
    BackHandler(onBack = onClose)
    when (request) {
        is ToolRequest.Compare -> CompareScreen(File(request.left), File(request.right), onClose)
        is ToolRequest.CompareFolders -> FolderCompareScreen(File(request.left), File(request.right), onClose, onEvent)
        is ToolRequest.Duplicates -> DuplicatesScreen(File(request.root), onClose, onEvent)
        is ToolRequest.Storage -> StorageScreen(File(request.root), onClose, onEvent)
        is ToolRequest.ExtractApps -> ExtractAppsScreen(File(request.dest), onClose, onEvent)
        is ToolRequest.Plugins -> PluginsScreen(request.selected, request.dir, onClose, onEvent)
        is ToolRequest.Scripts -> ScriptsScreen(request.selected, request.dir, onClose)
        is ToolRequest.SecureFolder -> SecureFolderScreen(request.selected, request.dir, onClose, onEvent)
        is ToolRequest.CompareApks -> ApkCompareScreen(File(request.left), File(request.right), request.dir, onClose, onEvent)
        is ToolRequest.SmaliTools -> SmaliToolsScreen(File(request.target), request.mapping?.let(::File), request.dir, onClose, onEvent)
        is ToolRequest.ApkMod -> ApkModScreen(request.path, request.dir, onClose, onEvent)
        is ToolRequest.MtNpTools -> MtNpScreen(File(request.path), request.dir, onClose, onEvent)
        is ToolRequest.FolderSync -> FolderSyncScreen(request.dir, onClose, onEvent)
        is ToolRequest.PhotoTools -> PhotoToolsScreen(request.paths, request.dir, onClose, onEvent)
        is ToolRequest.PatchPresets -> PatchPresetsScreen(request.path, request.dir, onClose, onEvent)
        is ToolRequest.TranslateStrings -> TranslateStringsScreen(request.paths, request.dir, onClose, onEvent)
        is ToolRequest.Utilities -> UtilitiesScreen(request.selected, onClose)
        ToolRequest.Help -> HelpScreen(onClose)
        is ToolRequest.CommandPalette -> CommandPaletteScreen(request.selected, request.dir, onClose, onEvent)
        is ToolRequest.Organize -> OrganizeScreen(request.selected, request.dir, onClose, onEvent)
        is ToolRequest.Snapshots -> SnapshotsScreen(request.selected, onClose, onEvent)
        ToolRequest.WifiQrShare -> WifiQrScreen(onClose)
        ToolRequest.MediaLibrary -> MediaLibraryScreen(onClose, onEvent)
        is ToolRequest.MyPc -> MyPcScreen(request.pane, onClose, onEvent)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToolScaffold(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable (Modifier) -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") } },
                actions = { actions() },
            )
        },
    ) { padding -> content(Modifier.padding(padding).fillMaxSize()) }
}

@Composable
internal fun Loading(modifier: Modifier, error: String?) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (error == null) CircularProgressIndicator() else Text(error, Modifier.padding(24.dp))
    }
}

private val addBg = Color(0x3340C057)
private val delBg = Color(0x33E5484D)

@Composable
internal fun CompareScreen(left: File, right: File, onClose: () -> Unit) {
    var diff by remember { mutableStateOf<List<DiffLine>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var sideBySide by remember { mutableStateOf(false) }
    LaunchedEffect(left, right) {
        withContext(Dispatchers.Default) { runCatching { LineDiff.diff(TextFiles.load(left), TextFiles.load(right)) } }
            .onSuccess { diff = it }.onFailure { error = it.message ?: "Cannot compare" }
    }
    ToolScaffold("${left.name} ↔ ${right.name}", onClose, actions = {
        FilterChip(sideBySide, { sideBySide = !sideBySide }, label = { Text("Side by side") })
    }) { modifier ->
        val d = diff
        if (d == null) Loading(modifier, error) else Column(modifier) {
            val (adds, dels) = LineDiff.stats(d)
            Text(
                if (adds == 0 && dels == 0) "Files are identical" else "+$adds  −$dels",
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
            val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            if (sideBySide) {
                val rows = remember(d) { LineDiff.sideBySide(d) }
                val delStrong = MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                val addStrong = MaterialTheme.colorScheme.primary.copy(alpha = 0.40f)
                LazyColumn(Modifier.fillMaxSize()) {
                    items(rows) { r ->
                        // A changed pair: emphasise only the words that differ.
                        val words = remember(r) {
                            val a = r.left; val b = r.right
                            if (a != null && b != null && a.op == DiffOp.DELETE && b.op == DiffOp.INSERT) WordDiff.inline(a.text, b.text) else null
                        }
                        Row(Modifier.fillMaxWidth()) {
                            listOf(r.left to true, r.right to false).forEach { (l, isLeft) ->
                                val bg = when {
                                    l == null -> Color.Transparent
                                    l.op == DiffOp.DELETE -> delBg
                                    l.op == DiffOp.INSERT -> addBg
                                    else -> Color.Transparent
                                }
                                val num = if (isLeft) l?.oldLine else l?.newLine
                                val prefix = (num?.toString()?.padStart(4) ?: "    ") + " "
                                val text = if (words != null) inlineDiffText(prefix, if (isLeft) words.first else words.second, if (isLeft) delStrong else addStrong)
                                else androidx.compose.ui.text.AnnotatedString(prefix + (l?.text ?: ""))
                                Text(
                                    text,
                                    style = mono, maxLines = 1, overflow = TextOverflow.Clip,
                                    modifier = Modifier.weight(1f).background(bg).padding(horizontal = 2.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                val h = rememberScrollState()
                LazyColumn(Modifier.fillMaxSize().horizontalScroll(h)) {
                    items(d) { l ->
                        val (sign, bg) = when (l.op) {
                            DiffOp.EQUAL -> " " to Color.Transparent
                            DiffOp.DELETE -> "-" to delBg
                            DiffOp.INSERT -> "+" to addBg
                        }
                        Text(
                            "${l.oldLine?.toString()?.padStart(4) ?: "    "} ${l.newLine?.toString()?.padStart(4) ?: "    "} $sign ${l.text}",
                            style = mono, softWrap = false,
                            modifier = Modifier.background(bg).padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

data class InstalledApp(val label: String, val packageName: String, val apkPaths: List<File>, val size: Long)

@Composable
private fun ExtractAppsScreen(dest: File, onClose: () -> Unit, onEvent: (UiEvent) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<String>() }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching {
                val pm = context.packageManager
                pm.getInstalledApplications(0).mapNotNull { ai ->
                    val base = File(ai.sourceDir ?: return@mapNotNull null)
                    if (!base.isFile) return@mapNotNull null
                    val splits = (ai.splitSourceDirs?.map(::File) ?: emptyList()).filter { it.isFile }
                    val paths = listOf(base) + splits
                    InstalledApp(
                        label = ai.loadLabel(pm)?.toString() ?: ai.packageName,
                        packageName = ai.packageName,
                        apkPaths = paths,
                        size = paths.sumOf { it.length() },
                    )
                }.sortedBy { it.label.lowercase() }
            }
        }.onSuccess { apps = it }.onFailure { error = it.message ?: "Cannot list apps" }
    }
    ToolScaffold("Installed apps → ${dest.name}", onClose, actions = {
        TextButton(enabled = selected.isNotEmpty() && !busy, onClick = {
            busy = true
            val pick = apps?.filter { it.packageName in selected }.orEmpty()
            scope.launch {
                val n = withContext(Dispatchers.IO) {
                    var count = 0
                    for (app in pick) {
                        val dir = File(dest, app.packageName).apply { mkdirs() }
                        for (apk in app.apkPaths) {
                            apk.copyTo(File(dir, apk.name), overwrite = true)
                            count++
                        }
                    }
                    count
                }
                busy = false
                onEvent(UiEvent.ShowMessage("Copied $n APK(s) for ${pick.size} app(s)"))
                onEvent(UiEvent.Refresh)
            }
        }) { Text("Extract ${selected.size}") }
    }) { modifier ->
        val list = apps
        if (list == null) Loading(modifier, error) else Column(modifier) {
            androidx.compose.material3.OutlinedTextField(
                filter, { filter = it }, label = { Text("Filter ${list.size} apps") },
                singleLine = true, modifier = Modifier.fillMaxWidth().padding(8.dp),
            )
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val shown = remember(list, filter) {
                if (filter.isBlank()) list else list.filter {
                    it.label.contains(filter, true) || it.packageName.contains(filter, true)
                }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.packageName }) { app ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            if (app.packageName in selected) selected.remove(app.packageName) else selected.add(app.packageName)
                        }.padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = app.packageName in selected, onCheckedChange = {
                            if (it) selected.add(app.packageName) else selected.remove(app.packageName)
                        })
                        Column(Modifier.weight(1f)) {
                            Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${app.packageName} · ${app.apkPaths.size} APK(s) · ${StorageAnalyzer.human(app.size)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
