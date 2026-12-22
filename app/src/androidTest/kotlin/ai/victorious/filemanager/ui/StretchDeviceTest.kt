package ai.victorious.filemanager.ui

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Test

class StretchDeviceTest {
    @Test fun doublesMiddleWithSolidBorders() {
        val colors = intArrayOf(Color.RED, Color.GREEN, Color.BLUE)
        val original = Bitmap.createBitmap(colors, 3, 1, Bitmap.Config.ARGB_8888)
        val marks = listOf(listOf(1..1), listOf(0..0))
        val wide = stretchedImage(original, marks, true)
        check(wide.width == 6 && wide.height == 1)
        check(wide.getPixel(0,0) == Color.RED && wide.getPixel(5,0) == Color.BLUE)
        check((1..4).all { wide.getPixel(it,0) == Color.GREEN })
        val tall = stretchedImage(original, marks, false)
        check(tall.width == 3 && tall.height == 2)
        check(colors.indices.all { tall.getPixel(it,1) == colors[it] })
    }
}
