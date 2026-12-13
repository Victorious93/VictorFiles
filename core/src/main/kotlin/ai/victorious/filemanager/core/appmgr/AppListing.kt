package ai.victorious.filemanager.core.appmgr

import ai.victorious.filemanager.core.shell.ShellCommands

/**
 * Pure helpers for the App Manager list, detail page and single-app actions.
 * Written from scratch by Victorious for VictorFiles (no AppManager code used).
 */

/** Which apps the list shows. */
enum class AppFilter(val label: String) { USER("User"), SYSTEM("System"), ALL("All") }

/** How the list is sorted. */
enum class AppSort(val label: String) { NAME("Name"), SIZE("Size"), INSTALLED("Installed"), UPDATED("Updated") }

/** The few fields the list needs to filter and sort. */
data class AppListRow(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val sizeBytes: Long,
    val installedMs: Long,
    val updatedMs: Long,
)

object AppListing {
    /**
     * Filter by user/system, search label or package (case-insensitive), then sort.
     * Ties always fall back to label, then package, so the order is stable.
     */
    fun apply(
        rows: List<AppListRow>,
        query: String = "",
        filter: AppFilter = AppFilter.USER,
        sort: AppSort = AppSort.NAME,
        ascending: Boolean = true,
    ): List<AppListRow> {
        val q = query.trim()
        val filtered = rows.filter { r ->
            when (filter) {
                AppFilter.USER -> !r.isSystem
                AppFilter.SYSTEM -> r.isSystem
                AppFilter.ALL -> true
            } && (q.isEmpty() || r.label.contains(q, ignoreCase = true) || r.packageName.contains(q, ignoreCase = true))
        }
        val byName = compareBy<AppListRow>({ it.label.lowercase() }, { it.packageName })
        val primary: Comparator<AppListRow> = when (sort) {
            AppSort.NAME -> byName
            AppSort.SIZE -> compareBy<AppListRow> { it.sizeBytes }.then(byName)
            AppSort.INSTALLED -> compareBy<AppListRow> { it.installedMs }.then(byName)
            AppSort.UPDATED -> compareBy<AppListRow> { it.updatedMs }.then(byName)
        }
        val sorted = filtered.sortedWith(primary)
        return if (ascending) sorted else sorted.asReversed()
    }
}

/** Single-app commands that are not already in [AppState] / [BatchOpsPlus]. */
object AppActions {
    private val PKG = Regex("""^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$""")

    fun requireValidPackage(pkg: String): String {
        require(PKG.matches(pkg)) { "Bad package name: $pkg" }
        return pkg
    }

    /**
     * Uninstall one app.
     * - User app: `pm uninstall [-k] <pkg>` removes it fully (-k keeps its data and cache).
     * - System app: it cannot be fully removed, so `pm uninstall [-k] --user <u> <pkg>` removes it for
     *   this user only. Restore later with `cmd package install-existing`.
     */
    fun uninstall(pkg: String, isSystem: Boolean, keepData: Boolean, user: Int = 0): BatchPlan {
        requireValidPackage(pkg)
        val k = if (keepData) "-k " else ""
        val cmd = if (isSystem) "pm uninstall $k--user $user ${ShellCommands.quote(pkg)}"
        else "pm uninstall $k${ShellCommands.quote(pkg)}"
        val title = when {
            isSystem && keepData -> "Uninstall for this user (keep data)"
            isSystem -> "Uninstall for this user"
            keepData -> "Uninstall (keep data)"
            else -> "Uninstall"
        }
        return BatchPlan(title, listOf(pkg), listOf(cmd))
    }
}

/** File names for extracted / shared APKs. */
object ApkExport {
    private fun safe(s: String): String =
        s.replace(Regex("""[^A-Za-z0-9._-]+"""), "_").trim('_', '.').take(80).ifEmpty { "app" }

    /** `<label>_<version>.apk` for one APK, `.apks` (zip of base + splits) when the app has splits. */
    fun fileName(label: String, packageName: String, versionName: String?, apkCount: Int): String {
        val name = safe(label.ifBlank { packageName })
        val ver = versionName?.takeIf { it.isNotBlank() }?.let { "_" + safe(it) } ?: ""
        return name + ver + if (apkCount > 1) ".apks" else ".apk"
    }

    /** Entry names inside an `.apks` zip: base first as `base.apk`, splits keep their own names. */
    fun bundleEntryNames(apkPaths: List<String>): List<String> {
        val used = HashSet<String>()
        return apkPaths.mapIndexed { i, p ->
            var n = if (i == 0) "base.apk" else p.substringAfterLast('/').ifBlank { "split_$i.apk" }
            if (!n.endsWith(".apk", true)) n += ".apk"
            while (!used.add(n)) n = n.removeSuffix(".apk") + "_$i.apk"
            n
        }
    }
}

/** Display helpers for the detail page. */
object AppInfoFormat {
    private val NAMES = mapOf(
        21 to "5.0", 22 to "5.1", 23 to "6", 24 to "7.0", 25 to "7.1", 26 to "8.0", 27 to "8.1",
        28 to "9", 29 to "10", 30 to "11", 31 to "12", 32 to "12L", 33 to "13", 34 to "14",
        35 to "15", 36 to "16", 37 to "17",
    )

    /** `34` → `"API 34 (Android 14)"`; unknown or missing → `"API 99"` / `"?"`. */
    fun sdk(api: Int?): String = when {
        api == null || api <= 0 -> "?"
        NAMES[api] != null -> "API $api (Android ${NAMES[api]})"
        else -> "API $api"
    }
}
