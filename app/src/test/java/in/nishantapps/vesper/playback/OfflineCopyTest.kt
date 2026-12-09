package `in`.nishantapps.vesper.playback

import org.junit.Assert.*
import org.junit.Test

class OfflineCopyTest {
    private fun stream(transport: AudioTransport, url: String) =
        RemoteAudioStream(url, ttlSeconds = 60, transport = transport, contentLength = 1_000_000)

    @Test fun directAndRangedStreamsCanBeSaved() {
        assertTrue(stream(AudioTransport.DIRECT, "https://rr1---sn-abc.googlevideo.com/videoplayback?expire=1&id=a").canSaveOffline())
        assertTrue(stream(AudioTransport.RANGED, "https://rr2---sn-def.googlevideo.com/videoplayback?expire=2&id=b").canSaveOffline())
    }

    @Test fun adaptiveAndProtectedTransportsAreRejected() {
        assertFalse(stream(AudioTransport.HLS, "https://manifest.googlevideo.com/manifest/hls/a").canSaveOffline())
        assertFalse(stream(AudioTransport.SABR, "https://rr3---sn-ghi.googlevideo.com/videoplayback?expire=3&id=c").canSaveOffline())
    }

    @Test fun foreignHostsAndCleartextAreRejected() {
        assertFalse(stream(AudioTransport.DIRECT, "https://evil.example.com/videoplayback").canSaveOffline())
        assertFalse(stream(AudioTransport.DIRECT, "http://rr1---sn-abc.googlevideo.com/videoplayback").canSaveOffline())
    }
}
