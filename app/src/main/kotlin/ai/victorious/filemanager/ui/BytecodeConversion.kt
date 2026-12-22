package ai.victorious.filemanager.ui

import com.android.dx.command.dexer.Main
import com.googlecode.d2j.dex.Dex2jar
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.*

/** Single-file conversion. Input classes are data only and never loaded. */
internal object BytecodeConversion {
    private const val LIMIT = 8 * 1024 * 1024
    private const val MAX_CLASSES = 2048

    private fun dexCount(bytes: ByteArray): Int {
        require(bytes.size >= 112 && String(bytes, 0, 4, Charsets.US_ASCII) == "dex\n" &&
            String(bytes, 4, 3, Charsets.US_ASCII) in setOf("035","037","038","039") && bytes[7].toInt() == 0) {
            "Expected one DEX file (035, 037, 038 or 039)"
        }
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val count = header.getInt(96)
        require(header.getInt(32) == bytes.size && header.getInt(36) == 112 &&
            count in 1..MAX_CLASSES && header.getInt(100) in 112..(bytes.size - 32 * count)) {
            "Invalid DEX or more than $MAX_CLASSES classes"
        }
        return count
    }

    private fun checkName(name: String) {
        require(name.length in 7..1024 && name.endsWith(".class") &&
            name.none { it == '\\' || it == ':' || it.isISOControl() } &&
            name.split('/').none { it.isEmpty() || it == "." || it == ".." }) { "Invalid JVM class path" }
    }

    private class BoundedBuffer : ByteArrayOutputStream() {
        override fun write(b: ByteArray, off: Int, len: Int) {
            require(len <= 2 * LIMIT - count) { "Translated classes exceed 16 MiB" }
            super.write(b, off, len)
        }
        override fun write(b: Int) {
            require(count < 2 * LIMIT) { "Translated classes exceed 16 MiB" }
            super.write(b)
        }
        fun input() = DataInputStream(ByteArrayInputStream(buf, 0, count))
    }

    // dex-translator 2.4.33 emits big-endian length-prefixed UTF-8 names and class bytes.
    private fun toJar(bytes: ByteArray, target: File) {
        val expected = dexCount(bytes)
        val buffer = BoundedBuffer()
        Dex2jar.from(bytes).doTranslate(buffer)
        val data = buffer.input()
        ZipOutputStream(target.outputStream().buffered()).use { jar ->
            repeat(expected) {
                val length = data.readInt()
                require(length in 1..1018)
                val name = String(ByteArray(length).also { data.readFully(it) }, Charsets.UTF_8) + ".class"
                checkName(name)
                val size = data.readInt()
                require(size in 10..data.available()) { "Incomplete class output" }
                val code = ByteArray(size).also { data.readFully(it) }
                require(ByteBuffer.wrap(code).int == 0xcafebabe.toInt()) { "Invalid JVM output" }
                jar.putNextEntry(ZipEntry(name))
                jar.write(code)
                jar.closeEntry()
            }
            check(data.available() == 0) { "Unexpected class count" }
        }
    }

    private fun toDex(bytes: ByteArray, target: File, cache: File) {
        val clean = File.createTempFile("studio-", ".jar", cache)
        try {
            var count = 0
            var remaining = LIMIT
            ZipInputStream(bytes.inputStream()).use { zip ->
                ZipOutputStream(clean.outputStream().buffered()).use { jar ->
                    val block = ByteArray(8192)
                    var entries = 0
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        require(++entries <= 8192) { "Too many archive entries" }
                        val name = entry.name
                        require(!name.endsWith(".dex", true) && !name.startsWith("META-INF/versions/")) {
                            "Mixed DEX or multi-release archives are unsupported"
                        }
                        val isClass = !entry.isDirectory && name.endsWith(".class")
                        if (isClass) {
                            checkName(name)
                            require(++count <= MAX_CLASSES) { "Too many classes" }
                            val header = ByteArray(8)
                            DataInputStream(zip).readFully(header)
                            remaining -= header.size
                            val view = ByteBuffer.wrap(header)
                            require(view.int == 0xcafebabe.toInt() && view.getShort(6).toInt() in 45..52) {
                                "Use Java 8 or earlier class files"
                            }
                            jar.putNextEntry(ZipEntry(name))
                            jar.write(header)
                        }
                        while (true) {
                            val n = zip.read(block)
                            if (n == -1) break
                            remaining -= n
                            require(remaining >= 0) { "Expanded JAR exceeds 8 MiB" }
                            if (isClass) jar.write(block, 0, n)
                        }
                        if (isClass) jar.closeEntry()
                    }
                }
            }
            require(count > 0) { "No JVM classes found" }
            val args = Main.Arguments().apply {
                fileNames = arrayOf(clean.absolutePath)
                outName = target.absolutePath
                minSdkVersion = 26
                optimize = false
            }
            check(Main.run(args) == 0 && target.length() in 112L..(2L * LIMIT) &&
                dexCount(target.readBytes()) == count) { "Incomplete conversion or unsupported bytecode" }
        } finally {
            clean.delete()
        }
    }

    @Synchronized
    fun convert(source: File, cache: File): File {
        val dex = source.extension.equals("dex", true)
        require(dex || source.extension.equals("jar", true)) { "Select one DEX or JAR" }
        require(source.isFile && source.length() in 1L..LIMIT.toLong()) { "Select a local file up to 8 MiB" }
        val suffix = if (dex) ".jar" else ".dex"
        val output = File(source.parentFile, source.nameWithoutExtension + "-converted" + suffix)
        require(!output.exists()) { "Output already exists" }
        val temp = File.createTempFile("studio-", suffix, cache)
        try {
            val bytes = ByteArray(source.length().also { require(it in 1L..LIMIT.toLong()) }.toInt())
            DataInputStream(source.inputStream()).use { it.readFully(bytes); check(it.read() == -1) }
            if (dex) toJar(bytes, temp) else toDex(bytes, temp, cache)
            check(output.createNewFile()) { "Output already exists" }
            var complete = false
            try {
                output.outputStream().use { sink -> temp.inputStream().use { it.copyTo(sink) } }
                complete = true
            } finally {
                if (!complete) output.delete()
            }
            return output
        } finally {
            temp.delete()
        }
    }
}
