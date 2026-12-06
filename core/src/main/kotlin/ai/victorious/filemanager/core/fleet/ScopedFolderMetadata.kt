package ai.victorious.filemanager.core.fleet

import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Scope
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Use
import java.util.UUID

/** Private metadata reader; not registered with any transport or UI. */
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
    }

    data class Row(val providerId: String, val displayName: String, val directory: Boolean)
    data class Entry(val displayName: String, val folderHandle: UUID?)
    data class Snapshot(val entries: List<Entry>, val limited: Boolean)

    private data class Folder<T>(val grant: UUID, val tree: T, val providerId: String)
    private val folders = linkedMapOf<UUID, Folder<Tree>>()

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
    ): Snapshot? {
        if (cancellation.isCancelled) return null
        val tree = grants.resolve(grantId, caller, scope, Use.BROWSE_METADATA) ?: return null
        val known = folderHandle?.let { handle ->
            synchronized(folders) { folders[handle] }?.takeIf { it.grant == grantId && it.tree == tree }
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
            verified to (rows.size > MAX_ROWS)
        }.getOrNull() ?: return null

        // Provider IO may block while access changes. Do not hold a registry lock across calls.
        if (cancellation.isCancelled || grants.resolve(grantId, caller, scope, Use.BROWSE_METADATA) != tree) return null
        val entries = synchronized(folders) {
            if (cancellation.isCancelled) return null
            page.first.map { row ->
                Entry(row.displayName, if (row.directory) issue(Folder(grantId, tree, row.providerId)) else null)
            }
        }
        return if (cancellation.isCancelled) null else Snapshot(entries, page.second)
    }

    fun forget(grantId: UUID) {
        synchronized(folders) { folders.entries.removeIf { it.value.grant == grantId } }
    }

    private fun issue(folder: Folder<Tree>): UUID {
        while (folders.size >= MAX_HANDLES) folders.remove(folders.keys.first())
        var id = UUID.randomUUID()
        while (id in folders) id = UUID.randomUUID()
        folders[id] = folder
        return id
    }

    private fun validProviderId(id: String): Boolean = id.length in 1..512 && id.none { it.isISOControl() }

    private fun validName(name: String): Boolean =
        name.length in 1..160 && name.isNotBlank() &&
            name != "." && name != ".." && name.none {
                it == '/' || it == '\\' || it.isISOControl() ||
                    Character.getType(it) == Character.FORMAT.toInt()
            }

    private companion object {
        const val MAX_ROWS = 32
        const val MAX_HANDLES = 128
    }
}
