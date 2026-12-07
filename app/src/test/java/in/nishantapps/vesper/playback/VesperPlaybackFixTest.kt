package `in`.nishantapps.vesper.playback

import `in`.nishantapps.vesper.data.catalog.*

import com.metrolist.innertubex.models.response.PlayerResponse.StreamingData.Format
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class VesperPlaybackFixTest {
    private val gvs = "https://rr1---sn-example.googlevideo.com/videoplayback"

    @Test fun iosDirectBodyAndHeadersMatchDecoderReference() {
        val body = buildNativePlayerBody(NativePlayerSpecs.IOS, "abcdefghijk", "en", "IN", params = "2AMB")
        val client = body.getJSONObject("context").getJSONObject("client")
        assertEquals("IOS", client.getString("clientName"))
        assertEquals("21.26.4", client.getString("clientVersion"))
        assertEquals("iPhone", client.getString("osName"))
        assertEquals("18.3.2.22D82", client.getString("osVersion"))
        assertEquals("2AMB", body.getString("params"))
        assertTrue(body.getBoolean("contentCheckOk"))
        assertTrue(body.getBoolean("racyCheckOk"))
        assertTrue(body.getBoolean("videoCheckOk"))
        assertEquals("HTML5_PREF_WANTS",
            body.getJSONObject("playbackContext").getJSONObject("contentPlaybackContext").getString("html5Preference"))

        val headers = nativePlayerHeaders(NativePlayerSpecs.IOS)
        assertEquals("5", headers["X-YouTube-Client-Name"])
        assertEquals("21.26.4", headers["X-YouTube-Client-Version"])
        assertTrue(headers.getValue("User-Agent").startsWith("com.google.ios.youtube/21.26.4"))
        assertFalse(headers.containsKey("Cookie"))
        assertFalse(headers.containsKey("Authorization"))
    }

    @Test fun cpnIsUrlSafeAndAppendedOnceBeforeFragment() {
        val cpn = generateClientPlaybackNonce()
        assertTrue(cpn.matches(Regex("[A-Za-z0-9_-]{16}")))
        val withFragment = appendClientPlaybackNonce("$gvs?itag=251&ratebypass=yes#frag", "abc_DEF-0123456789")
        assertEquals("$gvs?itag=251&ratebypass=yes&cpn=abc_DEF-0123456789#frag", withFragment)
        val existing = "$gvs?itag=251&cpn=already"
        assertEquals(existing, appendClientPlaybackNonce(existing, cpn))
        val unsafe = "https://evil.example.org/videoplayback?itag=251"
        assertEquals(unsafe, appendClientPlaybackNonce(unsafe, cpn))
    }

    private fun originalXtags(): String {
        val entry = byteArrayOf(0x0A, 0x05) + "acont".toByteArray(Charsets.UTF_8) +
            byteArrayOf(0x12, 0x08) + "original".toByteArray(Charsets.UTF_8)
        val proto = byteArrayOf(0x0A, entry.size.toByte()) + entry
        return Base64.getUrlEncoder().withoutPadding().encodeToString(proto)
    }

    @Test fun prefersOriginalNonDrcOpusAudio() {
        val original = originalXtags()
        val dubbed = Format(
            itag = 251, url = "$gvs?itag=251&dub=1", mimeType = "audio/webm; codecs=\"opus\"",
            bitrate = 500_000, audioChannels = 2,
            audioTrack = Format.AudioTrack(id = "fr", displayName = "French", audioIsDefault = false)
        )
        val drc = Format(
            itag = 250, url = "$gvs?itag=250", mimeType = "audio/webm; codecs=\"opus\"",
            bitrate = 200_000, audioChannels = 2, xtags = original, isDrc = true
        )
        val m4a = Format(
            itag = 140, url = "$gvs?itag=140", mimeType = "audio/mp4; codecs=\"mp4a.40.2\"",
            bitrate = 128_000, audioChannels = 2, xtags = original
        )
        val opus = Format(
            itag = 251, url = "$gvs?itag=251", mimeType = "audio/webm; codecs=\"opus\"",
            bitrate = 160_000, audioChannels = 2, xtags = original
        )
        assertEquals(251, selectPreferredAudioFormat(listOf(dubbed, drc, m4a, opus))?.itag)
        assertEquals(140, selectPreferredAudioFormat(listOf(dubbed, drc, m4a, opus.copy(isDrc = true)))?.itag)
    }

    @Test fun muxedItag18IsAcceptedOnlyForExplicitMuxedFallback() {
        val player = JSONObject()
            .put("playabilityStatus", JSONObject().put("status", "OK"))
            .put("streamingData", JSONObject()
                .put("expiresInSeconds", "21600")
                .put("formats", JSONArray().put(JSONObject()
                    .put("itag", 18).put("url", "$gvs?itag=18")
                    .put("mimeType", "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"")
                    .put("width", 640).put("height", 360).put("bitrate", 256000)
                    .put("contentLength", "5000000"))))
        assertNull(nativeAudioStreamFromPlayer(player, NativePlayerSpecs.IOS, allowMuxed = false))
        val muxed = nativeAudioStreamFromPlayer(player, NativePlayerSpecs.IOS_PRODUCER, allowMuxed = true)
        assertNotNull(muxed)
        assertEquals(18, muxed?.itag)
        assertTrue(muxed?.mimeType?.startsWith("video/mp4") == true)
        assertEquals(AudioTransport.DIRECT, muxed?.transport)
    }

    @Test fun mediaHeadersKeepOnlyExactFirstPartyOriginsAndDropSecrets() {
        val kept = safeMediaHeaders(mapOf(
            "User-Agent" to "TestAgent",
            "Origin" to "https://music.youtube.com",
            "Referer" to "https://www.youtube.com/",
            "Cookie" to "SAPISID=secret",
            "Authorization" to "SAPISIDHASH secret",
            "X-Goog-Visitor-Id" to "Cgtsecret",
            "Range" to "bytes=0-100"
        ))
        assertEquals(setOf("User-Agent", "Origin", "Referer"), kept.keys)
        assertEquals(emptyMap<String, String>(), safeMediaHeaders(mapOf(
            "Origin" to "https://music.youtube.com.evil.org",
            "Referer" to "https://m.youtube.com/"
        )))
    }

    @Test fun hardContentDenialsAreNeverTreatedAsSoftClientFallbacks() {
        for (code in listOf("age_restricted", "region_unavailable", "entitlement_required",
            "account_restricted", "content_unavailable", "protected")) {
            assertTrue(code, code in hardPlaybackDenials)
        }
        for (code in listOf("login_required", "client_unsupported", "reload_required", "unknown_status")) {
            assertFalse(code, code in hardPlaybackDenials)
        }
    }

    @Test fun continuationTopLevelContentsAndPlaylistIdsWithoutPageTypeAreParsed() {
        val doc = JSONObject("""{"contents":{"sectionListRenderer":{"contents":[{"musicShelfRenderer":{"contents":[{"musicResponsiveListItemRenderer":{"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Playlist","navigationEndpoint":{"browseEndpoint":{"browseId":"MPSPPL_example"}}}]}}}]}}]}}]}},"continuationContents":null,"trackingParams":"x","onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next-token"}}}}]}}]}""")
        val records = InnerTubeClient.parseRecords(doc)
        assertEquals(1, records.size)
        assertEquals(YouTubeKind.PLAYLIST, records.single().remoteKind)
        assertEquals("next-token", InnerTubeClient.continuationOf(doc))

        val card = JSONObject("""{"musicCardShelfRenderer":{"title":{"runs":[{"text":"Card Song"}]},"onTap":{"watchEndpoint":{"videoId":"abcdefghijk"}}}}""")
        val cardRecord = InnerTubeClient.parseRecords(card).single()
        assertEquals(YouTubeKind.SONG, cardRecord.remoteKind)
        assertEquals("abcdefghijk", cardRecord.remoteId)
    }
}
