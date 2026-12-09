package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID
import org.json.JSONArray
import `in`.nishantapps.vesper.playback.authorizedAccountStream
import org.json.JSONObject

class DownloadQueueTest {
    private fun task()=DownloadTask(UUID.randomUUID().toString(),"Test","Artist","yt-track-abcdefghijk",
        "yt-song-abcdefghijk",null,DownloadQuality.MEDIUM,"true:3")
    @Test fun roundTripRestoresActiveAndFailedTasks() {
        val a=task();val b=task().copy(error="Failed")
        assertEquals(listOf(a,b),DownloadTaskCodec.decode(DownloadTaskCodec.encode(listOf(a,b))))
    }
    @Test fun malformedRemoteIdIsRejected() {
        assertTrue(DownloadTaskCodec.decode(DownloadTaskCodec.encode(listOf(task().copy(uri="bad")))).isEmpty())
    }
    @Test fun localAndDirectFilesRestore() {
        val a=task().copy(uri="content://media/test",scope=null)
        val b=task().copy(uri="https://example.com/audio.mp3",scope=null)
        assertEquals(listOf(a,b),DownloadTaskCodec.decode(DownloadTaskCodec.encode(listOf(a,b))))
    }
    @Test fun offlineFileMustExistAndBeNonempty() {
        val dir=kotlin.io.path.createTempDirectory().toFile()
        try {
            val id="local-"+UUID.randomUUID()
            val f=File(dir,"$id.audio")
            assertNull(savedAudioFile(dir,id))
            f.createNewFile();assertNull(savedAudioFile(dir,id))
            f.writeBytes(byteArrayOf(1));assertEquals(f,savedAudioFile(dir,id))
            assertNull(savedAudioFile(dir,"../bad"))
        } finally {dir.deleteRecursively()}
    }
    @Test fun qualityUsesActualAvailableBitrates() {
        val formats=JSONArray()
        listOf(64_000,128_000,256_000).forEachIndexed{i,rate->
            formats.put(JSONObject().put("url","https://audio.googlevideo.com/test").put("mimeType","audio/mp4")
                .put("bitrate",rate).put("itag",i+1))
        }
        val doc=JSONObject().put("playabilityStatus",JSONObject().put("status","OK"))
            .put("streamingData",JSONObject().put("adaptiveFormats",formats))
        assertEquals(1,authorizedAccountStream(doc,DownloadQuality.LOW).itag)
        assertEquals(2,authorizedAccountStream(doc,DownloadQuality.MEDIUM).itag)
        assertEquals(3,authorizedAccountStream(doc,DownloadQuality.HIGH).itag)
    }
}
