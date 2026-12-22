package ai.victorious.filemanager.ui

import ai.victorious.filemanager.ui.theme.FileCategory
import ai.victorious.filemanager.ui.theme.fileCategory
import com.victorious.extensions.PackageSource
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ExtensionPreviewTest {
    private fun source(name: String) = PackageSource(name) {
        requireNotNull(javaClass.getResourceAsStream("/extensions/$name"))
    }

    @Test fun viewerRoutes() {
        for ((suffix, category) in mapOf("VEXT" to FileCategory.VEXT, "vtheme" to FileCategory.VTHEME, "vflow" to FileCategory.VFLOW)) {
            val file = File("example.$suffix")
            assertEquals(ViewerMode.VICTOR_EXTENSION, defaultMode(file))
            assertEquals(category, fileCategory(file.name, false))
            assertEquals(FileCategory.FOLDER, fileCategory(file.name, true))
        }
        assertFalse(extensionPackage("file.vext.zip"))
    }

    @Test fun previewAllHosts() {
        for ((name, host) in mapOf("archive.vext" to "VictorFiles", "night.vtheme" to "VictorRoot", "plugins.vflow" to "VictorSuite")) {
            val item = inspectPackages(source(name), emptyList()).single()
            assertEquals(host, item.host)
            assertEquals(64, item.sha256.length)
        }
    }

    @Test fun exactDependencyRequired() {
        val flow = source("review.vflow")
        val dep = source("health.vext")
        assertEquals(listOf("demo.health", "demo.review"), inspectPackages(flow, listOf(dep)).map { it.id })
        for (extras in listOf(emptyList(), listOf(source("archive.vext")), listOf(dep, dep))) {
            assertTrue(runCatching { inspectPackages(flow, extras) }.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test fun rejectsOversize() {
        val source = PackageSource("big.vext") { ByteArray(65537).inputStream() }
        assertTrue(runCatching { inspectPackages(source, emptyList()) }.exceptionOrNull() is IllegalArgumentException)
    }
}
