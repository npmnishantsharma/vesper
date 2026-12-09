package `in`.nishantapps.vesper.playback.lyrics

import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue
import org.junit.Assert.*
import org.junit.Test

class OfflineLyricsTest {
    @Test fun savedLyricsPreserveTimingsAndAttribution() {
        val bg=WordLyricLine(YouTubeTranscriptCue(1200,800,"Echo"),listOf(TimedWord(0,4,1200,2000)))
        val line=WordLyricLine(YouTubeTranscriptCue(1000,2000,"Hello"),listOf(TimedWord(0,2,1000,1500),
            TimedWord(2,5,1500,3000)),"Translation","Romanization",listOf(bg))
        val rich=RichLyrics(listOf(line),"abcdefghijk","Contributor","id",LyricsSource.UNISON)
        assertEquals(rich,OfflineLyricsCodec.decode(OfflineLyricsCodec.encode(rich),10))
    }
    @Test fun invalidSavedLyricsAreRejected() {
        assertNull(OfflineLyricsCodec.decode("{}",10))
        assertNull(OfflineLyricsCodec.decode("{}",0))
    }
}
