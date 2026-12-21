package ai.victorious.filemanager.core.fleet

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Single-flight, no waiting backlog for private provider reads. A timed-out
 * provider may ignore cancellation; keep its slot until the actual work and
 * cancellation callback finish. A late result can never win a second reply.
 */
class ScopedReadWorker : AutoCloseable {
    sealed class Completion {
        data class Completed(val response: String) : Completion()
        object Expired : Completion()
        object Failed : Completion()
    }

    private val worker = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(1),
        { task -> Thread(task, "vf-scoped-read").apply { isDaemon = true } },
    )
    private val timer = ScheduledThreadPoolExecutor(1) { task ->
        Thread(task, "vf-scoped-deadline").apply { isDaemon = true }
    }.apply {
        removeOnCancelPolicy = true
        setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
    }
    private val active = AtomicReference<Read?>()
    private val closed = AtomicBoolean(false)

    /** False means busy or closed. If admitted, the callback receives exactly one outcome. */
    fun submit(timeoutMs: Long, work: (FolderReadCancellation) -> String, reply: (Completion) -> Unit): Boolean {
        require(timeoutMs in 1..MAX_READ_MS)
        if (closed.get()) return false
        val read = Read(timeoutMs, work, reply)
        if (!active.compareAndSet(null, read)) return false
        try {
            read.deadline = timer.schedule(read::expire, timeoutMs, TimeUnit.MILLISECONDS)
            worker.execute(read::run)
        } catch (_: RejectedExecutionException) {
            read.rejected()
        }
        return true
    }

    /** Request cancellation without calling a potentially blocking provider hook on the UI thread. */
    fun cancelActive() {
        val read = active.get() ?: return
        if (read.cancelQueued.compareAndSet(false, true)) {
            runCatching { timer.execute(read::expire) }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        cancelActive()
        worker.shutdown()
        timer.shutdown()
    }

    private inner class Read(
        timeoutMs: Long,
        private val work: (FolderReadCancellation) -> String,
        private val reply: (Completion) -> Unit,
    ) {
        private val started = System.nanoTime()
        private val budgetNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        private val cancellation = FolderReadCancellation()
        private val settled = AtomicBoolean(false)
        private val workDone = AtomicBoolean(false)
        private val timerDone = AtomicBoolean(false)
        val cancelQueued = AtomicBoolean(false)
        @Volatile var deadline: ScheduledFuture<*>? = null

        private fun overDeadline() = System.nanoTime() - started >= budgetNanos

        fun run() {
            try {
                if (settled.get()) return
                if (overDeadline() || cancelQueued.get()) {
                    expire()
                    return
                }
                val result = runCatching<Completion> { Completion.Completed(work(cancellation)) }.getOrElse { Completion.Failed }
                if (overDeadline() || cancelQueued.get()) expire() else finish(result)
            } finally {
                workDone.set(true)
                releaseIfDone()
            }
        }

        fun rejected() {
            try { finish(Completion.Failed) } finally {
                workDone.set(true)
                releaseIfDone()
            }
        }

        private fun finish(result: Completion) {
            if (!settled.compareAndSet(false, true)) return
            deadline?.cancel(false)
            timerDone.set(true)
            runCatching { reply(result) }
        }

        fun expire() {
            if (!settled.compareAndSet(false, true)) return
            deadline?.cancel(false)
            try {
                // Publish a non-data reply first, even if a provider cancellation hook blocks.
                runCatching { reply(Completion.Expired) }
                cancellation.cancel()
            } finally {
                timerDone.set(true)
                releaseIfDone()
            }
        }

        private fun releaseIfDone() {
            if (workDone.get() && timerDone.get()) active.compareAndSet(this, null)
        }
    }

    companion object {
        const val MAX_READ_MS = 10_000L
    }
}
