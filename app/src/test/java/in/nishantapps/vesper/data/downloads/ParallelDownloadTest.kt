package `in`.nishantapps.vesper.data.downloads

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** End-to-end proof that parallel ranges reassemble a byte-identical file. */
class ParallelDownloadTest {
    private val payload=ByteArray(3_600_000){ i -> ((i*31+i/7)%251).toByte() }
    private lateinit var server:HttpServer
    private var failEveryRequest=false
    private val inFlight=AtomicInteger()
    private val maxInFlight=AtomicInteger()
    private val rangeRequests=AtomicInteger()

    @Before fun start() {
        server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        // A single-threaded executor would hide whether the client really overlaps requests.
        server.executor=Executors.newFixedThreadPool(8)
        server.createContext("/audio") { exchange ->
            val header=exchange.requestHeaders.getFirst("Range")
            if(failEveryRequest) {
                exchange.sendResponseHeaders(500,-1);exchange.close();return@createContext
            }
            val now=inFlight.incrementAndGet()
            maxInFlight.accumulateAndGet(now,::maxOf)
            try {
                val match=Regex("bytes=(\\d+)-(\\d+)").find(header.orEmpty())
                if(match==null) {
                    exchange.sendResponseHeaders(200,payload.size.toLong())
                    exchange.responseBody.use { it.write(payload) }
                } else {
                    rangeRequests.incrementAndGet()
                    val start=match.groupValues[1].toLong()
                    val end=minOf(match.groupValues[2].toLong(),payload.size-1L)
                    val length=(end-start+1).toInt()
                    exchange.responseHeaders.set("Content-Range","bytes $start-$end/${payload.size}")
                    exchange.sendResponseHeaders(HttpURLConnection.HTTP_PARTIAL,length.toLong())
                    exchange.responseBody.use { it.write(payload,start.toInt(),length) }
                }
            } finally {
                inFlight.decrementAndGet()
                exchange.close()
            }
        }
        server.start()
    }

    @After fun stop()=server.stop(0)

    private fun uri()=URI("http://127.0.0.1:${server.address.port}/audio")

    private fun sha(file:File)=MessageDigest.getInstance("SHA-256")
        .digest(file.readBytes()).joinToString(""){"%02x".format(it)}

    @Test fun parallelRangesProduceAnIdenticalFile() {
      runBlocking {
        val target=File.createTempFile("parallel",".part").apply{delete()}
        val progress=ArrayList<Long>()
        val written=downloadRanges(target,uri(),emptyMap(),payload.size.toLong()){ bytes,_ ->
            synchronized(progress){progress+=bytes}
        }
        assertEquals(payload.size.toLong(),written)
        assertEquals(payload.size.toLong(),target.length())
        val expected=MessageDigest.getInstance("SHA-256").digest(payload).joinToString(""){"%02x".format(it)}
        assertEquals(expected,sha(target))
        assertEquals(payload.size.toLong(),target.readBytes().size.toLong())
        assertTrue("expected several range requests",rangeRequests.get()>=3)
        assertTrue("expected concurrency",maxInFlight.get()>1)
        assertTrue("progress must be monotonic",progress.zipWithNext().all{(a,b)->b>=a})
        target.delete()
      }
    }

    @Test fun aFailedChunkDeletesThePartialFileSoItCannotBeResumed() {
        failEveryRequest=true
        val target=File.createTempFile("parallel",".part")
        target.writeBytes(ByteArray(1024))
        val error=runCatching { runBlocking { downloadRanges(target,uri(),emptyMap(),payload.size.toLong()) } }.exceptionOrNull()
        assertNotNull(error)
        assertFalse("a holey partial file must not survive",target.exists())
    }

    @Test fun probeReportsTheTotalAndRefusesAnUnknownSize() {
        val plan=probeRanges(uri(),emptyMap())
        assertNotNull(plan)
        assertEquals(payload.size.toLong(),plan!!.total)
        assertNull("a dead server must fall back to the sequential path",
            probeRanges(URI("http://127.0.0.1:1/nothing"),emptyMap()))
    }
}
