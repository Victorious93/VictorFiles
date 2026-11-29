package ai.victorious.filemanager.core.share

/**
 * Pure logic for "Share to VictorFiles": turning an incoming item's suggested display name into a
 * safe, collision-free file name inside a chosen folder. The Android content resolution and byte
 * copying live in :app; the sanitising and de-duplication are here so they can be unit-tested.
 */
object ShareIntake {
    const val MAX_SHARED_ITEMS = 100

    /** Both streams must open successfully. Closing/flush failures propagate; an empty file is valid. */
    fun copyContent(openInput: () -> java.io.InputStream?, openOutput: () -> java.io.OutputStream?): Long {
        val input = openInput() ?: throw java.io.IOException("Cannot open source")
        return input.use { source ->
            val output = openOutput() ?: throw java.io.IOException("Cannot open destination")
            output.use { sink -> source.copyTo(sink) }
        }
    }

    private val reserved = setOf("", ".", "..")

    /**
     * Sanitises a suggested name into a single safe path segment:
     * strips any directory parts, drops path separators and control characters, trims, and falls
     * back to [fallback] when nothing usable remains.
     */
    fun sanitize(suggested: String?, fallback: String = "shared"): String {
        if (suggested == null) return fallback
        // Keep only the last segment: a hostile provider could send "../../etc/x".
        val base = suggested.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = buildString {
            for (c in base) {
                when {
                    c.code < 0x20 -> {} // drop control chars
                    c == '/' || c == '\\' || c == '\u0000' -> {}
                    else -> append(c)
                }
            }
        }.trim().trimEnd('.').trim()
        return if (cleaned in reserved) fallback else cleaned.take(200)
    }

    /** Splits a file name into base and dotted-extension, e.g. "a.tar.gz" -> ("a", ".tar.gz"? no) */
    private fun splitExt(name: String): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        // No extension, or dotfile like ".bashrc" (dot at 0): treat whole thing as the stem.
        if (dot <= 0) return name to ""
        return name.substring(0, dot) to name.substring(dot)
    }

    /**
     * Returns a name not present in [existing], appending " (2)", " (3)", … before the extension on
     * collision. [existing] comparison is case-insensitive to be safe on case-insensitive volumes.
     */
    fun uniqueName(desired: String, existing: Set<String>): String {
        val taken = existing.map { it.lowercase() }.toHashSet()
        if (desired.lowercase() !in taken) return desired
        val (stem, ext) = splitExt(desired)
        var n = 2
        while (true) {
            val candidate = "$stem ($n)$ext"
            if (candidate.lowercase() !in taken) return candidate
            n++
        }
    }

    /** Convenience: sanitise then de-duplicate in one call. */
    fun resolve(suggested: String?, existing: Set<String>, fallback: String = "shared"): String =
        uniqueName(sanitize(suggested, fallback), existing)
}
