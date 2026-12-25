package com.victorious.extensions

import java.util.Collections
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.X509EncodedKeySpec

class SignedPackage(val filename: String, val bytes: ByteArray, val signature: ByteArray)

/** Only instances returned by this session are eligible for approval. */
class ReviewItem internal constructor(val manifest: Manifest, val publisherSha256: String)

/**
 * A host owns one session per review screen. Trust lookup must be local, host-controlled
 * and keyed by both host and package ID. The package never supplies its own trust anchor.
 */
class PublisherSession(
    private val host: String,
    private val trustedKey: (host: String, id: String) -> ByteArray?
) {
    private data class Entry(val key: ByteArray, val requested: Set<String>)
    private val current = mutableMapOf<ReviewItem, Entry>()
    private val pending = mutableSetOf<Pair<ReviewItem, String>>()

    @Synchronized
    fun clear() {
        pending.clear()
        current.clear()
    }

    /** A failed replacement invalidates the previous batch too. Run on an IO worker. */
    @Synchronized
    fun review(packages: List<SignedPackage>): List<ReviewItem> {
        clear()
        require(packages.size in 1..128)
        val inputs = packages.map {
            require(it.bytes.size in 1..65536 && it.signature.size in 1..72)
            SignedPackage(it.filename, it.bytes.copyOf(), it.signature.copyOf())
        }
        val manifests = VictorExtensions.review(host, inputs.map { input ->
            PackageSource(input.filename) { input.bytes.inputStream() }
        })
        val byDigest = inputs.associateBy { fingerprint(it.bytes) }
        val verified = manifests.associate { manifest ->
            val input = byDigest.getValue(manifest.sha256)
            val pin = requireNotNull(trustedKey(host, manifest.id)) { "Untrusted package ID" }.copyOf()
            verify(pin, input)
            val content = when (val value = manifest.content) {
                is Content.Flow -> Content.Flow(Collections.unmodifiableList(value.steps))
                else -> value
            }
            val item = ReviewItem(manifest.copy(
                requests = Collections.unmodifiableList(manifest.requests),
                requires = Collections.unmodifiableMap(manifest.requires),
                content = content
            ), fingerprint(pin))
            item to Entry(pin, manifest.requests.toSet())
        }
        current.putAll(verified)
        return verified.keys.toList()
    }

    // Any missing or rotated dependency key invalidates the whole reviewed graph.
    private fun valid(item: ReviewItem, capability: String): Boolean {
        if (current[item]?.requested?.contains(capability) != true) return false
        val unchanged = try {
            current.all { (review, entry) ->
                entry.key.contentEquals(trustedKey(host, review.manifest.id))
            }
        } catch (_: Exception) {
            false
        }
        if (!unchanged) clear()
        return unchanged
    }

    /** Call only from the host's explicit confirmation UI. Repeated approval never stacks. */
    @Synchronized
    fun approveOnce(item: ReviewItem, capability: String): Boolean =
        valid(item, capability) && pending.add(item to capability)

    @Synchronized
    fun revoke(item: ReviewItem, capability: String): Boolean = pending.remove(item to capability)

    /** Check immediately before use. No code, permissions or platform actions run here. */
    @Synchronized
    fun consume(item: ReviewItem, capability: String): Boolean =
        valid(item, capability) && pending.remove(item to capability)

    private fun fingerprint(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun verify(pin: ByteArray, input: SignedPackage) {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(pin)) as ECPublicKey
        val params = AlgorithmParameters.getInstance("EC").apply {
            init(ECGenParameterSpec("secp256r1"))
        }.getParameterSpec(ECParameterSpec::class.java)
        val actual = key.params
        require(actual.curve == params.curve && actual.generator == params.generator &&
            actual.order == params.order && actual.cofactor == params.cofactor) { "Expected P-256" }
        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(key)
        verifier.update("VictorExtensions/v1\u0000".toByteArray(Charsets.US_ASCII))
        verifier.update(input.bytes)
        require(verifier.verify(input.signature)) { "Publisher signature failed" }
    }
}
