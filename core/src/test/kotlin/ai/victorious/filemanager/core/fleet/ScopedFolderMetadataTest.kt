package ai.victorious.filemanager.core.fleet

import ai.victorious.filemanager.core.fleet.ScopedFolderMetadata.Row
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Scope
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Use
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class ScopedFolderMetadataTest {
    private val pkg = "ai.droidcommand.app"
    private val hash = "11".repeat(32)
    private val actor = CallerPolicy(certPins = mapOf(pkg to setOf(hash))).evaluate(
        CallerIdentity(42, listOf(pkg), mapOf(pkg to listOf(hash))),
    )
    private val scope = Scope("bot", "conversation")
    private val tree = "internal tree"
    private val grants = ScopedMediaFolderGrants<String>({ 1 }) { true }
    private val grant = issue()
    private var supported = true
    private var reads = 0
    private var nestedPresent = true
    private var failProvider = false
    private var afterRead: () -> Unit = {}
    private var rows: Map<String, List<Row>> = mapOf(
        "root" to listOf(Row("nested", "Photos", true), Row("outside", "Outside", false),
            Row("nestedFile", "from root", false), Row("root", "self", true)),
        "nested" to listOf(Row("nestedFile", "from child", false), Row("rootOnly", "moved", false)),
    )
    private val reader = ScopedFolderMetadata(grants, object : ScopedFolderMetadata.Provider<String> {
        override fun rootId(tree: String) = "root"
        override fun supportsContainment(tree: String) = supported
        override fun isDescendant(tree: String, parentId: String, childId: String) = when (parentId) {
            "root" -> childId in setOf("nested", "nestedFile", "rootOnly") && (childId != "nested" || nestedPresent)
            "nested" -> childId == "nestedFile"
            else -> false
        }

        override fun children(tree: String, parentId: String, limit: Int, cancellation: FolderReadCancellation): List<Row> {
            reads++
            if (failProvider) error("private provider detail")
            val page = rows[parentId].orEmpty().take(limit)
            afterRead()
            return page
        }
    })

    private fun issue() = requireNotNull(grants.registerPickedTree(actor, scope, setOf(Use.BROWSE_METADATA), tree, 20))

    @Test fun unsupportedOrWrongScopeDoesNotQueryRows() {
        assertNull(reader.list(grant, actor, scope.copy(botId = "other")))
        assertNull(reader.list(grant, actor, scope, UUID(0, 0)))
        supported = false
        assertNull(reader.list(grant, actor, scope))
        assertEquals(0, reads)
    }

    @Test fun navigationUsesOpaqueGrantBoundHandlesAndVerifiesParent() {
        val root = requireNotNull(reader.list(grant, actor, scope))
        assertEquals(listOf("Photos", "from root"), root.entries.map { it.displayName })
        assertNull(root.entries[1].folderHandle)
        val folder = requireNotNull(root.entries.first().folderHandle)
        assertNull(reader.list(issue(), actor, scope, folder))
        val nested = requireNotNull(reader.list(grant, actor, scope, folder))
        assertEquals(listOf("from child"), nested.entries.map { it.displayName })
        nestedPresent = false
        val before = reads
        assertNull(reader.list(grant, actor, scope, folder))
        assertEquals(before, reads)
    }

    @Test fun revocationDuringProviderIoDiscardsSnapshot() {
        afterRead = { grants.revoke(grant) }
        assertNull(reader.list(grant, actor, scope))
        assertEquals(1, reads)
    }

    @Test fun cancelledWorkNeverQueriesOrReturnsMetadataEvenIfProviderIgnoresCancellation() {
        val alreadyCancelled = FolderReadCancellation().also { it.cancel() }
        assertNull(reader.list(grant, actor, scope, cancellation = alreadyCancelled))
        assertEquals(0, reads)

        val duringRead = FolderReadCancellation()
        afterRead = { duringRead.cancel() }
        assertNull(reader.list(grant, actor, scope, cancellation = duringRead))
        assertEquals(1, reads)
    }

    @Test fun cancellationNotifiesCurrentAndLateHooksButNotDetachedHooks() {
        val cancellation = FolderReadCancellation()
        val calls = mutableListOf<String>()
        cancellation.onCancel { calls += "current" }
        cancellation.onCancel { calls += "detached" }.close()
        cancellation.cancel()
        cancellation.cancel()
        cancellation.onCancel { calls += "late" }.close()
        assertEquals(listOf("current", "late"), calls)
    }

    @Test fun malformedRowsAreBoundedAndProviderDetailsNeverLeak() {
        rows = mapOf("root" to listOf(Row("rootOnly", "bad/filename", false), Row("nested", "Photos", true)) +
            List(50) { Row("outside", "Outside", false) })
        val page = requireNotNull(reader.list(grant, actor, scope))
        assertTrue(page.limited)
        assertEquals("Photos", page.entries.single().displayName)
        assertNotNull(page.entries.single().folderHandle)
        failProvider = true
        assertNull(reader.list(grant, actor, scope))
    }
}
