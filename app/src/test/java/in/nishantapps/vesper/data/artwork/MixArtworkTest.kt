package `in`.nishantapps.vesper.data.artwork

import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.data.home.*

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

    @Test fun acceptsMixartAndListeningReviewCoversOnly() {
        val mix = "https://music.youtube.com/image/mixart?example=synthetic"
        assertEquals(mix, normalizedArtworkUrl(mix))
        assertEquals(mix, normalizedArtworkUrl("/image/mixart?example=synthetic"))
        for (season in listOf("YEARLY_REVIEW", "FALL", "SUMMER")) {
            for (size in listOf(60,120,226,544)) {
                val url = "https://www.gstatic.com/music/listening_review/${season}_2026_${size}x${size}.png"
                assertEquals(url, normalizedArtworkUrl(url))
                assertEquals(url, artworkRedirect(mix,url))
            }
        }
        assertNull(normalizedArtworkUrl("https://music.youtube.com/image/mixart/other"))
        assertNull(normalizedArtworkUrl("https://music.youtube.com/image/other"))
        assertNull(normalizedArtworkUrl("https://music.youtube.com/image/../image/mixart"))
        assertNull(normalizedArtworkUrl("https://www.gstatic.com/music/listening_review/../other.png"))
        assertNull(normalizedArtworkUrl("https://www.gstatic.com/music/listening_review/%2e%2e/YEARLY_REVIEW_2026_60x60.png"))
        assertNull(normalizedArtworkUrl("https://www.gstatic.com/music/listening_review/YEARLY_REVIEW_2026_60x60.html"))
        assertNull(normalizedArtworkUrl("http://music.youtube.com/image/mixart"))
        assertNull(normalizedArtworkUrl("https://music.youtube.com.evil.example/image/mixart"))
    }

    @Test fun newMixartIsRetainedByCatalogAndHomeCache() {
        val mix = "https://music.youtube.com/image/mixart?example=synthetic"
        val node = JSONObject("""{"musicTwoRowItemRenderer":{"title":{"simpleText":"Replay Mix"},
            "navigationEndpoint":{"browseEndpoint":{"browseId":"VLexample"}},
            "thumbnailRenderer":{"thumbnailViewModel":{"image":{"sources":[
            {"url":"$mix","width":544}]}}}}}""")
        val record = InnerTubeClient.parseRecords(node).single()
        assertEquals(mix,record.artUri)
        assertEquals(mix,HomeSnapshotCodec.decodeRecords(HomeSnapshotCodec.encodeRecords(listOf(record))).single().artUri)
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
