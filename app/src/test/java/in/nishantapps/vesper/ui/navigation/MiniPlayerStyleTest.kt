package `in`.nishantapps.vesper.ui.navigation

import org.junit.Assert.*
import org.junit.Test

class MiniPlayerStyleTest {
    @Test fun existingInstallationsKeepCapsule() {
        assertEquals(MiniPlayerStyle.CAPSULE,MiniPlayerStyle.decode(null))
        assertEquals(MiniPlayerStyle.CAPSULE,MiniPlayerStyle.decode("unknown"))
    }
    @Test fun savedStylesRoundTrip() {
        MiniPlayerStyle.entries.forEach{assertEquals(it,MiniPlayerStyle.decode(it.name))}
    }
    @Test fun albumClearanceTracksEachStyle() {
        assertEquals(78,MiniPlayerStyle.CAPSULE.albumClearance)
        assertEquals(66,MiniPlayerStyle.COMPACT.albumClearance)
        assertEquals(170,MiniPlayerStyle.ARTWORK.albumClearance)
        MiniPlayerStyle.entries.forEach{assertTrue(it.radius<=it.height/2)}
    }
}
