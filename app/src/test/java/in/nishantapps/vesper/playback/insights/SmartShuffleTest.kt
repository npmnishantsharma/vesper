package `in`.nishantapps.vesper.playback.insights

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.playback.history.ListeningEntry
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

class SmartShuffleTest {
    private val today=LocalDate.of(2026,12,9)
    private fun t(id:String,artist:String)=Track(id,120,"file:///$id","local-$id",artist=artist)
    private fun order(tracks:List<Track>,current:Int=0,seed:Int=42)=
        smartUpcomingOrder(tracks,current,"",emptySet(),emptyList(),emptyList(),today,Random(seed))
    @Test fun preservesEveryUpcomingOccurrenceIncludingDuplicates() {
        val tracks=listOf(t("old","a"),t("current","b"),t("same","a"),t("same","a"),t("other","b"),t("last","c"))
        for(seed in 0..50) {
            val result=order(tracks,1,seed)
            assertEquals(listOf(2,3,4,5),result.sorted())
        }
    }
    @Test fun differentArtistAndSongPreferredWhenAvailable() {
        val tracks=listOf(t("current","a"),t("current","a"),t("other","a"),t("new","b"))
        for(seed in 0..30)assertEquals(3,order(tracks,seed=seed).first())
    }
    @Test fun movesNeverTouchCurrentOrPlayedTracks() {
        val moves=upcomingMoves(6,1,listOf(5,3,4,2))
        assertTrue(moves.all{it.first>1 && it.second>1})
        val actual=(0..5).toMutableList()
        moves.forEach{(from,to)->actual.add(to,actual.removeAt(from))}
        assertEquals(listOf(0,1,5,3,4,2),actual)
        assertTrue(upcomingMoves(6,1,listOf(2,2,3,4)).isEmpty())
    }
    @Test fun recencyDeprioritizesRecentlyPlayedSongsAcrossRandomSeeds() {
        val tracks=listOf(t("current","c"),t("recent","a"),t("fresh","b"))
        val history=listOf(ListeningEntry(Record("local-recent","recent","a",Source.LOCAL,"Song",tracks=listOf(tracks[1])),1))
        val recentFirst=(0..199).count{seed->
            smartUpcomingOrder(tracks,0,"",emptySet(),history,emptyList(),today,Random(seed)).first()==1
        }
        assertTrue("recent picked $recentFirst times",recentFirst<85)
    }
    @Test fun emptyAndShortQueuesAreSafe() {
        assertTrue(order(emptyList()).isEmpty())
        assertTrue(order(listOf(t("only","a"))).isEmpty())
        assertEquals(listOf(1),order(listOf(t("current","a"),t("next","a"))))
    }
}
