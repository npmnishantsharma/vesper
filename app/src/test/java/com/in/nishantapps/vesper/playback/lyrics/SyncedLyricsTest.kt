package `in`.nishantapps.vesper.playback.lyrics

import `in`.nishantapps.vesper.ui.player.*

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SyncedLyricsTest {
    @Test fun parsesRealLrcTimestampsAndOffsets() {
        val cues=parseLrc("[offset:100]\n[00:04.2] Example B\n[00:01.05][00:07.125] Example A\n[00:99.00] Invalid\n[01:00.00] Too late",10000)
        assertEquals(listOf(1150L,4300L,7225L),cues.map{it.startOffsetMs})
        assertEquals(listOf(3150L,2925L,2775L),cues.map{it.durationMs})
        assertEquals(1,activePlaybackCue(cues,5000L))
    }

    @Test fun doesNotInventTimingForPlainText() {
        assertTrue(parseLrc("Example A\nExample B",10000).isEmpty())
        assertTrue(parseLrc("[00:01.00] Only one line",10000).isEmpty())
    }

    @Test fun parsesNativeTimedLyricsAndRejectsIncompleteTiming() {
        val json=JSONObject("""{"timedLyricsData":[{"lyricLine":"Example A","cueRange":{"startTimeMilliseconds":"1000","endTimeMilliseconds":"2000"}},{"lyricLine":"Example B","cueRange":{"startTimeMilliseconds":"3000","endTimeMilliseconds":"4000"}}]}""")
        val result=parseProviderTimedLyrics(json)!!
        assertEquals(listOf(1000L,3000L),result.cues.map{it.startOffsetMs})
        assertEquals("Example A\nExample B",result.plain)
        json.getJSONArray("timedLyricsData").getJSONObject(1).remove("cueRange")
        assertTrue(parseProviderTimedLyrics(json)!!.cues.isEmpty())
    }
}
