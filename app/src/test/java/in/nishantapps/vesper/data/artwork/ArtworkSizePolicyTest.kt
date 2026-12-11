package `in`.nishantapps.vesper.data.artwork

import org.junit.Assert.*
import org.junit.Test

class ArtworkSizePolicyTest {
    @Test fun bucketsMatchPhysicalDisplaySize() {
        assertEquals(128,artworkSizeBucket(100))
        assertEquals(256,artworkSizeBucket(144))
        assertEquals(512,artworkSizeBucket(400))
        assertEquals(1024,artworkSizeBucket(900))
        assertEquals(1024,artworkSizeBucket(2000))
    }
}
