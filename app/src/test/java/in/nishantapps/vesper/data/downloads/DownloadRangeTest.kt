package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test

class DownloadRangeTest {
    @Test fun contentRangeNeedsAllThreeNumbers() {
        assertEquals(ContentRange(0L,0L,3600000L),parseContentRange("bytes 0-0/3600000"))
        assertEquals(ContentRange(1048576L,2097151L,3600000L),parseContentRange("bytes 1048576-2097151/3600000"))
        assertEquals(ContentRange(0L,1023L,1024L),parseContentRange("BYTES 0-1023/1024"))
        assertNull(parseContentRange(null))
        assertNull(parseContentRange(""))
        assertNull(parseContentRange("bytes 0-0/*"))
        assertNull(parseContentRange("0-0/3600000"))
        assertNull(parseContentRange("bytes 5-2/3600000"))
        assertNull(parseContentRange("bytes 0-10/10"))
    }

    @Test fun chunksCoverEveryByteExactlyOnce() {
        val total=3_600_000L
        val chunks=rangeChunks(total)
        assertEquals(4,chunks.size)
        assertEquals(0L,chunks.first().first)
        assertEquals(total-1,chunks.last().last)
        chunks.zipWithNext { a,b -> assertEquals(a.last+1L,b.first) }
        assertEquals(total,chunks.sumOf{it.last-it.first+1L})
        assertTrue(chunks.all{it.last-it.first+1L<=PARALLEL_CHUNK_BYTES})
    }

    @Test fun tinyAndExactFilesStillProduceOneCompleteChunk() {
        assertEquals(listOf(0L..0L),rangeChunks(1L))
        assertEquals(listOf(0L..1023L),rangeChunks(1024L))
        assertEquals(listOf(0L..1048575L),rangeChunks(PARALLEL_CHUNK_BYTES))
        val exact=rangeChunks(PARALLEL_CHUNK_BYTES*2)
        assertEquals(2,exact.size)
        assertEquals(PARALLEL_CHUNK_BYTES*2-1,exact.last().last)
    }

    @Test fun noChunksForAnEmptyOrInvalidTotal() {
        assertTrue(rangeChunks(0L).isEmpty())
        assertTrue(rangeChunks(-5L).isEmpty())
    }

    /** A chunk request must not be smaller than the smallest useful transfer unit. */
    @Test fun chunkSizeIsClampedToAFloor() {
        val chunks=rangeChunks(10L*1024*1024,chunkBytes=1L)
        assertTrue(chunks.all{it.last-it.first+1L>=64L*1024L})
    }
}
