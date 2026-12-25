package ai.victorious.filemanager.ui

import java.io.File
import java.util.Base64
import java.util.zip.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class BytecodeConversionTest {
    @get:Rule val tmp = TemporaryFolder()

    // javac --release 8 -g:none, public class Sample { public static int add(int x) {return x+1;} }
    private val sample = Base64.getDecoder().decode("yv66vgAAADQADAoAAgADBwAEDAAFAAYBABBqYXZhL2xhbmcvT2JqZWN0AQAGPGluaXQ+AQADKClWBwAIAQAGU2FtcGxlAQAEQ29kZQEAA2FkZAEABChJKUkAIQAHAAIAAAAAAAIAAQAFAAYAAQAJAAAAEQABAAEAAAAFKrcAAbEAAAAAAAkACgALAAEACQAAABAAAgABAAAABBoEYKwAAAAAAAA=")

    private fun fixture(name: String, bytes: ByteArray = sample): File {
        val file = tmp.newFile("demo.jar")
        ZipOutputStream(file.outputStream()).use {
            it.putNextEntry(ZipEntry(name))
            it.write(bytes)
        }
        return file
    }

    @Test fun roundTrip() {
        val jar = fixture("Sample.class")
        val dex = BytecodeConversion.convert(jar,tmp.root)
        val copy = BytecodeConversion.convert(dex,tmp.root)
        ZipFile(copy).use { check(it.size() == 1 && it.getEntry("Sample.class") != null) }
        val before = dex.readBytes()
        check(runCatching { BytecodeConversion.convert(jar,tmp.root) }.isFailure)
        check(before.contentEquals(dex.readBytes()))
    }

    @Test fun rejectsTraversal() {
        check(runCatching { BytecodeConversion.convert(fixture("../Sample.class"),tmp.root) }.isFailure)
        check(tmp.root.list()!!.size == 1)
    }

    @Test fun rejectsModernBytecode() {
        val jar = fixture("Sample.class",sample.apply { this[7] = 61 })
        check(runCatching { BytecodeConversion.convert(jar,tmp.root) }.isFailure)
        check(tmp.root.list()!!.size == 1)
    }

    @Test fun rejectsTruncatedDex() {
        val bad = tmp.newFile("bad.dex").apply { writeBytes(ByteArray(30)) }
        check(runCatching { BytecodeConversion.convert(bad,tmp.root) }.isFailure)
        check(tmp.root.list()!!.size == 1)
    }

    @Test fun combinesDistinctClasses() {
        val first = BytecodeConversion.convert(fixture("Sample.class"), tmp.root)
        val other = sample.toString(Charsets.ISO_8859_1).replace("Sample","Second").toByteArray(Charsets.ISO_8859_1)
        val secondJar = tmp.newFile("second.jar")
        ZipOutputStream(secondJar.outputStream()).use {
            it.putNextEntry(ZipEntry("Second.class"))
            it.write(other)
        }
        val second = BytecodeConversion.convert(secondJar, tmp.root)
        val result = BytecodeConversion.convert(listOf(second,first),tmp.root)
        check(result.name == "demo-converted-combined.jar")
        ZipFile(result).use {
            check(it.entries().asSequence().map { entry -> entry.name }.toList() == listOf("Sample.class","Second.class"))
        }
        check(runCatching { BytecodeConversion.convert(listOf(first,second),tmp.root) }.isFailure)
    }

    @Test fun failuresLeaveNoPartialArchive() {
        val dex = BytecodeConversion.convert(fixture("Sample.class"),tmp.root)
        val duplicate = dex.copyTo(File(tmp.root,"second.dex"))
        val bad = tmp.newFile("z.dex").apply { writeText("invalid") }
        val before = tmp.root.list()!!.toSet()
        for (inputs in listOf(listOf(dex,duplicate),listOf(dex,bad),List(33) { dex },listOf(dex,File(tmp.root,"demo.jar")))) {
            check(runCatching { BytecodeConversion.convert(inputs,tmp.root) }.isFailure)
            check(tmp.root.list()!!.toSet() == before)
        }
    }

    @Test fun multidexSplitAndRecombine() {
        val jar = tmp.newFile("many.jar")
        ZipOutputStream(jar.outputStream()).use { zip ->
            repeat(24) { index ->
                val name = "Item" + index.toString().padStart(2, '0')
                zip.putNextEntry(ZipEntry("$name.class"))
                zip.write(sample.toString(Charsets.ISO_8859_1).replace("Sample",name).toByteArray(Charsets.ISO_8859_1))
                zip.closeEntry()
            }
        }
        val result = BytecodeConversion.convert(listOf(jar),tmp.root,12)
        val parts = ZipFile(result).use { zip ->
            check(zip.size() > 1)
            zip.entries().asSequence().mapIndexed { i, entry ->
                check(entry.name == if (i == 0) "classes.dex" else "classes${i+1}.dex")
                tmp.newFile(entry.name).apply { writeBytes(zip.getInputStream(entry).use { it.readBytes() }) }
            }.toList()
        }
        val combined = BytecodeConversion.convert(parts,tmp.root)
        ZipFile(combined).use { zip ->
            val expected = (0..23).map { "Item" + it.toString().padStart(2, '0') + ".class" }.toSet()
            check(zip.entries().asSequence().map { it.name }.toSet() == expected)
        }
        check(tmp.root.listFiles()!!.none { it.isDirectory })
    }

    @Test fun smallJarProducesOnePart() {
        val jar = fixture("Sample.class")
        val result = BytecodeConversion.convert(listOf(jar),tmp.root,60000)
        ZipFile(result).use { check(it.size() == 1 && it.getEntry("classes.dex") != null) }
        check(runCatching { BytecodeConversion.convert(listOf(jar),tmp.root,60000) }.isFailure)
    }
}
