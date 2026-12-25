package ai.victorious.filemanager.ui

import ai.victorious.filemanager.ui.theme.Palette
import ai.victorious.filemanager.ui.theme.ThemeMode
import ai.victorious.filemanager.ui.theme.ThemePrefs
import ai.victorious.filemanager.ui.theme.contrastRatio
import ai.victorious.filemanager.ui.theme.blueDefaultMigration
import ai.victorious.filemanager.ui.theme.darkDefaultMigration
import ai.victorious.filemanager.ui.theme.paletteScheme
import ai.victorious.filemanager.ui.theme.schemeFor
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Victorious dislikes white screens: the default look must be the dark blue-and-black theme on any phone. */
class DarkByDefaultTest {
    @Test fun defaultPrefsAreDarkVictoriousBlue() {
        val d = ThemePrefs()
        assertEquals(ThemeMode.DARK, d.mode)
        assertEquals(Palette.VICTORIOUS, d.palette)
    }

    @Test fun defaultSchemeIsBlueOnBlackEvenOnALightModePhone() {
        val s = schemeFor(ThemePrefs(), systemDark = false, dynamic = null)
        assertEquals(Color(0xFF050A14), s.background)
        assertEquals(Color(0xFF2EC5F5), s.primary)
        assertEquals(Color(0xFF3B82F6), s.secondary)
        // Blue and black only: no purple or magenta role sneaks in (hue of every accent role is in the blue band).
        listOf(s.primary, s.secondary, s.tertiary, s.primaryContainer, s.secondaryContainer).forEach {
            assertTrue("$it is not blue", hueOf(it) in 185f..225f)
        }
        listOf(s.background, s.surface, s.surfaceVariant, s.surfaceContainerLowest, s.surfaceContainerLow, s.surfaceContainer,
            s.surfaceContainerHigh, s.surfaceContainerHighest, s.primaryContainer, s.secondaryContainer)
            .forEach { assertTrue("$it is too light for a fleet surface", contrastRatio(Color.White, it) >= 10f) }
        assertTrue(contrastRatio(s.onBackground, s.background) >= 7f)
        assertTrue(contrastRatio(s.onSurface, s.surface) >= 7f)
    }

    @Test fun lightIsStillAnExplicitChoice() {
        val light = schemeFor(ThemePrefs(mode = ThemeMode.LIGHT), systemDark = false, dynamic = null)
        assertEquals(paletteScheme(Palette.VICTORIOUS, dark = false).background, light.background)
        assertTrue(contrastRatio(light.primary, light.surface) >= 4.5f)
    }

    @Test fun oldUntouchedDefaultsMigrateButExplicitChoicesStay() {
        assertEquals(ThemeMode.DARK.name to Palette.FLEET_NEON.name, darkDefaultMigration(null, null))
        assertEquals(ThemeMode.DARK.name to Palette.FLEET_NEON.name, darkDefaultMigration("SYSTEM", "CLASSIC"))
        assertNull(darkDefaultMigration("LIGHT", "CLASSIC"))
        assertNull(darkDefaultMigration("SYSTEM", "OCEAN"))
        assertNull(darkDefaultMigration("AMOLED", null))
        assertNull(darkDefaultMigration("DARK", "CLASSIC"))
    }

    @Test fun oldDefaultThemesMoveToBlueOnceAndOtherPicksStay() {
        assertEquals(ThemeMode.DARK.name to Palette.VICTORIOUS.name, blueDefaultMigration(null, null))
        assertEquals(ThemeMode.DARK.name to Palette.VICTORIOUS.name, blueDefaultMigration("DARK", "CLASSIC"))
        assertEquals(ThemeMode.DARK.name to Palette.VICTORIOUS.name, blueDefaultMigration("DARK", "FLEET_NEON"))
        assertEquals(ThemeMode.DARK.name to Palette.VICTORIOUS.name, blueDefaultMigration("SYSTEM", "CLASSIC"))
        assertEquals(ThemeMode.AMOLED.name to Palette.VICTORIOUS.name, blueDefaultMigration("AMOLED", "FLEET_NEON"))
        assertEquals(ThemeMode.LIGHT.name to Palette.VICTORIOUS.name, blueDefaultMigration("LIGHT", null))
        assertNull(blueDefaultMigration("DARK", "OCEAN"))
        assertNull(blueDefaultMigration("SYSTEM", "DRACULA"))
        assertNull(blueDefaultMigration("DARK", "VICTORIOUS"))
    }

    /** Hue in degrees, 0..360, from an sRGB colour (pure JVM, no android.graphics). */
    private fun hueOf(c: Color): Float {
        val r = c.red; val g = c.green; val b = c.blue
        val max = maxOf(r, g, b); val min = minOf(r, g, b); val d = max - min
        if (d == 0f) return 0f
        val h = when (max) { r -> ((g - b) / d) % 6f; g -> (b - r) / d + 2f; else -> (r - g) / d + 4f } * 60f
        return if (h < 0f) h + 360f else h
    }

    /** The platform base theme decides the colour of splash frames and system dialogs: it must be a dark parent. */
    @Test fun platformBaseThemeIsDarkInEverySystemMode() {
        val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
        for (dir in listOf("values", "values-night")) {
            val xml = File(res, "$dir/themes.xml").readText()
            val parent = Regex("""name="Base.Theme.VictoriousFileManager" parent="([^"]+)"""").find(xml)!!.groupValues[1]
            assertTrue("$dir uses $parent", !parent.contains("Light"))
        }
        val launch = File(res, "values/colors.xml").readText()
        val hex = Regex("""name="launch_background">#([0-9A-Fa-f]{6})<""").find(launch)!!.groupValues[1]
        assertTrue(contrastRatio(Color.White, Color(("FF$hex").toLong(16))) >= 12f)
    }
}
