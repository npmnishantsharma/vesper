package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test

class ConcurrentDownloadTest {
    private fun task(id:String,error:String?=null,paused:Boolean=false,wifiHold:Boolean=false)=
        DownloadTask(id=id,title=id,artist="Artist",uri="yt-track-"+id.padEnd(11,'a').take(11),
            source=null,art=null,quality=DownloadQuality.HIGH,scope="account",error=error,
            paused=paused,wifiHold=wifiHold)

    @Test fun twoTransfersCanBeActiveAtOnce() {
        val first=task("one");val second=task("two");val waiting=task("three")
        val active=setOf(first.id,second.id)
        assertEquals(DownloadState.ACTIVE,first.state(active))
        assertEquals(DownloadState.ACTIVE,second.state(active))
        assertEquals(DownloadState.QUEUED,waiting.state(active))
    }

    @Test fun aFailedTaskIsNeverReportedAsActive() {
        val failed=task("one",error="boom")
        assertEquals(DownloadState.FAILED,failed.state(setOf("one")))
        assertEquals(DownloadState.FAILED,failed.state(emptySet()))
    }

    @Test fun heldAndPausedTasksAreNotQueued() {
        assertEquals(DownloadState.WAITING,task("one",wifiHold=true).state(emptySet()))
        assertEquals(DownloadState.PAUSED,task("one",paused=true).state(emptySet()))
    }

    @Test fun theSingleIdOverloadMatchesTheSetOverload() {
        val active=task("one")
        assertEquals(active.state(setOf("one")),active.state("one"))
        assertEquals(active.state(emptySet()),active.state(null as String?))
        assertEquals(active.state(setOf("one")),active.state(setOf("one","two")))
    }

    @Test fun eachTaskNeedsItsOwnSlot() {
        val ids=listOf("a","b","c","d")
        val active=setOf(ids[0],ids[1])
        assertEquals(2,ids.count{task(it).state(active)==DownloadState.ACTIVE})
        assertEquals(MAX_PARALLEL_DOWNLOADS.coerceAtMost(ids.size),active.size)
    }
}
