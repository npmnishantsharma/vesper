package `in`.nishantapps.vesper.ui.player

import org.junit.Assert.*
import org.junit.Test
import androidx.compose.ui.text.style.TextAlign

class LyricsAppearanceTest {
    @Test fun defaultsPreservePreviousPresentation() {
        val prefs=LyricsAppearance.decode(null)
        assertEquals(LyricsAppearance(),prefs)
        assertEquals(29,prefs.size)
        assertEquals(34,prefs.focusedSize(false))
        assertEquals(24,prefs.focusedSize(true))
        assertEquals(1.6f,prefs.blur,.001f)
        assertEquals(TextAlign.Start,prefs.alignment.resolve(false))
        assertEquals(TextAlign.Center,prefs.alignment.resolve(true))
    }
    @Test fun customAppearanceRoundTrips() {
        val prefs=LyricsAppearance(LyricFont.SERIF,35,LyricAlignment.END,0,LyricHighlight.MINT)
        assertEquals(prefs,LyricsAppearance.decode(prefs.encode()))
    }
    @Test fun secondaryLyricsPreferencesRoundTrip() {
        val prefs=LyricsAppearance(showTranslation=true,showRomanization=true,showBackground=false)
        assertEquals(prefs,LyricsAppearance.decode(prefs.encode()))
        assertTrue(LyricsAppearance.decode("SANS|29|AUTO|16|WHITE").showBackground)
    }
    @Test fun decodeBoundsAndUnknownValues() {
        val prefs=LyricsAppearance.decode("UNKNOWN|999|UNKNOWN|-5|UNKNOWN")
        assertEquals(40,prefs.size)
        assertEquals(0,prefs.blurTenths)
        assertEquals(LyricFont.SANS,prefs.font)
        assertEquals(LyricAlignment.AUTO,prefs.alignment)
        assertEquals(LyricHighlight.WHITE,prefs.highlight)
        assertEquals(20,LyricsAppearance.decode("MONO|-5").size)
    }
    @Test fun selectedAlignmentAppliesToBothModes() {
        for(alignment in listOf(LyricAlignment.START,LyricAlignment.CENTER,LyricAlignment.END))
            assertEquals(alignment.resolve(false),alignment.resolve(true))
    }
}
