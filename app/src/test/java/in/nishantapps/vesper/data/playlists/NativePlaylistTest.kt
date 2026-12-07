package `in`.nishantapps.vesper.data.playlists

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import `in`.nishantapps.vesper.playback.*
import `in`.nishantapps.vesper.playback.history.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NativePlaylistTest {
    private val id="vesper-playlist-12345678-1234-1234-1234-123456789abc"
    private val local=Track("Local song",120,"content://media/audio/1","local-1",artist="Local artist")
    private val online=Track("Online song",180,"https://example.invalid/stream?secret=abc",
        "yt-track-abcdefghijk",artist="Online artist")
    private val playlist=NativePlaylist(id,"My playlist","Description",null,listOf(local,online))

    @Test fun emptyAndMixedPlaylistsPersistWithoutStreamUrls() {
        val raw=NativePlaylistCodec.encode(listOf(playlist,NativePlaylist(
            "vesper-playlist-12345678-1234-1234-1234-123456789abd","Empty")))
        assertFalse(raw.contains("secret=abc"))
        val decoded=NativePlaylistCodec.decode(raw)
        assertEquals(2,decoded.size)
        assertEquals("Description",decoded.first().description)
        assertEquals(listOf(local.id,online.id),decoded.first().tracks.map { it.id })
        assertEquals("https://music.youtube.com/watch?v=abcdefghijk",decoded.first().tracks[1].uri)
        assertTrue(decoded[1].tracks.isEmpty())
        assertTrue(decoded.first().asRecord(emptyList()).isMixedQueue)
        assertFalse(decoded[1].asRecord(emptyList()).playsDirectlyOnTap())
    }

    @Test fun duplicateAndCapacityLimitsAndOrdering() {
        assertNull(playlist.add(local))
        val moved=playlist.move(0,1)!!
        assertEquals(listOf(online.id,local.id),moved.tracks.map { it.id })
        assertEquals(listOf(local.id,online.id),playlist.tracks.map { it.id })
        assertNull(playlist.move(0,2))
        assertEquals(listOf(online.id),playlist.remove(local.id).tracks.map { it.id })
        val full=playlist.copy(tracks=List(PLAYLIST_TRACK_LIMIT){ local.copy(id="local-"+it) })
        assertNull(full.add(online))
    }

    @Test fun oneSongPlaylistIsNotAPlayableSongShortcut() {
        val r=playlist.copy(tracks=listOf(local)).asRecord(emptyList())
        assertTrue(r.isNativePlaylist)
        assertFalse(r.playsDirectlyOnTap())
    }

    @Test fun mixedQueueRestorationAndHistoryRetainPlaylistIdentity() {
        val r=NativePlaylistCodec.decode(NativePlaylistCodec.encode(listOf(playlist))).single().asRecord(emptyList())
        val restored=LastPlaybackCodec.decode(LastPlaybackCodec.encode(LastPlayback(r,1,1000,false,0,"true:1")),"true:1")!!
        assertTrue(restored.record.isNativePlaylist)
        assertEquals(id,restored.record.id)
        assertEquals(YouTubeKind.SONG,restored.record.tracks[1].origin?.kind)
        val entry=ListeningEntry(historyRecord(r.copy(tracks=listOf(r.tracks[1])))!!,1000)
        assertTrue(entry.playlist)
        assertEquals(id,entry.displayRecord().id)
        assertTrue(entry.displayRecord().tracks.isEmpty())
    }

    @Test fun refreshedLocalArtworkAndArtistDoNotReplaceOnlineMetadata() {
        val fresh=Record(local.id,"Updated local","New artist",Source.LOCAL,"Local",artUri="file:///cover.jpg",
            tracks=listOf(local.copy(artist=null)))
        val r=playlist.asRecord(listOf(fresh))
        assertEquals("New artist",r.tracks[0].artist)
        assertEquals("file:///cover.jpg",r.tracks[0].artUri)
        assertEquals("Online artist",r.tracks[1].artist)
    }
}
