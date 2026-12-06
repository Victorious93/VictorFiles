package ai.victorious.filemanager.core.fleet

/** One local read cancellation. No Android or transport dependencies. */
class FolderReadCancellation {
    private val lock = Any()
    @Volatile private var cancelled = false
    private val listeners = mutableSetOf<() -> Unit>()

    val isCancelled: Boolean get() = cancelled

    fun cancel() {
        val callbacks = synchronized(lock) {
            if (cancelled) return
            cancelled = true
            listeners.toList().also { listeners.clear() }
        }
        callbacks.forEach { runCatching { it() } }
    }

    /**
     * Install an adapter cancellation hook. A hook registered after cancellation fires
     * immediately. The returned handle removes the hook after the provider call.
     */
    fun onCancel(listener: () -> Unit): AutoCloseable {
        val hook = { listener() }
        val alreadyCancelled = synchronized(lock) {
            if (cancelled) true else {
                listeners.add(hook)
                false
            }
        }
        if (alreadyCancelled) runCatching { hook() }
        return AutoCloseable { synchronized(lock) { listeners.remove(hook) } }
    }
}
