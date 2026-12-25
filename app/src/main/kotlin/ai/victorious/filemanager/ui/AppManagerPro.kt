package ai.victorious.filemanager.ui

import ai.victorious.filemanager.FileManagerApplication
import ai.victorious.filemanager.appmgr.AppManagerService
import ai.victorious.filemanager.core.appmgr.AppOpsManagerOps
import ai.victorious.filemanager.core.appmgr.AppActions
import ai.victorious.filemanager.core.appmgr.AppFilter
import ai.victorious.filemanager.core.appmgr.AppInfoFormat
import ai.victorious.filemanager.core.appmgr.AppListing
import ai.victorious.filemanager.core.appmgr.AppSort
import ai.victorious.filemanager.core.storage.StorageAnalyzer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import ai.victorious.filemanager.core.appmgr.AppProfile
import ai.victorious.filemanager.core.appmgr.ProfileSchedule
import ai.victorious.filemanager.core.appmgr.ProfileActions
import ai.victorious.filemanager.appmgr.ProfileScheduleWorker
import ai.victorious.filemanager.core.appmgr.AppUsage
import ai.victorious.filemanager.core.appmgr.BatchPlan
import ai.victorious.filemanager.core.appmgr.ComponentType
import ai.victorious.filemanager.core.appmgr.LogFilter
import ai.victorious.filemanager.core.appmgr.LogLine
import ai.victorious.filemanager.core.appmgr.ProfileAction
import ai.victorious.filemanager.core.appmgr.RunningProcess
import ai.victorious.filemanager.core.appmgr.TrackerHit
import ai.victorious.filemanager.core.appmgr.UsageAggregator
import ai.victorious.filemanager.core.appmgr.UsageSort
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import ai.victorious.filemanager.core.appmgr.AppOpCatalog
import ai.victorious.filemanager.core.appmgr.ExodusTrackers
import ai.victorious.filemanager.core.appmgr.InstallOptions
import ai.victorious.filemanager.core.appmgr.LibraryHit
import ai.victorious.filemanager.core.appmgr.NetUsage
import ai.victorious.filemanager.core.appmgr.NetUsageAggregator
import ai.victorious.filemanager.core.appmgr.PrivilegeStatus
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * App Manager Pro UI. Every destructive action goes through [ConfirmPlan] before execution.
 * Guide: MuntashirAkon/AppManager's public README feature list only — no source copied.
 */
@Composable
fun AppManagerProPane(onEvent: (UiEvent) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as FileManagerApplication
    val service = remember { AppManagerService(app, app.privilege) }
    var tab by remember { mutableIntStateOf(0) }
    val titles = listOf("Apps", "Trackers", "Logcat", "Usage", "Running", "Profiles", "Backup", "Debloat")
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text("App Manager Pro", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 4.dp))
        PrivilegeBanner(service, app, onEvent)
        // Scrollable, one line per label: eight tabs never fit a phone's width, and fixed tabs wrapped letter by letter.
        androidx.compose.material3.ScrollableTabRow(
            tab,
            edgePadding = 0.dp,
            containerColor = MaterialTheme.colorScheme.surface,
            modifier = Modifier.padding(top = 8.dp),
        ) {
            titles.forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, maxLines = 1, softWrap = false) })
            }
        }
        Spacer(Modifier.height(8.dp))
        when (tab) {
            0 -> AppsTab(service, onEvent)
            1 -> TrackersTab(service, onEvent)
            2 -> LogcatTab(service, onEvent)
            3 -> UsageTab(service, onEvent)
            4 -> RunningTab(service, onEvent)
            5 -> ProfilesTab(service, onEvent)
            6 -> {
                val dir = (LocalContext.current.applicationContext as FileManagerApplication).filesDir.absolutePath + "/app-backups"
                java.io.File(dir).mkdirs()
                AppsPane(backupDir = dir, onEvent = onEvent)
            }
            7 -> DebloatTab(service, onEvent)
        }
    }
}

/** Clear Root / Shizuku / Limited state, with the one action that fixes it. */
@Composable
private fun PrivilegeBanner(service: AppManagerService, app: FileManagerApplication, onEvent: (UiEvent) -> Unit) {
    val shizuku by app.shizuku.state.collectAsState()
    var banner by remember { mutableStateOf<PrivilegeStatus.Banner?>(null) }
    LaunchedEffect(shizuku) { banner = withContext(Dispatchers.IO) { service.privilegeBanner(shizuku) } }
    val b = banner ?: return
    val color = when (b.level) {
        PrivilegeStatus.Level.ROOT -> MaterialTheme.colorScheme.primary
        PrivilegeStatus.Level.SHIZUKU -> MaterialTheme.colorScheme.tertiary
        PrivilegeStatus.Level.LIMITED -> MaterialTheme.colorScheme.error
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(b.title, color = color, style = MaterialTheme.typography.labelLarge)
            Text(b.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        b.action?.let { label ->
            TextButton(modifier = Modifier.padding(start = 4.dp), onClick = {
                if (label == "Grant Shizuku") app.privilege.requestShizukuPermission()
                else onEvent(UiEvent.Navigate(Dest.SETTINGS))
            }) { Text(label) }
        }
    }
}

/** A button that stays visible but disabled with the reason when the needed privilege is missing. */
@Composable
private fun GatedButton(label: String, need: PrivilegeStatus.Need, service: AppManagerService, onEvent: (UiEvent) -> Unit, onClick: () -> Unit) {
    val reason = remember(need) { service.blockReason(need) }
    TextButton(onClick = { if (reason != null) onEvent(UiEvent.ShowMessage("$label: $reason")) else onClick() }) {
        Text(if (reason != null) "$label 🔒" else label, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun InstallDialog(service: AppManagerService, onEvent: (UiEvent) -> Unit, onPlan: (BatchPlan) -> Unit, onDismiss: () -> Unit) {
    var path by remember { mutableStateOf("/sdcard/Download/") }
    var installer by remember { mutableStateOf("") }
    var downgrade by remember { mutableStateOf(false) }
    var testOnly by remember { mutableStateOf(false) }
    var grant by remember { mutableStateOf(false) }
    var bypass by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Install with options") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(path, { path = it }, label = { Text("APK, .apks / .xapk bundle, or folder of split APKs") }, singleLine = true)
                OutlinedTextField(installer, { installer = it }, label = { Text("Installer package (optional)") }, singleLine = true)
                FilterChip(downgrade, { downgrade = !downgrade }, label = { Text("Allow downgrade") })
                FilterChip(testOnly, { testOnly = !testOnly }, label = { Text("Allow test-only") })
                FilterChip(grant, { grant = !grant }, label = { Text("Grant all runtime permissions") })
                FilterChip(bypass, { bypass = !bypass }, label = { Text("Bypass low target SDK block (Android 14+)") })
                Text("Needs Root or Shizuku. Split bundles are installed together in one session with these options.", style = MaterialTheme.typography.bodySmall)
                if (busy) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                val opts = InstallOptions(downgrade = downgrade, testOnly = testOnly, grantAllPermissions = grant,
                    installerPackage = installer.trim().ifBlank { null }, bypassLowTargetSdk = bypass)
                busy = true
                scope.launch {
                    // Bundles are unpacked first, so plan off the main thread.
                    withContext(Dispatchers.IO) { runCatching { service.planInstallAny(path.trim(), opts) } }
                        .onSuccess { onDismiss(); onPlan(it) }.onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) }
                    busy = false
                }
            }) { Text("Review") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ConfirmPlan(plan: BatchPlan?, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    if (plan == null) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Confirm: ${plan.title}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(plan.summary)
                if (plan.commands.isNotEmpty()) {
                    Text("Exact commands (${plan.commands.size}):", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    plan.commands.forEach { c ->
                        Text(if (c.startsWith("<")) "(Intent Firewall rules file)" else c, style = MaterialTheme.typography.bodySmall,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Confirm") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AppsTab(service: AppManagerService, onEvent: (UiEvent) -> Unit) {
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<AppManagerService.InstalledApp>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var detail by remember { mutableStateOf<AppManagerService.InstalledApp?>(null) }
    var plan by remember { mutableStateOf<BatchPlan?>(null) }
    var filter by remember { mutableStateOf(AppFilter.USER) }
    var sort by remember { mutableStateOf(AppSort.NAME) }
    var ascending by remember { mutableStateOf(true) }
    var installing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    fun reload() = scope.launch { apps = withContext(Dispatchers.IO) { service.listApps(includeSystem = true) } }
    LaunchedEffect(Unit) { reload() }
    fun run(p: BatchPlan) { plan = p }
    /** Runs a plan the user already confirmed in its own dialog (single-app uninstall). */
    fun runConfirmed(p: BatchPlan) {
        scope.launch {
            val err = withContext(Dispatchers.IO) { service.execute(p) }
            onEvent(UiEvent.ShowMessage(if (err == null) "${p.title}: done" else "${p.title}: $err"))
            reload()
        }
    }
    fun go() {
        val p = plan ?: return; plan = null
        scope.launch {
            val err = withContext(Dispatchers.IO) { service.execute(p) }
            onEvent(UiEvent.ShowMessage(if (err == null) "${p.title}: done" else "${p.title}: $err"))
            reload()
        }
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it }, label = { Text("Search") }, modifier = Modifier.weight(1f), singleLine = true)
            GatedButton("Install…", PrivilegeStatus.Need.ELEVATED, service, onEvent) { installing = true }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            AppFilter.entries.forEach { f -> FilterChip(filter == f, { filter = f }, label = { Text(f.label) }) }
            Text("Sort:", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 8.dp))
            AppSort.entries.forEach { o -> FilterChip(sort == o, { sort = o }, label = { Text(o.label) }) }
            FilterChip(true, { ascending = !ascending }, label = { Text(if (ascending) "↑ Low to high" else "↓ High to low") })
        }
        if (selected.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { runCatching { run(service.planDisable(selected.toList())) }.onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) } }) { Text("Disable") }
                TextButton(onClick = { runCatching { run(service.planEnable(selected.toList())) }.onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) } }) { Text("Enable") }
                TextButton(onClick = { runCatching { run(service.planForceStop(selected.toList())) }.onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) } }) { Text("Force-stop") }
                TextButton(onClick = { runCatching { run(service.planSuspend(selected.toList())) }.onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) } }) { Text("Freeze") }
                TextButton(onClick = { selected = emptySet() }) { Text("Clear") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val sel = selected.toList()
                fun tryPlan(f: () -> BatchPlan) = runCatching { run(f()) }.onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) }
                GatedButton("Unfreeze", PrivilegeStatus.Need.ELEVATED, service, onEvent) { tryPlan { service.planUnfreeze(sel) } }
                GatedButton("Clear cache", PrivilegeStatus.Need.ELEVATED, service, onEvent) { tryPlan { service.planClearCache(sel) } }
                GatedButton("Clear data", PrivilegeStatus.Need.ELEVATED, service, onEvent) { tryPlan { service.planClearDataMany(sel) } }
                GatedButton("Uninstall", PrivilegeStatus.Need.ELEVATED, service, onEvent) { tryPlan { service.planUninstall(sel, keepData = false) } }
                GatedButton("Restore", PrivilegeStatus.Need.ELEVATED, service, onEvent) { tryPlan { service.planReinstallExisting(sel) } }
                GatedButton("Reset ops", PrivilegeStatus.Need.ELEVATED, service, onEvent) { tryPlan { service.planResetAppOps(sel) } }
                TextButton(onClick = {
                    scope.launch {
                        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "app-backups")
                        val (ok, errs) = withContext(Dispatchers.IO) { service.backupApks(sel, dir) }
                        onEvent(UiEvent.ShowMessage("Backed up $ok APK(s) to ${dir.path}" + if (errs.isEmpty()) "" else " · ${errs.size} failed: ${errs.first()}"))
                    }
                }) { Text("Backup APKs") }
            }
        }
        val rows = remember(apps, query, filter, sort, ascending) {
            val byPkg = apps.associateBy { it.packageName }
            AppListing.apply(apps.map { it.row() }, query, filter, sort, ascending).mapNotNull { byPkg[it.packageName] }
        }
        Text("${rows.size} apps", style = MaterialTheme.typography.labelSmall)
        LazyColumn(Modifier.weight(1f)) {
            items(rows, key = { it.packageName }) { a ->
                Row(Modifier.fillMaxWidth().clickable { detail = a }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(a.packageName in selected, {
                        selected = if (a.packageName in selected) selected - a.packageName else selected + a.packageName
                    }, label = { Text(if (a.packageName in selected) "✓" else " ") })
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(a.label, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${a.packageName} · v${a.versionName ?: "?"} · ${StorageAnalyzer.human(a.sizeBytes)}" +
                                (if (a.isSystem) " · system" else "") + (if (a.enabled) "" else " · disabled"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    if (installing) InstallDialog(service, onEvent, onPlan = { run(it) }, onDismiss = { installing = false })
    detail?.let { a -> AppDetailDialog(a, service, onEvent, onPlan = { run(it) }, onRunConfirmed = { runConfirmed(it) }, onClose = { detail = null }) }
    ConfirmPlan(plan, onConfirm = ::go, onDismiss = { plan = null })
}

@Composable
private fun AppDetailDialog(
    a: AppManagerService.InstalledApp,
    service: AppManagerService,
    onEvent: (UiEvent) -> Unit,
    onPlan: (BatchPlan) -> Unit,
    onRunConfirmed: (BatchPlan) -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<AppManagerService.AppDetails?>(null) }
    var askUninstall by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val elevated = remember { service.needsPrivilege() }
    fun msg(t: String) = onEvent(UiEvent.ShowMessage(t))
    /** With Root/Shizuku: plan + confirm. Without: open Android's App info page, where the same button lives. */
    fun privOrSettings(what: String, plan: () -> BatchPlan) {
        if (elevated) runCatching { onPlan(plan()) }.onFailure { msg(it.message ?: "") }
        else {
            runCatching { service.openSystemAppInfo(a.packageName) }
            msg("No Root or Shizuku, so Android's App info page is open. Use \"$what\" there.")
        }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { service.extractApk(a.packageName, tree) } }
                .onSuccess { msg("Saved $it") }.onFailure { msg("Extract failed: ${it.message}") }
            busy = false
        }
    }
    var comps by remember { mutableStateOf<List<ai.victorious.filemanager.core.appmgr.AppComponent>>(emptyList()) }
    var perms by remember { mutableStateOf<List<Pair<String, Boolean>>>(emptyList()) }
    var trackers by remember { mutableStateOf<List<TrackerHit>>(emptyList()) }
    var ops by remember { mutableStateOf<Map<String, AppOpsManagerOps.Mode>>(emptyMap()) }
    var libs by remember { mutableStateOf<List<LibraryHit>?>(null) }
    var newOp by remember { mutableStateOf("") }
    LaunchedEffect(a.packageName) {
        withContext(Dispatchers.IO) {
            info = runCatching { service.details(a.packageName) }.getOrNull()
            comps = service.components(a.packageName)
            perms = service.permissions(a.packageName)
            ops = service.appOps(a.packageName)
            trackers = service.scanTrackers(a.packageName)
            libs = service.scanLibraries(a.packageName)
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(a.label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(a.packageName, style = MaterialTheme.typography.bodySmall)
                AppInfoBlock(info)
                if (busy) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Actions", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(enabled = info?.hasLauncher != false, onClick = {
                        runCatching { service.launch(a.packageName) }.onFailure { msg(it.message ?: "Cannot open") }
                    }) { Text("Launch") }
                    TextButton(onClick = { runCatching { service.openSystemAppInfo(a.packageName) }.onFailure { msg(it.message ?: "") } }) { Text("App info") }
                    TextButton(onClick = { privOrSettings("Force stop") { service.planForceStop(listOf(a.packageName)) } }) { Text("Force stop") }
                    if (a.enabled) TextButton(onClick = { privOrSettings("Disable") { service.planDisable(listOf(a.packageName)) } }) { Text("Disable") }
                    else TextButton(onClick = { privOrSettings("Enable") { service.planEnable(listOf(a.packageName)) } }) { Text("Enable") }
                    TextButton(onClick = { askUninstall = true }) { Text("Uninstall", color = MaterialTheme.colorScheme.error) }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { privOrSettings("Clear cache") { service.planClearCache(listOf(a.packageName)) } }) { Text("Clear cache") }
                    TextButton(onClick = { privOrSettings("Clear storage") { service.planClearData(a.packageName) } }) { Text("Clear data", color = MaterialTheme.colorScheme.error) }
                    TextButton(enabled = !busy, onClick = { pickFolder.launch(null) }) { Text("Extract APK…") }
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            withContext(Dispatchers.IO) { runCatching { service.prepareShareApk(a.packageName) } }
                                .onSuccess { f -> runCatching { service.shareFile(f) }.onFailure { msg(it.message ?: "Cannot share") } }
                                .onFailure { msg("Share failed: ${it.message}") }
                            busy = false
                        }
                    }) { Text("Share APK") }
                }
                Text(
                    when (val l = libs) {
                        null -> "Scanning code for trackers and libraries…"
                        else -> if (l.isEmpty()) "Libraries: none recognised" else "Libraries: " + l.joinToString { "${it.library.name} (${it.library.kind})" }
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("Components: ${comps.size} · Trackers: ${trackers.size} · Permissions: ${perms.size}")
                if (trackers.isNotEmpty()) Text("Trackers: " + trackers.joinToString { it.tracker.name }, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { runCatching { onPlan(service.planBlockTrackers(a.packageName)) }.onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) } }) {
                    Text("Block tracker components (${trackers.size})")
                }
                Text("Components", style = MaterialTheme.typography.labelLarge)
                comps.take(40).forEach { c ->
                    Row(Modifier.fillMaxWidth()) {
                        Text("${c.type.manifestTag}: ${c.className.substringAfterLast('.')}${if (c.blocked) " [off]" else ""}",
                            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            runCatching {
                                onPlan(if (c.blocked) service.planUnblock(listOf(c)) else service.planBlock(listOf(c)))
                            }.onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) }
                        }) { Text(if (c.blocked) "Enable" else "Block") }
                    }
                }
                if (comps.size > 40) Text("… ${comps.size - 40} more")
                Text("Permissions", style = MaterialTheme.typography.labelLarge)
                perms.take(30).forEach { (name, granted) ->
                    Row {
                        Text("${name.substringAfterLast('.')} ${if (granted) "✓" else "✗"}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            runCatching {
                                onPlan(if (granted) service.planRevoke(a.packageName, name) else service.planGrant(a.packageName, name))
                            }.onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) }
                        }) { Text(if (granted) "Revoke" else "Grant") }
                    }
                }
                if (ops.isNotEmpty()) {
                    Text("AppOps", style = MaterialTheme.typography.labelLarge)
                    ops.entries.take(20).forEach { (op, mode) ->
                        Row {
                            Text("$op=${mode.cli}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            AppOpsManagerOps.Mode.entries.filter { it != mode }.forEach { m ->
                                TextButton(onClick = {
                                    runCatching { onPlan(service.planAppOp(a.packageName, op, m)) }
                                        .onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) }
                                }) { Text(m.cli) }
                            }
                        }
                    }
                }
                Text("Add / reset app ops", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    AppOpCatalog.COMMON.filter { it !in ops }.take(12).forEach { op ->
                        FilterChip(newOp == op, { newOp = op }, label = { Text(op) })
                    }
                }
                Row {
                    OutlinedTextField(newOp, { newOp = it.uppercase() }, label = { Text("Op name") }, singleLine = true, modifier = Modifier.weight(1f))
                    TextButton(enabled = newOp.isNotBlank(), onClick = {
                        runCatching { onPlan(service.planAddAppOp(a.packageName, newOp.trim(), AppOpsManagerOps.Mode.IGNORE)) }
                            .onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) }
                    }) { Text("Set ignore") }
                }
                TextButton(onClick = {
                    runCatching { onPlan(service.planResetAppOps(listOf(a.packageName))) }.onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) }
                }) { Text("Reset all app ops to default") }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
    if (askUninstall) UninstallConfirm(
        a = a, elevated = elevated,
        onDismiss = { askUninstall = false },
        onConfirm = { keepData ->
            askUninstall = false
            if (elevated) {
                runCatching { service.planUninstallOne(a.packageName, a.isSystem, keepData) }
                    .onSuccess { onRunConfirmed(it); onClose() }.onFailure { msg(it.message ?: "") }
            } else if (a.isSystem) {
                runCatching { service.openSystemAppInfo(a.packageName) }
                msg("System apps can only be removed with Root or Shizuku. Android's App info page is open instead.")
            } else {
                runCatching { service.systemUninstall(a.packageName) }.onFailure { msg(it.message ?: "") }
                onClose()
            }
        },
    )
}

/** Uninstall confirm. System apps get the keep-data choice and are removed for this user only. */
@Composable
private fun UninstallConfirm(a: AppManagerService.InstalledApp, elevated: Boolean, onDismiss: () -> Unit, onConfirm: (keepData: Boolean) -> Unit) {
    var keepData by remember { mutableStateOf(a.isSystem) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Uninstall ${a.label}?") },
        text = {
            Column {
                Text(
                    when {
                        a.isSystem && elevated -> "This is a system app. It will be removed for this user only. You can bring it back later with Restore."
                        a.isSystem -> "This is a system app. Removing it needs Root or Shizuku, so Android's App info page will open instead."
                        elevated -> "The app will be removed now through Root or Shizuku."
                        else -> "Android will ask you once more before it removes the app."
                    },
                )
                if (elevated) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(keepData, { keepData = it })
                        Text("Keep app data and cache")
                    }
                    val cmd = runCatching { AppActions.uninstall(a.packageName, a.isSystem, keepData).commands.first() }.getOrDefault("")
                    Text(cmd, style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(keepData) }) { Text("Uninstall", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Version, SDK, size, dates and paths for the detail page. */
@Composable
private fun AppInfoBlock(d: AppManagerService.AppDetails?) {
    if (d == null) { Text("Loading app info…", style = MaterialTheme.typography.bodySmall); return }
    val fmt = remember { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US) }
    fun date(ms: Long) = if (ms > 0) fmt.format(java.util.Date(ms)) else "?"
    val lines = buildList {
        add("Version" to "${d.versionName ?: "?"} (${d.versionCode})")
        add("Target SDK" to AppInfoFormat.sdk(d.targetSdk))
        add("Min SDK" to AppInfoFormat.sdk(d.minSdk))
        add("Size (APK)" to StorageAnalyzer.human(d.sizeBytes) + if (d.apkPaths.size > 1) " · ${d.apkPaths.size} split APKs" else "")
        add("Type" to buildString {
            append(if (d.isSystem) "System" else "User")
            if (d.isUpdatedSystem) append(" (updated)")
            append(if (d.enabled) " · enabled" else " · disabled")
            if (d.debuggable) append(" · debuggable")
        })
        add("UID" to d.uid.toString())
        add("Installed" to date(d.firstInstallMs))
        add("Updated" to date(d.lastUpdateMs))
        add("Installer" to (d.installer ?: "unknown"))
        d.apkPaths.forEachIndexed { i, p -> add((if (i == 0) "APK" else "Split $i") to p) }
        d.dataDir?.let { add("Data" to it) }
        d.nativeLibDir?.let { add("Native libs" to it) }
    }
    lines.forEach { (k, v) ->
        Row(Modifier.fillMaxWidth()) {
            Text(k, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Text(v, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun TrackersTab(service: AppManagerService, onEvent: (UiEvent) -> Unit) {
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<Pair<AppManagerService.InstalledApp, List<TrackerHit>>>>(emptyList()) }
    var plan by remember { mutableStateOf<BatchPlan?>(null) }
    var exodus by remember { mutableIntStateOf(-1) }
    var scanning by remember { mutableStateOf(true) }
    var gen by remember { mutableIntStateOf(0) }
    LaunchedEffect(gen) {
        scanning = true
        exodus = withContext(Dispatchers.IO) { service.exodusCount() }
        rows = withContext(Dispatchers.IO) {
            service.listApps(includeSystem = false).map { it to service.scanTrackers(it.packageName) }.filter { it.second.isNotEmpty() }
        }
        scanning = false
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (scanning) "Scanning app code…" else "${rows.size} apps with trackers", style = MaterialTheme.typography.labelLarge)
            Text(if (exodus > 0) "Built-in list + $exodus Exodus signatures. ${ExodusTrackers.ATTRIBUTION}" else "Built-in list only. Download the Exodus Privacy list for wider coverage.",
                style = MaterialTheme.typography.bodySmall)
        }
        TextButton(enabled = !scanning, onClick = {
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { service.updateExodus() } }
                    .onSuccess { onEvent(UiEvent.ShowMessage("Exodus list updated: $it signatures")); gen++ }
                    .onFailure { onEvent(UiEvent.ShowMessage("Exodus update failed: ${it.message}")) }
            }
        }) { Text("Update tracker list") }
    }
    LazyColumn {
        items(rows) { (a, hits) ->
            Column(Modifier.fillMaxWidth().padding(8.dp).clickable {
                runCatching { plan = service.planBlockTrackers(a.packageName) }.onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) }
            }) {
                Text("${a.label} (${hits.size})", style = MaterialTheme.typography.titleSmall)
                Text(hits.joinToString { it.tracker.name }, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    ConfirmPlan(plan, onConfirm = {
        val p = plan!!; plan = null
        scope.launch {
            val err = withContext(Dispatchers.IO) { service.execute(p) }
            onEvent(UiEvent.ShowMessage(if (err == null) "Trackers blocked" else err))
        }
    }, onDismiss = { plan = null })
}

@Composable
private fun LogcatTab(service: AppManagerService, onEvent: (UiEvent) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var lines by remember { mutableStateOf<List<LogLine>>(emptyList()) }
    var filterTag by remember { mutableStateOf("") }
    var filterMsg by remember { mutableStateOf("") }
    var level by remember { mutableStateOf(setOf('V', 'D', 'I', 'W', 'E', 'F')) }
    var live by remember { mutableStateOf(false) }
    var pkgFilter by remember { mutableStateOf("") }
    val ring = remember { ai.victorious.filemanager.core.appmgr.LogRing(5000) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    fun load() = scope.launch { lines = withContext(Dispatchers.IO) { service.dumpLogcat() } }
    LaunchedEffect(Unit) { load() }
    // Live mode: stream `logcat -T` into a 5000-line ring and refresh twice a second until turned off or the tab closes.
    androidx.compose.runtime.DisposableEffect(live, pkgFilter) {
        var handle: AppManagerService.LiveLog? = null
        val job = if (!live) null else scope.launch {
            ring.clear()
            val pid = if (pkgFilter.isNotBlank() && service.needsPrivilege())
                withContext(Dispatchers.IO) { runCatching { service.pidOf(pkgFilter.trim()) }.getOrNull() } else null
            handle = withContext(Dispatchers.IO) { runCatching { service.startLiveLogcat(ring, pid) } }
                .onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "Live logcat failed")); live = false }.getOrNull()
            while (live) {
                lines = ring.snapshot()
                kotlinx.coroutines.delay(500)
            }
        }
        onDispose { job?.cancel(); handle?.stop() }
    }
    val shown = remember(lines, filterTag, filterMsg, level) {
        service.filterLog(lines, LogFilter(levels = level, tagContains = filterTag, messageContains = filterMsg))
    }
    Column {
        Row {
            OutlinedTextField(filterTag, { filterTag = it }, label = { Text("Tag") }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(filterMsg, { filterMsg = it }, label = { Text("Text") }, modifier = Modifier.weight(1f), singleLine = true)
            FilterChip(live, { live = !live }, label = { Text(if (live) "Live ●" else "Live") })
            if (!live) TextButton(onClick = { load() }) { Text("Refresh") } else TextButton(onClick = { ring.clear(); lines = emptyList() }) { Text("Clear") }
            TextButton(onClick = {
                scope.launch {
                    val text = service.exportLog(shown)
                    val f = File(context.cacheDir, "logcat-${System.currentTimeMillis()}.txt")
                    withContext(Dispatchers.IO) { f.writeText(text) }
                    onEvent(UiEvent.ShowMessage("Exported ${shown.size} lines → ${f.name}"))
                }
            }) { Text("Export") }
        }
        Row { listOf('V', 'D', 'I', 'W', 'E', 'F').forEach { ch ->
            FilterChip(ch in level, { level = if (ch in level) level - ch else level + ch }, label = { Text("$ch") })
        } }
        if (live) {
            OutlinedTextField(pkgFilter, { pkgFilter = it }, label = { Text("Only this package (Root/Shizuku)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text(
                if (service.needsPrivilege()) "Streaming all apps. ${ring.dropped} older lines dropped." else "Streaming this app's own log (Android limits other apps' logs to Root/Shizuku).",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        val tail = shown.takeLast(if (live) 2000 else 500)
        LaunchedEffect(tail.size, live) { if (live && tail.isNotEmpty()) listState.scrollToItem(tail.lastIndex) }
        LazyColumn(Modifier.weight(1f), state = listState) {
            items(tail) { l ->
                val color = when (l.level) { 'E', 'F' -> MaterialTheme.colorScheme.error; 'W' -> MaterialTheme.colorScheme.tertiary; else -> MaterialTheme.colorScheme.onSurface }
                Text("${l.timestamp.substringAfter(' ')} ${l.level}/${l.tag}: ${l.message}", style = MaterialTheme.typography.bodySmall, color = color)
            }
        }
    }
}

@Composable
private fun UsageTab(service: AppManagerService, onEvent: (UiEvent) -> Unit) {
    val context = LocalContext.current
    var rows by remember { mutableStateOf<List<AppUsage>>(emptyList()) }
    var sort by remember { mutableStateOf(UsageSort.TIME) }
    var showData by remember { mutableStateOf(false) }
    var net by remember { mutableStateOf<List<Pair<String, NetUsage>>>(emptyList()) }
    LaunchedEffect(Unit) {
        if (!service.hasUsageAccess()) return@LaunchedEffect
        val end = System.currentTimeMillis()
        rows = withContext(Dispatchers.IO) { service.usage(end - 7L * 24 * 3600_000, end) }
        net = withContext(Dispatchers.IO) {
            service.dataUsage(end - 30L * 24 * 3600_000, end).map { service.labelForUid(it.uid) to it }
        }
    }
    Column {
        if (!service.hasUsageAccess()) {
            Text("Usage access is off.")
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                onEvent(UiEvent.ShowMessage("Grant usage access, then reopen this tab"))
            }) { Text("Open usage access settings") }
        } else {
            Row {
                FilterChip(!showData, { showData = false }, label = { Text("Screen time (7d)") })
                FilterChip(showData, { showData = true }, label = { Text("Data (30d)") })
            }
            if (showData) {
                if (net.isEmpty()) Text("No data usage reported (some devices hide per-app mobile data).", style = MaterialTheme.typography.bodySmall)
                LazyColumn {
                    items(net) { (label, n) ->
                        Text("$label: mobile ${NetUsageAggregator.formatBytes(n.mobile)} · Wi-Fi ${NetUsageAggregator.formatBytes(n.wifi)}", Modifier.padding(6.dp))
                    }
                }
                return@Column
            }
            Row { UsageSort.entries.forEach { s ->
                FilterChip(sort == s, { sort = s }, label = { Text(s.name) })
            } }
            LazyColumn {
                items(UsageAggregator.sort(rows, sort)) { u ->
                    Text("${u.packageName}: ${UsageAggregator.formatDuration(u.totalForegroundMs)}", Modifier.padding(6.dp))
                }
            }
        }
    }
}

@Composable
private fun RunningTab(service: AppManagerService, onEvent: (UiEvent) -> Unit) {
    val scope = rememberCoroutineScope()
    var procs by remember { mutableStateOf<List<RunningProcess>>(emptyList()) }
    var plan by remember { mutableStateOf<BatchPlan?>(null) }
    fun load() = scope.launch { procs = withContext(Dispatchers.IO) { service.runningProcesses() } }
    LaunchedEffect(Unit) { load() }
    LazyColumn {
        items(procs) { p ->
            Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${p.name} (pid ${p.pid})", style = MaterialTheme.typography.bodyMedium)
                    Text(p.user, style = MaterialTheme.typography.bodySmall)
                }
                p.packageName?.let { pkg ->
                    TextButton(onClick = {
                        runCatching { plan = service.planForceStop(listOf(pkg)) }.onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) }
                    }) { Text("Stop") }
                }
            }
        }
    }
    ConfirmPlan(plan, onConfirm = {
        val p = plan!!; plan = null
        scope.launch {
            val err = withContext(Dispatchers.IO) { service.execute(p) }
            onEvent(UiEvent.ShowMessage(if (err == null) "Stopped" else err)); load()
        }
    }, onDismiss = { plan = null })
}

@Composable
private fun ProfilesTab(service: AppManagerService, onEvent: (UiEvent) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var profiles by remember { mutableStateOf(service.loadProfiles()) }
    var plan by remember { mutableStateOf<BatchPlan?>(null) }
    var name by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<AppProfile?>(null) }
    Column(Modifier.fillMaxSize()) {
        Row {
            OutlinedTextField(name, { name = it }, label = { Text("New profile name") }, modifier = Modifier.weight(1f), singleLine = true)
            TextButton(enabled = name.isNotBlank(), onClick = {
                val p = AppProfile(UUID.randomUUID().toString(), name.trim(), actions = emptyList(), createdAtMs = System.currentTimeMillis())
                profiles = profiles + p; service.saveProfiles(profiles); name = ""; editing = p
            }) { Text("Create") }
        }
        Text("Edit steps, reorder, and schedule. Apply still asks for confirmation. Schedules run via WorkManager (off by default).", style = MaterialTheme.typography.bodySmall)
        LazyColumn(Modifier.weight(1f)) {
            items(profiles, key = { it.id }) { p ->
                Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { editing = p }) {
                        Text(p.name, style = MaterialTheme.typography.titleSmall)
                        Text("${p.actions.size} steps · ${ProfileScheduleWorker.describe(p.schedule)}", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(enabled = p.actions.isNotEmpty(), onClick = {
                        runCatching { plan = service.planProfile(p) }.onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) }
                    }) { Text("Apply") }
                    TextButton(onClick = { editing = p }) { Text("Edit") }
                    TextButton(onClick = {
                        ProfileScheduleWorker.cancel(context, p.id)
                        profiles = profiles.filterNot { it.id == p.id }; service.saveProfiles(profiles)
                        if (editing?.id == p.id) editing = null
                    }) { Text("Delete") }
                }
            }
        }
    }
    editing?.let { ed ->
        ProfileEditorDialog(
            profile = ed,
            onDismiss = { editing = null },
            onSave = { updated ->
                profiles = profiles.map { if (it.id == updated.id) updated else it }
                service.saveProfiles(profiles)
                ProfileScheduleWorker.apply(context, updated)
                editing = null
                onEvent(UiEvent.ShowMessage("Saved ${updated.name} (${ProfileScheduleWorker.describe(updated.schedule)})"))
            },
        )
    }
    ConfirmPlan(plan, onConfirm = {
        val p = plan!!; plan = null
        scope.launch {
            val err = withContext(Dispatchers.IO) { service.execute(p) }
            onEvent(UiEvent.ShowMessage(if (err == null) "Profile applied" else err))
        }
    }, onDismiss = { plan = null })
}

@Composable
private fun ProfileEditorDialog(profile: AppProfile, onDismiss: () -> Unit, onSave: (AppProfile) -> Unit) {
    var name by remember(profile.id) { mutableStateOf(profile.name) }
    var desc by remember(profile.id) { mutableStateOf(profile.description) }
    var actions by remember(profile.id) { mutableStateOf(profile.actions) }
    var mode by remember(profile.id) { mutableStateOf(profile.schedule.mode) }
    var hour by remember(profile.id) { mutableStateOf(profile.schedule.hourOfDay.toString()) }
    var minute by remember(profile.id) { mutableStateOf(profile.schedule.minuteOfHour.toString()) }
    var delayH by remember(profile.id) { mutableStateOf(profile.schedule.delayHours.toString()) }
    var pkg by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit profile") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(desc, { desc = it }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth())
                Text("Steps", style = MaterialTheme.typography.labelLarge)
                actions.forEachIndexed { i, a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}. ${ProfileActions.summarize(a)}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(enabled = i > 0, onClick = { actions = ProfileActions.move(actions, i, i - 1) }) { Text("↑") }
                        TextButton(enabled = i < actions.lastIndex, onClick = { actions = ProfileActions.move(actions, i, i + 1) }) { Text("↓") }
                        TextButton(onClick = { actions = ProfileActions.removeAt(actions, i) }) { Text("✕") }
                    }
                }
                OutlinedTextField(pkg, { pkg = it }, label = { Text("Package for new step") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row {
                    TextButton(enabled = pkg.isNotBlank(), onClick = {
                        actions = actions + ProfileAction.ForceStop(pkg.trim()); pkg = ""
                    }) { Text("+ Force-stop") }
                    TextButton(enabled = pkg.isNotBlank(), onClick = {
                        actions = actions + ProfileAction.DisablePackage(pkg.trim()); pkg = ""
                    }) { Text("+ Disable") }
                    TextButton(enabled = pkg.isNotBlank(), onClick = {
                        actions = actions + ProfileAction.EnablePackage(pkg.trim()); pkg = ""
                    }) { Text("+ Enable") }
                }
                Text("Schedule", style = MaterialTheme.typography.labelLarge)
                Row {
                    listOf("off", "once", "daily", "weekly").forEach { m ->
                        FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m) })
                    }
                }
                if (mode == "once") OutlinedTextField(delayH, { delayH = it }, label = { Text("Delay hours") }, singleLine = true)
                if (mode == "daily" || mode == "weekly") {
                    Row {
                        OutlinedTextField(hour, { hour = it }, label = { Text("Hour") }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(minute, { minute = it }, label = { Text("Minute") }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    profile.copy(
                        name = name.trim().ifBlank { profile.name },
                        description = desc,
                        actions = actions,
                        schedule = ProfileSchedule(
                            mode = mode,
                            hourOfDay = hour.toIntOrNull() ?: 9,
                            minuteOfHour = minute.toIntOrNull() ?: 0,
                            delayHours = delayH.toIntOrNull() ?: 1,
                        ),
                    ),
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}


/**
 * Debloater: import YOUR OWN plain-text list of package names (no community list is bundled), choose
 * freeze / disable / uninstall-for-user, review the exact commands, then confirm. Undo uses the matching command.
 */
@Composable
private fun DebloatTab(service: AppManagerService, onEvent: (UiEvent) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var parsed by remember { mutableStateOf<ai.victorious.filemanager.core.appmgr.Debloater.Parsed?>(null) }
    var action by remember { mutableStateOf(ai.victorious.filemanager.core.appmgr.Debloater.Action.FREEZE) }
    var plan by remember { mutableStateOf<ai.victorious.filemanager.core.appmgr.Debloater.Plan?>(null) }
    var confirm by remember { mutableStateOf<BatchPlan?>(null) }
    val importer = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { s -> s.readBytes().takeIf { it.size <= 1_000_000 }?.decodeToString() } }.getOrNull()
            }
            if (text == null) { onEvent(UiEvent.ShowMessage("Could not read that file (plain text, max 1 MB)")); return@launch }
            parsed = ai.victorious.filemanager.core.appmgr.Debloater.parse(text); plan = null
        }
    }
    fun replan() {
        val p = parsed ?: return
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { service.planDebloat(p.packages, action) } }
                .onSuccess { plan = it }.onFailure { onEvent(UiEvent.ShowMessage(it.message ?: "")) }
        }
    }
    LaunchedEffect(parsed, action) { replan() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(4.dp)) {
        Text(
            "Import your own list: a plain-text file with one package name per line (# starts a comment). " +
                "No list is built in. System-critical packages, this app, your home screen and your keyboard are always skipped.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            GatedButton("Import list…", PrivilegeStatus.Need.ELEVATED, service, onEvent) { importer.launch(arrayOf("text/*", "*/*")) }
        }
        val p = parsed
        if (p != null) {
            Text("${p.packages.size} package names · ${p.duplicates} duplicates · ${p.invalidLines.size} unreadable lines" +
                (if (p.invalidLines.isNotEmpty()) " (line ${p.invalidLines.take(5).joinToString(", ")})" else ""), style = MaterialTheme.typography.bodySmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ai.victorious.filemanager.core.appmgr.Debloater.Action.entries.forEach { a ->
                    FilterChip(action == a, { action = a }, label = { Text(a.label) })
                }
            }
        }
        plan?.let { pl ->
            Text("Will change ${pl.targets.size} installed app(s). Not installed: ${pl.notInstalled.size}. Protected, skipped: ${pl.protectedSkipped.size}.",
                style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            if (pl.protectedSkipped.isNotEmpty()) Text("Skipped: " + pl.protectedSkipped.joinToString(", "), style = MaterialTheme.typography.bodySmall)
            pl.targets.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = pl.targets.isNotEmpty(), onClick = { confirm = pl.batch }) { Text("Review & apply") }
                TextButton(enabled = pl.targets.isNotEmpty(), onClick = { confirm = pl.undo }) { Text("Undo this list") }
            }
        }
    }
    ConfirmPlan(confirm, onConfirm = {
        val c = confirm ?: return@ConfirmPlan
        confirm = null
        scope.launch {
            val err = withContext(Dispatchers.IO) { service.execute(c) }
            onEvent(UiEvent.ShowMessage(if (err == null) "${c.title}: done" else "${c.title}: $err"))
        }
    }, onDismiss = { confirm = null })
}
