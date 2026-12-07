package `in`.nishantapps.vesper.playback



import com.metrolist.innertubex.sabr.SabrChunk
import kotlinx.coroutines.flow.flowOf
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class PlaybackTransportTest {
    @get:Rule val temp = TemporaryFolder()
    private val direct = "https://media.googlevideo.com/videoplayback"
    private fun response(status: String) = JSONObject().put("playabilityStatus", JSONObject().put("status", status))
    @Test fun accessDenialsAreNotOverridden() {
        assertNull(playbackAccessFailure(response("OK")))
        assertEquals("login_required", playbackAccessFailure(response("LOGIN_REQUIRED"))?.first)
        assertEquals("age_restricted", playbackAccessFailure(response("AGE_CHECK_REQUIRED"))?.first)
        assertEquals("unplayable", playbackAccessFailure(response("UNPLAYABLE"))?.first)
        assertEquals("unknown_status", playbackAccessFailure(JSONObject())?.first)
        val age = response("OK")
        age.getJSONObject("playabilityStatus").put("ageGated", true)
        assertEquals("age_restricted", playbackAccessFailure(age)?.first)
    }
    @Test fun denialReasonsAreClassifiedWithoutChangingTheVerdict() {
        val examples = mapOf(
            "Video is unavailable in your country" to "region_unavailable",
            "This video is restricted for supervised accounts" to "account_restricted",
            "Sign in to verify your age" to "age_restricted",
            "YouTube Music Premium required" to "entitlement_required",
            "This video is not available on this app" to "client_unsupported",
            "This video is private" to "content_unavailable"
        )
        for ((reason, expected) in examples) {
            val doc = response("UNPLAYABLE")
            doc.getJSONObject("playabilityStatus").put("reason", reason)
            assertEquals(expected, playbackAccessFailure(doc)?.first)
        }
    }
    @Test fun signedUrlsAreRedactedIncludingPathParameters() {
        assertEquals("https://media.googlevideo.com/videoplayback?[redacted]",
            redactedStreamUrl(direct + "?sig=secret&ip=private"))
        assertEquals("https://media.googlevideo.com/api/manifest/[redacted]",
            redactedStreamUrl("https://media.googlevideo.com/api/manifest/hls_playlist/token/secret"))
        assertEquals("[unavailable]", redactedStreamUrl("https://example.org/secret"))
        assertEquals("[unavailable]", redactedStreamUrl("https://user:password@media.googlevideo.com/videoplayback"))
    }
    @Test fun nestedProviderDenialIsRecognized() {
        val doc = JSONObject("""{"playabilityStatus":{"status":"UNPLAYABLE","errorScreen":{"playerErrorMessageRenderer":{"reason":{"runs":[{"text":"This video is unavailable in your country"}]}}}}}""")
        assertEquals("region_unavailable", playbackAccessFailure(doc)?.first)
    }
    @Test fun debugReasonRemovesLinksAndSensitiveDetails() {
        val status = JSONObject().put("reason", "Playback failed. Visit https://example.org/private?sig=secret")
        assertEquals("Playback failed. Visit [link]", sanitizedPlaybackReason(status))
        status.put("reason", "Playback unavailable for user@example.org. token=private")
        assertEquals("Playback unavailable for [email]. [sensitive detail]", sanitizedPlaybackReason(status))
    }
    @Test fun reloadIsDistinctFromContentOrAccountDenial() {
        val doc = response("UNPLAYABLE")
        val status = doc.getJSONObject("playabilityStatus")
        status.put("reason", "The page needs to be reloaded.")
        assertEquals("reload_required", playbackAccessFailure(doc)?.first)
        status.put("reason", "The page needs to be reloaded. Restricted mode is enabled.")
        assertEquals("account_restricted", playbackAccessFailure(doc)?.first)
        status.put("status", "LOGIN_REQUIRED").put("reason", "The page needs to be reloaded.")
        assertEquals("login_required", playbackAccessFailure(doc)?.first)
    }
    @Test fun drmIsRejected() {
        val doc = JSONObject("""{"playabilityStatus":{"status":"OK"},"streamingData":{"adaptiveFormats":[{"mimeType":"audio/mp4","drmFamilies":["WIDEVINE"]}]}}""")
        assertEquals("protected", playbackAccessFailure(doc)?.first)
    }
    @Test fun authorizedAccountStreamsRespectProviderDecision() {
        val doc = response("OK")
        val data = JSONObject().put("expiresInSeconds", 120)
            .put("adaptiveFormats", org.json.JSONArray().put(JSONObject()
                .put("url", direct).put("mimeType", "audio/webm").put("itag", 251)
                .put("contentLength", 1000).put("bitrate", 128000)))
        doc.put("streamingData", data)
        assertEquals(251, authorizedAccountStream(doc).itag)
        data.remove("adaptiveFormats")
        data.put("hlsManifestUrl", "https://manifest.googlevideo.com/api/manifest/hls_playlist/test")
        assertEquals(AudioTransport.HLS, authorizedAccountStream(doc).transport)
        doc.getJSONObject("playabilityStatus").put("status", "UNPLAYABLE")
        assertThrows(RemoteAudioUnavailable::class.java) { authorizedAccountStream(doc) }
    }

    @Test fun recoverOnlyTransientTransportFailures() {
        assertTrue(canReprepareMedia(MediaHttpFailure(410)))
        assertTrue(canReprepareMedia(MediaHttpFailure(503)))
        assertTrue(canReprepareMedia(MediaTransientFailure()))
        assertTrue(canReprepareMedia(MediaHttpFailure(403)))
        assertFalse(canReprepareMedia(MediaHttpFailure(401)))
        assertFalse(canReprepareMedia(MediaHttpFailure(404)))
        assertFalse(canReprepareMedia(RemoteAudioUnavailable("Not available")))
        assertFalse(canReprepareMedia(IOException("Unknown SABR protocol rejection")))
    }

    @Test fun hlsManifestValidation() {
        assertTrue(isAllowedHlsUrl("https://manifest.googlevideo.com/api/manifest/hls_playlist/test"))
        assertTrue(isAllowedHlsUrl("https://www.youtube.com/api/manifest/hls_playlist/test"))
        assertFalse(isAllowedHlsUrl("https://youtube.com.evil.org/api/manifest/test"))
        assertFalse(isAllowedHlsUrl("https://www.youtube.com/watch"))
        assertFalse(isAllowedHlsUrl("http://manifest.googlevideo.com/api/manifest/test"))
    }
    @Test fun rangedRequiresValidSizeAndFormatRefreshPreservesIdentity() {
        val stream = RemoteAudioStream(direct, 120, transport = AudioTransport.RANGED, contentLength = 1000, itag = 251)
        assertTrue(isSupportedStream(stream))
        assertFalse(isSupportedStream(stream.copy(contentLength = null)))
        assertFalse(isSupportedStream(stream.copy(rangeChunkSize = 0)))
        assertTrue(sameAudioFormat(stream, stream.copy(url = direct + "?x=1")))
        assertFalse(sameAudioFormat(stream, stream.copy(itag = 140)))
        assertFalse(sameAudioFormat(stream, stream.copy(contentLength = 1001)))
    }
    private fun chunk(offset: Long, vararg bytes: Int) =
        SabrChunk(bytes.map { it.toByte() }.toByteArray(), offset, offset == 0L, null, null, null)

    @Test fun sabrSpoolSupportsOverlapsAndBackwardReads() {
        val dir = temp.newFolder()
        val chunks = flowOf(chunk(0, 1, 2, 3), chunk(2, 3, 4, 5))
        SabrByteStore(dir, chunks, { 1L }, { System.nanoTime() / 1_000_000L }).use { store ->
            val buffer = ByteArray(3)
            assertEquals(2, store.read(3, buffer, 0, 2))
            assertArrayEquals(byteArrayOf(4, 5, 0), buffer)
            assertEquals(3, store.read(0, buffer, 0, 3))
            assertArrayEquals(byteArrayOf(1, 2, 3), buffer)
            assertEquals(-1, store.read(5, buffer, 0, 3))
        }
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }
    @Test fun sabrRejectsGaps() {
        SabrByteStore(temp.newFolder(), flowOf(chunk(5, 1, 2)), { 1L }, { System.nanoTime() / 1_000_000L }).use { store ->
            assertThrows(IOException::class.java) { store.read(0, ByteArray(2), 0, 2) }
        }
    }
}
