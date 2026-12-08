package `in`.nishantapps.vesper.ui.player

import org.junit.Assert.*
import `in`.nishantapps.vesper.ui.navigation.miniGesture
import org.junit.Test

class PlayerGesturesTest {
    @Test fun directionAndDistance() {
        assertEquals(PlayerGesture.NEXT,swipeDirection(-90f,10f,48f))
        assertEquals(PlayerGesture.PREVIOUS,swipeDirection(90f,10f,48f))
        assertEquals(PlayerGesture.MINIMIZE,swipeDirection(10f,90f,48f))
        assertEquals(PlayerGesture.EXPAND,swipeDirection(10f,-90f,48f))
        assertNull(swipeDirection(20f,0f,48f))
        assertNull(swipeDirection(80f,80f,48f))
    }
    @Test fun vinylRingIsSeparateFromCenter() {
        assertFalse(isVinylSeekRing(100f,100f,200f,200f))
        assertFalse(isVinylSeekRing(130f,100f,200f,200f))
        assertTrue(isVinylSeekRing(100f,10f,200f,200f))
        assertTrue(isVinylSeekRing(190f,100f,200f,200f))
    }
    @Test fun settingsIndependentlyPersist() {
        var prefs=PlayerGesturePreferences()
        PlayerGesture.entries.forEach{assertTrue(prefs.enabled(it))}
        prefs=prefs.with(PlayerGesture.NEXT,false)
        assertFalse(prefs.enabled(PlayerGesture.NEXT))
        assertTrue(prefs.enabled(PlayerGesture.PREVIOUS))
        assertEquals(prefs,PlayerGesturePreferences.decode(prefs.mask))
        assertTrue(prefs.with(PlayerGesture.NEXT,true).enabled(PlayerGesture.NEXT))
    }
    @Test fun miniGesturesAreIndependentOfFullPlayer() {
        assertEquals(PlayerGesture.MINI_NEXT,miniGesture(PlayerGesture.NEXT))
        assertEquals(PlayerGesture.MINI_PREVIOUS,miniGesture(PlayerGesture.PREVIOUS))
        assertEquals(PlayerGesture.DISMISS,miniGesture(PlayerGesture.MINIMIZE))
        assertEquals(PlayerGesture.EXPAND,miniGesture(PlayerGesture.EXPAND))
        assertNull(miniGesture(PlayerGesture.LIKE))
        val prefs=PlayerGesturePreferences().with(PlayerGesture.DISMISS,false)
        assertTrue(prefs.enabled(PlayerGesture.MINIMIZE))
        assertFalse(prefs.enabled(PlayerGesture.DISMISS))
        assertEquals(prefs,PlayerGesturePreferences.decode(prefs.mask))
    }
}
