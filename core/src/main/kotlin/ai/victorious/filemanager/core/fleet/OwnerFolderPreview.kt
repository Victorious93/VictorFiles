package ai.victorious.filemanager.core.fleet

import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Scope
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/** Single Settings preview. Its context is derived from a local grant, not a request payload. */
class OwnerFolderPreview<Tree : Any>(
    private val metadata: ScopedFolderMetadata<Tree>,
    private val authorization: (UUID) -> Authorization?,
) {
    data class Authorization(val caller: CallerDecision, val scope: Scope)
    class Request internal constructor(val grantId: UUID, internal val folder: UUID?) {
        internal val cancellation = FolderReadCancellation()
    }

    private val current = AtomicReference<Request?>()

    fun start(grantId: UUID, folder: UUID? = null): Request =
        Request(grantId, folder).also { request -> current.getAndSet(request)?.cancellation?.cancel() }

    fun stop(request: Request) {
        current.compareAndSet(request, null)
        request.cancellation.cancel()
    }

    fun revoke(grantId: UUID) {
        // Clear reusable folder handles as well as the visible or in-flight request.
        current.get()?.takeIf { it.grantId == grantId }?.let(::stop)
        metadata.forget(grantId)
    }

    fun isCurrent(request: Request): Boolean = current.get() === request && !request.cancellation.isCancelled

    /** Run off the UI thread; the call can reach an Android content provider. */
    fun mayShow(request: Request): Boolean =
        isCurrent(request) && authorization(request.grantId) != null && isCurrent(request)

    /** Run off the UI thread, and check [isCurrent] again before painting on the UI thread. */
    fun read(request: Request): ScopedFolderMetadata.Snapshot? {
        if (!isCurrent(request)) return null
        val context = authorization(request.grantId) ?: return null
        val result = metadata.list(
            request.grantId, context.caller, context.scope, request.folder, request.cancellation,
        ) ?: return null
        return result.takeIf { mayShow(request) }
    }
}
