package `in`.nishantapps.vesper.ui.player.share

import org.junit.Assert.*
import org.junit.Test

class ClipAudioEnergyTest {
    @Test fun silenceDoesNotCreateArtificialBeats() {
        assertTrue(normalizeClipEnergy(List(100){0f}).all { it==0f })
    }
    @Test fun attacksDriveLiquidMoreThanSustainedEnergy() {
        val values=normalizeClipEnergy(listOf(0f,.5f,.5f,.5f,0f))
        assertTrue(values[1]>values[2])
        assertEquals(values[2],values[3],.0001f)
        assertEquals(0f,values[4],.0001f)
    }
    @Test fun energyIsBoundedAndRejectsNonfiniteSamples() {
        val values=normalizeClipEnergy(listOf(Float.NaN,Float.POSITIVE_INFINITY,-1f,0f,.1f,2f))
        assertTrue(values.all { it.isFinite() && it in 0f..1f })
        assertEquals(0f,values[0],.0001f)
    }
    @Test fun clipDurationRejectsFullSongAndAcceptsEncoderPadding() {
        assertTrue(isExpectedClipDuration(15000,15024))
        assertFalse(isExpectedClipDuration(15000,191000))
        assertFalse(isExpectedClipDuration(15000,0))
        assertFalse(isExpectedClipDuration(31000,31000))
    }
}
