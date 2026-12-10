package `in`.nishantapps.vesper.ui.album

import org.junit.Assert.*
import org.junit.Test

class BannerContrastTest {
    @Test fun lightArtworkUsesDarkGlyph(){
        assertTrue(bannerIconContrast(.8f).darkGlyph)
    }
    @Test fun darkArtworkUsesWhiteGlyph(){
        assertFalse(bannerIconContrast(.03f).darkGlyph)
    }
    @Test fun mixedArtworkGetsStrongerBacking(){
        assertTrue(bannerIconContrast(.2f,.8f).backingAlpha > bannerIconContrast(.2f,.05f).backingAlpha)
    }
    @Test fun missingArtworkHasReadableFallback(){
        val fallback=bannerIconContrast(null)
        assertFalse(fallback.darkGlyph)
        assertTrue(fallback.backingAlpha>=.65f)
        assertEquals(fallback,bannerIconContrast(Float.NaN))
    }
}
