package ai.victorious.filemanager.ui

import com.android.dx.command.dexer.Main
import com.googlecode.d2j.dex.Dex2jar
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.ClassNode
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.*

/** Local bytecode conversion. Input classes are data only and never loaded. */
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
    private fun appendDex(bytes: ByteArray, jar: ZipOutputStream, seen: MutableSet<String>, budget: Int): Int {
        val expected = dexCount(bytes)
        require(expected + seen.size <= MAX_CLASSES) { "Combined class limit exceeded" }
        val buffer = BoundedBuffer()
        Dex2jar.from(bytes).doTranslate(buffer)
        val data = buffer.input()
        require(buffer.size() <= budget) { "Translated classes exceed 16 MiB combined" }
        data.use {
            repeat(expected) {
                val length = data.readInt()
                require(length in 1..1018)
                val name = String(ByteArray(length).also { data.readFully(it) }, Charsets.UTF_8) + ".class"
                checkName(name)
                require(seen.add(name)) { "Duplicate class: $name" }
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
        return buffer.size()
    }

    // dx accepts class versions through Java 8. Re-emit only the compatible subset.
    private fun compatibleClass(name: String, bytes: ByteArray): ByteArray {
        val header = ByteBuffer.wrap(bytes)
        require(bytes.size >= 10 && header.int == 0xcafebabe.toInt()) { "Invalid class: $name" }
        val major = header.getShort(6).toInt()
        require(major in 45..61) { "Unsupported class version $major in $name" }
        if (major <= 52) return bytes
        require(header.getShort(4).toInt() == 0) { "Preview class unsupported: $name" }
        val node = ClassNode()
        ClassReader(bytes).accept(node, 0)
        require(node.name + ".class" == name) { "Mismatched class name: $name" }
        try {
            node.check(Opcodes.ASM5)
        } catch (e: org.objectweb.asm.tree.UnsupportedClassVersionException) {
            throw IllegalArgumentException("Modern class features in $name require desugaring", e)
        }
        require(node.access and (Opcodes.ACC_INTERFACE or Opcodes.ACC_MODULE or Opcodes.ACC_RECORD) == 0 &&
            node.methods.none { method -> method.instructions.any { it.opcode == Opcodes.INVOKEDYNAMIC } }) {
            "Unsupported interface, record, module or dynamic call in $name. Rebuild with --release 8."
        }
        node.version = Opcodes.V1_8
        val writer = ClassWriter(0)
        node.accept(writer)
        return writer.toByteArray()
    }

    private fun toDex(bytes: ByteArray, target: File, cache: File, splitLimit: Int?) {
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
                            jar.putNextEntry(ZipEntry(name))
                        }
                        val code = if (isClass) ByteArrayOutputStream() else null
                        while (true) {
                            val n = zip.read(block)
                            if (n == -1) break
                            remaining -= n
                            require(remaining >= 0) { "Expanded JAR exceeds 8 MiB" }
                            code?.write(block, 0, n)
                        }
                        if (code != null) {
                            jar.write(compatibleClass(name, code.toByteArray()))
                            jar.closeEntry()
                        }
                    }
                }
            }
            require(count > 0) { "No JVM classes found" }
            if (splitLimit != null) {
                val dir = java.nio.file.Files.createTempDirectory(cache.toPath(), "studio-dex-").toFile()
                try {
                    val split = Main.Arguments().apply {
                        fileNames = arrayOf(clean.absolutePath)
                        outName = dir.absolutePath
                        minSdkVersion = 26
                        optimize = false
                        multiDex = true
                        maxNumberOfIdxPerDex = splitLimit
                    }
                    check(Main.run(split) == 0) { "Multidex compilation failed" }
                    val parts = requireNotNull(dir.listFiles()).size
                    check(parts in 1..32) { "Expected 1–32 DEX files" }
                    var remaining = 2 * LIMIT
                    var total = 0
                    ZipOutputStream(target.outputStream().buffered()).use { zip ->
                        for (i in 1..parts) {
                            val name = if (i == 1) "classes.dex" else "classes$i.dex"
                            val data = readInput(File(dir, name), remaining)
                            remaining -= data.size
                            total += dexCount(data)
                            zip.putNextEntry(ZipEntry(name))
                            zip.write(data)
                            zip.closeEntry()
                        }
                    }
                    check(total == count) { "Class count changed during multidex export" }
                } finally {
                    dir.deleteRecursively()
                }
                return
            }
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

    fun convert(source: File, cache: File): File = convert(listOf(source), cache)

    private fun readInput(file: File, remaining: Int): ByteArray {
        val size = file.length()
        require(file.isFile && size in 1L..remaining.toLong()) { "Select local files totaling up to 8 MiB" }
        val bytes = ByteArray(size.toInt())
        DataInputStream(file.inputStream()).use { it.readFully(bytes); check(it.read() == -1) }
        return bytes
    }

    @Synchronized
    fun convert(files: List<File>, cache: File, splitLimit: Int? = null): File {
        if (splitLimit != null) require(splitLimit in 8..65536 && files.singleOrNull()?.extension.equals("jar", true)) { "Select one JAR" }
        require(files.size in 1..32) { "Select up to 32 DEX files or one JAR" }
        val inputs = files.sortedBy { it.name }
        val source = inputs.first()
        if (inputs.size > 1) require(inputs.all {
            it.extension.equals("dex", true) && it.absoluteFile.parentFile == source.absoluteFile.parentFile
        }) { "Select DEX files in one folder" }
        val dex = source.extension.equals("dex", true)
        require(dex || source.extension.equals("jar", true)) { "Select one DEX or JAR" }
        require(source.isFile && source.length() in 1L..LIMIT.toLong()) { "Select a local file up to 8 MiB" }
        val suffix = if (dex) ".jar" else if (splitLimit != null) "-multidex.zip" else ".dex"
        val output = File(source.parentFile, source.nameWithoutExtension + (if (inputs.size > 1) "-combined" else "-converted") + suffix)
        require(!output.exists()) { "Output already exists" }
        val temp = File.createTempFile("studio-", suffix, cache)
        try {
            if (dex) {
                val seen = mutableSetOf<String>()
                var remaining = LIMIT
                var budget = 2 * LIMIT
                ZipOutputStream(temp.outputStream().buffered()).use { jar ->
                    for (input in inputs) {
                        val bytes = readInput(input, remaining)
                        remaining -= bytes.size
                        budget -= appendDex(bytes, jar, seen, budget)
                    }
                }
            } else toDex(readInput(source, LIMIT), temp, cache, splitLimit)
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
