package com.victorious.extensions

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.security.MessageDigest
import java.text.Normalizer

sealed interface Content {
    data class Card(val title: String, val source: String) : Content
    data class Theme(val background: String, val foreground: String, val accent: String) : Content
    data class Flow(val steps: List<String>) : Content
}

data class Manifest internal constructor(
    val id: String, val version: String, val name: String, val host: String,
    val requests: List<String>, val requires: Map<String, String>,
    val content: Content, val sha256: String
)

/** The supplier is invoked once per input. The SDK closes the returned stream. */
class PackageSource(val filename: String, val open: () -> InputStream)

/** Review only. Neither declarations nor digests confer trust or authority. */
object VictorExtensions {
    private val ids = Regex("[a-z][a-z0-9-]{0,31}(\\.[a-z][a-z0-9-]{0,31}){1,3}")
    private val versions = Regex("(0|[1-9][0-9]{0,5})(\\.(0|[1-9][0-9]{0,5})){2}")
    private val colors = Regex("#[0-9a-fA-F]{6}")
    private val hosts = mapOf(
        "VictorRoot" to setOf("toolbox.summary", "modules.summary"),
        "VictorFiles" to setOf("archive.summary", "selection.summary"),
        "VictorSuite" to setOf("toolbox.summary", "plugins.summary")
    )

    /** Throws IllegalArgumentException for invalid packages and IOException for read failures. */
    @Throws(IOException::class)
    fun review(host: String, sources: List<PackageSource>): List<Manifest> {
        require(host in hosts && sources.size in 1..128) { "Invalid host or package count" }
        val packages = sortedMapOf<String, Manifest>()
        for (source in sources) {
            val manifest = read(source, host)
            require(packages.put(manifest.id, manifest) == null) { "Duplicate package ID" }
        }
        val ordered = linkedMapOf<String, Manifest>()
        val active = mutableSetOf<String>()
        fun visit(item: Manifest) {
            if (item.id in ordered) return
            require(active.add(item.id)) { "Dependency cycle at " + item.id }
            for ((id, version) in item.requires.toSortedMap()) {
                val dep = requireNotNull(packages[id]) { "Missing dependency " + id }
                require(dep.version == version) { "Version mismatch for " + id }
                visit(dep)
            }
            active.remove(item.id)
            ordered[item.id] = item
        }
        packages.values.forEach { visit(it) }
        return ordered.values.toList()
    }

    private fun read(source: PackageSource, host: String): Manifest {
        val bytes = ByteArray(65537)
        var size = 0
        source.open().use { input ->
            while (size < bytes.size) {
                val count = input.read(bytes, size, bytes.size - size)
                if (count == -1) break
                if (count <= 0) throw IOException("Stream made no progress")
                size += count
            }
        }
        require(size in 1..65536) { "Package must contain 1–65536 bytes" }
        val doc = try {
            val text = bytes.decodeToString(0, size, throwOnInvalidSequence = true)
            require(!text.startsWith('\uFEFF')) { "Unexpected BOM" }
            JsonReader(StringReader(text)).use { reader ->
                reader.strictness = Strictness.STRICT
                val root = reader.value(0)
                require(reader.peek() == JsonToken.END_DOCUMENT) { "Trailing data" }
                root.fields()
            }
        } catch (e: IOException) {
            throw IllegalArgumentException("Invalid UTF-8 or JSON", e)
        }
        require(doc.keys == setOf("schema","kind","id","version","name","host","requests","requires","content"))
        require(doc["schema"] == 1 && doc["host"] == host) { "Schema or host mismatch" }
        val id = doc.string("id").also { require(ids.matches(it)) }
        val version = doc.string("version").also { require(versions.matches(it)) }
        val name = doc.label("name")
        val requests = doc["requests"].strings()
        require(hosts.getValue(host).containsAll(requests)) { "Unsupported capability" }
        val deps = doc["requires"].fields().mapValues { (key, value) ->
            require(key != id && ids.matches(key) && value is String && versions.matches(value))
            value
        }
        require(deps.size <= 16)
        val content = doc["content"].fields()
        val suffix = source.filename.substringAfterLast('.', "")
        val payload = when (suffix) {
            "vtheme" -> {
                require(doc["kind"] == "theme" && requests.isEmpty())
                require(content.keys == setOf("background","foreground","accent"))
                fun color(key: String) = content.string(key).also { require(colors.matches(it)) }
                Content.Theme(color("background"), color("foreground"), color("accent"))
            }
            "vext" -> {
                require(doc["kind"] == "extension" && content.keys == setOf("title","source"))
                val key = content.string("source")
                require(requests == listOf(key))
                Content.Card(content.label("title"), key)
            }
            "vflow" -> {
                require(doc["kind"] == "flow" && content.keys == setOf("steps"))
                val steps = content["steps"].strings()
                require(steps.isNotEmpty() && steps.toSet() == requests.toSet())
                Content.Flow(steps)
            }
            else -> throw IllegalArgumentException("Unsupported file type")
        }
        val hash = MessageDigest.getInstance("SHA-256").apply { update(bytes, 0, size) }
        return Manifest(id, version, name, host, requests, deps, payload,
            hash.digest().joinToString("") { "%02x".format(it) })
    }

    private fun JsonReader.value(depth: Int): Any {
        require(depth <= 3) { "Excessive nesting" }
        return when (peek()) {
            JsonToken.BEGIN_OBJECT -> {
                beginObject()
                val fields = linkedMapOf<String, Any>()
                while (hasNext()) {
                    val key = nextName()
                    require(fields.size < 16 && key !in fields) { "Duplicate field or too many keys" }
                    fields[key] = value(depth + 1)
                }
                endObject()
                fields
            }
            JsonToken.BEGIN_ARRAY -> {
                beginArray()
                val entries = mutableListOf<Any>()
                while (hasNext()) {
                    require(entries.size < 8)
                    entries.add(value(depth + 1))
                }
                endArray()
                entries
            }
            JsonToken.NUMBER -> { require(nextString() == "1"); 1 }
            JsonToken.STRING -> nextString()
            else -> throw IllegalArgumentException("Unsupported JSON value")
        }
    }

    private fun Any?.fields(): Map<String, Any> {
        require(this is Map<*, *>)
        return entries.associate { (k, v) -> require(k is String); k to requireNotNull(v) }
    }

    private fun Any?.strings(): List<String> {
        require(this is List<*> && size == toSet().size)
        return map { require(it is String); it }
    }

    private fun Map<String, Any>.string(key: String) = requireNotNull(this[key] as? String)

    private fun Map<String, Any>.label(key: String): String {
        val text = string(key)
        require(text.codePointCount(0, text.length) in 1..80 && text.trim() == text)
        require(Normalizer.isNormalized(text, Normalizer.Form.NFC))
        var index = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            val category = Character.getType(cp)
            require(cp == 32 || category in 1..11 || category in 20..30) { "Invisible label character" }
            index += Character.charCount(cp)
        }
        return text
    }
}
