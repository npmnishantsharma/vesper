package `in`.nishantapps.vesper.playback.insights

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import `in`.nishantapps.vesper.data.home.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class MoodSessionsTest {
    private fun local(id:String,title:String,genre:String="Song",seconds:Int=180,artist:String="A")=
        Record("local-$id",title,artist,Source.LOCAL,genre,
            tracks=listOf(Track(title,seconds,"file:///$id","local-$id",artist=artist)))
    private fun remote(id:String="abcdefghijk",seconds:Int=120)=
        Record("yt-song-$id","Example","B",Source.YOUTUBE,"Song",
            tracks=listOf(Track("Example",seconds,"https://music.youtube.com/watch?v=$id","yt-track-$id")),
            remoteKind=YouTubeKind.SONG,remoteId=id)
    @Test fun exactMoodEvidenceNotTitleGuessing() {
        val tagged=local("1","Example")
        val genre=local("2","Example Two","Chill")
        val unrelated=local("3","Chill")
        val records=listOf(tagged,genre,unrelated)
        val session=buildMoodSession(SessionMood.CHILL,30,records,
            listOf(MoodTag(speedDialPin(tagged)!!,setOf(SessionMood.CHILL))),emptyList(),
            records.map{it.id}.toSet(),emptySet(),emptySet(),Random(2))
        assertEquals(setOf(tagged.id,genre.id),session.record.tracks.map{it.id}.toSet())
        assertTrue(session.record.isGeneratedMix)
    }
    @Test fun savedRemoteTagsRestoreWithoutCatalogAndKeepMultipleMoods() {
        val song=remote()
        val restored=MoodTagsCodec.decode(MoodTagsCodec.encode(listOf(
            MoodTag(speedDialPin(song)!!,setOf(SessionMood.FOCUS,SessionMood.CHILL)))))
        assertEquals(setOf(SessionMood.FOCUS,SessionMood.CHILL),restored.single().moods)
        val session=buildMoodSession(SessionMood.FOCUS,15,emptyList(),restored,emptyList(),
            emptySet(),emptySet(),emptySet(),Random(1))
        assertEquals("yt-track-abcdefghijk",session.record.tracks.single().id)
    }
    @Test fun excludesMissingLocalAndDeduplicatesProviderPicks() {
        val missing=local("lost","Missing","Chill")
        val song=remote()
        val session=buildMoodSession(SessionMood.CHILL,15,listOf(missing),emptyList(),listOf(song,song),
            emptySet(),emptySet(),emptySet(),Random(3))
        assertEquals(1,session.record.tracks.size)
        assertEquals(1,session.providerTracks)
    }
    @Test fun targetsLengthAndReportsUnknownDuration() {
        val catalog=(1..15).map{local(it.toString(),"Song $it","Focus",180)}
        val ids=catalog.map{it.id}.toSet()
        val session=buildMoodSession(SessionMood.FOCUS,15,catalog,emptyList(),emptyList(),ids,emptySet(),emptySet(),Random(4))
        assertEquals(900,session.estimatedSeconds)
        assertFalse(session.hasUnknownDuration)
        val unknown=buildMoodSession(SessionMood.FOCUS,15,emptyList(),emptyList(),listOf(remote(seconds=0)),
            emptySet(),emptySet(),emptySet())
        assertEquals(180,unknown.estimatedSeconds)
        assertTrue(unknown.hasUnknownDuration)
    }
    @Test fun noMatchingMoodReturnsEmptyRatherThanUnrelatedTracks() {
        val song=local("1","Happy")
        val session=buildMoodSession(SessionMood.HAPPY,15,listOf(song),emptyList(),emptyList(),
            setOf(song.id),emptySet(),emptySet())
        assertTrue(session.record.tracks.isEmpty())
    }
}
