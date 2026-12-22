package ai.victorious.filemanager.core.fleet

import ai.victorious.filemanager.core.fleet.ScopedFolderMetadata.Row
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Scope
import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants.Use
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

/** Actual envelope exercised with synthetic provider data; no Android registration or real files. */
class ScopedMediaFolderListingTest {
    private val pkg = "ai.droidcommand.app"
    private val cert = "11".repeat(32)
    private val otherCert = "22".repeat(32)
    private val scope = Scope("bot-a", "conversation-a")
    private val policy = CallerPolicy(certPins = mapOf(pkg to setOf(cert, otherCert)))
    private fun identity(hash: String = cert) = CallerIdentity(42, listOf(pkg), mapOf(pkg to listOf(hash)))
    private val actor = policy.evaluate(identity())
    private var wall = 1_760_920_000_000L
    private var mono = 1L
    private var enabled = true
    private var readable = true
    private var permissionCheck: () -> Unit = {}
    private var queried = 0
    private var fileReads = 0
    private var content: ByteArray? = null
    private var onRead: () -> Unit = {}
    private var nonce = 0
    private var afterQuery: () -> Unit = {}
    private var supported = true
    private var rows = listOf(Row("provider-folder", "Photos", true),
        Row("provider-file", "Image.png", false), Row("outside", "Private", false))
    private val grants = ScopedMediaFolderGrants<String>({ mono }) {
        permissionCheck()
        readable
    }

    private val provider = object : ScopedFolderMetadata.Provider<String> {
        override fun rootId(tree: String) = "provider-root"
        override fun supportsContainment(tree: String) = supported
        override fun isDescendant(tree: String, parentId: String, childId: String) =
            parentId == "provider-root" && (childId.startsWith("provider-folder") || childId == "provider-file") ||
                parentId == "provider-folder" && childId == "provider-file"

        override fun children(tree: String, parentId: String, limit: Int, cancellation: FolderReadCancellation): List<Row> {
            queried++
            val page = if (parentId == "provider-root") rows.take(limit) else listOf(Row("provider-file", "Nested.png", false))
            afterQuery()
            return page
        }

        override fun readFile(tree: String, providerId: String, expectedName: String, limit: Int, cancellation: FolderReadCancellation): ScopedFolderMetadata.PreparedFile? {
            fileReads++
            onRead()
            return ScopedFolderMetadata.PreparedFile(expectedName, "image/png", content ?: error("unexpected read"))
        }
    }
    private val listing = ScopedMediaFolderListing(grants, provider)
    private val grant = register()
    private val bridge = bridge(policy)

    private fun register(s: Scope = scope): UUID = requireNotNull(
        grants.registerPickedTree(actor, s, setOf(Use.BROWSE_METADATA, Use.PREPARE_REVIEWED_ATTACHMENT, Use.READ_REVIEW_CONTENT), "private-tree", 20L),
    )

    private fun bridge(callerPolicy: CallerPolicy) = BridgeExecutor(
        "fm-test", policy = callerPolicy, externalControlEnabled = { enabled }, clock = { wall },
        extraOps = listOf(listing.op(), listing.reviewOp()),
    )

    private fun args(id: UUID = grant, s: Scope = scope, folder: String? = null): JsonObject {
        val values = mutableMapOf<String, JsonElement>(
            "grantId" to JsonPrimitive(id.toString()),
            "botId" to JsonPrimitive(s.botId),
            "conversationId" to JsonPrimitive(s.conversationId),
        )
        folder?.let { values["folderHandle"] = JsonPrimitive(it) }
        return JsonObject(values)
    }

    private fun request(a: JsonObject = args(), op: String = EnvelopeOp.REMOTE_COMMAND, time: Long = wall, action: String = ScopedMediaFolderListing.OP): String {
        val p = JsonObject(mapOf(
            "actionRef" to JsonPrimitive(action),
            "args" to a,
            "timestampMs" to JsonPrimitive(time),
            "ttlMs" to JsonPrimitive(10_000),
            "nonce" to JsonPrimitive("%032x".format(++nonce)),
        ))
        return bridgeJson.encodeToString(BridgeRequest.serializer(), BridgeRequest(
            requestId = "list-$nonce", targetNodeId = "fm-test", operation = op, parameters = p,
        ))
    }

    private fun call(line: String = request(), who: CallerIdentity? = identity(), via: BridgeExecutor = bridge): BridgeResponse =
        bridgeJson.decodeFromString(BridgeResponse.serializer(), via.handle(line, who))

    private fun ok(response: BridgeResponse): JsonObject {
        assertTrue("expected metadata: ${response.error}", response.ok)
        val result = requireNotNull(response.result)
        assertEquals(setOf("limited", "entries"), result.keys)
        return result
    }

    private fun error(category: String, response: BridgeResponse) {
        assertFalse(response.ok)
        assertEquals(category, response.error?.category)
        assertEquals(null, response.result)
    }

    @Test fun returnsOnlyBoundedMetadataAndNavigatesOpaqueFolder() {
        val result = ok(call())
        val entries = requireNotNull(result["entries"]).jsonArray.map { it.jsonObject }
        assertEquals(listOf("Photos", "Image.png"), entries.map { it["displayName"]?.jsonPrimitive?.content })
        assertEquals(setOf("displayName", "directory", "folderHandle"), entries.first().keys)
        assertEquals(setOf("displayName", "directory"), entries.last().keys)
        val handle = requireNotNull(entries.first()["folderHandle"]).jsonPrimitive.content
        assertEquals(handle, UUID.fromString(handle).toString())
        assertFalse(result.toString().contains("provider-"))
        assertFalse(result.toString().contains("private-tree"))
        val nested = ok(call(request(args(folder = handle))))
        assertEquals("Nested.png", nested["entries"]?.jsonArray?.single()?.jsonObject?.get("displayName")?.jsonPrimitive?.content)
        error(RemoteError.NOT_FOUND, call(request(args(register(), folder = handle))))
        assertEquals(2, queried)
        assertEquals(0, fileReads)
    }

    @Test fun refusesWrongScopeSignerUnpinnedOrUnknownGrantBeforeQuery() {
        error(RemoteError.NOT_FOUND, call(request(args(s = scope.copy(botId = "other")))))
        error(RemoteError.NOT_FOUND, call(request(args(s = scope.copy(conversationId = "other")))))
        error(RemoteError.NOT_FOUND, call(who = identity(otherCert)))
        error(RemoteError.UNAUTHORIZED, call(via = bridge(CallerPolicy())))
        error(RemoteError.NOT_FOUND, call(request(args(UUID.randomUUID()))))
        assertEquals(0, queried)
    }

    @Test fun rejectsPathsProviderIdsNoncanonicalOpaqueIdsAndUnexpectedFields() {
        for ((key, value) in listOf(
            "path" to JsonPrimitive("/private"),
            "folderHandle" to JsonPrimitive("provider-folder"),
            "folderHandle" to JsonPrimitive("1-1-1-1-1"),
            "grantId" to JsonPrimitive(12),
            "caller" to JsonPrimitive(pkg),
            "conversationId" to JsonPrimitive("with space"),
        )) {
            error(RemoteError.INVALID_PARAMETERS, call(request(JsonObject(args() + (key to value)))))
        }
        assertEquals(0, queried)
    }

    @Test fun rejectsDisabledExpiredReplayedAndMacroRequests() {
        enabled = false
        error(RemoteError.EXTERNAL_CONTROL_DISABLED, call())
        enabled = true
        error(RemoteError.EXPIRED, call(request(time = wall - 120_001)))
        error(RemoteError.INVALID_PARAMETERS, call(request(op = EnvelopeOp.MACRO_STEP)))
        assertEquals(0, queried)
        val line = request()
        ok(call(line))
        error(RemoteError.REPLAY_DETECTED, call(line))
        assertEquals(1, queried)
    }

    @Test fun rejectsRevocationExpiryAndPermissionLossDuringProviderQuery() {
        afterQuery = { grants.revoke(grant) }
        error(RemoteError.NOT_FOUND, call())
        val next = register()
        afterQuery = { mono = 21 }
        error(RemoteError.NOT_FOUND, call(request(args(next))))
        val third = register()
        afterQuery = { readable = false }
        error(RemoteError.NOT_FOUND, call(request(args(third))))
        assertEquals(3, queried)
        assertEquals(0, fileReads)
    }

    @Test fun deniesGrantRevokedOrExpiredInsidePermissionCheckBeforeQuery() {
        permissionCheck = { mono = 21 }
        error(RemoteError.NOT_FOUND, call())
        permissionCheck = {}
        val next = register()
        permissionCheck = { grants.revoke(next) }
        error(RemoteError.NOT_FOUND, call(request(args(next))))
        assertEquals(0, queried)
    }

    @Test fun rejectsResultAfterControlOffOrDeadlineAndWhenProviderCannotProveContainment() {
        supported = false
        error(RemoteError.NOT_FOUND, call())
        assertEquals(0, queried)
        supported = true
        afterQuery = { enabled = false }
        error(RemoteError.EXTERNAL_CONTROL_DISABLED, call())
        enabled = true
        afterQuery = { wall += 10_001 }
        error(RemoteError.EXPIRED, call())
        assertEquals(2, queried)
    }

    @Test fun listHasOnePageLimitAndNoLocalPreviewHandles() {
        val local = ScopedFolderMetadata(grants, provider)
        val localFolder = requireNotNull(local.list(grant, actor, scope)?.entries?.first()?.folderHandle)
        error(RemoteError.NOT_FOUND, call(request(args(folder = localFolder.toString()))))
        rows = List(40) { Row("provider-folder-$it", "Folder $it", true) }
        val result = ok(call())
        assertEquals(JsonPrimitive(true), result["limited"])
        assertEquals(32, result["entries"]?.jsonArray?.size)
        assertEquals(0, fileReads)
    }

    private fun selection(id: UUID = grant, flag: JsonPrimitive = JsonPrimitive(true)) =
        JsonObject(args(id) + ("selectAttachments" to flag))

    @Test fun selectionIsExplicitAndNeverOpensContent() {
        val entries = ok(call(request(selection()))).getValue("entries").jsonArray
        assertFalse("attachmentHandle" in entries.first().jsonObject)
        val file = entries.last().jsonObject
        assertEquals(setOf("displayName", "directory", "attachmentHandle"), file.keys)
        val handle = file.getValue("attachmentHandle").jsonPrimitive.content
        assertEquals(handle, UUID.fromString(handle).toString())
        error(RemoteError.NOT_FOUND, call(request(args(folder = handle))))
        assertFalse(ok(call()).toString().contains("attachmentHandle"))
        assertEquals(0, fileReads)
    }

    @Test fun browseOnlyAndInvalidSelectionAreRejectedBeforeQuery() {
        val browse = requireNotNull(grants.registerPickedTree(
            actor, scope, setOf(Use.BROWSE_METADATA), "other-tree", 20L,
        ))
        error(RemoteError.NOT_FOUND, call(request(selection(browse))))
        for (flag in listOf(JsonPrimitive(false), JsonPrimitive("true"), JsonPrimitive(1))) {
            error(RemoteError.INVALID_PARAMETERS, call(request(selection(flag = flag))))
        }
        assertEquals(0, queried)
        assertEquals(0, fileReads)
    }

    private fun selectedArgs(): JsonObject {
        val rows = ok(call(request(selection()))).getValue("entries").jsonArray
        return JsonObject(args() + ("attachmentHandle" to rows.last().jsonObject.getValue("attachmentHandle")))
    }

    private fun review(input: JsonObject) = call(request(input, action = ScopedMediaFolderListing.REVIEW_OP))

    @Test fun returnsOnlyBoundedSelectedContent() {
        val input = selectedArgs()
        content = byteArrayOf(1, 2, 3)
        val result = requireNotNull(review(input).result)
        assertEquals(setOf("displayName", "mime", "attachmentHandle", "data_b64"), result.keys)
        assertEquals(input["attachmentHandle"], result["attachmentHandle"])
        assertEquals(JsonPrimitive("AQID"), result["data_b64"])
        assertEquals(1, fileReads)
    }

    @Test fun rejectsPathsWrongScopesForgottenHandlesAndForeignGrantsBeforeOpening() {
        val input = selectedArgs()
        error(RemoteError.INVALID_PARAMETERS, review(JsonObject(input + ("path" to JsonPrimitive("/private")))))
        error(RemoteError.NOT_FOUND, review(JsonObject(input + ("conversationId" to JsonPrimitive("other")))))
        error(RemoteError.NOT_FOUND, review(JsonObject(input + ("grantId" to JsonPrimitive(register().toString())))))
        listing.forget(grant)
        error(RemoteError.NOT_FOUND, review(input))
        assertEquals(0, fileReads)
    }

    @Test fun oversizeAndRevocationDuringReadSuppressContent() {
        val input = selectedArgs()
        content = ByteArray(128 * 1024 + 1)
        error(RemoteError.NOT_FOUND, review(input))
        content = byteArrayOf(1)
        onRead = { grants.revoke(grant) }
        error(RemoteError.NOT_FOUND, review(input))
        assertEquals(2, fileReads)
    }

    @Test fun selectionDoesNotAuthorizeContent() {
        val id = requireNotNull(grants.registerPickedTree(
            actor, scope, setOf(Use.BROWSE_METADATA, Use.PREPARE_REVIEWED_ATTACHMENT), "selection-tree", 20L,
        ))
        val rows = ok(call(request(selection(id)))).getValue("entries").jsonArray
        val input = JsonObject(args(id) + ("attachmentHandle" to rows.last().jsonObject.getValue("attachmentHandle")))
        error(RemoteError.NOT_FOUND, review(input))
        assertEquals(0, fileReads)
    }
}
