package ai.victorious.filemanager.core.fleet

import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Scope
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Use
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/** Exercises the actual bridge envelope with synthetic grants; no provider or user files. */
class ScopedMediaGrantDiscoveryTest {
    private val pkg = "ai.droidcommand.app"
    private val debugPkg = "ai.droidcommand.app.debug"
    private val cert = "aa".repeat(32)
    private val alternate = "bb".repeat(32)
    private val scope = Scope("bot-a", "conversation-a")
    private val policy = CallerPolicy(certPins = mapOf(pkg to setOf(cert, alternate), debugPkg to setOf(cert)))
    private fun identity(packageName: String = pkg, digest: String = cert) =
        CallerIdentity(42, listOf(packageName), mapOf(packageName to listOf(digest)))

    private var mono = 1L
    private var wall = 1_760_920_000_000L
    private var enabled = true
    private var readable = true
    private var permissionChecks = 0
    private var onReadability: () -> Unit = {}
    private var nonce = 0
    private val grants = ScopedMediaFolderGrants<String>({ mono }) {
        permissionChecks++
        onReadability()
        readable
    }
    private val bridge = executor(policy)
    private val id = register()

    private fun executor(callerPolicy: CallerPolicy) = BridgeExecutor(
        "fm-test",
        policy = callerPolicy,
        externalControlEnabled = { enabled },
        clock = { wall },
        extraOps = listOf(ScopedMediaGrantDiscovery.op(grants)),
    )

    private fun register(
        s: Scope = scope,
        who: CallerIdentity = identity(),
        uses: Set<Use> = setOf(Use.BROWSE_METADATA),
        ttl: Long = 20,
    ): UUID = requireNotNull(grants.registerPickedTree(policy.evaluate(who), s, uses, "private-tree-fixture", ttl))

    private fun args(s: Scope = scope) = JsonObject(mapOf(
        "botId" to JsonPrimitive(s.botId),
        "conversationId" to JsonPrimitive(s.conversationId),
    ))

    private fun request(
        a: JsonObject = args(),
        op: String = EnvelopeOp.REMOTE_COMMAND,
        ts: Long = wall,
        extra: Map<String, JsonElement> = emptyMap(),
    ): String {
        val p = JsonObject(mapOf<String, JsonElement>(
            "actionRef" to JsonPrimitive(ScopedMediaGrantDiscovery.OP),
            "args" to a,
            "timestampMs" to JsonPrimitive(ts),
            "ttlMs" to JsonPrimitive(10_000),
            "nonce" to JsonPrimitive("%032x".format(++nonce)),
        ) + extra)
        return bridgeJson.encodeToString(BridgeRequest.serializer(), BridgeRequest(
            requestId = "scope-$nonce", targetNodeId = "fm-test", operation = op, parameters = p,
        ))
    }

    private fun call(line: String = request(), who: CallerIdentity? = identity(), via: BridgeExecutor = bridge): BridgeResponse =
        bridgeJson.decodeFromString(BridgeResponse.serializer(), via.handle(line, who))

    private fun ids(r: BridgeResponse): List<String> {
        assertTrue("expected discovery success: ${r.error}", r.ok)
        val result = requireNotNull(r.result)
        assertEquals(setOf("grantIds"), result.keys)
        return requireNotNull(result["grantIds"]).jsonArray.map { it.jsonPrimitive.content }
    }

    private fun error(category: String, r: BridgeResponse) {
        assertFalse(r.ok)
        assertEquals(category, r.error?.category)
    }

    @Test fun returnsOnlyExactLiveBrowseGrantIds() {
        val otherBot = register(scope.copy(botId = "bot-b"))
        val otherConversation = register(scope.copy(conversationId = "conversation-b"))
        val alternatePin = register(who = identity(digest = alternate))
        val debugGrant = register(who = identity(debugPkg))
        register(uses = setOf(Use.PREPARE_REVIEWED_ATTACHMENT))
        assertEquals(listOf(id.toString()), ids(call()))
        assertEquals(listOf(otherBot.toString()), ids(call(request(args(scope.copy(botId = "bot-b"))))))
        assertEquals(listOf(otherConversation.toString()), ids(call(request(args(scope.copy(conversationId = "conversation-b"))))))
        assertEquals(listOf(alternatePin.toString()), ids(call(who = identity(digest = alternate))))
        assertEquals(listOf(debugGrant.toString()), ids(call(who = identity(debugPkg))))
        assertEquals(emptyList<String>(), ids(call(request(args(Scope("missing", "missing"))))))
    }

    @Test fun neverDisclosesGrantAfterRevocationExpiryOrAndroidPermissionLoss() {
        val expired = register(ttl = 1)
        mono = 2
        assertEquals(listOf(id.toString()), ids(call()))
        assertEquals(null, grants.resolve(expired, policy.evaluate(identity()), scope, Use.BROWSE_METADATA))
        val revoked = register()
        grants.revoke(revoked)
        assertEquals(listOf(id.toString()), ids(call()))
        readable = false
        assertEquals(emptyList<String>(), ids(call()))
        readable = true
        assertEquals(emptyList<String>(), ids(call()))
    }

    @Test fun grantExpiryOrRevocationObservedDuringPermissionCheckDiscardsId() {
        onReadability = { mono = 21 }
        assertEquals(emptyList<String>(), ids(call()))
        onReadability = {}
        val next = register()
        onReadability = { grants.revoke(next) }
        assertEquals(emptyList<String>(), ids(call()))
    }

    @Test fun rejectsUnpinnedMismatchedUnresolvedAndDisabledCallersBeforeGrantReads() {
        val before = permissionChecks
        error(RemoteError.UNAUTHORIZED, call(via = executor(CallerPolicy())))
        error(RemoteError.UNAUTHORIZED, call(who = identity(digest = "cc".repeat(32))))
        assertFalse(call(who = null).ok)
        enabled = false
        error(RemoteError.EXTERNAL_CONTROL_DISABLED, call())
        assertEquals(before, permissionChecks)
    }

    @Test fun refusesMalformedScopeAndRequestSuppliedIdentityOrPath() {
        val before = permissionChecks
        error(RemoteError.INVALID_PARAMETERS, call(request(JsonObject(emptyMap()))))
        error(RemoteError.INVALID_PARAMETERS, call(request(JsonObject(args() + ("botId" to JsonPrimitive(12))))))
        error(RemoteError.INVALID_PARAMETERS, call(request(JsonObject(args() + ("conversationId" to JsonPrimitive("bad id"))))))
        error(RemoteError.INVALID_PARAMETERS, call(request(JsonObject(args() + ("caller" to JsonPrimitive(pkg))))))
        error(RemoteError.INVALID_PARAMETERS, call(request(JsonObject(args() + ("path" to JsonPrimitive("/private"))))))
        assertEquals(before, permissionChecks)
    }

    @Test fun rejectsReplayAndExpiredRequestsBeforeGrantReads() {
        val line = request()
        assertEquals(listOf(id.toString()), ids(call(line)))
        val before = permissionChecks
        error(RemoteError.REPLAY_DETECTED, call(line))
        error(RemoteError.EXPIRED, call(request(ts = wall - 120_001)))
        assertEquals(before, permissionChecks)
    }

    @Test fun dropsResultIfExternalControlIsSwitchedOffOrEnvelopeExpiresDuringDiscovery() {
        onReadability = { enabled = false }
        error(RemoteError.EXTERNAL_CONTROL_DISABLED, call())
        enabled = true
        onReadability = { wall += 10_001 }
        error(RemoteError.EXPIRED, call())
    }

    @Test fun refusesMacroStepAndMacroRunIncludingDryRunWithoutReadingGrants() {
        val before = permissionChecks
        error(RemoteError.INVALID_PARAMETERS, call(request(op = EnvelopeOp.MACRO_STEP)))
        val steps = JsonArray(listOf(JsonObject(mapOf(
            "op" to JsonPrimitive(ScopedMediaGrantDiscovery.OP), "params" to args(),
        ))))
        for (dryRun in listOf(false, true)) {
            val response = call(request(op = EnvelopeOp.MACRO_RUN, extra = mapOf(
                "steps" to steps, "dryRun" to JsonPrimitive(dryRun),
            )))
            assertTrue(response.ok)
            val step = requireNotNull(response.result?.get("steps")).jsonArray.single().jsonObject
            assertEquals("error", step["status"]?.jsonPrimitive?.content)
            assertEquals(RemoteError.INVALID_PARAMETERS, step["error"]?.jsonObject?.get("category")?.jsonPrimitive?.content)
        }
        assertEquals(before, permissionChecks)
    }
}
