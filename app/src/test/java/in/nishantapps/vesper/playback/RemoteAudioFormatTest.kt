package `in`.nishantapps.vesper.playback



import org.junit.Assert.*
import org.junit.Test

class RemoteAudioFormatTest {
    private val base = "https://rr1---sn-example.googlevideo.com/videoplayback"

    @Test fun prefersHighestBitrateNonDrcAudio() {
        val low = DirectAudioFormat(base + "?itag=140", "audio/mp4; codecs=mp4a.40.2", 128000)
        val high = DirectAudioFormat(base + "?itag=251", "audio/webm; codecs=opus", 160000)
        val drc = DirectAudioFormat(base + "?itag=251&drc=1", "audio/webm", 200000, true)
        val video = DirectAudioFormat(base + "?itag=137", "video/mp4", 2000000)
        assertEquals(high, selectDirectAudio(listOf(low, high, drc, video)))
    }

    @Test fun rejectsMissingAndUnsafeUrls() {
        val urls = listOf("", "http://googlevideo.com/path", "https://googlevideo.com.example.org/path",
            "https://user@googlevideo.com/path", "https://example.org/path")
        assertNull(selectDirectAudio(urls.map { DirectAudioFormat(it, "audio/mp4", 320000) }))
    }

    @Test fun preservesReturnedUrlExactly() {
        val url = base + "?expire=12345&sig=opaque%2Bvalue&n=opaque"
        assertEquals(url, selectDirectAudio(listOf(DirectAudioFormat(url, "audio/mp4", 128000)))?.url)
    }

    @Test fun distinguishesMissingFormatsFromMissingDirectUrls() {
        assertEquals(AudioFailure.NO_FORMATS, classifyAudioFailure(emptyList(), 0))
        assertEquals(AudioFailure.PROTECTED, classifyAudioFailure(emptyList(), 1))
        assertEquals(AudioFailure.MISSING_URL, classifyAudioFailure(listOf(DirectAudioFormat("", "audio/webm", 160000)), 0))
    }

    @Test fun distinguishesUnsupportedMimeFromRejectedAddress() {
        assertEquals(AudioFailure.UNSUPPORTED_MIME, classifyAudioFailure(listOf(DirectAudioFormat(base, "audio/example", 160000)), 0))
        assertEquals(AudioFailure.INVALID_URL, classifyAudioFailure(listOf(DirectAudioFormat("https://example.org/path", "audio/mp4", 160000)), 0))
        assertNull(selectDirectAudio(listOf(DirectAudioFormat("https://googlevideo.com:8080/path", "audio/mp4", 160000))))
    }

    @Test fun fallsBackWhenAPlayerClientOmitsTheDirectUrl() {
        val first = evaluateAudioCandidate(
            listOf(DirectAudioFormat("", "audio/mp4", 128000)), 0, 100
        )
        assertNull(first.stream)
        assertEquals(AudioFailure.MISSING_URL, first.failure)

        val url = base + "?itag=140&sig=opaque"
        val alternate = evaluateAudioCandidate(
            listOf(DirectAudioFormat(url, "audio/mp4", 128000)), 0, 100
        )
        assertEquals(url, alternate.stream?.url)
    }

    @Test fun refreshesRejectedStreamsOnlyOnce() {
        assertTrue(shouldRefreshAudioStream(403, 1))
        assertTrue(shouldRefreshAudioStream(410, 1))
        assertFalse(shouldRefreshAudioStream(404, 1))
        assertFalse(shouldRefreshAudioStream(403, 2))
    }

    @Test fun reportsUsefulStreamFailureMessages() {
        assertTrue(remoteAudioFailureMessage(403).contains("rejected"))
        assertEquals(
            "The audio stream expired or is no longer available. Retry playback.",
            remoteAudioFailureMessage(410)
        )
        assertEquals("This track is unavailable.", remoteAudioFailureMessage(null, "This track is unavailable."))
    }
}
