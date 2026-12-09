package `in`.nishantapps.vesper.ui.player.share

import org.junit.Assert.*
import org.junit.Test

class ClipLrcTest {
    @Test fun parsesMultipleTimestampsAndFractionalSeconds() {
        val result=parseClipLrc("[ti:Test]\n[00:04.20][00:01.5]A test line\n[00:02.125]Next line\n[00:03]Another line")
        assertEquals(listOf(1500L,2125L,3000L,4200L),result.map { it.ms })
        assertEquals("A test line",result.first().text)
    }
    @Test fun rejectsBlankAndInvalidSeconds() {
        assertTrue(parseClipLrc("[00:61.00]Invalid\n[00:01.00] ").isEmpty())
    }
}
