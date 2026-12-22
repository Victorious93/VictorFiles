package ai.victorious.filemanager.core.fleet

import java.util.UUID

/** Authorization for a single owner-selected tree. No remote operation is registered here. */
class ScopedMediaFolderGrants<Tree : Any>(
    private val monotonicMillis: () -> Long,
    private val canReadTree: (Tree) -> Boolean,
) {
    data class Scope(val botId: String, val conversationId: String) {
        init {
            require(botId.validScopeId() && conversationId.validScopeId()) { "invalid media folder scope" }
        }

        private fun String.validScopeId(): Boolean =
            length in 1..128 && none { it.isWhitespace() || it.isISOControl() }
    }

    /** Attachment permission authorizes preparation only; outbound review is a separate gate. */
    enum class Use { BROWSE_METADATA, PREPARE_REVIEWED_ATTACHMENT, READ_REVIEW_CONTENT }

    private data class Actor(val pkg: String, val pin: String)
    private class Grant<Tree>(val actor: Actor, val scope: Scope, val uses: Set<Use>, val expiresAt: Long, val tree: Tree)

    private val grants = mutableMapOf<UUID, Grant<Tree>>()

    /** Local owner flow only; never call this from a request handler or accept a URI from the wire. */
    @Synchronized
    fun registerPickedTree(
        pairedCaller: CallerDecision,
        scope: Scope,
        uses: Set<Use>,
        tree: Tree,
        ttlMillis: Long,
    ): UUID? {
        val actor = pinnedActor(pairedCaller) ?: return null
        if (ttlMillis !in 1..MAX_TTL_MS || uses.isEmpty()) return null
        val now = monotonicMillis()
        if (now < 0 || now > Long.MAX_VALUE - ttlMillis) return null
        grants.entries.removeIf { now >= it.value.expiresAt }
        if (grants.size >= MAX_GRANTS || !readable(tree)) return null
        var id = UUID.randomUUID()
        while (id in grants) id = UUID.randomUUID()
        grants[id] = Grant(actor, scope, uses.toSet(), now + ttlMillis, tree)
        return id
    }

    /** Resolve for a local consumer only; recheck before IO and again before returning any data. */
    @Synchronized
    fun resolve(id: UUID, caller: CallerDecision, scope: Scope, use: Use): Tree? {
        val actor = pinnedActor(caller) ?: return null
        val grant = grants[id] ?: return null
        if (grant.actor != actor || grant.scope != scope || use !in grant.uses) return null
        val now = monotonicMillis()
        if (now < 0 || now >= grant.expiresAt || !readable(grant.tree)) {
            grants.remove(id)
            return null
        }
        // Permission checking may itself take time (or re-enter the registry).
        // Never return a grant revoked or expired during that check.
        if (grants[id] !== grant) return null
        if (monotonicMillis() !in 0L until grant.expiresAt) {
            grants.remove(id)
            return null
        }
        return grant.tree
    }

    /** Discover opaque browse-grant IDs only. Each subsequent operation must resolve the grant again. */
    @Synchronized
    fun discoverBrowseGrants(caller: CallerDecision, scope: Scope): List<UUID> {
        val actor = pinnedActor(caller) ?: return emptyList()
        val candidates = grants.entries.filter { (_, grant) ->
            grant.actor == actor && grant.scope == scope && Use.BROWSE_METADATA in grant.uses
        }.map { it.key }
        return candidates.filter { id ->
            resolve(id, caller, scope, Use.BROWSE_METADATA) != null &&
                grants[id]?.let { monotonicMillis() in 0L until it.expiresAt } == true
        }
    }

    /** Local owner flow only. Does not release Android permissions another feature may own. */
    @Synchronized
    fun revoke(id: UUID): Boolean = grants.remove(id) != null

    private fun readable(tree: Tree): Boolean = runCatching { canReadTree(tree) }.getOrDefault(false)

    private fun pinnedActor(caller: CallerDecision): Actor? {
        if (!caller.allowed || !caller.pinnedCertMatched) return null
        val pkg = caller.matchedPackage?.takeIf { it.isNotBlank() } ?: return null
        val pin = caller.matchedCert?.let { CallerPolicy.normalizeDigest(it) } ?: return null
        if (pin.length != 64 || pin.any { it !in '0'..'9' && it !in 'a'..'f' }) return null
        return Actor(pkg, pin)
    }

    private companion object {
        const val MAX_TTL_MS = 24 * 60 * 60 * 1000L
        const val MAX_GRANTS = 128
    }
}
