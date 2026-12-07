package `in`.nishantapps.vesper.playback

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.ui.theme.*

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LastPlaybackCodecTest {
    private val track = Track("Song", 200, "https://example.invalid/signed?token=secret",
        "yt-track-abcdefghijk", "https://i.ytimg.com/vi/abcdefghijk/default.jpg", "Artist")
    private val record = Record("album", "Album", "Artist", Source.YOUTUBE, "Album",
        tracks=listOf(track), remoteKind=YouTubeKind.ALBUM, remoteId="album-id")
    @Test fun remoteSnapshotUsesStableIdentityNotStreamUrl() {
        val snapshot=LastPlayback(record,0,48123,true,1,"true:7")
        val encoded=LastPlaybackCodec.encode(snapshot).toString()
        assertFalse(encoded.contains("token=secret"))
        val result=LastPlaybackCodec.decode(JSONObject(encoded),"true:7")!!
        assertEquals("https://music.youtube.com/watch?v=abcdefghijk",result.record.tracks.single().uri)
        assertEquals(track.artUri,result.record.tracks.single().artUri)
        assertEquals(48123L,result.position)
        assertTrue(result.shuffled)
        assertEquals(1,result.repeatMode)
        assertNull(LastPlaybackCodec.decode(JSONObject(encoded),"true:8"))
    }
    @Test fun localSnapshotSurvivesAccountChange() {
        val local=record.copy(source=Source.LOCAL,remoteKind=null,remoteId=null,
            tracks=listOf(Track("Local",150,"content://media/audio/1","local-1")))
        val encoded=LastPlaybackCodec.encode(LastPlayback(local,0,5000,false,0,"true:7"))
        assertEquals("content://media/audio/1",LastPlaybackCodec.decode(encoded,"false:8")!!.record.tracks.single().uri)
        encoded.put("index", 3)
        assertNull(LastPlaybackCodec.decode(encoded,"false:8"))
    }
    @Test fun beatsMoveExistingPigmentWithoutInjectingNewHue() {
        val red=0xffff0000.toInt()
        val pigment=FluidPigment(intArrayOf(red),IntArray(144){red})
        val still=InkFluid(24,40)
        val stirred=InkFluid(24,40)
        still.change(pigment); stirred.change(pigment)
        repeat(40) { still.advance(.04f,0f); stirred.advance(.04f,1f) }
        assertFalse(still.pixels().contentEquals(stirred.pixels()))
        assertTrue(stirred.pixels().all { it and 0xffff == 0 })
        stirred.change(null)
        repeat(80) { stirred.advance(.04f,0f) }
        assertTrue(stirred.pixels().all { it == 0xff000000.toInt() })
    }
}
