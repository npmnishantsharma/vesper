package `in`.nishantapps.vesper.data.home

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.ui.home.*

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HomeSnapshotCodecTest {
    private val song = Record("yt-song-abcdefghijk", "Example", "Artist", Source.YOUTUBE, "Song",
        artUri = "https://i.ytimg.com/vi/abcdefghijk/default.jpg",
        tracks = listOf(Track("Example", 180, "https://example.invalid/private-stream?secret=123", "dummy")),
        remoteKind = YouTubeKind.SONG, remoteId = "abcdefghijk")

    @Test fun snapshotPreservesCatalogButNotStreamUrls() {
        val encoded = HomeSnapshotCodec.encodeRecords(listOf(song))
        assertFalse(encoded.toString().contains("private-stream"))
        assertFalse(encoded.toString().contains("secret=123"))
        val restored = HomeSnapshotCodec.decodeRecords(JSONArray(encoded.toString())).single()
        assertEquals(song.id, restored.id)
        assertEquals(song.title, restored.title)
        assertEquals(song.artUri, restored.artUri)
        assertEquals(180, restored.tracks.single().seconds)
        assertEquals("https://music.youtube.com/watch?v=abcdefghijk", restored.tracks.single().uri)
    }

    @Test fun ignoresInvalidRecordsAndLimitsSize() {
        val input = JSONArray().put(JSONObject().put("id", "bad"))
            .put(JSONObject().put("id", "bad-song").put("title", "Bad")
                .put("kind", "SONG").put("remoteId", "not a video id"))
        assertTrue(HomeSnapshotCodec.decodeRecords(input).isEmpty())
        val records = (0..200).map { song.copy(id = "record-$it") }
        assertEquals(160, HomeSnapshotCodec.encodeRecords(records).length())
        assertEquals(0, HomeSnapshotCodec.encodeRecords(listOf(song.copy(source = Source.LOCAL))).length())
    }

    @Test fun snapshotRetainsLargeLoadedShelvesAndAutomaticRefreshKeepsTheirOrder() {
        val records=(0 until 600).map { song.copy(id="song-$it") }
        val page=YouTubePage(records,"old-token",listOf(
            YouTubeSection("First",records.take(300)),YouTubeSection("Second",records.drop(300))))
        val encoded=HomeSnapshotCodec.encodeHome(page)
        assertFalse(encoded.toString().contains("old-token"))
        val restored=HomeSnapshotCodec.decodeHome(encoded)
        assertEquals(records.map { it.id },restored.records.map { it.id })
        assertEquals(300,restored.sections[1].records.size)
        assertNull(restored.continuation)
        val newSong=song.copy(id="new")
        val refreshed=refreshLoadedHome(restored,YouTubePage(listOf(newSong),"new-token",
            listOf(YouTubeSection("First",listOf(newSong)))))
        assertEquals(listOf("First","Second"),refreshed.sections.map { it.title })
        assertEquals(301,refreshed.sections.first().records.size)
        assertEquals(600+1,refreshed.records.size)
        assertEquals("new-token",refreshed.continuation)
    }

    @Test fun anchorRestoresExactOffsetAndStableShelfKey() {
        val anchor=HomeAnchor(12,89,"shelf:quick picks|")
        assertEquals(anchor,HomeAnchor.decode(anchor.encode()))
        assertEquals(HomeAnchor(),HomeAnchor.decode(null))
    }

    @Test fun exploreRoundTripRestoresCategoriesAndSafeArtOnly() {
        val page = YouTubeExplorePage(listOf(song.copy(artUri = "https://untrusted.example/cover")),
            listOf(YouTubeMoodGenre("Focus", YouTubeEndpoint("browse-id", "browse-param"), null)))
        val restored = HomeSnapshotCodec.decodeExplore(HomeSnapshotCodec.encodeExplore(page))
        assertNull(restored.newReleaseAlbums.single().artUri)
        assertEquals(page.moodsAndGenres, restored.moodsAndGenres)
    }
}
