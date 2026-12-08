package `in`.nishantapps.vesper.ui.player

import org.junit.Assert.*
import org.junit.Test

class VinylSeekFaceTest {
    @Test fun ringAndDiscShareCenter() {
        for(side in listOf(48f,78f,160f,280f,336f)) {
            val expandedRadius=vinylThumbDiameter(side,1f)/2
            val discRadius=side*vinylDiscScale(side)*.965f/2f
            val gap=VINYL_SEEK_RADIUS_FRACTION*side-vinylTrackWidth(side)/2f-discRadius
            assertEquals(vinylRingGap(side),gap,.001f)
            assertTrue(gap>0f && gap<=3.001f)
            assertTrue(VINYL_SEEK_RADIUS_FRACTION*side+expandedRadius<side/2)
        }
        assertTrue(isVinylSeekRing(100f,100f-200f*VINYL_SEEK_RADIUS_FRACTION,200f,200f))
        assertFalse(isVinylSeekRing(0f,0f,200f,200f))
        assertFalse(isVinylSeekRing(100f,100f,200f,200f))
    }
    @Test fun clockwiseFractionStartsAtTwelve() {
        assertEquals(0f,vinylSeekFraction(100f,10f,200f,200f),.001f)
        assertEquals(.25f,vinylSeekFraction(190f,100f,200f,200f),.001f)
        assertEquals(.5f,vinylSeekFraction(100f,190f,200f,200f),.001f)
        assertEquals(.75f,vinylSeekFraction(10f,100f,200f,200f),.001f)
    }
    @Test fun scrubbingRotatesInBothDirectionsWithoutJumpingAtSeam() {
        assertEquals(90f,vinylSeekDelta(.25f,.5f),.001f)
        assertEquals(-90f,vinylSeekDelta(.5f,.25f),.001f)
        assertEquals(7.2f,vinylSeekDelta(.99f,.01f),.001f)
        assertEquals(-7.2f,vinylSeekDelta(.01f,.99f),.001f)
    }
}
