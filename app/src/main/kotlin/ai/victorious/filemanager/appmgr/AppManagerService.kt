package ai.victorious.filemanager.appmgr

import ai.victorious.filemanager.core.appmgr.AppComponent
import ai.victorious.filemanager.core.appmgr.AppActions
import ai.victorious.filemanager.core.appmgr.AppListRow
import ai.victorious.filemanager.core.appmgr.ApkExport
import ai.victorious.filemanager.core.appmgr.AppOpCatalog
import ai.victorious.filemanager.core.appmgr.BatchOpsPlus
import ai.victorious.filemanager.core.appmgr.DexClassLister
import ai.victorious.filemanager.core.appmgr.Debloater
import ai.victorious.filemanager.core.appmgr.ExodusTrackers
import ai.victorious.filemanager.core.appmgr.LiveLogcat
import ai.victorious.filemanager.core.appmgr.LogRing
import ai.victorious.filemanager.core.appmgr.SplitApk
import ai.victorious.filemanager.core.appmgr.SplitInstallCommands
import ai.victorious.filemanager.core.appmgr.InstallCommands
import ai.victorious.filemanager.core.appmgr.InstallOptions
import ai.victorious.filemanager.core.appmgr.LibraryHit
import ai.victorious.filemanager.core.appmgr.LibrarySignatures
import ai.victorious.filemanager.core.appmgr.NetUsage
import ai.victorious.filemanager.core.appmgr.NetUsageAggregator
import ai.victorious.filemanager.core.appmgr.PrivilegeStatus
import ai.victorious.filemanager.core.appmgr.TrackerSignature
import ai.victorious.filemanager.core.appmgr.TrackerSignatures
import ai.victorious.filemanager.core.priv.ShizukuState
import ai.victorious.filemanager.core.appmgr.AppOpsManagerOps
import ai.victorious.filemanager.core.appmgr.AppProfile
import ai.victorious.filemanager.core.appmgr.AppState
import ai.victorious.filemanager.core.appmgr.BatchOps
import ai.victorious.filemanager.core.appmgr.BatchPlan
import ai.victorious.filemanager.core.appmgr.ComponentBlocker
import ai.victorious.filemanager.core.appmgr.ComponentType
import ai.victorious.filemanager.core.appmgr.LogFilter
import ai.victorious.filemanager.core.appmgr.LogLine
import ai.victorious.filemanager.core.appmgr.LogcatFilter
import ai.victorious.filemanager.core.appmgr.LogcatParser
import ai.victorious.filemanager.core.appmgr.PermissionOps
import ai.victorious.filemanager.core.appmgr.ProfileCodec
import ai.victorious.filemanager.core.appmgr.ProfileRunner
import ai.victorious.filemanager.core.appmgr.RunningApps
import ai.victorious.filemanager.core.appmgr.RunningProcess
import ai.victorious.filemanager.core.appmgr.TrackerHit
import ai.victorious.filemanager.core.appmgr.TrackerScanner
import ai.victorious.filemanager.core.priv.PrivilegeBackend
import ai.victorious.filemanager.core.shell.ShellCommands
import ai.victorious.filemanager.priv.PrivilegeManager
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File

/**
 * App Manager Pro — Android side. Written from scratch (AppManager's public feature list was
 * used as a guide only; none of its source was read). Destructive actions are planned here and
 * executed only after the UI confirms.
 */
class AppManagerService(private val context: Context, private val privilege: PrivilegeManager) {
    private val pm: PackageManager = context.packageManager
    private val profilesFile = File(context.filesDir, "app_manager_profiles.json")

    data class InstalledApp(
        val packageName: String,
        val label: String,
        val isSystem: Boolean,
        val enabled: Boolean,
        val versionName: String?,
        val versionCode: Long,
        val uid: Int,
        val sizeBytes: Long = 0,
        val firstInstallMs: Long = 0,
        val lastUpdateMs: Long = 0,
        val apkPaths: List<String> = emptyList(),
    ) {
        fun row() = AppListRow(packageName, label, isSystem, sizeBytes, firstInstallMs, lastUpdateMs)
    }

    /** Everything the detail page shows. Read with plain PackageManager calls, no privilege needed. */
    data class AppDetails(
        val packageName: String,
        val label: String,
        val versionName: String?,
        val versionCode: Long,
        val minSdk: Int?,
        val targetSdk: Int,
        val uid: Int,
        val isSystem: Boolean,
        val isUpdatedSystem: Boolean,
        val enabled: Boolean,
        val debuggable: Boolean,
        val sizeBytes: Long,
        val firstInstallMs: Long,
        val lastUpdateMs: Long,
        val installer: String?,
        val apkPaths: List<String>,
        val dataDir: String?,
        val nativeLibDir: String?,
        val hasLauncher: Boolean,
    )

    fun listApps(includeSystem: Boolean = true): List<InstalledApp> {
        val flags = PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES
        return pm.getInstalledApplications(flags).mapNotNull { ai ->
            val sys = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (!includeSystem && sys) return@mapNotNull null
            val pi = runCatching { pm.getPackageInfo(ai.packageName, 0) }.getOrNull()
            val paths = apkPathsOf(ai)
            InstalledApp(
                ai.packageName,
                runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(ai.packageName),
                sys,
                ai.enabled,
                pi?.versionName,
                if (Build.VERSION.SDK_INT >= 28) pi?.longVersionCode ?: 0 else @Suppress("DEPRECATION") pi?.versionCode?.toLong() ?: 0,
                ai.uid,
                sizeBytes = paths.sumOf { runCatching { File(it).length() }.getOrDefault(0L) },
                firstInstallMs = pi?.firstInstallTime ?: 0L,
                lastUpdateMs = pi?.lastUpdateTime ?: 0L,
                apkPaths = paths,
            )
        }.sortedBy { it.label.lowercase() }
    }

    private fun apkPathsOf(ai: ApplicationInfo): List<String> =
        (listOfNotNull(ai.sourceDir) + (ai.splitSourceDirs?.toList() ?: emptyList())).filter { File(it).isFile }

    /** Full detail for one package. Throws if it is not installed. */
    fun details(pkg: String): AppDetails {
        val pi = pm.getPackageInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES)
        val ai = pi.applicationInfo ?: error("No application info for $pkg")
        val paths = apkPathsOf(ai)
        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).installingPackageName
            else @Suppress("DEPRECATION") pm.getInstallerPackageName(pkg)
        }.getOrNull()
        return AppDetails(
            packageName = pkg,
            label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pkg),
            versionName = pi.versionName,
            versionCode = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong(),
            minSdk = if (Build.VERSION.SDK_INT >= 24) ai.minSdkVersion else null,
            targetSdk = ai.targetSdkVersion,
            uid = ai.uid,
            isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
            isUpdatedSystem = (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0,
            enabled = ai.enabled,
            debuggable = (ai.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
            sizeBytes = paths.sumOf { runCatching { File(it).length() }.getOrDefault(0L) },
            firstInstallMs = pi.firstInstallTime,
            lastUpdateMs = pi.lastUpdateTime,
            installer = installer,
            apkPaths = paths,
            dataDir = ai.dataDir,
            nativeLibDir = ai.nativeLibraryDir,
            hasLauncher = pm.getLaunchIntentForPackage(pkg) != null,
        )
    }

    // ---- single-app actions that work without privilege (system intents) ----

    /** Opens the app's launcher activity. Reuses the Backup tab's helper. */
    fun launch(pkg: String) = ai.victorious.filemanager.apps.AppBackupService(context, privilege).openApp(pkg)

    /** Opens Android's own App info page (force stop, disable, clear storage live there too). */
    fun openSystemAppInfo(pkg: String) = ai.victorious.filemanager.apps.AppBackupService(context, privilege).appInfoSettings(pkg)

    /** Opens Android's uninstall prompt. Used when neither Root nor Shizuku is ready. */
    fun systemUninstall(pkg: String) = ai.victorious.filemanager.apk.ApkInstaller.uninstall(context, pkg)

    /** Silent uninstall through Root/Shizuku. System apps are removed for this user only. */
    fun planUninstallOne(pkg: String, isSystem: Boolean, keepData: Boolean) =
        AppActions.uninstall(pkg, isSystem, keepData).also { requireElevated("uninstall silently") }

    /** Writes the app's APK (or an .apks zip of base + splits) to [out]. Returns the bytes written. */
    private fun writeApkTo(paths: List<String>, out: java.io.OutputStream): Long {
        require(paths.isNotEmpty()) { "APK path is not readable" }
        if (paths.size == 1) return File(paths[0]).inputStream().use { it.copyTo(out) }
        var total = 0L
        val names = ApkExport.bundleEntryNames(paths)
        java.util.zip.ZipOutputStream(out).use { zip ->
            paths.forEachIndexed { i, p ->
                zip.putNextEntry(java.util.zip.ZipEntry(names[i]))
                total += File(p).inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return total
    }

    /** Extracts the APK into a folder the user picked (SAF tree). Returns the new file name. */
    fun extractApk(pkg: String, tree: android.net.Uri): String {
        val d = details(pkg)
        val name = ApkExport.fileName(d.label, pkg, d.versionName, d.apkPaths.size)
        val dir = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, tree) ?: error("Cannot open that folder")
        val mime = if (d.apkPaths.size > 1) "application/octet-stream" else "application/vnd.android.package-archive"
        dir.findFile(name)?.delete()
        val doc = dir.createFile(mime, name) ?: error("Cannot create $name in that folder")
        context.contentResolver.openOutputStream(doc.uri)?.use { writeApkTo(d.apkPaths, it) } ?: error("Cannot write $name")
        return doc.name ?: name
    }

    /** Copies the APK into the app cache and opens the share sheet. Call the copy off the main thread. */
    fun prepareShareApk(pkg: String): File {
        val d = details(pkg)
        val dir = File(context.cacheDir, "apk-share").apply { deleteRecursively(); mkdirs() }
        val f = File(dir, ApkExport.fileName(d.label, pkg, d.versionName, d.apkPaths.size))
        f.outputStream().use { writeApkTo(d.apkPaths, it) }
        return f
    }

    fun shareFile(f: File) = ai.victorious.filemanager.apk.ApkInstaller.share(context, listOf(f))

    fun components(pkg: String): List<AppComponent> {
        val flags = PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.MATCH_DISABLED_COMPONENTS
        val pi = pm.getPackageInfo(pkg, flags)
        fun map(type: ComponentType, infos: Array<out android.content.pm.ComponentInfo>?) =
            infos.orEmpty().map {
                AppComponent(pkg, it.name, type, !it.enabled)
            }
        return map(ComponentType.ACTIVITY, pi.activities) +
            map(ComponentType.SERVICE, pi.services) +
            map(ComponentType.RECEIVER, pi.receivers) +
            map(ComponentType.PROVIDER, pi.providers)
    }

    /** Class names from the package's own components + declared libraries — enough for tracker prefixes. */
    fun classHints(pkg: String): List<String> = components(pkg).map { it.className }

    /** Real code scan: every class in the APK's dex files (base + splits), plus manifest components. */
    fun dexClasses(pkg: String): List<String> {
        val ai = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return emptyList()
        val files = (listOfNotNull(ai.sourceDir) + (ai.splitSourceDirs?.toList() ?: emptyList())).map(::File)
        return DexClassLister.classes(files)
    }

    fun scanTrackers(pkg: String): List<TrackerHit> =
        TrackerScanner.scan((dexClasses(pkg) + classHints(pkg)).distinct(), trackerSignatures())

    fun scanLibraries(pkg: String): List<LibraryHit> = LibrarySignatures.scan(dexClasses(pkg))

    // ---- Exodus Privacy tracker list (ODbL/DbCL, downloaded on demand, never bundled) ----
    private val exodusFile = File(context.filesDir, "exodus_trackers.json")
    @Volatile private var exodusCache: List<TrackerSignature>? = null

    fun exodusCount(): Int = exodusSignatures().size
    private fun exodusSignatures(): List<TrackerSignature> = exodusCache ?: runCatching {
        ExodusTrackers.parse(exodusFile.readText()).signatures
    }.getOrDefault(emptyList()).also { exodusCache = it }

    fun trackerSignatures(): List<TrackerSignature> = ExodusTrackers.merge(TrackerSignatures.ALL, exodusSignatures())

    /** Downloads the Exodus list. Returns how many usable signatures it holds. Call off the main thread. */
    fun updateExodus(): Int {
        val conn = java.net.URL(ExodusTrackers.URL).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 15_000; conn.readTimeout = 30_000
        try {
            if (conn.responseCode != 200) error("Exodus returned HTTP ${conn.responseCode}")
            val text = conn.inputStream.bufferedReader().readText()
            val parsed = ExodusTrackers.parse(text)
            if (parsed.signatures.isEmpty()) error("Exodus list had no usable signatures")
            val tmp = File(exodusFile.path + ".tmp"); tmp.writeText(text); tmp.renameTo(exodusFile)
            exodusCache = parsed.signatures
            return parsed.signatures.size
        } finally { conn.disconnect() }
    }

    fun permissions(pkg: String): List<Pair<String, Boolean>> {
        val requested = runCatching {
            pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS).requestedPermissions?.toList().orEmpty()
        }.getOrDefault(emptyList())
        val granted = if (needsPrivilege()) {
            val dump = run("dumpsys package ${ShellCommands.quote(pkg)}")
            PermissionOps.parseGranted(dump)
        } else emptyMap()
        return requested.map { it to (granted[it] ?: (pm.checkPermission(it, pkg) == PackageManager.PERMISSION_GRANTED)) }
    }

    fun appOps(pkg: String): Map<String, AppOpsManagerOps.Mode> {
        if (!needsPrivilege()) return emptyMap()
        return AppOpsManagerOps.parse(run(AppOpsManagerOps.get(pkg)))
    }

    // ---- plans (UI confirms, then [execute]) ----

    fun planBlock(comps: List<AppComponent>): BatchPlan {
        requireElevated("block components")
        return if (privilege.backend() == PrivilegeBackend.ROOT) {
            // IFW for A/S/R; pm disable for providers.
            val byPkg = comps.groupBy { it.packageName }
            val cmds = mutableListOf<String>()
            val items = mutableListOf<String>()
            for ((pkg, list) in byPkg) {
                val ifw = list.filter { it.type != ComponentType.PROVIDER }
                if (ifw.isNotEmpty()) {
                    // Marker command: execute() special-cases "IFW_WRITE:" to use PrivilegedOps.writeText.
                    cmds += "IFW_WRITE:${ComponentBlocker.ifwPath(pkg)}"
                    cmds += ComponentBlocker.ifwRules(pkg, ifw)
                    cmds += "chmod 644 ${ShellCommands.quote(ComponentBlocker.ifwPath(pkg))}"
                }
                for (p in list.filter { it.type == ComponentType.PROVIDER }) {
                    cmds += ComponentBlocker.pmDisable(p.packageName, p.className)
                }
                items += list.map { "${it.packageName}/${it.className}" }
            }
            BatchPlan("Block components (IFW + pm)", items, cmds)
        } else {
            BatchOps.blockComponents(comps)
        }
    }

    fun planUnblock(comps: List<AppComponent>): BatchPlan {
        requireElevated("unblock components")
        return if (privilege.backend() == PrivilegeBackend.ROOT) {
            val cmds = comps.map { ComponentBlocker.pmEnable(it.packageName, it.className) } +
                comps.map { it.packageName }.distinct().map(ComponentBlocker::removeIfwCommand)
            BatchPlan("Unblock components", comps.map { "${it.packageName}/${it.className}" }, cmds)
        } else BatchOps.unblockComponents(comps)
    }

    fun planDisable(pkgs: List<String>) = BatchOps.disable(pkgs).also { requireElevated("disable apps") }
    fun planEnable(pkgs: List<String>) = BatchOps.enable(pkgs).also { requireElevated("enable apps") }
    fun planForceStop(pkgs: List<String>) = BatchOps.forceStop(pkgs).also { requireElevated("force-stop") }
    fun planSuspend(pkgs: List<String>) = BatchPlan("Suspend apps", pkgs, pkgs.map(AppState::suspend)).also { requireElevated("suspend") }
    fun planUnsuspend(pkgs: List<String>) = BatchPlan("Unsuspend apps", pkgs, pkgs.map(AppState::unsuspend)).also { requireElevated("unsuspend") }
    fun planClearData(pkg: String) = BatchPlan("Clear data", listOf(pkg), listOf(AppState.clearData(pkg))).also { requireElevated("clear data") }
    fun planGrant(pkg: String, perm: String) = BatchPlan("Grant permission", listOf("$pkg ← $perm"), listOf(PermissionOps.grant(pkg, perm))).also { requireElevated("grant") }
    fun planRevoke(pkg: String, perm: String) = BatchPlan("Revoke permission", listOf("$pkg → $perm"), listOf(PermissionOps.revoke(pkg, perm))).also { requireElevated("revoke") }
    fun planAppOp(pkg: String, op: String, mode: AppOpsManagerOps.Mode) =
        BatchPlan("Set AppOp", listOf("$pkg $op=${mode.cli}"), listOf(AppOpsManagerOps.set(pkg, op, mode))).also { requireElevated("appops") }
    fun planBlockTrackers(pkg: String): BatchPlan {
        val comps = TrackerScanner.trackerComponents(components(pkg))
        if (comps.isEmpty()) return BatchPlan("No tracker components", emptyList(), emptyList())
        return planBlock(comps)
    }
    fun planUnfreeze(pkgs: List<String>) = BatchOpsPlus.unfreeze(pkgs).also { requireElevated("unfreeze") }
    fun planClearDataMany(pkgs: List<String>) = BatchOpsPlus.clearData(pkgs).also { requireElevated("clear data") }
    fun planClearCache(pkgs: List<String>): BatchPlan {
        requireElevated("clear cache")
        return BatchOpsPlus.clearCache(pkgs, privilege.backend(), Build.VERSION.SDK_INT)
    }
    fun planUninstall(pkgs: List<String>, keepData: Boolean) = BatchOpsPlus.uninstall(pkgs, keepData).also { requireElevated("uninstall silently") }
    fun planReinstallExisting(pkgs: List<String>) = BatchOpsPlus.reinstallExisting(pkgs).also { requireElevated("restore apps") }
    fun planResetAppOps(pkgs: List<String>) = BatchOpsPlus.resetAppOps(pkgs).also { requireElevated("reset app ops") }
    fun planAddAppOp(pkg: String, op: String, mode: AppOpsManagerOps.Mode): BatchPlan {
        require(AppOpCatalog.valid(op)) { "Not a valid app op name: $op" }
        return planAppOp(pkg, op, mode)
    }
    fun planInstall(apkPath: String, o: InstallOptions): BatchPlan {
        requireElevated("install with options")
        val cmds = InstallCommands.plan(apkPath, o, Build.VERSION.SDK_INT, System.currentTimeMillis())
        return BatchPlan("Install ${File(apkPath).name}", listOf(cmds[1]), cmds)
    }

    /**
     * Installer options for every kind of input: a single .apk, a .apks / .xapk bundle, or a folder of split APKs.
     * Bundles are unpacked into the app's external cache (readable by the shell user under Root and Shizuku),
     * then installed in one privileged pm session. Call off the main thread (bundles can be large).
     */
    fun planInstallAny(path: String, o: InstallOptions): BatchPlan {
        requireElevated("install with options")
        val f = File(path)
        require(f.exists()) { "Not found: $path" }
        val name = f.name.lowercase()
        if (f.isFile && name.endsWith(".apk")) return planInstall(path, o)
        val apks: List<File> = when {
            f.isDirectory -> f.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".apk", true) }
                .sortedWith(compareBy({ !it.name.equals("base.apk", true) }, { it.name }))
            name.endsWith(".apks") || name.endsWith(".xapk") || name.endsWith(".zip") -> unpackBundle(f)
            name.endsWith(".apkm") -> error(".apkm bundles are encrypted by their publisher and cannot be installed here")
            else -> error("Pick an .apk, .apks / .xapk bundle, or a folder of split APKs")
        }
        require(apks.isNotEmpty()) { "No APKs found in ${f.name}" }
        val stamp = System.currentTimeMillis()
        val cmds = SplitInstallCommands.plan(apks.map { SplitApk(it.absolutePath, it.length()) }, o, Build.VERSION.SDK_INT, stamp)
        return BatchPlan("Install ${f.name} (${apks.size} APKs)", apks.map { it.name }, cmds)
    }

    private fun unpackBundle(bundle: File): List<File> {
        val base = context.externalCacheDir ?: context.cacheDir
        File(base, "split-install").deleteRecursively()
        val dest = File(base, "split-install/${System.currentTimeMillis()}").apply { mkdirs() }
        java.util.zip.ZipFile(bundle).use { zip ->
            val entries = SplitInstallCommands.bundleApkEntries(zip.entries().asSequence().map { it.name }.toList())
            return entries.mapIndexed { i, e ->
                val out = File(dest, SplitInstallCommands.safeName(e, i))
                zip.getInputStream(zip.getEntry(e)).use { input -> out.outputStream().use { input.copyTo(it) } }
                out
            }
        }
    }

    // ---- debloater (user-imported list only; nothing bundled) ----

    /** Packages that must never be debloated on this phone: this app, the home screen and the keyboard in use. */
    fun debloatKeep(): Set<String> {
        val keep = mutableSetOf(context.packageName)
        runCatching {
            val home = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME)
            pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName?.let { keep += it }
        }
        runCatching {
            android.provider.Settings.Secure.getString(context.contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.substringBefore('/')?.takeIf { it.isNotBlank() }?.let { keep += it }
        }
        return keep
    }

    fun planDebloat(list: List<String>, action: Debloater.Action): Debloater.Plan {
        requireElevated("debloat")
        val installed = pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DISABLED_COMPONENTS)
            .map { it.packageName }.toSet()
        return Debloater.plan(list, installed, action, debloatKeep())
    }

    // ---- live logcat ----

    /**
     * Starts `logcat -T` streaming into [ring]. With Root or Shizuku it shows every app; without, Android only
     * lets an app read its own log. Returns a handle whose [LiveLog.stop] ends the stream.
     */
    fun startLiveLogcat(ring: LogRing, pid: Int? = null): LiveLog {
        val cmd = LiveLogcat.command(backlog = 300, pid = pid)
        val proc = if (needsPrivilege()) privilege.executor().openShell(cmd) else
            runCatching { ProcessBuilder(*cmd).redirectErrorStream(true).start() }.getOrNull()
        proc ?: error("Could not start logcat")
        val reader = Thread({
            runCatching {
                proc.inputStream.bufferedReader().useLines { lines -> lines.forEach { if (it.isNotBlank()) ring.add(LogcatParser.parse(it)) } }
            }
        }, "live-logcat").apply { isDaemon = true; start() }
        return LiveLog(proc, reader)
    }

    class LiveLog(private val proc: Process, private val reader: Thread) {
        val running: Boolean get() = reader.isAlive
        fun stop() { runCatching { proc.destroy() }; reader.interrupt() }
    }

    fun pidOf(pkg: String): Int? = LiveLogcat.parsePidof(run("pidof ${ShellCommands.quote(pkg)}").lineSequence().firstOrNull().orEmpty())

    /** Batch APK backup via the existing AppBackupService (APK only — no data). */
    fun backupApks(pkgs: List<String>, destDir: File): Pair<Int, List<String>> {
        val svc = ai.victorious.filemanager.apps.AppBackupService(context, privilege)
        val all = svc.listInstalled().associateBy { it.packageName }
        val errors = ArrayList<String>(); var ok = 0
        destDir.mkdirs()
        for (p in pkgs) {
            val a = all[p] ?: run { errors += "$p: APK not readable"; null } ?: continue
            runCatching { svc.backup(a, destDir, asApksBundle = a.apkPaths.size > 1, includeData = false) }
                .onSuccess { ok++ }.onFailure { errors += "$p: ${it.message}" }
        }
        return ok to errors
    }

    fun privilegeBanner(shizuku: ShizukuState): PrivilegeStatus.Banner = PrivilegeStatus.banner(privilege.availability(), shizuku)
    fun blockReason(need: PrivilegeStatus.Need): String? = PrivilegeStatus.blockReason(need, privilege.backend())

    /** Mobile + Wi-Fi bytes per uid over [startMs, endMs]. Needs usage access. Per-uid mobile stats may be empty without READ_PHONE_STATE on some OEMs. */
    fun dataUsage(startMs: Long, endMs: Long): List<NetUsage> {
        if (!hasUsageAccess()) return emptyList()
        val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as android.app.usage.NetworkStatsManager
        val rows = ArrayList<NetUsage>()
        fun collect(type: Int, mobile: Boolean) = runCatching {
            nsm.querySummary(type, null, startMs, endMs).use { st ->
                val b = android.app.usage.NetworkStats.Bucket()
                while (st.hasNextBucket()) {
                    st.getNextBucket(b)
                    rows += if (mobile) NetUsage(b.uid, mobileRx = b.rxBytes, mobileTx = b.txBytes)
                    else NetUsage(b.uid, wifiRx = b.rxBytes, wifiTx = b.txBytes)
                }
            }
        }
        @Suppress("DEPRECATION") collect(android.net.ConnectivityManager.TYPE_MOBILE, true)
        @Suppress("DEPRECATION") collect(android.net.ConnectivityManager.TYPE_WIFI, false)
        return NetUsageAggregator.merge(rows)
    }

    fun labelForUid(uid: Int): String = pm.getPackagesForUid(uid)?.firstOrNull()?.let { p ->
        runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)
    } ?: when (uid) { -4 -> "Removed apps"; -5 -> "Tethering"; 1000 -> "Android system"; else -> "uid $uid" }

    fun planProfile(profile: AppProfile) = ProfileRunner.plan(profile).let { BatchPlan(profile.name, it.summary, it.commands) }
        .also { requireElevated("apply profile") }

    /** Runs a confirmed plan. Returns combined stdout/stderr of the last failing command, or null. */
    fun execute(plan: BatchPlan): String? {
        if (plan.commands.isEmpty()) return null
        var lastErr: String? = null
        var i = 0
        while (i < plan.commands.size) {
            val cmd = plan.commands[i]
            if (cmd.startsWith("IFW_WRITE:") && i + 1 < plan.commands.size) {
                val path = cmd.removePrefix("IFW_WRITE:")
                val xml = plan.commands[i + 1]
                runCatching {
                    privilege.execElevated("mkdir -p /data/system/ifw")
                    privilege.ops().writeText(path, xml)
                }.onFailure { lastErr = it.message }
                i += 2
                continue
            }
            val r = privilege.execElevated(cmd)
            if (r.code != 0) lastErr = r.stderr.ifBlank { r.stdout }.ifBlank { "exit ${r.code}" }
            i++
        }
        return lastErr
    }

    // ---- logcat / running / usage ----

    fun dumpLogcat(maxLines: Int = 2000): List<LogLine> {
        val cmd = "logcat -d -v threadtime -t $maxLines"
        val text = if (needsPrivilege()) run(cmd) else {
            // Unprivileged: still works for the caller's own logs on many devices.
            runCatching {
                val p = Runtime.getRuntime().exec(arrayOf("sh", "-c", cmd))
                p.inputStream.bufferedReader().readText().also { p.waitFor() }
            }.getOrDefault("")
        }
        return LogcatParser.parseAll(text)
    }

    fun filterLog(lines: List<LogLine>, filter: LogFilter) = LogcatFilter.apply(lines, filter)
    fun exportLog(lines: List<LogLine>) = LogcatFilter.export(lines)

    fun runningProcesses(): List<RunningProcess> {
        val text = if (needsPrivilege()) run("ps -A -o USER,PID,NAME") else
            runCatching {
                val p = Runtime.getRuntime().exec(arrayOf("sh", "-c", "ps -A -o USER,PID,NAME"))
                p.inputStream.bufferedReader().readText().also { p.waitFor() }
            }.getOrDefault("")
        return RunningApps.parsePs(text)
    }

    fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun usage(startMs: Long, endMs: Long): List<ai.victorious.filemanager.core.appmgr.AppUsage> {
        if (!hasUsageAccess()) return emptyList()
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startMs, endMs).orEmpty()
        return ai.victorious.filemanager.core.appmgr.UsageAggregator.merge(
            stats.map {
                ai.victorious.filemanager.core.appmgr.AppUsage(
                    it.packageName, it.totalTimeInForeground, it.lastTimeUsed,
                )
            },
        )
    }

    // ---- profiles ----
    fun loadProfiles(): List<AppProfile> = ProfileCodec.decode(runCatching { profilesFile.readText() }.getOrDefault(""))
    fun saveProfiles(list: List<AppProfile>) { profilesFile.writeText(ProfileCodec.encode(list)) }

    fun needsPrivilege(): Boolean = privilege.backend() != PrivilegeBackend.NORMAL
    private fun requireElevated(what: String) {
        if (!needsPrivilege()) error("Root or Shizuku is required to $what")
    }
    private fun run(cmd: String): String {
        val r = privilege.execElevated(cmd)
        return (r.stdout + "\n" + r.stderr).trim()
    }
}
