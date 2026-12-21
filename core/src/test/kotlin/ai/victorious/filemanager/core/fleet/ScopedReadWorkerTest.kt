package ai.victorious.filemanager.core.fleet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class ScopedReadWorkerTest {
    @Test fun runsOffCallerThreadAndReturnsOneResult() {
        ScopedReadWorker().use { worker ->
            val replies = LinkedBlockingQueue<ScopedReadWorker.Completion>()
            val callerThread = Thread.currentThread().name
            assertTrue(worker.submit(5_000, { Thread.currentThread().name }, { replies.add(it) }))
            val result = replies.poll(5, TimeUnit.SECONDS) as ScopedReadWorker.Completion.Completed
            assertNotEquals(callerThread, result.response)
            assertEquals(null, replies.poll(100, TimeUnit.MILLISECONDS))
        }
    }

    @Test fun timeoutRejectsLateResultAndDoesNotFreeBlockedProviderSlot() {
        ScopedReadWorker().use { worker ->
            val replies = LinkedBlockingQueue<ScopedReadWorker.Completion>()
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val cancelled = CountDownLatch(1)
            try {
                assertTrue(worker.submit(1_000, { token ->
                    token.onCancel { cancelled.countDown() }.use {
                        entered.countDown()
                        check(release.await(5, TimeUnit.SECONDS))
                        "late metadata"
                    }
                }, { replies.add(it) }))
                assertTrue(entered.await(3, TimeUnit.SECONDS))
                assertEquals(ScopedReadWorker.Completion.Expired, replies.poll(4, TimeUnit.SECONDS))
                assertTrue(cancelled.await(3, TimeUnit.SECONDS))
                assertFalse(worker.submit(1_000, { error("must not run") }, { replies.add(it) }))
            } finally {
                release.countDown()
            }
            assertEquals(null, replies.poll(200, TimeUnit.MILLISECONDS))
        }
    }

    @Test fun explicitCancellationSignalsProviderAndSuppressesLateReply() {
        ScopedReadWorker().use { worker ->
            val replies = LinkedBlockingQueue<ScopedReadWorker.Completion>()
            val entered = CountDownLatch(1)
            val cancelled = CountDownLatch(1)
            assertTrue(worker.submit(5_000, { token ->
                token.onCancel { cancelled.countDown() }.use {
                    entered.countDown()
                    check(cancelled.await(4, TimeUnit.SECONDS))
                    "late"
                }
            }, { replies.add(it) }))
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            worker.cancelActive()
            assertEquals(ScopedReadWorker.Completion.Expired, replies.poll(3, TimeUnit.SECONDS))
            assertTrue(cancelled.await(3, TimeUnit.SECONDS))
            assertEquals(null, replies.poll(200, TimeUnit.MILLISECONDS))
        }
    }
}
