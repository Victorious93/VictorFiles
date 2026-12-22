package ai.victorious.filemanager.core.fleet

import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Scope
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Use
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.util.UUID

/**
 * Pinned direct-command metadata contract. Construct a separate reader for
 * bridge use: local preview handles cannot be submitted to this reader.
 * A production adapter supplies the cancellation token from its bounded read worker.
 */
class ScopedMediaFolderListing<Tree : Any>(
    private val grants: ScopedMediaFolderGrants<Tree>,
    provider: ScopedFolderMetadata.Provider<Tree>,
) {
    private val metadata = ScopedFolderMetadata(grants, provider)

    fun op(): NodeOp = NodeOp(
        name = OP,
        kind = OpKind.READ,
        remoteAllowed = true,
        requiresConfirm = false,
        requiresPinnedCaller = true,
        pinnedHandler = ::list,
    )

    fun forget(grantId: UUID) = metadata.forget(grantId)

    private fun list(caller: CallerDecision, args: JsonObject, cancellation: FolderReadCancellation): JsonObject {
        val required = setOf("botId", "conversationId", "grantId")
        if (!args.keys.containsAll(required) || (args.keys - required - "folderHandle" - "selectAttachments").isNotEmpty()) {
            throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "exact scope and grant ID required")
        }

        fun string(key: String): String =
            (args[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "scope and handles must be strings")

        fun uuid(key: String): UUID {
            val raw = string(key)
            if (raw.length != 36) throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "invalid opaque ID")
            return runCatching { UUID.fromString(raw) }.getOrNull()?.takeIf { it.toString() == raw }
                ?: throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "invalid opaque ID")
        }

        val scope = try {
            Scope(string("botId"), string("conversationId"))
        } catch (_: IllegalArgumentException) {
            throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "invalid scope IDs")
        }
        val grant = uuid("grantId")
        val folder = if ("folderHandle" in args) uuid("folderHandle") else null
        val selection = "selectAttachments" in args
        if (selection && args["selectAttachments"] != JsonPrimitive(true)) {
            throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "selection requires literal true")
        }
        fun permitted() = !cancellation.isCancelled &&
            grants.resolve(grant, caller, scope, Use.BROWSE_METADATA) != null &&
            (!selection || grants.resolve(grant, caller, scope, Use.PREPARE_REVIEWED_ATTACHMENT) != null) &&
            !cancellation.isCancelled
        if (selection && !permitted()) unavailable()
        val snapshot = metadata.list(grant, caller, scope, folder, cancellation, includeAttachmentHandles = selection)
            ?: unavailable()
        val result = buildJsonObject {
            put("limited", JsonPrimitive(snapshot.limited))
            put("entries", JsonArray(snapshot.entries.map { entry ->
                buildJsonObject {
                    put("displayName", JsonPrimitive(entry.displayName))
                    put("directory", JsonPrimitive(entry.folderHandle != null))
                    entry.attachmentHandle?.let { put("attachmentHandle", JsonPrimitive(it.toString())) }
                    entry.folderHandle?.let { put("folderHandle", JsonPrimitive(it.toString())) }
                }
            }))
        }
        // Recheck after constructing the reply; do not make the opaque handle a
        // bearer credential or leak why a particular grant was unavailable.
        if (!permitted()) unavailable()
        return result
    }

    private fun unavailable(): Nothing =
        throw EnvelopeException(RemoteError.NOT_FOUND, "folder unavailable")

    companion object {
        const val OP = "filemanager.scoped_media.folder.list"
    }
}
