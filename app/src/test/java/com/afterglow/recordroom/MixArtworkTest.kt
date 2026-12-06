package com.afterglow.recordroom

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MixArtworkTest {
    // Synthetic fixture: personalized playlist art using an alternative thumbnail schema.
    private val staticCover = "https://www.gstatic.com/youtube/media/ytm/images/mix.png"

    @Test fun acceptsTrustedStaticAndRelativeArtwork() {
        assertEquals(staticCover, normalizedArtworkUrl(staticCover))
        assertEquals("https://music.youtube.com/img/mix.png", normalizedArtworkUrl("/img/mix.png"))
        assertEquals("https://lh3.googleusercontent.com/test", normalizedArtworkUrl("//lh3.googleusercontent.com/test"))
        assertNull(normalizedArtworkUrl("https://music.youtube.com/youtubei/v1/player"))
        assertNull(normalizedArtworkUrl("https://www.gstatic.com/unrelated"))
        assertNull(normalizedArtworkUrl("https://i.ytimg.com.evil.example/test"))
        assertNull(normalizedArtworkUrl("https://user@i.ytimg.com/test"))
        assertNull(normalizedArtworkUrl("https://i.ytimg.com:8080/test"))
    }

    @Test fun handlesOnlyTrustedRedirects() {
        assertEquals(staticCover, artworkRedirect("https://i.ytimg.com/start", staticCover))
        assertEquals("https://i.ytimg.com/new", artworkRedirect("https://i.ytimg.com/start", "/new"))
        assertNull(artworkRedirect(staticCover, "http://i.ytimg.com/test"))
        assertNull(artworkRedirect(staticCover, "https://evil.example/test"))
    }

    @Test fun mixThumbnailViewModelSurvivesHomeCache() {
        val node = JSONObject("""{"musicTwoRowItemRenderer":{"title":{"simpleText":"Replay Mix"},
            "navigationEndpoint":{"browseEndpoint":{"browseId":"VLexample"}},
            "thumbnailRenderer":{"thumbnailViewModel":{"image":{"sources":[
            {"url":"https://evil.example/large.png","width":999},
            {"url":"$staticCover","width":300}]}}}}}""")
        val record = InnerTubeClient.parseRecords(node).single()
        assertEquals(YouTubeKind.PLAYLIST, record.remoteKind)
        assertEquals(staticCover, record.artUri)
        assertEquals(staticCover, HomeSnapshotCodec.decodeRecords(HomeSnapshotCodec.encodeRecords(listOf(record))).single().artUri)
    }
}
