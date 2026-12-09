package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test

class AudioDownloadsTest {
    @Test fun directLinksRequireHttpsAndNoCredentials() {
        assertNotNull(directAudioUri("https://example.org/song.mp3"))
        assertNotNull(directAudioUri("https://rr1---sn-abc.googlevideo.com/videoplayback?expire=1&id=a"))
        assertNull(directAudioUri("http://example.org/song.mp3"))
        assertNull(directAudioUri("https://user:pass@example.org/song.mp3"))
        assertNull(directAudioUri("file:///song.mp3"))
        assertNull(directAudioUri("https://example.org/index.m3u8"))
    }
    @Test fun rejectsHtmlAndStreamingManifestTypes() {
        assertTrue(isAudioResponse("audio/mpeg"))
        assertTrue(isAudioResponse("application/octet-stream"))
        assertFalse(isAudioResponse("text/html"))
        assertFalse(isAudioResponse("audio/x-mpegurl"))
        assertFalse(isAudioResponse("application/dash+xml"))
    }
    @Test fun progressHandlesUnknownLength() {
        assertNull(DownloadProgress("Audio",50,null).fraction)
        assertEquals(.5f,DownloadProgress("Audio",50,100).fraction!!,.001f)
        assertEquals(1f,DownloadProgress("Audio",101,100).fraction!!,.001f)
    }
}
