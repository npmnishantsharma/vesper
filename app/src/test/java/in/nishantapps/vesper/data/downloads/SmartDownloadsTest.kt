package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test

class SmartDownloadsTest {
    private val now=1_700_000_000_000L
    private val day=24L*60*60*1000
    private fun stat(video:String,plays:Int,ageDays:Long,title:String=video)=
        PlayStat(video,title,"Artist",180,plays,now-ageDays*day)

    @Test fun repeatsBeatOneOffPlays() {
        val picks=smartDownloadPicks(listOf(
            stat("aaaaaaaaaaa",1,1),stat("bbbbbbbbbbb",6,3),stat("ccccccccccc",2,10)
        ),emptySet(),5,now)
        assertEquals("bbbbbbbbbbb",picks.first().videoId)
        assertTrue(picks.none{it.videoId=="aaaaaaaaaaa"})
        assertEquals(2,picks.size)
    }
    @Test fun recentListeningOutranksStaleFavourites() {
        val picks=smartDownloadPicks(listOf(
            stat("aaaaaaaaaaa",2,60),stat("bbbbbbbbbbb",2,1)
        ),emptySet(),5,now)
        assertEquals("bbbbbbbbbbb",picks.first().videoId)
    }
    @Test fun savedAndInvalidSongsAreSkipped() {
        val picks=smartDownloadPicks(listOf(
            stat("aaaaaaaaaaa",5,1),stat("bbbbbbbbbbb",5,1),stat("bad",9,1)
        ),setOf("aaaaaaaaaaa"),5,now)
        assertEquals(listOf("bbbbbbbbbbb"),picks.map{it.videoId})
    }
    @Test fun limitIsRespected() {
        val stats=(0 until 20).map{stat("vid%08d".format(it).take(11),3,1)}
        assertEquals(3,smartDownloadPicks(stats,emptySet(),3,now).size)
        assertTrue(smartDownloadPicks(stats,emptySet(),0,now).isEmpty())
        assertTrue(smartDownloadPicks(emptyList(),emptySet(),5,now).isEmpty())
    }
    @Test fun tiedScoresAreOrderedStablyByTitle() {
        val picks=smartDownloadPicks(listOf(
            PlayStat("aaaaaaaaaaa","Zebra","A",10,2,now),
            PlayStat("bbbbbbbbbbb","Apple","A",10,2,now)
        ),emptySet(),5,now)
        assertEquals(listOf("Apple","Zebra"),picks.map{it.title})
    }
}
