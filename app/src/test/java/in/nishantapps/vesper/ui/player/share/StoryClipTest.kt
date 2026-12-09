package `in`.nishantapps.vesper.ui.player.share

import org.junit.Assert.*
import org.junit.Test

class StoryClipTest {
    private val cues=listOf(ClipCue(1000,"first"),ClipCue(4000,"second"))
    @Test fun cueBoundaries() {
        assertEquals(-1,activeStoryCue(cues,999))
        assertEquals(0,activeStoryCue(cues,1000))
        assertEquals(1,activeStoryCue(cues,4000))
        assertEquals(-1,activeStoryCue(cues,16000))
    }
    @Test fun minimalHidesLyrics() {
        assertEquals(0f,storyLyricOpacity(3000,15000,3000,1000,4000,ClipMode.PLAYER),0f)
    }
    @Test fun hybridHoldsIntroAndOutro() {
        assertEquals(0f,storyLyricOpacity(1000,15000,2000,1000,4000,ClipMode.BOTH),0f)
        assertEquals(1f,storyLyricOpacity(3000,15000,3000,1000,4000,ClipMode.BOTH),0f)
        assertEquals(0f,storyLyricOpacity(14500,15000,3000,1000,4000,ClipMode.BOTH),0f)
    }
    @Test fun lyricFadesAtBoundaries() {
        assertEquals(.5f,storyLyricOpacity(110,15000,1110,1000,4000,ClipMode.LYRICS),.001f)
        assertEquals(.5f,storyLyricOpacity(2890,15000,3890,1000,4000,ClipMode.LYRICS),.001f)
    }
}
