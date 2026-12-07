package `in`.nishantapps.vesper.data.playlists

import `in`.nishantapps.vesper.core.model.*
import org.junit.Assert.*
import org.junit.Test

class PlaylistTransferTest {
    private val local=Track("Local song",120,"content://private/audio/42","local-42",artist="Local artist")
    private val remote=Track("Online song",180,"https://example.invalid/private?token=secret","yt-track-abcdefghijk",artist="Online artist")
    private val record=Record(local.id,local.title,"Local artist",Source.LOCAL,"Song",tracks=listOf(local))
    private val p=NativePlaylist("vesper-playlist-12345678-1234-1234-1234-123456789abc","Example","Notes",
        "file:///private/cover.jpg",listOf(local,remote),"PL123","true:7",42)

    @Test fun portableJsonDoesNotExposeUrisOrAccountScope() {
        val json=PlaylistTransfer.encode(p)
        assertFalse(json.contains("content://"))
        assertFalse(json.contains("secret"))
        assertFalse(json.contains("file:///"))
        assertFalse(json.contains("true:7"))
        val imported=PlaylistTransfer.decode(json,listOf(record))!!
        assertEquals(0,imported.skipped)
        assertEquals(listOf(local.id,remote.id),imported.playlist.tracks.map { it.id })
        assertNull(imported.playlist.linkedPlaylist)
        assertEquals("Notes",imported.playlist.description)
        assertNotEquals(p.id,imported.playlist.id)
        assertEquals("https://music.youtube.com/watch?v=abcdefghijk",imported.playlist.tracks[1].uri)
    }
    @Test fun missingLocalFilesAreSkipped() {
        val result=PlaylistTransfer.decode(PlaylistTransfer.encode(p),emptyList())!!
        assertEquals(1,result.skipped)
        assertEquals(listOf(remote.id),result.playlist.tracks.map { it.id })
    }
    @Test fun m3uOnlyExportsOnlineAndRejectsUnrecognizedUrls() {
        val m3u=PlaylistTransfer.encodeM3u(p)
        assertFalse(m3u.contains("private"))
        val imported=PlaylistTransfer.decode(m3u+"https://example.invalid/watch?v=12345678901\n",emptyList())!!
        assertEquals(1,imported.skipped)
        assertEquals(remote.id,imported.playlist.tracks.single().id)
        assertEquals("Online song",imported.playlist.tracks.single().title)
    }
    @Test fun syncMergeKeepsLocalOrderAndDoesNotDuplicate() {
        val more=remote.copy(id="yt-track-12345678901")
        assertEquals(listOf(local,remote,more),mergePlaylistTracks(listOf(local,remote),listOf(remote,more)))
        val full=List(PLAYLIST_TRACK_LIMIT){ local.copy(id="local-$it") }
        assertEquals(full,mergePlaylistTracks(full,listOf(remote)))
        val saved=NativePlaylistCodec.decode(NativePlaylistCodec.encode(listOf(p))).single()
        assertEquals("PL123",saved.linkedPlaylist)
        assertEquals("true:7",saved.linkedScope)
        assertEquals(42L,saved.lastSync)
    }
}
