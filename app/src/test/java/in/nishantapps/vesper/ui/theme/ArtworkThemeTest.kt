package `in`.nishantapps.vesper.ui.theme



import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class ArtworkThemeTest {
    private fun pigment(c:Int)=FluidPigment(intArrayOf(c),IntArray(144){c})
    @Test fun differentArtProducesDifferentHueAndReadableAccent() {
        val blue=artworkAccent(pigment(0xff003399.toInt()))
        val green=artworkAccent(pigment(0xff126b39.toInt()))
        assertTrue(blue.blue>blue.green && blue.green>blue.red)
        assertTrue(green.green>green.blue && green.blue>green.red)
        assertTrue(blue.luminance()>=.419f)
        assertTrue(green.luminance()>=.419f)
        assertNotEquals(blue,green)
    }
    @Test fun noArtworkAndMonochromeStayNeutral() {
        assertEquals(NeutralArtworkAccent,artworkAccent(null))
        val gray=artworkAccent(pigment(0xff171717.toInt()))
        assertEquals(gray.red,gray.green,.001f)
        assertEquals(gray.green,gray.blue,.001f)
        assertTrue(gray.luminance()>=.419f)
    }
    @Test fun thumbAndTrackUseSameHueWithDifferentBrightness() {
        val accent=artworkAccent(pigment(0xff0d5599.toInt()))
        val thumb=artworkThumbColor(accent)
        val track=artworkTrackColor(accent)
        assertTrue(thumb.blue>thumb.red)
        assertTrue(track.blue>track.red)
        assertTrue(thumb.luminance()>track.luminance())
    }
}
