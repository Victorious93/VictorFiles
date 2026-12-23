package com.victorious.extensions

import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import org.junit.Test
import org.junit.Assert.*

class PublisherReviewTest {
    private val keys = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()
    private val raw = """{"schema":1,"kind":"theme","id":"demo.sky","version":"1.0.0","name":"Sky","host":"VictorRoot","requests":[],"requires":{},"content":{"background":"#000000","foreground":"#ffffff","accent":"#abcdef"}}""".toByteArray()
    private fun signed(bytes: ByteArray): List<PackageSource> {
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(keys.private)
        signer.update("VictorExtensions/v1\u0000".toByteArray())
        signer.update(bytes)
        val sig = signer.sign()
        return listOf(PackageSource("sky.vtheme") { bytes.inputStream() },
            PackageSource("sky.vtheme.sig") { sig.inputStream() })
    }
    private val sources = signed(raw)
    private val items = VictorExtensions.review("VictorRoot", sources.take(1))
    private val pins = mapOf("demo.sky" to keys.public.encoded)

    @Test fun verifiesSelectedPublisher() {
        val result = checkPublishers(items, pins, sources.reversed()).single()
        assertEquals(publisherFingerprint(keys.public.encoded), result.publisherSha256)
        assertEquals(items.single(), result.manifest)
    }

    @Test fun rejectsReplacementEvenWhenValidlySigned() {
        assertTrue(runCatching { checkPublishers(items, pins, signed(raw + 32.toByte())) }.isFailure)
    }

    @Test fun rejectsUntrustedMissingOrChangedInputs() {
        assertTrue(runCatching { checkPublishers(items, emptyMap(), sources) }.isFailure)
        assertTrue(runCatching { checkPublishers(items, pins, sources.take(1)) }.isFailure)
        assertTrue(runCatching { checkPublishers(items, pins, listOf(sources.first(), sources.first())) }.isFailure)
        val mixed = listOf(sources.first(), signed(raw + 32.toByte()).last())
        assertTrue(runCatching { checkPublishers(items, pins, mixed) }.isFailure)
        assertTrue(runCatching { boundedDocument(ByteArray(73).inputStream(), 72) }.isFailure)
    }
}
