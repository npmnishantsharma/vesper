package `in`.nishantapps.vesper.playback

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.*

import org.junit.Assert.*
import org.junit.Test

class SongTapTest {
    private val song = Record("yt-song-abcdefghijk", "Song", "Artist", Source.YOUTUBE, "Song",
        tracks = listOf(Track("Song", 180, "https://music.youtube.com/watch?v=abcdefghijk", "yt-track-abcdefghijk")),
        remoteKind = YouTubeKind.SONG, remoteId = "abcdefghijk")

    @Test fun songAndSingleLocalFilePlayWithoutDetails() {
        assertTrue(song.playsDirectlyOnTap())
        assertTrue(song.copy(source = Source.LOCAL, remoteKind = null).playsDirectlyOnTap())
    }

    @Test fun collectionsAndDemoRecordsRemainBrowseable() {
        for (kind in listOf(YouTubeKind.ALBUM, YouTubeKind.ARTIST, YouTubeKind.PLAYLIST)) {
            assertFalse(song.copy(remoteKind = kind).playsDirectlyOnTap())
        }
        assertFalse(song.copy(isDemo = true).playsDirectlyOnTap())
        assertFalse(song.copy(source = Source.LOCAL, remoteKind = null, tracks = emptyList()).playsDirectlyOnTap())
    }
}
