package `in`.nishantapps.vesper.playback.lyrics

import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue
import org.junit.Assert.*
import org.junit.Test

class SharedLyricLinesTest {
    @Test fun sharesSuccessfulLyricsWithoutDowngrading() {
        val key=LyricLineKey("test-scope-1","track",180)
        val native=LyricLines(listOf(YouTubeTranscriptCue(1000,500,"Example")),"YouTube Music",30)
        SharedLyricLines.put(key,native)
        SharedLyricLines.put(key,LyricLines(emptyList(),"Failed",99))
        SharedLyricLines.put(key,native.copy(source="Captions",priority=10))
        assertEquals(native,SharedLyricLines.get(key))
        val rich=native.copy(source="Timed provider",priority=43)
        SharedLyricLines.put(key,rich)
        assertEquals(rich,SharedLyricLines.get(key))
    }
    @Test fun scopeTrackAndDurationAreIsolated() {
        val key=LyricLineKey("test-scope-2","track",180)
        SharedLyricLines.put(key,LyricLines(listOf(YouTubeTranscriptCue(1000,500,"Example")),"Provider",30))
        assertNull(SharedLyricLines.get(key.copy(scope="other")))
        assertNull(SharedLyricLines.get(key.copy(trackId="other")))
        assertNull(SharedLyricLines.get(key.copy(seconds=190)))
    }
    @Test fun durationUsesSameRoundingAsPlayer() {
        assertEquals(180,lyricDurationSeconds(179600))
        assertEquals(179,lyricDurationSeconds(179400))
        assertEquals(180,lyricDurationSeconds(-1,180))
    }
}
