package com.afterglow.recordroom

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

    @Test fun exploreRoundTripRestoresCategoriesAndSafeArtOnly() {
        val page = YouTubeExplorePage(listOf(song.copy(artUri = "https://untrusted.example/cover")),
            listOf(YouTubeMoodGenre("Focus", YouTubeEndpoint("browse-id", "browse-param"), null)))
        val restored = HomeSnapshotCodec.decodeExplore(HomeSnapshotCodec.encodeExplore(page))
        assertNull(restored.newReleaseAlbums.single().artUri)
        assertEquals(page.moodsAndGenres, restored.moodsAndGenres)
    }
}
