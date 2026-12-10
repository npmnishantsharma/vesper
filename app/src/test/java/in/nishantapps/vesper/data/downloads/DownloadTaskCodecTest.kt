package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class DownloadTaskCodecTest {
    private fun task(uri:String="yt-track-abcdefghijk",scope:String?="true:3")=
        DownloadTask(UUID.randomUUID().toString(),"Song","Artist",uri,"yt-song-abcdefghijk",null,
            DownloadQuality.MEDIUM,scope)

    @Test fun pausedProgressAndTriggerSurviveARestart() {
        val value=task().copy(paused=true,bytesDone=4096L,bytesTotal=10000L,validator="etag-1",
            trigger=DownloadTrigger.ALBUM,collection="yt-album-x",collectionTitle="Album",
            trackId="yt-track-abcdefghijk",seconds=210,attempts=2,madeAt=99L)
        val restored=DownloadTaskCodec.decode(DownloadTaskCodec.encode(listOf(value)))
        assertEquals(listOf(value),restored)
        assertEquals(4096L,restored.single().bytesDone)
        assertTrue(restored.single().paused)
    }
    @Test fun linkTasksBetweenFilesAndPlaylistsBothSurviveARestart() {
        val file=DownloadTask(UUID.randomUUID().toString(),"File","","https://example.com/a.mp3",
            null,null,DownloadQuality.HIGH,null,trigger=DownloadTrigger.LINK)
        val playlist=DownloadTask(UUID.randomUUID().toString(),"Playlist","",
            "https://example.com/live/index.m3u8",null,null,DownloadQuality.HIGH,null,
            trigger=DownloadTrigger.LINK)
        val restored=DownloadTaskCodec.decode(DownloadTaskCodec.encode(listOf(file,playlist)))
        assertEquals(listOf(file,playlist),restored)
    }
    @Test fun legacyQueuesStillDecode() {
        val legacy="""[{"id":"${UUID.randomUUID()}","title":"Old","artist":"Artist","uri":"yt-track-abcdefghijk",
            "source":"yt-song-abcdefghijk","art":null,"quality":"HIGH","scope":"true:1","error":null}]"""
        val restored=DownloadTaskCodec.decode(legacy)
        assertEquals(1,restored.size)
        assertEquals(DownloadTrigger.MANUAL,restored.single().trigger)
        assertFalse(restored.single().paused)
        assertEquals(DownloadQuality.HIGH,restored.single().quality)
    }
    @Test fun duplicatesShareOneCanonicalKey() {
        val a=task()
        val b=task().copy(id=UUID.randomUUID().toString(),quality=DownloadQuality.LOW)
        assertEquals(a.key,b.key)
        assertTrue(isDuplicateDownload(b,listOf(a),emptySet(),emptySet()))
        assertFalse(isDuplicateDownload(b.copy(source="yt-song-zzzzzzzzzzz"),emptyList(),setOf("yt-song-abcdefghijk"),emptySet()))
    }
    @Test fun statesReflectPauseWifiAndFailure() {
        val value=task()
        assertEquals(DownloadState.QUEUED,value.state(null))
        assertEquals(DownloadState.ACTIVE,value.state(value.id))
        assertEquals(DownloadState.PAUSED,value.copy(paused=true).state(null))
        assertEquals(DownloadState.WAITING,value.copy(wifiHold=true).state(null))
        assertEquals(DownloadState.FAILED,value.copy(error="x").state(value.id))
    }
    @Test fun queueSizeLimitIsEnforcedOnDecode() {
        val many=(0 until 600).map{task()}
        assertEquals(MAX_QUEUE_TASKS,DownloadTaskCodec.decode(DownloadTaskCodec.encode(many)).size)
    }
    @Test fun remoteIdentityIsVerbatimAndValidated() {
        assertEquals("abcdefghijk",task().remoteVideoId)
        assertNull(task(uri="https://example.org/a.mp3",scope=null).remoteVideoId)
        assertTrue(task().ready)
        assertFalse(task().copy(paused=true).ready)
    }
}
