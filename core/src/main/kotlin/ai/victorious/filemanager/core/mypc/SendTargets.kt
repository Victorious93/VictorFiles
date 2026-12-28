package ai.victorious.filemanager.core.mypc

import ai.victorious.filemanager.core.path.PathHelpers
import java.io.File
import kotlinx.serialization.Serializable

/**
 * What kind of machine a My PC profile points at. It never changes how the app connects or
 * verifies: every kind is the same key-only SFTP session, pinned to its host key. It only picks
 * form presets, help text and where "Send to PC" puts files when no send folder is set.
 */
@Serializable
enum class PcKind { PC, VICTORLINUX, VICTORCLOUD }

object PcKinds {
    data class Preset(
        val label: String,
        /** Login user to prefill, or blank when it differs per machine. */
        val user: String,
        val port: Int,
        /** One or two sentences for the Add form. */
        val help: String,
        /** Commands that print the host key to compare on first connect. */
        val hostKeyCommands: List<String>,
    )

    private const val SSHD_KEY = "ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub"

    fun preset(kind: PcKind): Preset = when (kind) {
        PcKind.PC -> Preset(
            label = "PC",
            user = "",
            port = 22,
            help = "Any Linux PC running OpenSSH server.",
            hostKeyCommands = listOf(SSHD_KEY),
        )
        PcKind.VICTORLINUX -> Preset(
            label = "VictorLinux",
            user = "victor",
            port = 22,
            help = "Turn SSH on in VictorLinux first (Control Center → SSH, or victor-priv ssh-enable on Debian), " +
                "listening on its LAN or mesh address, and add this app's key for the user victor.",
            hostKeyCommands = listOf(SSHD_KEY),
        )
        PcKind.VICTORCLOUD -> Preset(
            label = "VictorCloud",
            user = "",
            port = 22,
            help = "A VictorCloud server: a Raspberry Pi uses SSH port 22. An old phone running Termux sshd uses " +
                "port 8022 (any user name works there).",
            hostKeyCommands = listOf(
                "$SSHD_KEY   # Raspberry Pi",
                "ssh-keygen -lf \$PREFIX/etc/ssh/ssh_host_ed25519_key.pub   # Termux phone",
            ),
        )
    }

    fun label(kind: PcKind) = preset(kind).label
}

/** The send folder on the remote side could not be used. Nothing was sent. */
class SendFolderMissingException(val path: String) :
    java.io.IOException("Send folder not found on the PC: $path")

/**
 * Where "Send to PC" puts files. The app never creates a send folder on its own: a set folder
 * that is missing is an error, and an automatic choice only picks folders that already exist.
 */
object SendFolders {
    enum class How { SET, AUTO, START_FOLDER, HOME }

    data class Resolved(val path: String, val how: How)

    /**
     * VictorLinux document folders, in the order the VictorLinux integration design lists them
     * (Debian/Pi first, then Arch). Relative entries are under the login home.
     */
    val VICTORLINUX_DOCUMENTS = listOf(
        "/run/victor/data/documents",
        "/run/victor/root/documents",
        "VictorData/documents",
        "/mnt/victordata/victorlinux/documents",
        "/mnt/victordata/tori/documents",
        "victor-data/documents",
        "victor-storage/documents",
        "documents",
        "Documents",
    )

    /** Plain-English problem with a typed send folder, or null when it is fine (blank is fine). */
    fun problem(text: String): String? = when {
        text.length > 1024 -> "Send folder is too long."
        text.any { it.isISOControl() } -> "Send folder can't contain control characters."
        else -> null
    }

    /** `~`, `~/x` and `x` are under [home]; `/x` stays as typed. Dots are resolved, trailing slashes dropped. */
    fun absolute(home: String, folder: String): String {
        val f = folder.trim()
        val h = home.ifBlank { "/" }
        val raw = when {
            f.isEmpty() || f == "~" -> h
            f.startsWith("~/") -> "${h.trimEnd('/')}/${f.removePrefix("~/")}"
            f.startsWith("/") -> f
            else -> "${h.trimEnd('/')}/$f"
        }
        return PathHelpers.normalize(raw)
    }

    /**
     * Picks the destination folder for [profile]. [isDir] is an SFTP stat on the live session.
     * Throws [SendFolderMissingException] when a set folder does not exist.
     */
    fun resolve(profile: PcProfile, home: String, isDir: (String) -> Boolean): Resolved {
        val set = profile.sendFolder.trim()
        if (set.isNotEmpty()) {
            val abs = absolute(home, set)
            if (!isDir(abs)) throw SendFolderMissingException(abs)
            return Resolved(abs, How.SET)
        }
        if (profile.kind == PcKind.VICTORLINUX) {
            VICTORLINUX_DOCUMENTS.asSequence().map { absolute(home, it) }.firstOrNull { runCatching { isDir(it) }.getOrDefault(false) }
                ?.let { return Resolved(it, How.AUTO) }
        }
        val start = profile.startPath.trim()
        if (start.isNotEmpty()) {
            val abs = absolute(home, start)
            if (runCatching { isDir(abs) }.getOrDefault(false)) return Resolved(abs, How.START_FOLDER)
        }
        return Resolved(absolute(home, ""), How.HOME)
    }

    fun describe(r: Resolved): String = when (r.how) {
        How.SET -> "your send folder"
        How.AUTO -> "VictorLinux documents"
        How.START_FOLDER -> "the start folder"
        How.HOME -> "the home folder"
    }
}

/** What a send will copy, for the confirm screen. Folders are walked; symlinks are not followed. */
object SendSummary {
    data class Summary(val items: Int, val files: Int, val folders: Int, val bytes: Long, val names: List<String>)

    fun of(paths: List<String>, maxNames: Int = 5): Summary {
        var files = 0
        var folders = 0
        var bytes = 0L
        fun walk(f: File) {
            if (java.nio.file.Files.isSymbolicLink(f.toPath())) return
            if (f.isDirectory) {
                folders++
                f.listFiles()?.forEach(::walk)
            } else if (f.isFile) {
                files++
                bytes += f.length()
            }
        }
        paths.forEach { walk(File(it)) }
        return Summary(paths.size, files, folders, bytes, paths.map { File(it).name }.take(maxNames))
    }
}

/**
 * Replacing a pinned host key after the user compared the new one with the PC (design §7). The
 * connection still hard-stops on a mismatch; this only runs on the user's explicit tap on the
 * warning that showed both fingerprints. It never runs on its own.
 */
object PinChange {
    /**
     * Returns the new pin list. [shownPinned] is what the warning displayed as the old pins: if the
     * profile changed since, the tap is refused so the user decides on what they actually saw.
     */
    fun replace(current: List<String>, shownPinned: List<String>, presented: String): List<String> {
        require(HostKeys.isValidPin(presented)) { "The PC's new key could not be read, so it can't be pinned." }
        check(current.isNotEmpty()) { "This PC has no pinned key yet. Open it to check its key first." }
        check(current == shownPinned) { "This PC's pinned key changed since the warning. Open it again." }
        require(presented !in current) { "That key is already pinned." }
        return listOf(presented)
    }

    /** VictorLinux live editions make a new SSH host key on every boot, so a change there is expected. */
    fun expectedAfterReboot(kind: PcKind) = kind == PcKind.VICTORLINUX
}
