package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test

class HlsPlaylistTest {
    private val base="https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/1/id/abc/index.m3u8"

    @Test fun mediaPlaylistKeepsOrderDurationsAndEndMarker() {
        val text="""
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-TARGETDURATION:10
            #EXT-X-MEDIA-SEQUENCE:0
            #EXTINF:9.6,
            seg/000.m4s
            #EXTINF:10.0,
            seg/001.m4s
            #EXT-X-ENDLIST
        """.trimIndent()
        val playlist=parseHlsMedia(text,base)!!
        assertEquals(2,playlist.segments.size)
        assertEquals(19.6,playlist.seconds,0.001)
        assertTrue(playlist.ended)
        assertEquals("https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/1/id/abc/seg/000.m4s",
            playlist.segments.first().uri)
        assertNull(playlist.initSegment)
        assertNull(playlist.key)
    }

    @Test fun byteRangesResolveAgainstThePreviousSegment() {
        val text="""
            #EXTM3U
            #EXTINF:10,
            #EXT-X-BYTERANGE:1000@0
            file.m4s
            #EXTINF:10,
            #EXT-X-BYTERANGE:500
            file.m4s
            #EXT-X-ENDLIST
        """.trimIndent()
        val playlist=parseHlsMedia(text,base)!!
        val first=playlist.segments[0].range!!
        val second=playlist.segments[1].range!!
        assertEquals(0,first.effectiveStart)
        assertEquals(1000,first.length)
        assertEquals(1000,second.effectiveStart)
        assertEquals(500,second.length)
    }

    @Test fun initSegmentAndEncryptionAreParsed() {
        val text="""
            #EXTM3U
            #EXT-X-MAP:URI="init.mp4",BYTERANGE="720@0"
            #EXT-X-KEY:METHOD=AES-128,URI="../key?id=1",IV=0x0123456789ABCDEF0123456789ABCDEF
            #EXTINF:6,
            one.m4s
            #EXT-X-ENDLIST
        """.trimIndent()
        val playlist=parseHlsMedia(text,base)!!
        assertEquals("https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/1/id/abc/init.mp4",
            playlist.initSegment!!.uri)
        assertEquals(720,playlist.initSegment!!.range!!.length)
        val key=playlist.key!!
        assertTrue(key.encrypted)
        assertTrue(key.supported)
        assertEquals("https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/1/id/key?id=1",key.uri)
        assertEquals("0x0123456789ABCDEF0123456789ABCDEF",key.ivHex)
    }

    @Test fun unsupportedEncryptionIsReportedNotIgnored() {
        val text="""
            #EXTM3U
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="key.bin"
            #EXTINF:6,
            one.m4s
        """.trimIndent()
        val playlist=parseHlsMedia(text,base)!!
        assertFalse(playlist.key!!.supported)
        assertTrue(playlist.encrypted)
    }

    @Test fun methodNoneClearsTheKey() {
        val text="""
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="a.key"
            #EXTINF:6,
            one.m4s
            #EXT-X-KEY:METHOD=NONE
            #EXTINF:6,
            two.m4s
        """.trimIndent()
        assertNull(parseHlsMedia(text,base)!!.key)
    }

    @Test fun masterPlaylistPrefersTheAudioRendition() {
        val text="""
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="main",DEFAULT=YES,URI="audio/index.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=128000,CODECS="mp4a.40.2"
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=256000,CODECS="mp4a.40.2"
            high/index.m3u8
        """.trimIndent()
        assertTrue(isHlsMaster(text))
        assertEquals("https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/1/id/abc/audio/index.m3u8",
            hlsVariantUri(text,base))
    }

    @Test fun masterPlaylistFallsBackToTheHighestBandwidthVariant() {
        val text="""
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=128000
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=256000
            https://rr1---sn-abc.googlevideo.com/high/index.m3u8
        """.trimIndent()
        assertEquals("https://rr1---sn-abc.googlevideo.com/high/index.m3u8",hlsVariantUri(text,base))
    }

    @Test fun mediaPlaylistWithoutSegmentsIsRejected() {
        assertNull(parseHlsMedia("#EXTM3U\n#EXT-X-ENDLIST\n",base))
    }

    @Test fun bitrateEstimateIsReportedWhenKnown() {
        val text="""
            #EXTM3U
            #EXTINF:10,
            a.m4s
            #EXTINF:10,
            b.m4s
        """.trimIndent()
        assertEquals(250_000L,parseHlsMedia(text,base,100)!!.totalBytes)
        assertNull(parseHlsMedia(text,base)!!.totalBytes)
    }

    @Test fun segmentMarkerDropsTheExpiringQuery() {
        val segment=HlsSegment("https://rr1---sn-abc.googlevideo.com/videoplayback/seg/7?expire=1&sig=x",5.0,null)
        assertEquals("/videoplayback/seg/7",hlsSegmentMarker(segment))
    }

    @Test fun resumeStateRoundTripsAndRejectsGarbage() {
        val state=HlsResumeState("/videoplayback/seg/7",8,20,4096L)
        assertEquals(state,HlsResumeCodec.decode(HlsResumeCodec.encode(state)))
        assertNull(HlsResumeCodec.decode(null))
        assertNull(HlsResumeCodec.decode("nope"))
        assertNull(HlsResumeCodec.decode("""{"v":1,"n":-1,"t":20,"b":1}"""))
        assertNull(HlsResumeCodec.decode("""{"v":1,"n":5,"t":99999999,"b":1}"""))
    }

    @Test fun manifestsAreRecognisedFromSuffixPathAndHost() {
        assertTrue(isHlsManifestUrl("https://example.com/audio/track.m3u8"))
        assertTrue(isHlsManifestUrl("https://rr1---sn-abc.googlevideo.com/api/manifest/hls_variant/x/index.m3u8?expire=1"))
        assertTrue(isHlsManifestUrl("https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/1"))
        assertFalse(isHlsManifestUrl("https://example.com/song.mp3"))
        assertFalse(isHlsManifestUrl("http://example.com/track.m3u8"))
        assertFalse(isHlsManifestUrl("file:///sdcard/track.m3u8"))
    }

    @Test fun responseTypesIdentifyPlaylists() {
        assertTrue(isHlsResponseType("audio/x-mpegurl"))
        assertTrue(isHlsResponseType("application/vnd.apple.mpegurl; charset=utf-8"))
        assertFalse(isHlsResponseType("audio/mpeg"))
        assertFalse(isHlsResponseType(null))
    }

    @Test fun userLinksMayUseAnyHostButNeverPlainHttp() {
        assertTrue(hlsUrlAllowed("https://music.example.com/stream/index.m3u8",anyHost=true))
        assertTrue(hlsUrlAllowed("https://rr1---sn-abc.googlevideo.com/x",anyHost=true))
        assertFalse(hlsUrlAllowed("http://music.example.com/stream/index.m3u8",anyHost=true))
        assertFalse(hlsUrlAllowed("https://u:p@music.example.com/x.m3u8",anyHost=true))
        assertFalse(hlsUrlAllowed("https://music.example.com/stream/index.m3u8"))
    }

    @Test fun onlyProviderMediaHostsAreAccepted() {
        assertTrue(hlsUrlAllowed("https://rr1---sn-abc.googlevideo.com/videoplayback/seg/1"))
        assertTrue(hlsUrlAllowed("https://manifest.googlevideo.com/api/manifest/hls_playlist"))
        assertFalse(hlsUrlAllowed("http://rr1---sn-abc.googlevideo.com/videoplayback/seg/1"))
        assertFalse(hlsUrlAllowed("https://user:pass@rr1---sn-abc.googlevideo.com/x"))
        assertFalse(hlsUrlAllowed("https://evil.example.com/videoplayback/seg/1"))
        assertFalse(hlsUrlAllowed("file:///data/local/tmp/seg"))
    }
}
