package com.victorious.extensions

import java.io.InputStream
import java.security.MessageDigest

internal fun boundedDocument(input: InputStream, limit: Int): ByteArray = input.use {
    val data = ByteArray(limit + 1)
    var offset = 0
    while (offset < data.size) {
        val count = it.read(data, offset, data.size - offset)
        if (count == -1) break
        require(count > 0)
        offset += count
    }
    require(offset in 1..limit)
    data.copyOf(offset)
}

internal fun publisherFingerprint(key: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(key).joinToString("") { "%02x".format(it) }

/** Verify exactly the bytes displayed in the current unsigned review, including dependencies. */
internal fun checkPublishers(
    expected: List<Manifest>, pins: Map<String, ByteArray>, files: List<PackageSource>
): List<ReviewItem> {
    require(expected.isNotEmpty() && files.size == expected.size * 2)
    val indexed = files.associateBy { it.filename }
    require(indexed.size == files.size)
    val inputs = files.filterNot { it.filename.endsWith(".sig") }.map { file ->
        val signature = requireNotNull(indexed[file.filename + ".sig"])
        SignedPackage(file.filename, boundedDocument(file.open(), 65536), boundedDocument(signature.open(), 72))
    }
    require(inputs.size == expected.size)
    val host = expected.first().host
    val session = PublisherSession(host) { name, id -> if (name == host) pins[id] else null }
    val reviewed = session.review(inputs)
    require(reviewed.map { it.manifest } == expected) { "Selection changed" }
    return reviewed
}
