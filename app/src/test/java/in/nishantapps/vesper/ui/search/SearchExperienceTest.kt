package `in`.nishantapps.vesper.ui.search

import `in`.nishantapps.vesper.core.model.*

import org.junit.Assert.*
import org.junit.Test

class SearchExperienceTest {
    @Test fun historyDeduplicatesIgnoresBlankAndKeepsNewestFirst() {
        assertEquals(listOf("Blue","Green"),updatedSearchHistory(listOf("BLUE","Green")," Blue "))
        assertEquals(listOf("Blue"),updatedSearchHistory(listOf("Blue"),"   "))
        val history=(1..20).fold(emptyList<String>()){old,n->updatedSearchHistory(old,"query $n")}
        assertEquals(12,history.size)
        assertEquals("query 20",history.first())
        assertEquals("query 9",history.last())
    }

    @Test fun localMatchingUsesTitleAndArtistAndDeduplicates() {
        val track=Record("local-1","Evening Light","Example Artist",Source.LOCAL,"",tracks=emptyList())
        val other=track.copy(id="local-2",title="Morning")
        assertEquals(listOf(track),localSearchMatches(listOf(track,other,track),"LIGHT example"))
        assertEquals(listOf(track,other),localSearchMatches(listOf(track,other),"  artist  "))
        assertTrue(localSearchMatches(listOf(track),"").isEmpty())
        assertTrue(localSearchMatches(listOf(track),"evening unknown").isEmpty())
    }
}
