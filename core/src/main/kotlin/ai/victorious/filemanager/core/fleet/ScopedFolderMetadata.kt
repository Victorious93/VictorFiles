package ai.victorious.filemanager.core.fleet

import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Scope
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Use
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.UUID

/** Private metadata reader and bounded attachment preparation; not registered with any transport. */
class ScopedFolderMetadata<Tree : Any>(
    private val grants: ScopedMediaFolderGrants<Tree>,
    private val provider: Provider<Tree>,
) {
    interface Provider<T> {
        fun rootId(tree: T): String
        fun supportsContainment(tree: T): Boolean
        fun isDescendant(tree: T, parentId: String, childId: String): Boolean
        /** Return at most [limit] rows. Do not open content, read bytes, or return URI strings. */
        fun children(tree: T, parentId: String, limit: Int, cancellation: FolderReadCancellation): List<Row>

        /** Open only the resolved document. Implementations must enforce [limit] while reading. */
        fun readFile(
            tree: T, providerId: String, expectedName: String, limit: Int, cancellation: FolderReadCancellation,
        ): PreparedFile? = null
    }

    data class Row(val providerId: String, val displayName: String, val directory: Boolean)
    data class Entry(val displayName: String, val folderHandle: UUID?, val attachmentHandle: UUID? = null)
    /** Internal preparation only: content and declared MIME still need central validation and recipient review. */
    class PreparedFile(val displayName: String, val mimeType: String, val bytes: ByteArray)
    data class Snapshot(val entries: List<Entry>, val limited: Boolean)

    private data class Handle<T>(
        val grant: UUID, val tree: T, val parentId: String, val providerId: String,
        val displayName: String, val directory: Boolean,
    )
    private val handles = linkedMapOf<UUID, Handle<Tree>>()

    /**
     * Requests accept only an opaque handle minted here, not arbitrary paths or provider IDs.
     * The surrounding caller must supply its verified [caller] and agreed [scope], not trust
     * wire identity. Null means denied, unsupported, or inaccessible; it leaks no provider detail.
     */
    fun list(
        grantId: UUID,
        caller: CallerDecision,
        scope: Scope,
        folderHandle: UUID? = null,
        cancellation: FolderReadCancellation = FolderReadCancellation(),
        includeAttachmentHandles: Boolean = true,
    ): Snapshot? {
        if (cancellation.isCancelled) return null
        val tree = grants.resolve(grantId, caller, scope, Use.BROWSE_METADATA) ?: return null
        val known = folderHandle?.let { handle ->
            synchronized(handles) { handles[handle] }?.takeIf { it.grant == grantId && it.tree == tree && it.directory }
                ?: return null
        }
        val page = runCatching {
            if (cancellation.isCancelled || !provider.supportsContainment(tree)) return null
            val rootId = provider.rootId(tree).takeIf(::validProviderId) ?: return null
            val parent = known?.providerId ?: rootId
            if (cancellation.isCancelled || (parent != rootId && !provider.isDescendant(tree, rootId, parent))) {
                return null
            }
            if (cancellation.isCancelled) return null

            val rows = provider.children(tree, parent, MAX_ROWS + 1, cancellation)
            if (cancellation.isCancelled) return null
            val seen = mutableSetOf<String>()
            val verified = mutableListOf<Row>()
            for (row in rows.take(MAX_ROWS)) {
                if (cancellation.isCancelled) return null
                if (row.providerId == rootId || row.providerId == parent ||
                    !validProviderId(row.providerId) || !validName(row.displayName) || !seen.add(row.providerId)
                ) continue
                if (!provider.isDescendant(tree, rootId, row.providerId)) continue
                if (cancellation.isCancelled) return null
                if (parent == rootId || provider.isDescendant(tree, parent, row.providerId)) verified.add(row)
            }
            Triple(parent, verified, rows.size > MAX_ROWS)
        }.getOrNull() ?: return null

        // Provider IO may block while access changes. Do not hold a registry lock across calls.
        if (cancellation.isCancelled || grants.resolve(grantId, caller, scope, Use.BROWSE_METADATA) != tree) return null
        val canPrepare = includeAttachmentHandles && grants.resolve(grantId, caller, scope, Use.PREPARE_REVIEWED_ATTACHMENT) == tree
        val entries = synchronized(handles) {
            if (cancellation.isCancelled) return null
            page.second.map { row ->
                val handle = Handle(grantId, tree, page.first, row.providerId, row.displayName, row.directory)
                Entry(
                    row.displayName,
                    if (row.directory) issue(handle) else null,
                    if (!row.directory && canPrepare) issue(handle) else null,
                )
            }
        }
        return if (cancellation.isCancelled || grants.resolve(grantId, caller, scope, Use.BROWSE_METADATA) != tree) null
        else Snapshot(entries, page.third)
    }

    /**
     * Internal, local preparation from an opaque file handle. Both permissions are needed;
     * a metadata-only grant, a folder handle or a handle from another grant cannot open bytes.
     * The provider's proof and owner grant are checked around the read; nothing here sends.
     */
    fun prepareAttachment(
        grantId: UUID,
        caller: CallerDecision,
        scope: Scope,
        attachmentHandle: UUID,
        cancellation: FolderReadCancellation = FolderReadCancellation(),
    ): PreparedFile? {
        if (cancellation.isCancelled) return null
        val tree = grants.resolve(grantId, caller, scope, Use.PREPARE_REVIEWED_ATTACHMENT) ?: return null
        val known = synchronized(handles) { handles[attachmentHandle] }
            ?.takeIf { it.grant == grantId && it.tree == tree && !it.directory } ?: return null

        fun authorized(): Boolean = !cancellation.isCancelled &&
            grants.resolve(grantId, caller, scope, Use.BROWSE_METADATA) == tree &&
            grants.resolve(grantId, caller, scope, Use.PREPARE_REVIEWED_ATTACHMENT) == tree &&
            synchronized(handles) { handles[attachmentHandle] === known }

        fun contained(): Boolean {
            if (cancellation.isCancelled || !provider.supportsContainment(tree)) return false
            val root = provider.rootId(tree).takeIf(::validProviderId) ?: return false
            if (known.providerId == root || known.providerId == known.parentId) return false
            if (known.parentId != root && !provider.isDescendant(tree, root, known.parentId)) return false
            return !cancellation.isCancelled && provider.isDescendant(tree, root, known.providerId) &&
                (known.parentId == root || provider.isDescendant(tree, known.parentId, known.providerId))
        }

        return runCatching {
            if (!authorized() || !contained() || !authorized()) return null
            val file = provider.readFile(tree, known.providerId, known.displayName, MAX_ATTACHMENT_BYTES, cancellation) ?: return null
            if (file.bytes.isEmpty() || file.bytes.size > MAX_ATTACHMENT_BYTES ||
                file.displayName != known.displayName || !validName(file.displayName) ||
                file.mimeType.isBlank() || file.mimeType.length > 128 || file.mimeType.any { it.isISOControl() } ||
                file.mimeType == "vnd.android.document/directory"
            ) return null
            if (!authorized() || !contained() || !authorized()) return null
            file
        }.getOrNull()
    }

    fun forget(grantId: UUID) {
        synchronized(handles) { handles.entries.removeIf { it.value.grant == grantId } }
    }

    private fun issue(handle: Handle<Tree>): UUID {
        while (handles.size >= MAX_HANDLES) handles.remove(handles.keys.first())
        var id = UUID.randomUUID()
        while (id in handles) id = UUID.randomUUID()
        handles[id] = handle
        return id
    }

    private fun validProviderId(id: String): Boolean = id.length in 1..512 && id.none { it.isISOControl() }

    private fun validName(name: String): Boolean =
        name.length in 1..160 && name.isNotBlank() &&
            name != "." && name != ".." && name.none {
                it == '/' || it == '\\' || it.isISOControl() ||
                    Character.getType(it) == Character.FORMAT.toInt()
            }

    companion object {
        private const val MAX_ROWS = 32
        private const val MAX_HANDLES = 128
        const val MAX_ATTACHMENT_BYTES = 128 * 1024

        /** Read at most limit + 1 bytes, rejecting oversized, empty or cancelled streams. Caller closes input. */
        fun readBounded(input: InputStream, limit: Int, cancellation: FolderReadCancellation): ByteArray? {
            if (limit !in 1..MAX_ATTACHMENT_BYTES) return null
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(minOf(8192, limit + 1))
            while (!cancellation.isCancelled) {
                val n = input.read(buffer, 0, minOf(buffer.size, limit + 1 - output.size()))
                if (cancellation.isCancelled) return null
                if (n < 0) return output.toByteArray().takeIf { it.isNotEmpty() }
                if (n == 0 || output.size() + n > limit) return null
                output.write(buffer, 0, n)
            }
            return null
        }
    }
}
