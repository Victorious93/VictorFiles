package ai.victorious.filemanager.core.fleet

import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Scope
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Use
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class ScopedReadBridgeTest {
    private val pkg = "ai.droidcommand.app"
    private val cert = "11".repeat(32)
    private val caller = CallerIdentity(42, listOf(pkg), mapOf(pkg to listOf(cert)))
    private val policy = CallerPolicy(certPins = mapOf(pkg to setOf(cert)))
    private val scope = Scope("bot", "conversation")
    private val grants = ScopedMediaFolderGrants<String>({ 1L }) { true }
    private val grant = requireNotNull(grants.registerPickedTree(policy.evaluate(caller), scope, setOf(Use.BROWSE_METADATA), "tree", 5_000))
    private val queryThread = AtomicReference<String>()
    private val queries = AtomicInteger()
    private val nonce = AtomicInteger()
    private val listing = ScopedMediaFolderListing(grants, object : ScopedFolderMetadata.Provider<String> {
        override fun rootId(tree: String) = "root"
        override fun supportsContainment(tree: String) = true
        override fun isDescendant(tree: String, parentId: String, childId: String) = parentId == "root" && childId == "child"
        override fun children(tree: String, parentId: String, limit: Int, cancellation: FolderReadCancellation): List<ScopedFolderMetadata.Row> {
            queryThread.set(Thread.currentThread().name)
            queries.incrementAndGet()
            return listOf(ScopedFolderMetadata.Row("child", "Photo.png", false))
        }
    })

    private fun line(): String {
        val n = nonce.incrementAndGet()
        val args = JsonObject(mapOf("botId" to JsonPrimitive(scope.botId), "conversationId" to JsonPrimitive(scope.conversationId),
            "grantId" to JsonPrimitive(grant.toString())))
        return bridgeJson.encodeToString(BridgeRequest.serializer(), BridgeRequest(
            requestId = "request-$n", targetNodeId = "fm-test", operation = EnvelopeOp.REMOTE_COMMAND,
            parameters = JsonObject(mapOf(
                "actionRef" to JsonPrimitive(ScopedMediaFolderListing.OP), "args" to args,
                "timestampMs" to JsonPrimitive(System.currentTimeMillis()), "ttlMs" to JsonPrimitive(10_000),
                "nonce" to JsonPrimitive("%032x".format(n)),
            )),
        ))
    }

    private fun bridge(worker: ScopedReadWorker, allowDelivery: Boolean = true) = BridgeExecutor(
        "fm-test", policy = policy, externalControlEnabled = { true },
        extraOps = listOf(listing.op()), scopedReads = worker,
        scopedDeliveryAllowed = { _, _, _, _ -> allowDelivery },
    )

    private fun decode(response: String) = bridgeJson.decodeFromString(BridgeResponse.serializer(), response)

    @Test fun registeredListingRequiresAsyncAndQueriesOnlyOffThread() {
        ScopedReadWorker().use { worker ->
            val bridge = bridge(worker)
            assertEquals(RemoteError.CAPABILITY_OFF, decode(bridge.handle(line(), caller)).error?.category)
            assertEquals(0, queries.get())
            val reply = LinkedBlockingQueue<String>()
            bridge.handleAsync(line(), caller, refreshCaller = { caller }) { reply.add(it) }
            val message = decode(requireNotNull(reply.poll(5, TimeUnit.SECONDS)))
            assertTrue(message.ok)
            assertEquals(1, queries.get())
            assertNotEquals(Thread.currentThread().name, queryThread.get())
            assertEquals(null, reply.poll(100, TimeUnit.MILLISECONDS))
        }
    }

    @Test fun failsClosedIfInstalledCallerChangesBeforeOrAfterQuery() {
        for (changeAfterQuery in listOf(false, true)) {
            ScopedReadWorker().use { worker ->
                val bridge = bridge(worker)
                val refreshes = AtomicInteger()
                val before = queries.get()
                val reply = LinkedBlockingQueue<String>()
                bridge.handleAsync(line(), caller, refreshCaller = {
                    if (changeAfterQuery && refreshes.incrementAndGet() == 1) caller else null
                }) { reply.add(it) }
                val message = decode(requireNotNull(reply.poll(5, TimeUnit.SECONDS)))
                assertFalse(message.ok)
                assertEquals(RemoteError.UNAUTHORIZED, message.error?.category)
                assertEquals(null, message.result)
                assertEquals(if (changeAfterQuery) before + 1 else before, queries.get())
            }
        }
    }

    @Test fun lateGrantRefusalDiscardsMetadata() {
        ScopedReadWorker().use { worker ->
            val reply = LinkedBlockingQueue<String>()
            bridge(worker, allowDelivery = false).handleAsync(line(), caller, refreshCaller = { caller }) { reply.add(it) }
            val message = decode(requireNotNull(reply.poll(5, TimeUnit.SECONDS)))
            assertFalse(message.ok)
            assertEquals(RemoteError.NOT_FOUND, message.error?.category)
            assertEquals(null, message.result)
            assertEquals(1, queries.get())
        }
    }
}
