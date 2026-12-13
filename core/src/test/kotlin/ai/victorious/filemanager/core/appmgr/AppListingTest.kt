package ai.victorious.filemanager.core.appmgr

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class AppListingTest {
    private fun assertBad(block: () -> Unit) {
        try { block(); fail("expected IllegalArgumentException") } catch (_: IllegalArgumentException) {}
    }

    private val rows = listOf(
        AppListRow("com.b.user", "Beta", false, 300, 10, 50),
        AppListRow("com.a.user", "alpha", false, 100, 30, 40),
        AppListRow("android.sys.cam", "Camera", true, 200, 20, 60),
    )

    @Test fun filters() {
        assertEquals(listOf("com.a.user", "com.b.user"), AppListing.apply(rows, filter = AppFilter.USER).map { it.packageName })
        assertEquals(listOf("android.sys.cam"), AppListing.apply(rows, filter = AppFilter.SYSTEM).map { it.packageName })
        assertEquals(3, AppListing.apply(rows, filter = AppFilter.ALL).size)
    }

    @Test fun searchMatchesLabelOrPackage() {
        assertEquals(listOf("android.sys.cam"), AppListing.apply(rows, "CAM", AppFilter.ALL).map { it.packageName })
        assertEquals(listOf("com.b.user"), AppListing.apply(rows, " b.us ", AppFilter.ALL).map { it.packageName })
    }

    @Test fun sorts() {
        fun pk(s: AppSort, asc: Boolean = true) = AppListing.apply(rows, filter = AppFilter.ALL, sort = s, ascending = asc).map { it.label }
        assertEquals(listOf("alpha", "Beta", "Camera"), pk(AppSort.NAME))
        assertEquals(listOf("alpha", "Camera", "Beta"), pk(AppSort.SIZE))
        assertEquals(listOf("Beta", "Camera", "alpha"), pk(AppSort.SIZE, asc = false))
        assertEquals(listOf("Beta", "Camera", "alpha"), pk(AppSort.INSTALLED))
        assertEquals(listOf("alpha", "Beta", "Camera"), pk(AppSort.UPDATED))
    }

    @Test fun uninstallCommands() {
        assertEquals(listOf("pm uninstall 'com.a.b'"), AppActions.uninstall("com.a.b", isSystem = false, keepData = false).commands)
        assertEquals(listOf("pm uninstall -k 'com.a.b'"), AppActions.uninstall("com.a.b", isSystem = false, keepData = true).commands)
        val sys = AppActions.uninstall("com.android.x", isSystem = true, keepData = true)
        assertEquals(listOf("pm uninstall -k --user 0 'com.android.x'"), sys.commands)
        assertEquals("Uninstall for this user (keep data)", sys.title)
        assertEquals(listOf("pm uninstall --user 0 'com.android.x'"), AppActions.uninstall("com.android.x", true, false).commands)
        assertBad { AppActions.uninstall("com.a; rm -rf /", false, false) }
        assertBad { AppActions.uninstall("nodots", false, false) }
    }

    @Test fun exportNames() {
        assertEquals("My_App_1.2.3.apk", ApkExport.fileName("My App!", "com.x", "1.2.3", 1))
        assertEquals("com.x.apks", ApkExport.fileName("", "com.x", null, 3))
        assertEquals(
            listOf("base.apk", "split_config.arm64_v8a.apk", "split_config.en.apk"),
            ApkExport.bundleEntryNames(listOf("/data/app/x/base.apk", "/data/app/x/split_config.arm64_v8a.apk", "/data/app/x/split_config.en.apk")),
        )
        assertEquals(listOf("base.apk", "base_1.apk"), ApkExport.bundleEntryNames(listOf("/a/base.apk", "/b/base.apk")))
    }

    @Test fun sdkNames() {
        assertEquals("API 34 (Android 14)", AppInfoFormat.sdk(34))
        assertEquals("API 99", AppInfoFormat.sdk(99))
        assertEquals("?", AppInfoFormat.sdk(null))
    }
}
