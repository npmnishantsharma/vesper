package `in`.nishantapps.vesper.ui.player

import org.junit.Assert.*
import org.junit.Test

class PlayerLayoutTest {
    @Test fun defaultsToOriginalVinyl() {
        assertEquals(PlayerLayout.VINYL,PlayerLayout.decode(null))
        assertEquals(PlayerLayout.VINYL,PlayerLayout.decode("unknown"))
    }
    @Test fun persistedLayoutsRoundTrip() {
        PlayerLayout.entries.forEach {assertEquals(it,PlayerLayout.decode(it.name))}
    }
}
