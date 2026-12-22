package ai.victorious.filemanager.core.fleet

import ai.victorious.filemanager.core.priv.ShizukuState
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Honest Phase 1 fleet stub. Never claims LIVE control. Never requires
 * DroidCommand AI. Fleet class is EXTERNAL_NODE.
 *
 * Gating order (see docs/FLEET_BRIDGE.md):
 * 1. envelope parse / protocol_major / target node
 * 2. caller identity ([CallerPolicy]) -> unauthorized_caller
 * Frozen v1 envelope ops are routed to [EnvelopeExecutor] first (own gating/error codes).
 * 3. external-control toggle -> external_control_disabled, except the
 *    read-only capabilities.get / status which answer with enabled:false
 */
class BridgeExecutor(
    private val nodeId: String,
    private val version: String = APP_VERSION,
    private val policy: CallerPolicy = CallerPolicy(),
    private val externalControlEnabled: () -> Boolean = { false },
    packageName: String = APPLICATION_ID,
    private val clock: () -> Long = System::currentTimeMillis,
    shizukuState: () -> ShizukuState? = { null },
    replayGuard: ReplayGuard = ReplayGuard(),
    confirmation: RemoteConfirmation = RemoteConfirmation.NEVER,
    extraOps: List<NodeOp> = emptyList(),
    configBackup: NodeConfigBackup? = null,
    configRemoteAllowed: Boolean = false,
    confirmationBroker: ConfirmationBroker? = null,
    media: ai.victorious.filemanager.core.media.pro.MediaRemote? = null,
    private val scopedReads: ScopedReadWorker? = null,
    private val scopedDeliveryAllowed: ((String, CallerDecision, JsonObject, JsonObject) -> Boolean)? = null,
) {
    /** Frozen fleet envelope v1 (capabilities.get, remote.command, macro.*, node.status.get). */
    val envelope = EnvelopeExecutor(
        nodeId = nodeId,
        packageName = packageName,
        policy = policy,
        externalControlEnabled = externalControlEnabled,
        clock = clock,
        shizukuState = shizukuState,
        replay = replayGuard,
        confirmation = confirmation,
        extraOps = extraOps,
        configBackup = configBackup,
        configRemoteAllowed = configRemoteAllowed,
        broker = confirmationBroker,
        media = media,
        legacyStatus = { status(externalControlEnabled()) },
    )

    /**
     * Messenger entry point. Identical to [handle] except that v1 requests needing on-device
     * confirmation are held (see [ConfirmationBroker]); [reply] is invoked exactly once.
     */
    fun handleAsync(
        requestLine: String, caller: CallerIdentity?,
        refreshCaller: (() -> CallerIdentity?)? = null, reply: (String) -> Unit,
    ) {
        val request = runCatching { bridgeJson.decodeFromString<BridgeRequest>(requestLine.trim()) }.getOrNull()
        if (request == null || request.protocolMajor != BRIDGE_PROTOCOL_MAJOR || request.operation !in EnvelopeOp.ROUTED) {
            reply(handle(requestLine, caller)); return
        }
        val action = scopedReadAction(request)
        val worker = scopedReads
        if (action != null && worker != null) {
            handleScopedRead(request, action, caller, refreshCaller, worker, reply)
            return
        }
        envelope.handleAsync(request, caller) { out ->
            reply(if (out.ok) ok(request.requestId, out.result!!) else fail(request.requestId, out.category!!, out.message.orEmpty()))
        }
    }

    private fun scopedReadAction(request: BridgeRequest): String? {
        if (request.operation != EnvelopeOp.REMOTE_COMMAND) return null
        val action = request.parameters["actionRef"] as? JsonPrimitive ?: return null
        return action.content.takeIf {
            action.isString && it in setOf(ScopedMediaGrantDiscovery.OP, ScopedMediaFolderListing.OP, ScopedMediaFolderListing.REVIEW_OP)
        }
    }

    private fun handleScopedRead(
        request: BridgeRequest, action: String, caller: CallerIdentity?,
        refreshCaller: (() -> CallerIdentity?)?, worker: ScopedReadWorker, reply: (String) -> Unit,
    ) {
        if (refreshCaller == null || scopedDeliveryAllowed == null) {
            reply(fail(request.requestId, RemoteError.CAPABILITY_OFF, "scoped read requires live caller and grant checks"))
            return
        }
        val initial = policy.evaluate(caller)
        fun permitted(decision: CallerDecision) =
            decision.allowed && decision.pinnedCertMatched && decision.mayInvoke(action) &&
                decision.sourceNodeRef == initial.sourceNodeRef

        if (!permitted(initial)) {
            reply(fail(request.requestId, if (initial.notPaired) RemoteError.NOT_PAIRED else RemoteError.UNAUTHORIZED, "pinned caller required"))
            return
        }
        if (!externalControlEnabled()) {
            reply(fail(request.requestId, RemoteError.EXTERNAL_CONTROL_DISABLED, "External control is off."))
            return
        }
        val env = try {
            EnvelopeCodec.parse(request.operation, request.requestId, request.parameters)
        } catch (e: EnvelopeException) {
            reply(fail(request.requestId, e.category, e.message.orEmpty()))
            return
        }
        val now = clock()
        if (EnvelopeClock.check(env, now) != null) {
            reply(fail(request.requestId, RemoteError.EXPIRED, "scoped read expired"))
            return
        }
        // The provider budget is bounded by both the caller timeout and envelope lifetime.
        // EnvelopeClock has already checked freshness; no secret data is used in the timer.
        val remaining = env.timestampMs + env.ttlMs - now
        if (remaining <= 0 || request.timeoutMs <= 0) {
            reply(fail(request.requestId, RemoteError.EXPIRED, "scoped read expired"))
            return
        }
        val budget = minOf(remaining, request.timeoutMs.toLong(), ScopedReadWorker.MAX_READ_MS)
        val accepted = worker.submit(budget, work = { cancellation ->
            val current = refreshCaller()
            if (!permitted(policy.evaluate(current))) {
                fail(request.requestId, RemoteError.UNAUTHORIZED, "caller changed")
            } else {
                val out = envelope.handle(request, current, cancellation)
                val finalCaller = policy.evaluate(refreshCaller())
                val mayDeliver = out.ok && permitted(finalCaller) && !cancellation.isCancelled &&
                    scopedDeliveryAllowed.invoke(action, finalCaller, env.params, out.result!!)
                when {
                    !permitted(finalCaller) -> fail(request.requestId, RemoteError.UNAUTHORIZED, "caller changed")
                    !externalControlEnabled() -> fail(request.requestId, RemoteError.EXTERNAL_CONTROL_DISABLED, "External control is off.")
                    cancellation.isCancelled || EnvelopeClock.check(env, clock()) != null ->
                        fail(request.requestId, RemoteError.EXPIRED, "scoped read expired")
                    out.ok && !mayDeliver -> fail(request.requestId, RemoteError.NOT_FOUND, "scoped read unavailable")
                    out.ok -> ok(request.requestId, out.result!!)
                    else -> fail(request.requestId, out.category!!, out.message.orEmpty())
                }
            }
        }, reply = { completion ->
            reply(when (completion) {
                is ScopedReadWorker.Completion.Completed -> completion.response
                ScopedReadWorker.Completion.Expired -> fail(request.requestId, RemoteError.EXPIRED, "scoped read timed out or cancelled")
                ScopedReadWorker.Completion.Failed -> fail(request.requestId, RemoteError.INTERNAL, "scoped read failed")
            })
        })
        if (!accepted) reply(fail(request.requestId, RemoteError.INTERNAL, "scoped read busy; retry later"))
    }

    fun handle(requestLine: String, caller: CallerIdentity?): String {
        if (requestLine.isBlank()) {
            return fail(null, ErrorCategory.MALFORMED, "empty request")
        }
        val request = try {
            bridgeJson.decodeFromString<BridgeRequest>(requestLine.trim())
        } catch (t: Throwable) {
            return fail(null, ErrorCategory.MALFORMED, t.message ?: "malformed JSON")
        }
        if (request.protocolMajor != BRIDGE_PROTOCOL_MAJOR) {
            return fail(
                request.requestId,
                ErrorCategory.PROTOCOL,
                "unsupported protocol_major ${request.protocolMajor}; this stub speaks $BRIDGE_PROTOCOL_MAJOR",
            )
        }
        if (request.operation in EnvelopeOp.ROUTED) {
            if (scopedReads != null && scopedReadAction(request) != null) {
                return fail(request.requestId, RemoteError.CAPABILITY_OFF, "scoped read requires async transport")
            }
            val out = envelope.handle(request, caller)
            return if (out.ok) ok(request.requestId, out.result!!) else fail(request.requestId, out.category!!, out.message.orEmpty())
        }
        if (request.targetNodeId.isNotBlank() && request.targetNodeId != nodeId) {
            return fail(
                request.requestId,
                ErrorCategory.BAD_PARAMETERS,
                "wrong node: this VictorFiles node is $nodeId",
            )
        }
        val decision = policy.evaluate(caller)
        if (!decision.allowed) {
            return fail(request.requestId, ErrorCategory.UNAUTHORIZED_CALLER, decision.reason)
        }
        if (!decision.mayInvoke(request.operation)) {
            return fail(request.requestId, ErrorCategory.UNAUTHORIZED_CALLER, "caller ${decision.matchedPackage} may not invoke '${request.operation}'")
        }
        val enabled = externalControlEnabled()
        if (!enabled && request.operation != BridgeOp.CAPABILITIES && request.operation != BridgeOp.STATUS) {
            return fail(
                request.requestId,
                ErrorCategory.EXTERNAL_CONTROL_DISABLED,
                "External control is off. Enable it in VictorFiles Settings.",
            )
        }
        return when (request.operation) {
            BridgeOp.CAPABILITIES -> ok(request.requestId, capabilities(enabled, decision.matchedPackage))
            BridgeOp.STATUS -> ok(request.requestId, status(enabled))
            BridgeOp.LIST -> ok(request.requestId, listStub(request.parameters))
            else -> fail(
                request.requestId,
                ErrorCategory.UNKNOWN_OPERATION,
                "stub does not implement '${request.operation}' and will not pretend LIVE control",
            )
        }
    }

    private fun capabilities(enabled: Boolean, callerPackage: String?): JsonObject = buildJsonObject {
        put("protocol_major", JsonPrimitive(BRIDGE_PROTOCOL_MAJOR))
        put("node_kind", JsonPrimitive("android-host-app"))
        put("app", JsonPrimitive("victorious-filemanager"))
        put("app_version", JsonPrimitive(version))
        put("node_id", JsonPrimitive(nodeId))
        put("live", JsonPrimitive(false))
        put("mode", JsonPrimitive("stub"))
        put("dca_required", JsonPrimitive(false))
        put("fleet_class", JsonPrimitive(FLEET_CLASS))
        put("enabled", JsonPrimitive(enabled))
        put("caller_package", JsonPrimitive(callerPackage ?: ""))
        put("cert_pinning", JsonPrimitive(policy.pinningEnabled))
        put(
            "operations",
            JsonArray(
                listOf(
                    opJson(BridgeOp.CAPABILITIES, "read", stub = false),
                    opJson(BridgeOp.STATUS, "read", stub = false),
                    opJson(BridgeOp.LIST, "read", stub = true),
                ),
            ),
        )
    }

    private fun status(enabled: Boolean): JsonObject = buildJsonObject {
        put("id", JsonPrimitive(APP_ID))
        put("version", JsonPrimitive(version))
        put("application_id", JsonPrimitive(APPLICATION_ID))
        put("live", JsonPrimitive(false))
        put("mode", JsonPrimitive("stub"))
        put("dca_required", JsonPrimitive(false))
        put("fleet_class", JsonPrimitive(FLEET_CLASS))
        put("enabled", JsonPrimitive(enabled))
        put(
            "message",
            JsonPrimitive(
                "Standalone file manager. Works without DroidCommand AI. " +
                    "This Messenger stub is not LIVE fleet control.",
            ),
        )
    }

    private fun listStub(parameters: JsonObject): JsonObject {
        val path = parameters["path"]?.let { if (it is JsonPrimitive) it.content else null }
        return buildJsonObject {
            put("live", JsonPrimitive(false))
            put("mode", JsonPrimitive("stub"))
            put("path", JsonPrimitive(path ?: ""))
            put("entries", JsonArray(emptyList()))
            put(
                "message",
                JsonPrimitive(
                    "Remote listing is a stub and does not expose device files. Use the VictorFiles UI.",
                ),
            )
        }
    }

    private fun opJson(name: String, tier: String, stub: Boolean) = buildJsonObject {
        put("name", JsonPrimitive(name))
        put("tier", JsonPrimitive(tier))
        put("stub", JsonPrimitive(stub))
    }

    private fun ok(requestId: String?, result: JsonObject): String =
        bridgeJson.encodeToString(
            BridgeResponse(
                protocolMajor = BRIDGE_PROTOCOL_MAJOR,
                requestId = requestId,
                nodeId = nodeId,
                ok = true,
                result = result,
                error = null,
            ),
        )

    private fun fail(requestId: String?, category: String, message: String): String =
        bridgeJson.encodeToString(
            BridgeResponse(
                protocolMajor = BRIDGE_PROTOCOL_MAJOR,
                requestId = requestId,
                nodeId = nodeId,
                ok = false,
                result = null,
                error = BridgeErrorBody(category, message),
            ),
        )
}
