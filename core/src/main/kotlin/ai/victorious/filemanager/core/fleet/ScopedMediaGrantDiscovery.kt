package ai.victorious.filemanager.core.fleet

import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Scope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Exact-scope grant discovery, not a storage or messaging operation. The envelope supplies the
 * authenticated caller, enforces the external-control toggle, expiry and replay, and requires a pin.
 */
object ScopedMediaGrantDiscovery {
    const val OP = "filemanager.scoped_media.grants.get"

    fun <Tree : Any> op(grants: ScopedMediaFolderGrants<Tree>): NodeOp = NodeOp(
        name = OP,
        kind = OpKind.READ,
        remoteAllowed = true,
        requiresConfirm = false,
        requiresPinnedCaller = true,
        pinnedHandler = { caller, args, _ -> discover(grants, caller, args) },
    )

    private fun <Tree : Any> discover(
        grants: ScopedMediaFolderGrants<Tree>,
        caller: CallerDecision,
        args: JsonObject,
    ): JsonObject {
        if (args.keys != setOf("botId", "conversationId")) {
            throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "exact botId and conversationId required")
        }
        fun id(key: String): String =
            (args[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "scope IDs must be strings")
        val scope = try {
            Scope(id("botId"), id("conversationId"))
        } catch (_: IllegalArgumentException) {
            throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "invalid scope IDs")
        }
        return buildJsonObject {
            put("grantIds", JsonArray(grants.discoverBrowseGrants(caller, scope).map { JsonPrimitive(it.toString()) }))
        }
    }
}
