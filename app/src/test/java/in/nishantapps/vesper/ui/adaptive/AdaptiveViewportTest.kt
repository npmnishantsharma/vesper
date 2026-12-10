package `in`.nishantapps.vesper.ui.adaptive

import org.junit.Assert.*
import org.junit.Test

class AdaptiveViewportTest {
    @Test fun watchesTakePriorityOverWindowSize() {
        assertEquals(VesperViewport.WATCH,vesperViewport(192f,192f,watch=true))
        assertEquals(VesperViewport.WATCH,vesperViewport(900f,900f,watch=true))
    }
    @Test fun televisionTakesPriorityOverWindowSize() {
        assertEquals(VesperViewport.TELEVISION,vesperViewport(960f,540f,television=true))
        assertEquals(VesperViewport.TELEVISION,vesperViewport(480f,320f,television=true))
    }
    @Test fun normalPhoneAndPortraitTabletRetainFullExperience() {
        assertEquals(VesperViewport.STANDARD,vesperViewport(360f,780f))
        assertEquals(VesperViewport.STANDARD,vesperViewport(768f,1024f))
    }
    @Test fun foldAndResizeSelectFromWindowDimensions() {
        assertEquals(VesperViewport.EXPANDED,vesperViewport(840f,600f))
        assertEquals(VesperViewport.STANDARD,vesperViewport(839f,600f))
        assertEquals(VesperViewport.COMPACT,vesperViewport(280f,700f))
        assertEquals(VesperViewport.SHORT_WIDE,vesperViewport(780f,360f))
        assertEquals(VesperViewport.COMPACT,vesperViewport(360f,400f))
    }
    @Test fun safeInsetsAdaptToRoundAndTvSurfaces() {
        assertTrue(adaptiveHorizontalInset(192f,true,false)>adaptiveHorizontalInset(192f,false,false))
        assertEquals(48f,adaptiveHorizontalInset(1920f,false,true),.001f)
        assertTrue(adaptiveHorizontalInset(100f,true,false)<25f)
    }
    @Test fun fullAppPanesAreAdditive() {
        assertFalse(fullRoomPane(192f,192f,watch=true).twoPane)
        assertTrue(fullRoomPane(192f,192f,watch=true).verySmall)
        assertTrue(fullRoomPane(1200f,800f).twoPane)
        assertFalse(fullRoomPane(780f,360f).twoPane)
        assertTrue(fullRoomPane(780f,360f).short)
        assertTrue(fullRoomPane(960f,540f,television=true).remoteInput)
        assertEquals(1f,compatibilityDensityScale(360f),.001f)
        assertTrue(compatibilityDensityScale(192f) in .55f..1f)
    }
}
