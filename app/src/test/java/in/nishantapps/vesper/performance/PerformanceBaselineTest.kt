package `in`.nishantapps.vesper.performance

import `in`.nishantapps.vesper.ui.theme.FluidPigment
import `in`.nishantapps.vesper.ui.theme.InkFluid
import `in`.nishantapps.vesper.data.catalog.CatalogCache
import `in`.nishantapps.vesper.playback.moveUpcoming
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** Host-JVM stress checks, not Android frame-time or battery measurements.
 * Timing is diagnostic only; assertions check correctness rather than machine speed. */
class PerformanceBaselineTest {
    private fun report(label:String,times:List<Long>) {
        val sorted=times.sorted()
        fun pct(p:Double)=sorted[((sorted.size-1)*p).toInt()]/1_000_000.0
        println("PERF $label n=${sorted.size} median_ms=${pct(.5)} p95_ms=${pct(.95)} max_ms=${sorted.last()/1_000_000.0}")
    }
    private fun pigment(color:Int)=FluidPigment(intArrayOf(color),IntArray(144){color})

    @Test fun fullResolutionFluidUnderRapidArtworkChanges() {
        val fluid=InkFluid()
        val palette=listOf(pigment(0xffff3333.toInt()),pigment(0xff3366ff.toInt()),pigment(0xff33cc66.toInt()))
        fluid.change(palette[0])
        repeat(60){fluid.advance(.04f,.4f);fluid.pixels()}
        val samples=ArrayList<Long>(300)
        repeat(300){i->
            if(i%50==0) {
                val before=fluid.pixels()
                fluid.change(palette[(i/50+1)%palette.size])
                assertArrayEquals("Artwork change must preserve the previous frame",before,fluid.pixels())
            }
            val start=System.nanoTime()
            fluid.advance(.04f,(i%10)/10f)
            val pixels=fluid.pixels()
            samples.add(System.nanoTime()-start)
            assertEquals(80*144,pixels.size)
            assertTrue(pixels.all { it ushr 24 == 255 })
        }
        report("fluid_80x144_simulation_plus_pixels",samples)
    }

    @Test fun oneHundredConcurrentCacheRequestsShareLoader() = runBlocking {
        val owner=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        try {
            val cache=CatalogCache<String,Int>(owner,40,300_000L)
            val calls=AtomicInteger()
            val gate=CompletableDeferred<Unit>()
            val jobs=(1..100).map { async(start=CoroutineStart.UNDISPATCHED) {
                cache.get("same-album"){calls.incrementAndGet();gate.await();42}
            } }
            gate.complete(Unit)
            assertTrue(jobs.awaitAll().all{it==42})
            assertEquals(1,calls.get())
            val hits=ArrayList<Long>(10_000)
            repeat(10_000) {
                val start=System.nanoTime()
                assertEquals(42,cache.get("same-album"){calls.incrementAndGet();-1})
                hits.add(System.nanoTime()-start)
            }
            assertEquals(1,calls.get())
            repeat(1000){cache.put("album-$it",it)}
            assertNull(cache.peek("album-959"))
            assertEquals(960,cache.peek("album-960")!!.value)
            assertEquals(999,cache.peek("album-999")!!.value)
            report("catalog_cache_hit",hits)
            println("PERF cache 100 concurrent requests + 10000 fresh hits = ${calls.get()} loader call; capacity verified at 40")
        } finally {owner.cancel()}
    }

    @Test fun largeQueueRepeatedReordersPreserveCurrentTrack() {
        val initial=(0 until 10_000).toList()
        var queue=initial
        val times=ArrayList<Long>(1000)
        repeat(1000){i->
            val from=100+i%9000
            val to=9999-i%9000
            val start=System.nanoTime()
            queue=moveUpcoming(queue,50,from,to) ?: error("valid upcoming reorder rejected")
            times.add(System.nanoTime()-start)
        }
        assertEquals(initial.take(51),queue.take(51))
        assertEquals(initial.toSet(),queue.toSet())
        assertEquals(initial.size,queue.size)
        report("queue_10000_items_reorder",times)
    }
}
