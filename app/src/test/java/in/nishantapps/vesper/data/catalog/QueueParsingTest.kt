package `in`.nishantapps.vesper.data.catalog

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class QueueParsingTest {
    private val seed=YouTubeWatchEndpoint("abcdefghijk")

    @Test fun singleTrackWithAutomixRetainsMixDestination() {
        val doc=JSONObject("""{"playlistPanelRenderer":{"contents":[
            {"playlistPanelVideoRenderer":{"videoId":"abcdefghijk","title":{"simpleText":"Seed"},"selected":true}},
            {"automixPreviewVideoRenderer":{"content":{"automixPlaylistVideoRenderer":{"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"mix-id","params":"mix-params"}}}}}}
        ]}}""")
        val page=InnerTubeClient.parseNextPage(doc,seed)
        assertEquals(listOf("yt-track-abcdefghijk"),page.tracks.map{it.id})
        assertEquals(0,page.currentIndex)
        assertEquals("mix-id",page.automix?.playlistId)
        assertEquals("mix-params",page.automix?.params)
    }

    @Test fun wrappedTracksKeepCorrectSelectedIndex() {
        val doc=JSONObject("""{"playlistPanelRenderer":{"contents":[
            {"playlistPanelVideoRenderer":{"videoId":"bad"}},
            {"playlistPanelVideoWrapperRenderer":{"primaryRenderer":{"playlistPanelVideoRenderer":{"videoId":"abcdefghijk","title":{"simpleText":"Seed"},"selected":true}}}},
            {"playlistPanelVideoRenderer":{"videoId":"12345678901","title":{"simpleText":"Next"}}}
        ]}}""")
        val page=InnerTubeClient.parseNextPage(doc,seed)
        assertEquals(listOf("Seed","Next"),page.tracks.map{it.title})
        assertEquals(0,page.currentIndex)
    }

    @Test fun appendContinuationReturnsTracksAndToken() {
        val doc=JSONObject("""{"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[
            {"playlistPanelVideoRenderer":{"videoId":"12345678901","title":{"simpleText":"Next"}}},
            {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next-token"}}}}
        ]}}]}""")
        val page=InnerTubeClient.parseNextPage(doc,seed)
        assertEquals(listOf("Next"),page.tracks.map{it.title})
        assertEquals("next-token",page.continuation)
    }
}
