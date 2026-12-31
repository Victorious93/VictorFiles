package ai.victorious.filemanager.apk

import java.io.File

internal fun shareType(files: List<File>): String {
    val audio = setOf("mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav", "amr", "aiff", "wma")
    return when {
        files.isEmpty() -> "*/*"
        files.all { it.extension.equals("apk", true) } -> "application/vnd.android.package-archive"
        files.all { it.extension.lowercase() in audio } -> "audio/*"
        else -> "*/*"
    }
}
