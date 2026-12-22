package ai.victorious.filemanager.core.fleet

import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Scope
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Use
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.util.Base64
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

    /** Requires separate content consent before opening a document and before delivery. */
    fun reviewOp(): NodeOp = NodeOp(
        name = REVIEW_OP,
        kind = OpKind.READ,
        remoteAllowed = true,
        requiresConfirm = false,
        requiresPinnedCaller = true,
        pinnedHandler = ::review,
    )

    private fun review(caller: CallerDecision, args: JsonObject, cancellation: FolderReadCancellation): JsonObject {
        if (args.keys != setOf("botId", "conversationId", "grantId", "attachmentHandle")) {
            throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "exact attachment scope required")
        }
        val scope = try {
            Scope(args.string("botId"), args.string("conversationId"))
        } catch (_: IllegalArgumentException) {
            throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "invalid scope IDs")
        }
        val grant = args.uuid("grantId")
        val handle = args.uuid("attachmentHandle")
        if (cancellation.isCancelled || grants.resolve(grant, caller, scope, Use.READ_REVIEW_CONTENT) == null) unavailable()
        val file = metadata.prepareAttachment(grant, caller, scope, handle, cancellation) ?: unavailable()
        val result = buildJsonObject {
            put("attachmentHandle", JsonPrimitive(handle.toString()))
            put("displayName", JsonPrimitive(file.displayName))
            put("mime", JsonPrimitive(file.mimeType))
            put("data_b64", JsonPrimitive(Base64.getEncoder().encodeToString(file.bytes)))
        }
        if (cancellation.isCancelled ||
            grants.resolve(grant, caller, scope, Use.BROWSE_METADATA) == null ||
            grants.resolve(grant, caller, scope, Use.PREPARE_REVIEWED_ATTACHMENT) == null ||
            grants.resolve(grant, caller, scope, Use.READ_REVIEW_CONTENT) == null ||
            cancellation.isCancelled
        ) unavailable()
        return result
    }

    fun forget(grantId: UUID) = metadata.forget(grantId)

    private fun list(caller: CallerDecision, args: JsonObject, cancellation: FolderReadCancellation): JsonObject {
        val required = setOf("botId", "conversationId", "grantId")
        if (!args.keys.containsAll(required) || (args.keys - required - "folderHandle" - "selectAttachments").isNotEmpty()) {
            throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "exact scope and grant ID required")
        }

        val scope = try {
            Scope(args.string("botId"), args.string("conversationId"))
        } catch (_: IllegalArgumentException) {
            throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "invalid scope IDs")
        }
        val grant = args.uuid("grantId")
        val folder = if ("folderHandle" in args) args.uuid("folderHandle") else null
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

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "scope and handles must be strings")

    private fun JsonObject.uuid(key: String): UUID {
        val raw = string(key)
        if (raw.length != 36) throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "invalid opaque ID")
        return runCatching { UUID.fromString(raw) }.getOrNull()?.takeIf { it.toString() == raw }
            ?: throw EnvelopeException(RemoteError.INVALID_PARAMETERS, "invalid opaque ID")
    }

    private fun unavailable(): Nothing =
        throw EnvelopeException(RemoteError.NOT_FOUND, "folder unavailable")

    companion object {
        const val REVIEW_OP = "filemanager.scoped_media.attachment.review"
        const val OP = "filemanager.scoped_media.folder.list"
    }
}
