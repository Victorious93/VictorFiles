package ai.victorious.filemanager.apk

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class ShareTypeTest {
    @Test fun musicOnlyAndMixedSelections() {
        assertEquals("audio/*", shareType(listOf(File("track.MP3"))))
        assertEquals("audio/*", shareType(listOf(File("1.flac"), File("2.m4a"))))
        assertEquals("*/*", shareType(listOf(File("1.mp3"), File("notes.txt"))))
        assertEquals("application/vnd.android.package-archive", shareType(listOf(File("app.APK"))))
    }
}
