package ai.victorious.filemanager.core.mypc

import java.io.File
import java.nio.file.Files
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SendTargetsTest {
    private fun profile(kind: PcKind = PcKind.PC, send: String = "", start: String = "") =
        PcProfile("7Q2M4KXATB5N", "Box", "victor", listOf("192.168.1.42"), kind = kind, sendFolder = send, startPath = start)

    @Test fun oldProfilesWithoutKindStillDecode() {
        val old = """[{"profileId":"7Q2M4KXATB5N","name":"Desk","user":"alex","hosts":["192.168.1.42"],"port":22}]"""
        val list = Json { ignoreUnknownKeys = true }.decodeFromString(kotlinx.serialization.builtins.ListSerializer(PcProfile.serializer()), old)
        assertEquals(PcKind.PC, list.single().kind)
        assertEquals("", list.single().sendFolder)
    }

    @Test fun absolutePaths() {
        assertEquals("/home/victor", SendFolders.absolute("/home/victor", ""))
        assertEquals("/home/victor", SendFolders.absolute("/home/victor", "~"))
        assertEquals("/home/victor/inbox", SendFolders.absolute("/home/victor", "~/inbox/"))
        assertEquals("/home/victor/a/b", SendFolders.absolute("/home/victor/", "a/./b"))
        assertEquals("/srv/share", SendFolders.absolute("/home/victor", "/srv/share"))
        assertEquals("/", SendFolders.absolute("", ""))
    }

    @Test fun setFolderMustExistAndIsNeverCreated() {
        val p = profile(send = "inbox")
        val seen = mutableListOf<String>()
        try {
            SendFolders.resolve(p, "/home/victor") { seen += it; false }
            fail("expected missing folder")
        } catch (e: SendFolderMissingException) {
            assertEquals("/home/victor/inbox", e.path)
        }
        assertEquals(listOf("/home/victor/inbox"), seen)
        val r = SendFolders.resolve(p, "/home/victor") { it == "/home/victor/inbox" }
        assertEquals(SendFolders.Resolved("/home/victor/inbox", SendFolders.How.SET), r)
    }

    @Test fun victorLinuxPicksFirstExistingDocumentsFolder() {
        val dirs = setOf("/home/victor/victor-data/documents", "/home/victor/Documents")
        val r = SendFolders.resolve(profile(PcKind.VICTORLINUX), "/home/victor") { it in dirs }
        assertEquals("/home/victor/victor-data/documents", r.path)
        assertEquals(SendFolders.How.AUTO, r.how)
    }

    @Test fun victorLinuxDebianPathWins() {
        val dirs = setOf("/run/victor/data/documents", "/home/victor/VictorData/documents")
        assertEquals("/run/victor/data/documents", SendFolders.resolve(profile(PcKind.VICTORLINUX), "/home/victor") { it in dirs }.path)
    }

    @Test fun statErrorsAreTreatedAsMissing() {
        val r = SendFolders.resolve(profile(PcKind.VICTORLINUX), "/home/victor") { throw java.io.IOException("dangling link") }
        assertEquals(SendFolders.Resolved("/home/victor", SendFolders.How.HOME), r)
    }

    @Test fun otherKindsUseStartFolderThenHome() {
        val docs = setOf("/home/victor/Documents")
        // A plain PC never gets the VictorLinux auto pick.
        assertEquals(SendFolders.How.HOME, SendFolders.resolve(profile(PcKind.PC), "/home/victor") { it in docs }.how)
        assertEquals(SendFolders.How.HOME, SendFolders.resolve(profile(PcKind.VICTORCLOUD), "/data/data/com.termux/files/home") { false }.how)
        val r = SendFolders.resolve(profile(PcKind.VICTORCLOUD, start = "/mnt/cloud"), "/home/pi") { it == "/mnt/cloud" }
        assertEquals(SendFolders.Resolved("/mnt/cloud", SendFolders.How.START_FOLDER), r)
        val missingStart = SendFolders.resolve(profile(PcKind.PC, start = "/gone"), "/home/alex") { false }
        assertEquals(SendFolders.Resolved("/home/alex", SendFolders.How.HOME), missingStart)
    }

    @Test fun folderProblems() {
        assertNull(SendFolders.problem(""))
        assertNull(SendFolders.problem("~/VictorCloud inbox"))
        assertNotNull(SendFolders.problem("a\nb"))
        assertNotNull(SendFolders.problem("x".repeat(1025)))
    }

    @Test fun presetsMatchTheServers() {
        assertEquals("victor", PcKinds.preset(PcKind.VICTORLINUX).user)
        assertEquals(22, PcKinds.preset(PcKind.VICTORLINUX).port)
        assertTrue(PcKinds.preset(PcKind.VICTORCLOUD).hostKeyCommands.any { it.contains("\$PREFIX") })
        assertTrue(PcKind.entries.all { PcKinds.label(it).isNotBlank() })
    }

    @Test fun summaryWalksFoldersAndCountsBytes() {
        val dir = Files.createTempDirectory("send").toFile()
        try {
            File(dir, "vault.vvbak").writeBytes(ByteArray(100))
            val sub = File(dir, "photos").apply { mkdirs() }
            File(sub, "a.jpg").writeBytes(ByteArray(10))
            File(sub, "b.jpg").writeBytes(ByteArray(5))
            val s = SendSummary.of(listOf(File(dir, "vault.vvbak").path, sub.path))
            assertEquals(2, s.items)
            assertEquals(3, s.files)
            assertEquals(1, s.folders)
            assertEquals(115L, s.bytes)
            assertEquals(listOf("vault.vvbak", "photos"), s.names)
        } finally {
            dir.deleteRecursively()
        }
    }
}

class PinChangeTest {
    private val old = "ssh-ed25519:SHA256:" + "A".repeat(43)
    private val new = "ssh-ed25519:SHA256:" + "B".repeat(43)

    @Test fun replacesOnlyWhatTheWarningShowed() {
        assertEquals(listOf(new), PinChange.replace(listOf(old), listOf(old), new))
    }

    @Test(expected = IllegalStateException::class)
    fun refusesWhenPinsChangedSinceTheWarning() {
        PinChange.replace(listOf(new), listOf(old), "ssh-ed25519:SHA256:" + "C".repeat(43))
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesAnUnreadableKey() {
        PinChange.replace(listOf(old), listOf(old), "unreadable key")
    }

    @Test(expected = IllegalStateException::class)
    fun refusesAnUnpinnedProfile() {
        PinChange.replace(emptyList(), emptyList(), new)
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesTheSameKey() {
        PinChange.replace(listOf(old), listOf(old), old)
    }

    @Test fun onlyVictorLinuxExpectsAChange() {
        assertTrue(PinChange.expectedAfterReboot(PcKind.VICTORLINUX))
        assertTrue(!PinChange.expectedAfterReboot(PcKind.PC))
        assertTrue(!PinChange.expectedAfterReboot(PcKind.VICTORCLOUD))
    }
}
