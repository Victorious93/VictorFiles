package ai.victorious.filemanager.fleet

import ai.victorious.filemanager.core.fleet.CallerDecision
import ai.victorious.filemanager.core.fleet.CallerPolicy
import ai.victorious.filemanager.core.fleet.OwnerFolderPreview
import ai.victorious.filemanager.core.fleet.ScopedFolderMetadata
import ai.victorious.filemanager.core.fleet.ScopedMediaGrantDiscovery
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Scope
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Use
import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** App-wide local owner flow. The bridge can discover only exact-scope opaque grant IDs. */
internal class LocalMediaFolders(context: Context, private val policy: CallerPolicy) {
    private val app = context.applicationContext
    private val callers = CallerResolver(app.packageManager)
    private val grants = pickedMediaTrees(app)
    val discoveryOp = ScopedMediaGrantDiscovery.op(grants)
    private val targets = setOf(DCA_RELEASE, DCA_DEBUG)
    private val use = Use.BROWSE_METADATA
    val preview = OwnerFolderPreview(ScopedFolderMetadata(grants, SafScopedFolderProvider(app.contentResolver)), ::authorizePreview)

    class Target(val appPackage: String, val scope: Scope, val caller: CallerDecision)
    data class Summary(val id: UUID, val appPackage: String, val scope: Scope)
    private val active = mutableMapOf<UUID, Target>()
    private val _summaries = MutableStateFlow(emptyList<Summary>())
    val summaries = _summaries.asStateFlow()

    fun pickerTarget(pkg: String, botId: String, conversationId: String): Target? {
        val caller = currentPinnedCaller(pkg) ?: return null
        val scope = runCatching { Scope(botId, conversationId) }.getOrNull() ?: return null
        return Target(pkg, scope, caller)
    }

    @Synchronized
    fun acceptPickerResult(target: Target, uri: Uri, resultFlags: Int): Boolean {
        if ((resultFlags and Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) return false
        val current = currentPinnedCaller(target.appPackage) ?: return false
        if (current.matchedCert != target.caller.matchedCert) return false
        val id = grants.registerPickedTree(current, target.scope, setOf(use), uri, TTL_MILLIS) ?: return false
        active[id] = target
        refresh()
        return id in active
    }

    fun revoke(id: UUID) {
        synchronized(this) {
            active.remove(id)
            grants.revoke(id)
            publishSummaries()
        }
        preview.revoke(id)
    }

    @Synchronized
    private fun authorizePreview(id: UUID): OwnerFolderPreview.Authorization? {
        val target = active[id] ?: return null
        val caller = currentPinnedCaller(target.appPackage) ?: return null
        if (caller.matchedCert != target.caller.matchedCert) return null
        if (grants.resolve(id, caller, target.scope, use) == null) return null
        return OwnerFolderPreview.Authorization(caller, target.scope)
    }

    @Synchronized
    fun refresh() {
        val currentCallers = active.values.map { it.appPackage }.toSet().associateWith(::currentPinnedCaller)
        val it = active.entries.iterator()
        while (it.hasNext()) {
            val (id, target) = it.next()
            val current = currentCallers[target.appPackage]
            if (current == null || grants.resolve(id, current, target.scope, use) == null) {
                grants.revoke(id)
                it.remove()
            }
        }
        publishSummaries()
    }

    private fun publishSummaries() {
        _summaries.value = active.map { (id, target) -> Summary(id, target.appPackage, target.scope) }
    }

    private fun currentPinnedCaller(pkg: String): CallerDecision? {
        if (pkg !in targets) return null
        val decision = policy.evaluate(callers.resolveInstalledPackage(pkg))
        return decision.takeIf { it.allowed && it.pinnedCertMatched && it.matchedPackage == pkg }
    }

    companion object {
        const val DCA_RELEASE = "ai.droidcommand.app"
        const val DCA_DEBUG = "ai.droidcommand.app.debug"
        private const val TTL_MILLIS = 15 * 60 * 1000L
    }
}
