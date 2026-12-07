package `in`.nishantapps.vesper.ui.theme



import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.*
import org.junit.Test

class BackgroundPreferencesTest {
    @Test fun allFiveModesAndManyGradientColorsRoundTrip() {
        val colors=(0..199).map { 0xff000000.toInt() or (it shl 16) or (255-it) }
        for(mode in BackgroundMode.entries) {
            val prefs=BackgroundPreferences(mode,0xff123456.toInt(),colors,270)
            assertEquals(prefs,BackgroundPreferences.decode(prefs.encode()))
        }
        assertEquals(BackgroundMode.LIQUID,BackgroundPreferences.decode(null).mode)
        assertEquals(BackgroundPreferences(),BackgroundPreferences.decode("invalid"))
    }
    @Test fun darkLiquidPreservesHueAndCompressesHighlights() {
        val original=0xfff08040.toInt()
        val dark=darkLiquidColor(original)
        val red=dark shr 16 and 255
        val green=dark shr 8 and 255
        val blue=dark and 255
        assertTrue(red<240 && red>green && green>blue)
        assertEquals(240f/128f,red.toFloat()/green,.06f)
        assertEquals(original,darkLiquidColor(original,0f))
        assertEquals(0xff000000.toInt(),darkLiquidColor(0xff000000.toInt()))
        val light=0xfff0f0f0.toInt()
        val deep=0xff202020.toInt()
        assertTrue((darkLiquidColor(light) and 255)/240f < (darkLiquidColor(deep) and 255)/32f)
    }
    @Test fun monoFollowsCoverButCustomColorsDoNot() {
        val red=FluidPigment(intArrayOf(0xffaa3322.toInt()),IntArray(144){0xffaa3322.toInt()})
        val blue=FluidPigment(intArrayOf(0xff2255aa.toInt()),IntArray(144){0xff2255aa.toInt()})
        val mono=BackgroundPreferences(BackgroundMode.MONO)
        assertNotEquals(staticBackgroundColors(mono,red),staticBackgroundColors(mono,blue))
        for(mode in listOf(BackgroundMode.SOLID,BackgroundMode.GRADIENT)) {
            val custom=mono.copy(mode=mode)
            assertEquals(staticBackgroundColors(custom,red),staticBackgroundColors(custom,blue))
        }
    }
    @Test fun brightColorsStayReadableAndDarkColorsStayUnchanged() {
        val dark=0xff101020.toInt()
        assertEquals(dark,readableBackground(dark).toArgb())
        assertTrue(readableBackground(0xffffffff.toInt()).luminance()<=.091f)
        assertTrue(readableBackground(0xffff8888.toInt()).red>readableBackground(0xffff8888.toInt()).green)
    }
    @Test fun hexInputAcceptsFullRgbOnly() {
        assertEquals(0xff12abef.toInt(),parseBackgroundHex("#12AbEF"))
        assertEquals("#12ABEF",backgroundHex(0xff12abef.toInt()))
        assertNull(parseBackgroundHex("#bad"))
        assertNull(parseBackgroundHex("123xyz"))
    }
}
