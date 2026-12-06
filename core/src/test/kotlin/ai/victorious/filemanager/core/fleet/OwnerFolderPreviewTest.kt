package ai.victorious.filemanager.core.fleet

import ai.victorious.filemanager.core.fleet.ScopedFolderMetadata.Row
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Scope
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Use
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class OwnerFolderPreviewTest {
    private val pkg = "ai.droidcommand.app"
    private val cert = "cc".repeat(32)
    private val actor = CallerPolicy(certPins = mapOf(pkg to setOf(cert))).evaluate(
        CallerIdentity(2, listOf(pkg), mapOf(pkg to listOf(cert))),
    )
    private val scope = Scope("synthetic-bot", "synthetic-conversation")
    private val grants = ScopedMediaFolderGrants<String>({ 1 }) { true }
    private val id = requireNotNull(grants.registerPickedTree(actor, scope, setOf(Use.BROWSE_METADATA), "test tree", 10))
    private var queries = 0
    private var onQuery: () -> Unit = {}
    private val provider = object : ScopedFolderMetadata.Provider<String> {
        override fun rootId(tree: String) = "root"
        override fun supportsContainment(tree: String) = true
        override fun isDescendant(tree: String, parentId: String, childId: String) =
            parentId == "root" && childId == "fixture-id"

        override fun children(tree: String, parentId: String, limit: Int, cancellation: FolderReadCancellation): List<Row> {
            queries++
            onQuery()
            return listOf(Row("fixture-id", "Fixture.txt", false))
        }
    }
    private val preview = OwnerFolderPreview(ScopedFolderMetadata(grants, provider)) { grant ->
        if (grants.resolve(grant, actor, scope, Use.BROWSE_METADATA) == null) null
        else OwnerFolderPreview.Authorization(actor, scope)
    }

    @Test fun syntheticOwnerPreviewReturnsNamesOnlyForAValidGrant() {
        assertNull(preview.read(preview.start(UUID(0, 0))))
        assertEquals(0, queries)
        val active = preview.start(id)
        assertEquals("Fixture.txt", preview.read(active)?.entries?.single()?.displayName)
        assertTrue(preview.mayShow(active))
    }

    @Test fun revokingGrantWhileSyntheticProviderRespondsDiscardsResults() {
        val active = preview.start(id)
        onQuery = { grants.revoke(id); preview.revoke(id) }
        assertNull(preview.read(active))
        assertFalse(preview.isCurrent(active))
        assertFalse(preview.mayShow(active))
    }

    @Test fun closingOrNavigatingBeforeSyntheticProviderRespondsDiscardsResults() {
        val old = preview.start(id)
        onQuery = { preview.start(id) }
        assertNull(preview.read(old))
        assertFalse(preview.isCurrent(old))

        val active = preview.start(id)
        onQuery = { preview.stop(active) }
        assertNull(preview.read(active))
        assertFalse(preview.isCurrent(active))
    }
}
