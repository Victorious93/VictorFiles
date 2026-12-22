package ai.victorious.filemanager.fleet

import ai.victorious.filemanager.core.fleet.CallerDecision
import ai.victorious.filemanager.core.fleet.CallerPolicy
import ai.victorious.filemanager.core.fleet.OwnerFolderPreview
import ai.victorious.filemanager.core.fleet.ScopedFolderMetadata
import ai.victorious.filemanager.core.fleet.ScopedMediaGrantDiscovery
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderListing
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Scope
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Use
import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.UUID

/** App-wide local owner flow. Remote reads share the registry, but never the preview handles. */
internal class LocalMediaFolders(context: Context, private val policy: CallerPolicy) {
    private val app = context.applicationContext
    private val callers = CallerResolver(app.packageManager)
    private val grants = pickedMediaTrees(app)
    val discoveryOp = ScopedMediaGrantDiscovery.op(grants)
    private val remoteListing = ScopedMediaFolderListing(grants, SafScopedFolderProvider(app.contentResolver))
    val reviewOp = remoteListing.reviewOp()
    val listingOp = remoteListing.op()
    private val targets = setOf(DCA_RELEASE, DCA_DEBUG)
    private val use = Use.BROWSE_METADATA
    val preview = OwnerFolderPreview(ScopedFolderMetadata(grants, SafScopedFolderProvider(app.contentResolver)), ::authorizePreview)

    /** Last grant check after the bridge refreshes the installed caller identity. */
    fun mayDeliver(action: String, caller: CallerDecision, args: JsonObject, result: JsonObject): Boolean {
        fun string(key: String) = (args[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val scope = runCatching { Scope(requireNotNull(string("botId")), requireNotNull(string("conversationId"))) }.getOrNull()
            ?: return false
        return when (action) {
            ScopedMediaGrantDiscovery.OP -> {
                val ids = result["grantIds"] as? JsonArray ?: return false
                val live = grants.discoverBrowseGrants(caller, scope).map { it.toString() }.toSet()
                ids.all { it is JsonPrimitive && it.isString && it.content in live }
            }
            ScopedMediaFolderListing.REVIEW_OP -> {
                val id = runCatching { UUID.fromString(requireNotNull(string("grantId"))) }.getOrNull() ?: return false
                string("attachmentHandle") != null && args["attachmentHandle"] == result["attachmentHandle"] &&
                    grants.resolve(id, caller, scope, use) != null &&
                    grants.resolve(id, caller, scope, Use.PREPARE_REVIEWED_ATTACHMENT) != null &&
                    grants.resolve(id, caller, scope, Use.READ_REVIEW_CONTENT) != null
            }
            ScopedMediaFolderListing.OP -> {
                val id = runCatching { UUID.fromString(requireNotNull(string("grantId"))) }.getOrNull() ?: return false
                grants.resolve(id, caller, scope, use) != null &&
                    ("selectAttachments" !in args ||
                        grants.resolve(id, caller, scope, Use.PREPARE_REVIEWED_ATTACHMENT) != null)
            }
            else -> false
        }
    }

    class Target(val appPackage: String, val scope: Scope, val caller: CallerDecision, val selection: Boolean, val contentAllowed: Boolean = false)
    data class Summary(val id: UUID, val appPackage: String, val scope: Scope, val selection: Boolean, val contentAllowed: Boolean = false)
    private val active = mutableMapOf<UUID, Target>()
    private val _summaries = MutableStateFlow(emptyList<Summary>())
    val summaries = _summaries.asStateFlow()

    fun pickerTarget(pkg: String, botId: String, conversationId: String, selection: Boolean = false, contentAllowed: Boolean = false): Target? {
        if (contentAllowed && !selection) return null
        val caller = currentPinnedCaller(pkg) ?: return null
        val scope = runCatching { Scope(botId, conversationId) }.getOrNull() ?: return null
        return Target(pkg, scope, caller, selection, contentAllowed)
    }

    @Synchronized
    fun acceptPickerResult(target: Target, uri: Uri, resultFlags: Int): Boolean {
        if ((resultFlags and Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) return false
        val current = currentPinnedCaller(target.appPackage) ?: return false
        if (current.matchedCert != target.caller.matchedCert) return false
        val uses = when {
            target.selection && target.contentAllowed -> setOf(use, Use.PREPARE_REVIEWED_ATTACHMENT, Use.READ_REVIEW_CONTENT)
            target.selection -> setOf(use, Use.PREPARE_REVIEWED_ATTACHMENT)
            else -> setOf(use)
        }
        val id = grants.registerPickedTree(current, target.scope, uses, uri, TTL_MILLIS) ?: return false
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
        remoteListing.forget(id)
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
                remoteListing.forget(id)
                it.remove()
            }
        }
        publishSummaries()
    }

    private fun publishSummaries() {
        _summaries.value = active.map { (id, target) -> Summary(id, target.appPackage, target.scope, target.selection, target.contentAllowed) }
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
