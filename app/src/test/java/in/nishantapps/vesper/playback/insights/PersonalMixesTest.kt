package `in`.nishantapps.vesper.playback.insights

import `in`.nishantapps.vesper.core.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class PersonalMixesTest {
    private val day=LocalDate.of(2026,12,8)
    private fun song(n:Int,artist:String="Artist A"):Record {
        val id="local-$n"
        val t=Track("Song $n",120,"content://media/audio/$n",id,artist=artist)
        return Record(id,t.title,artist,Source.LOCAL,"Song",tracks=listOf(t))
    }
    private fun row(n:Int,ms:Long,artist:String="Artist A",date:LocalDate=day)=
        InsightDelta("s",InsightTrack("local-$n","Song $n",artist,"",false),date,ms,1)
    @Test fun ranksRealListeningAndFindsLessPlayedArtistTracks() {
        val mixes=personalMixes(listOf(song(1),song(2),song(3,"Artist B")),emptySet(),listOf(row(1,100000)),day)
        assertEquals(listOf("local-1"),mixes.first{it.kind==MixKind.REPEAT}.tracks.map{it.id})
        assertEquals(listOf("local-2"),mixes.first{it.kind==MixKind.DISCOVER}.tracks.map{it.id})
        assertEquals(3,mixes.first().tracks.size)
        assertTrue(mixes.first().record(day).isGeneratedMix)
    }
    @Test fun coldStartDoesNotInventListeningAndUsesSavedArtists() {
        val mixes=personalMixes(listOf(song(1),song(2),song(3,"Artist B")),setOf("local-1"),emptyList(),day)
        assertTrue(mixes.first{it.kind==MixKind.REPEAT}.tracks.isEmpty())
        assertEquals(listOf("local-2"),mixes.first{it.kind==MixKind.DISCOVER}.tracks.map{it.id})
    }
    @Test fun dailyRotationIsBoundedDeterministicAndDuplicateFree() {
        val catalog=(1..80).map{song(it)}
        val a=personalMixes(catalog+catalog,emptySet(),emptyList(),day).first().tracks
        assertEquals(30,a.size)
        assertEquals(a,personalMixes(catalog.reversed(),emptySet(),emptyList(),day).first().tracks)
        assertEquals(30,a.map{it.id}.distinct().size)
        assertNotEquals(a,personalMixes(catalog,emptySet(),emptyList(),day.plusDays(1)).first().tracks)
    }
    @Test fun historyCanRecoverOnlineReferencesButNotMissingLocalPaths() {
        val online=InsightDelta("s",InsightTrack("yt-track-abcdefghijk","Track","Artist","",true),day,12000,1)
        val mixes=personalMixes(emptyList(),emptySet(),listOf(row(1,50000),online),day)
        val track=mixes.first{it.kind==MixKind.REPEAT}.tracks.single()
        assertEquals("yt-track-abcdefghijk",track.id)
        assertEquals("https://music.youtube.com/watch?v=abcdefghijk",track.uri)
    }
    @Test fun customStatisticsRangeUsesRequestedDates() {
        val start=LocalDate.of(2026,1,1)
        val data=summarizeRange(listOf(row(1,5000,date=start.minusDays(1)),row(2,60000,date=start),
            row(3,30000,date=day)),start,day)
        assertEquals(90000L,data.ms)
        assertEquals(2,data.unique)
        assertEquals(start,data.days.first().date)
        assertEquals(day,data.days.last().date)
    }
}
