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
    @Test fun instrumentalGapsDoNotHighlightButKeepScrollAnchor() {
        val cues=listOf(cue(1000,"Example A"),cue(3500,"Example B"))
        assertEquals(-1,activeSungCue(cues,null,999))
        assertEquals(0,activeSungCue(cues,null,1000))
        assertEquals(0,activeSungCue(cues,null,1999))
        assertEquals(-1,activeSungCue(cues,null,2000))
        assertEquals(0,activePlaybackCue(cues,3000))
        assertEquals(1,activeSungCue(cues,null,3500))
        assertEquals(-1,activeSungCue(cues,null,4500))
    }

    @Test fun wordTimingClearsDuringGapsInsideTheSameLine() {
        val cue=YouTubeTranscriptCue(1000,4000,"One two")
        val line=WordLyricLine(cue,listOf(TimedWord(0,3,1000,1500),TimedWord(4,7,3000,3500)))
        val rich=RichLyrics(listOf(line),"abcdefghijk","","")
        val cues=listOf(cue)
        assertEquals(0,activeSungCue(cues,rich,1250))
        assertEquals(-1,activeSungCue(cues,rich,1500))
        assertEquals(-1,activeSungCue(cues,rich,2999))
        assertEquals(0,activeSungCue(cues,rich,3000))
        assertEquals(-1,activeSungCue(cues,rich,3500))
        assertEquals(-1,activeSungCue(cues,rich,5000))
    }

    @Test fun explicitInstrumentalMarkersAndLrcEmptyRowsClearHighlight() {
        val cues=parseLrc("[00:01.00]Example A\n[00:02.00]\n[00:04.00]Example B\n[00:05.00][Music]",10000)
        assertEquals(listOf(1000L,1000L),cues.map { it.durationMs })
        assertEquals(-1,activeSungCue(cues,null,3000))
        assertEquals(-1,activeSungCue(cues,null,7000))
        assertEquals(-1,activeSungCue(listOf(cue(1000,"[Instrumental]")),null,1100))
        assertEquals(-1,activeSungCue(listOf(cue(1000,"♪ ♫")),null,1100))
        val enhanced=parseEnhancedLrc("[00:01.00]<00:01.00>One <00:01.50>two<00:02.00>\n[00:03.00]Another line\n[00:04.00]\n[00:08.00]Last line",10000)
        assertEquals(1000L,enhanced[1].cue.durationMs)
    }
}
