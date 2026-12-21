package ai.victorious.filemanager.core.fleet

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

enum class OpKind(val wire: String) { READ("read"), ACTION("action"), DESTRUCTIVE("destructive") }

/**
 * One op advertised by this node in `capabilities.get`.
 * [enabled] = capability switched on; a disabled op answers `capability_off`.
 * [requiresPinnedCaller] is enforced by the envelope executor before requesting confirmation.
 * [pinnedHandler] receives the verified caller decision, not an identity supplied in request JSON.
 * Caller-aware reads are direct-command only. [handler] is null for placeholders without an implementation.
 */
data class NodeOp(
    val name: String,
    val kind: OpKind,
    val remoteAllowed: Boolean,
    val requiresConfirm: Boolean,
    val enabled: Boolean = true,
    val requiresPinnedCaller: Boolean = false,
    val pinnedHandler: ((CallerDecision, JsonObject, FolderReadCancellation) -> JsonObject)? = null,
    val handler: ((JsonObject) -> JsonObject)? = null,
) {
    init {
        // Destructive ops ALWAYS need on-device confirmation; never configurable off.
        require(kind != OpKind.DESTRUCTIVE || requiresConfirm) { "destructive op $name must require confirmation" }
        require(pinnedHandler == null || (requiresPinnedCaller && handler == null && kind == OpKind.READ && !requiresConfirm)) {
            "caller-aware read requires a pin, a single handler and no deferred confirmation"
        }
    }

    fun descriptor(): JsonObject = buildJsonObject {
        put("name", JsonPrimitive(name))
        put("kind", JsonPrimitive(kind.wire))
        put("remoteAllowed", JsonPrimitive(remoteAllowed))
        put("requiresConfirm", JsonPrimitive(requiresConfirm))
    }
}

/** Victorious Keyboard media.* surface (see core/media/pro/MediaRemote.kt). Aliases kept for older call sites. */
object MediaOps {
    const val PLAY_PAUSE = ai.victorious.filemanager.core.media.pro.MediaBridgeOps.TOGGLE
    const val NEXT = ai.victorious.filemanager.core.media.pro.MediaBridgeOps.NEXT
    const val PREVIOUS = ai.victorious.filemanager.core.media.pro.MediaBridgeOps.PREV
    const val STATUS_GET = ai.victorious.filemanager.core.media.pro.MediaBridgeOps.STATE

    /** Used when no Media Pro player is available -> capability_off. */
    val placeholders: List<NodeOp> get() = ai.victorious.filemanager.core.media.pro.MediaBridgeOps.placeholders()
}

/**
 * Seam for on-device confirmation of destructive / requiresConfirm ops.
 * The default never approves: there is no confirmation UI wired to the
 * remote path yet, and a remote trigger is NEVER auto-approved.
 */
fun interface RemoteConfirmation {
    /** Returns true only if the user explicitly approved on this device. */
    fun confirmedOnDevice(op: NodeOp, env: EnvelopeV1): Boolean

    companion object {
        val NEVER = RemoteConfirmation { _, _ -> false }
    }
}
