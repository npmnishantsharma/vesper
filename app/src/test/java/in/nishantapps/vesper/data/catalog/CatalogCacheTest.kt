package `in`.nishantapps.vesper.data.catalog



import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class CatalogCacheTest {
    @Test fun freshHitsAndForcedRefresh() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            var now=0L
            val cache=CatalogCache<String,Int>(scope,2,100,500,{now})
            val calls=AtomicInteger()
            assertEquals(1,cache.get("home"){calls.incrementAndGet()})
            assertEquals(1,cache.get("home"){calls.incrementAndGet()})
            now=101
            assertFalse(cache.peek("home")!!.fresh)
            assertEquals(1,cache.peek("home")!!.value)
            assertEquals(2,cache.get("home"){calls.incrementAndGet()})
            assertEquals(3,cache.get("home",force=true){calls.incrementAndGet()})
            now=700
            assertNull(cache.peek("home"))
        } finally { scope.cancel() }
    }

    @Test fun coalescesAndSurvivesScreenCancellation() = runBlocking {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        try {
            val cache=CatalogCache<String,Int>(scope,2,1000)
            val calls=AtomicInteger()
            val entered=CompletableDeferred<Unit>()
            val release=CompletableDeferred<Unit>()
            val first=async { cache.get("album"){calls.incrementAndGet();entered.complete(Unit);release.await();42} }
            entered.await()
            val second=async { cache.get("album"){calls.incrementAndGet();99} }
            yield()
            first.cancelAndJoin()
            release.complete(Unit)
            assertEquals(42,second.await())
            assertEquals(1,calls.get())
            assertEquals(42,cache.peek("album")!!.value)
        } finally { scope.cancel() }
    }

    @Test fun accountChangeClearsOldRequests() = runBlocking {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        try {
            val cache=CatalogCache<String,Int>(scope,2,1000)
            val entered=CompletableDeferred<Unit>()
            val release=CompletableDeferred<Unit>()
            val old=async { runCatching { cache.get("home"){entered.complete(Unit);withContext(NonCancellable){release.await()};1} } }
            entered.await()
            cache.clear()
            assertNull(cache.peek("home"))
            assertEquals(2,cache.get("home"){2})
            release.complete(Unit)
            assertTrue(old.await().isFailure)
            assertEquals(2,cache.peek("home")!!.value)
        } finally { scope.cancel() }
    }

    @Test fun boundedLruAndFailureKeepsStale() = runBlocking {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        try {
            var now=0L
            val cache=CatalogCache<String,Int>(scope,2,10,1000,{now})
            cache.put("a",1);cache.put("b",2);cache.peek("a");cache.put("c",3)
            assertNull(cache.peek("b"))
            now=20
            assertTrue(runCatching { cache.get("a"){error("offline")} }.isFailure)
            assertEquals(1,cache.peek("a")!!.value)
        } finally { scope.cancel() }
    }
}
