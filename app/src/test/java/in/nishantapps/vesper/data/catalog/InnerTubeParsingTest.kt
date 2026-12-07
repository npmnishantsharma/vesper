package `in`.nishantapps.vesper.data.catalog



import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.util.Base64

class InnerTubeParsingTest {
    @Test
    fun parsesSearchShelfRecordsAndMoreEndpoint() {
        val response = JSONObject(
            """{"contents":{"sectionListRenderer":{"contents":[{"musicShelfRenderer":{"title":{"simpleText":"Top songs"},"contents":[{"musicResponsiveListItemRenderer":{"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Signal Fire","navigationEndpoint":{"watchEndpoint":{"videoId":"abcdefghijk"}}}]}}},{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Northline"}]}}}],"thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://img.example/cover.jpg","width":120}]}}}}}],"bottomEndpoint":{"browseEndpoint":{"browseId":"artist-songs","params":"browse-params"}}}}]}}}"""
        )

        val section = InnerTubeClient.parseSections(response).single()

        assertEquals("Top songs", section.title)
        assertEquals("Signal Fire", section.records.single().title)
        assertEquals(YouTubeKind.SONG, section.records.single().remoteKind)
        assertEquals(YouTubeEndpoint("artist-songs", "browse-params"), section.more)
    }

    @Test
    fun parsesMoodEndpointAndQueueTrackDuration() {
        val moods = JSONObject(
            """{"contents":[{"musicNavigationButtonRenderer":{"buttonText":{"simpleText":"Focus"},"navigationEndpoint":{"browseEndpoint":{"browseId":"FEmusic_moods_and_genres_category","params":"focus"}}}}]}"""
        )
        val mood = InnerTubeClient.parseMoodGenres(moods).single()
        assertEquals("Focus", mood.title)
        assertEquals(YouTubeEndpoint("FEmusic_moods_and_genres_category", "focus"), mood.endpoint)

        val track = InnerTubeClient.trackFromPanel(
            JSONObject("""{"videoId":"abcdefghijk","title":{"simpleText":"Signal Fire"},"lengthText":{"simpleText":"3:45"}}""")
        )
        assertNotNull(track)
        assertEquals("Signal Fire", track?.title)
        assertEquals(225, track?.seconds)
    }

    @Test
    fun encodesTranscriptRequestParameters() {
        val decoded = String(Base64.getDecoder().decode(InnerTubeClient.transcriptParams("abcdefghijk")), Charsets.UTF_8)
        assertEquals("\n\u000babcdefghijk", decoded)
        assertEquals("EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D", YouTubeSearchFilter.SONG.value)
        assertEquals("EgeKAQQoADgBagwQDhAKEAMQBRAJEAQ%3D", YouTubeSearchFilter.FEATURED_PLAYLIST.value)
    }

    @Test
    fun parsesPlaylistWatchEndpoints() {
        val endpoint = InnerTubeClient.watchEndpoint(
            JSONObject("""{"watchPlaylistEndpoint":{"playlistId":"RDAMVMabcdefghijk","index":4,"params":"mix"}}""")
        )
        assertEquals(YouTubeWatchEndpoint(null, "RDAMVMabcdefghijk", index = 4, params = "mix"), endpoint)
    }
}