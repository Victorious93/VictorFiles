package ai.victorious.filemanager.core.fleet

import ai.victorious.filemanager.core.fleet.ScopedFolderMetadata.Row
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Scope
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Use
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.UUID

class ScopedFolderMetadataTest {
    private val pkg = "ai.droidcommand.app"
    private val hash = "11".repeat(32)
    private val actor = CallerPolicy(certPins = mapOf(pkg to setOf(hash))).evaluate(
        CallerIdentity(42, listOf(pkg), mapOf(pkg to listOf(hash))),
    )
    private val scope = Scope("bot", "conversation")
    private val tree = "internal tree"
    private var now = 1L
    private var readable = true
    private val grants = ScopedMediaFolderGrants<String>({ now }) { readable }
    private val grant = issue()
    private var supported = true
    private var reads = 0
    private var nestedPresent = true
    private var filePresent = true
    private var fileReads = 0
    private var afterFileRead: () -> Unit = {}
    private var fileBytes = byteArrayOf(1, 2, 3)
    private var fileName = "from child"
    private var fileMime = "image/png"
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
            "nested" -> childId == "nestedFile" && filePresent
            else -> false
        }

        override fun children(tree: String, parentId: String, limit: Int, cancellation: FolderReadCancellation): List<Row> {
            reads++
            if (failProvider) error("private provider detail")
            val page = rows[parentId].orEmpty().take(limit)
            afterRead()
            return page
        }

        override fun readFile(
            tree: String, providerId: String, expectedName: String, limit: Int, cancellation: FolderReadCancellation,
        ): ScopedFolderMetadata.PreparedFile? {
            fileReads++
            assertEquals("nestedFile", providerId)
            assertEquals("from child", expectedName)
            assertEquals(128 * 1024, limit)
            afterFileRead()
            return ScopedFolderMetadata.PreparedFile(fileName, fileMime, fileBytes)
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

    private fun attachmentGrant() = requireNotNull(
        grants.registerPickedTree(actor, scope, setOf(Use.BROWSE_METADATA, Use.PREPARE_REVIEWED_ATTACHMENT), tree, 20),
    )

    private fun selectedFile(id: UUID): UUID {
        val root = requireNotNull(reader.list(id, actor, scope))
        val folder = requireNotNull(root.entries.first().folderHandle)
        val nested = requireNotNull(reader.list(id, actor, scope, folder))
        return requireNotNull(nested.entries.single().attachmentHandle)
    }

    @Test fun metadataOnlyGrantNeverMintsAttachmentHandlesOrOpensBytes() {
        val root = requireNotNull(reader.list(grant, actor, scope))
        assertTrue(root.entries.all { it.attachmentHandle == null })
        assertEquals(0, fileReads)
        assertNull(reader.prepareAttachment(grant, actor, scope, UUID.randomUUID()))
        assertEquals(0, fileReads)
    }

    @Test fun exactAttachmentHandleRequiresTheSameGrantScopeAndPinnedCaller() {
        val allowed = attachmentGrant()
        val handle = selectedFile(allowed)
        val folder = requireNotNull(reader.list(allowed, actor, scope)!!.entries.first().folderHandle)
        val otherCaller = CallerPolicy(certPins = mapOf(pkg to setOf("22".repeat(32)))).evaluate(
            CallerIdentity(42, listOf(pkg), mapOf(pkg to listOf("22".repeat(32)))),
        )
        assertNull(reader.list(allowed, actor, scope, handle))
        assertNull(reader.prepareAttachment(allowed, actor, scope, folder))
        assertNull(reader.prepareAttachment(attachmentGrant(), actor, scope, handle))
        assertNull(reader.prepareAttachment(allowed, actor, scope.copy(conversationId = "other"), handle))
        assertNull(reader.prepareAttachment(allowed, otherCaller, scope, handle))
        assertEquals(0, fileReads)
        val prepared = requireNotNull(reader.prepareAttachment(allowed, actor, scope, handle))
        assertEquals("from child", prepared.displayName)
        assertEquals("image/png", prepared.mimeType)
        assertArrayEquals(fileBytes, prepared.bytes)
        assertEquals(1, fileReads)
    }

    @Test fun movementOutOfSelectedParentBeforeOrDuringReadRefusesData() {
        val allowed = attachmentGrant()
        val handle = selectedFile(allowed)
        filePresent = false
        assertNull(reader.prepareAttachment(allowed, actor, scope, handle))
        assertEquals(0, fileReads)
        filePresent = true
        afterFileRead = { filePresent = false }
        assertNull(reader.prepareAttachment(allowed, actor, scope, handle))
        assertEquals(1, fileReads)
    }

    @Test fun revocationCancellationAndForgottenHandlesDiscardLateBytes() {
        val revoked = attachmentGrant()
        val first = selectedFile(revoked)
        afterFileRead = { grants.revoke(revoked) }
        assertNull(reader.prepareAttachment(revoked, actor, scope, first))
        assertNull(reader.prepareAttachment(revoked, actor, scope, first))
        assertEquals(1, fileReads)

        val allowed = attachmentGrant()
        val second = selectedFile(allowed)
        val cancellation = FolderReadCancellation()
        afterFileRead = { cancellation.cancel() }
        assertNull(reader.prepareAttachment(allowed, actor, scope, second, cancellation))
        afterFileRead = { reader.forget(allowed) }
        assertNull(reader.prepareAttachment(allowed, actor, scope, second))
        assertNull(reader.prepareAttachment(allowed, actor, scope, second))
        assertEquals(3, fileReads)
    }

    @Test fun expiryAndLostAndroidAccessDiscardBytes() {
        val expiring = attachmentGrant()
        val first = selectedFile(expiring)
        afterFileRead = { now = 21L }
        assertNull(reader.prepareAttachment(expiring, actor, scope, first))
        assertNull(reader.prepareAttachment(expiring, actor, scope, first))

        val allowed = attachmentGrant()
        val second = selectedFile(allowed)
        afterFileRead = { readable = false }
        assertNull(reader.prepareAttachment(allowed, actor, scope, second))
        readable = true
        assertNull(reader.prepareAttachment(allowed, actor, scope, second))
        assertEquals(2, fileReads)
    }

    @Test fun oversizedEmptyOrRenamedProviderResultsAreNotPrepared() {
        val allowed = attachmentGrant()
        val handle = selectedFile(allowed)
        fileBytes = ByteArray(128 * 1024 + 1)
        assertNull(reader.prepareAttachment(allowed, actor, scope, handle))
        fileBytes = ByteArray(0)
        assertNull(reader.prepareAttachment(allowed, actor, scope, handle))
        fileBytes = byteArrayOf(1)
        fileName = "renamed"
        assertNull(reader.prepareAttachment(allowed, actor, scope, handle))
        fileName = "from child"
        fileMime = "vnd.android.document/directory"
        assertNull(reader.prepareAttachment(allowed, actor, scope, handle))
    }

    @Test fun boundedStreamAcceptsExactLimitButReadsOnlyOneExtraByteToRefuseOversize() {
        val limit = ScopedFolderMetadata.MAX_ATTACHMENT_BYTES
        val exact = ByteArray(limit) { 7 }
        val cancellation = FolderReadCancellation()
        assertArrayEquals(exact, ScopedFolderMetadata.readBounded(ByteArrayInputStream(exact), limit, cancellation))
        val oversized = ByteArrayInputStream(ByteArray(limit + 20))
        assertNull(ScopedFolderMetadata.readBounded(oversized, limit, cancellation))
        assertEquals(19, oversized.available())
        assertNull(ScopedFolderMetadata.readBounded(ByteArrayInputStream(ByteArray(0)), limit, cancellation))
        cancellation.cancel()
        val unread = ByteArrayInputStream(exact)
        assertNull(ScopedFolderMetadata.readBounded(unread, limit, cancellation))
        assertEquals(limit, unread.available())
    }
}
