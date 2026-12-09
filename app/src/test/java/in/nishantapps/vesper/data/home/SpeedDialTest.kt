package `in`.nishantapps.vesper.data.home

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import org.junit.Assert.*
import org.junit.Test

class SpeedDialTest {
    private fun song()=Record("yt-song-abcdefghijk","Example","Artist",Source.YOUTUBE,"Song",
        tracks=listOf(Track("Example",120,"https://music.youtube.com/watch?v=abcdefghijk","yt-track-abcdefghijk")),
        remoteKind=YouTubeKind.SONG,remoteId="abcdefghijk")
    @Test fun pinsRestoreInOrder() {
        val remote=speedDialPin(song())!!
        val local=SpeedDialPin("local-example")
        val playlist=SpeedDialPin("vesper-playlist-example")
        val pins=listOf(remote,local,playlist).movePin(playlist.id,remote.id)
        val restored=SpeedDialCodec.decode(SpeedDialCodec.encode(pins))
        assertEquals(listOf(playlist.id,remote.id,local.id),restored.map{it.id})
        assertEquals("yt-track-abcdefghijk",restored[1].remote?.tracks?.single()?.id)
    }
    @Test fun localReferencesOnlyResolveExistingRecords() {
        val pin=SpeedDialPin("local-example")
        assertNull(pin.resolve(emptyMap()))
        val record=Record(pin.id,"Local","Artist",Source.LOCAL,"Song",tracks=emptyList())
        assertEquals(record,pin.resolve(mapOf(pin.id to record)))
    }
    @Test fun duplicateAndInvalidEntriesAreRejected() {
        val p=speedDialPin(song())!!
        assertEquals(1,SpeedDialCodec.decode(SpeedDialCodec.encode(listOf(p,p))).size)
        assertNull(speedDialPin(song().copy(remoteId="invalid")))
        assertEquals(emptyList<SpeedDialPin>(),SpeedDialCodec.decode("not JSON"))
    }
}
