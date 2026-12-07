package `in`.nishantapps.vesper.playback.lyrics

import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.ui.player.*

import org.junit.Assert.*
import org.junit.Test

class LyricsPlaybackTest {
    private fun cue(at:Long,label:String)=YouTubeTranscriptCue(at,1000,label)

    @Test fun ordersValidProviderTimestampsWithoutInventingTiming() {
        val first=cue(1000,"Example A")
        val second=cue(3500,"Example B")
        val last=cue(5200,"Example C")
        val cues=orderedPlaybackCues(listOf(last,first,second,first,cue(-1,"Invalid"),cue(800," ")))
        assertEquals(listOf(first,second,last),cues)
        assertEquals(-1,activePlaybackCue(cues,999))
        assertEquals(0,activePlaybackCue(cues,1000))
        assertEquals(0,activePlaybackCue(cues,3499))
        assertEquals(1,activePlaybackCue(cues,3500))
        assertEquals(2,activePlaybackCue(cues,9000))
        assertEquals(0,activePlaybackCue(cues,1100))
    }

    @Test fun emptyCaptionsHaveNoActiveLine() {
        assertEquals(-1,activePlaybackCue(emptyList(),5000))
    }
}
