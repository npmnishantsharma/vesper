package `in`.nishantapps.vesper.playback

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import org.junit.Assert.*
import org.junit.Test

class QueueOrderTest {
    @Test fun dragCrossesCentersAndSlidesMultipleRows() {
        val slots=listOf(QueueDragSlot(0,32f),QueueDragSlot(1,97f),QueueDragSlot(2,162f),QueueDragSlot(3,227f))
        assertEquals(0,queueDragDestination(0,96f,slots))
        assertEquals(1,queueDragDestination(0,97f,slots))
        assertEquals(3,queueDragDestination(0,240f,slots))
        assertEquals(3,queueDragDestination(3,163f,slots))
        assertEquals(2,queueDragDestination(3,162f,slots))
        assertEquals(0,queueDragDestination(3,20f,slots))
        assertEquals(2,queueDragDestination(2,100f,emptyList()))
    }

    @Test fun upcomingReorderKeepsPlayingSongAndHistory() {
        val items=listOf("previous","current","one","two","three")
        assertEquals(listOf("previous","current","three","one","two"),moveUpcoming(items,1,4,2))
        assertEquals(listOf("previous","current","two","three","one"),moveUpcoming(items,1,2,4))
        assertNull(moveUpcoming(items,1,1,3))
        assertNull(moveUpcoming(items,1,3,0))
        assertNull(moveUpcoming(items,1,5,3))
    }

    @Test fun songMenuUsesSelectedTrackNotAlbumIdentity() {
        val first=Track("First",120,"https://music.youtube.com/watch?v=abcdefghijk","yt-track-abcdefghijk")
        val second=Track("Second",180,"https://music.youtube.com/watch?v=12345678901","yt-track-12345678901",
            "https://i.ytimg.com/example.jpg","Track artist")
        val album=Record("yt-album-MPREtest","Album","Album artist",Source.YOUTUBE,"Album",
            tracks=listOf(first,second),remoteKind=YouTubeKind.ALBUM,remoteId="MPREtest")
        val song=SongMenuTarget(album,second).song
        assertEquals("yt-song-12345678901",song.id)
        assertEquals(YouTubeKind.SONG,song.remoteKind)
        assertEquals("Second",song.title)
        assertEquals("Track artist",song.artist)
        assertEquals(second.artUri,song.artUri)
        assertEquals(listOf(second),song.tracks.map { it.copy(destinations=second.destinations) })
        assertEquals("MPREtest",song.tracks.single().destinations.album?.id)
    }

    @Test fun localSongKeepsLocalUri() {
        val track=Track("Local",100,"content://music/1","local-track")
        val record=Record("local-track","Local","Artist",Source.LOCAL,"Local",tracks=listOf(track))
        val song=SongMenuTarget(record,track).song
        assertEquals(Source.LOCAL,song.source)
        assertNull(song.remoteKind)
        assertEquals(track.uri,song.tracks.single().uri)
    }
}
