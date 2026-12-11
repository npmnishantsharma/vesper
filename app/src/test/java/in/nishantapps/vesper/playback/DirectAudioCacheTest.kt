package `in`.nishantapps.vesper.playback



import org.junit.Assert.*
import org.junit.Test

class DirectAudioCacheTest {
    private val id = "abcdefghijk"
    private val url = "https://media.googlevideo.com/videoplayback?sig=opaque"
    private class FakeProvider(var result: RemoteAudioStream) : DirectAudioProvider {
        override var sessionRevision = 1L
        var calls = 0
        var changeDuringResolution = false
        override fun resolveAudio(videoId: String): RemoteAudioStream {
            calls++
            if (changeDuringResolution) sessionRevision++
            return result
        }
    }
    @Test fun reusesThenExpiresBeforeProviderDeadline() {
        var now = 0L
        val provider = FakeProvider(RemoteAudioStream(url, 120L))
        val cache = DirectAudioCache(provider, { now })
        assertEquals(url, cache.resolve(id).url)
        now = 89_999
        cache.resolve(id)
        assertEquals(1, provider.calls)
        now = 90_000
        cache.resolve(id)
        assertEquals(2, provider.calls)
    }
    @Test fun invalidatesOnAccountChangeAndExplicitRefresh() {
        val provider = FakeProvider(RemoteAudioStream(url, 120L))
        val cache = DirectAudioCache(provider, { 0L })
        cache.resolve(id)
        provider.sessionRevision++
        cache.resolve(id)
        cache.invalidate()
        cache.resolve(id)
        assertEquals(3, provider.calls)
    }
    @Test fun rejectsAccountChangeDuringResolution() {
        val provider = FakeProvider(RemoteAudioStream(url, 120L))
        provider.changeDuringResolution = true
        val cache = DirectAudioCache(provider, { 0L })
        assertThrows(RemoteAudioUnavailable::class.java) { cache.resolve(id) }
    }
    @Test fun rejectsUnexpectedMediaHostAndInvalidId() {
        val provider = FakeProvider(RemoteAudioStream("https://example.org/audio", 120L))
        val cache = DirectAudioCache(provider, { 0L })
        assertThrows(RemoteAudioUnavailable::class.java) { cache.resolve(id) }
        assertThrows(RemoteAudioUnavailable::class.java) { cache.resolve("not valid") }
        assertEquals(1, provider.calls)
    }
    @Test fun dropsSensitiveHeadersAndRedactsStreamUrl() {
        val stream = RemoteAudioStream(url, 120L, mapOf(
            "User-Agent" to "Vesper",
            "Authorization" to "private",
            "Cookie" to "private",
            "Range" to "bytes=0-10",
            "Accept" to "invalid\r\nvalue"
        ))
        val cache = DirectAudioCache(FakeProvider(stream), { 0L })
        assertEquals(mapOf("User-Agent" to "Vesper"), cache.resolve(id).headers)
        assertFalse(stream.toString().contains("sig="))
    }
    @Test fun evictsLeastRecentlyUsedEntry() {
        val provider = FakeProvider(RemoteAudioStream(url, 120L))
        val cache = DirectAudioCache(provider, { 0L }, 2)
        cache.resolve(id)
        cache.resolve("lmnopqrstuv")
        cache.resolve(id)
        cache.resolve("01234567890")
        cache.resolve("lmnopqrstuv")
        assertEquals(4, provider.calls)
    }
    @Test fun cacheSeparatesQualityAndInvalidatesAllVariants() {
        val provider=FakeProvider(RemoteAudioStream(url,120L))
        val cache=DirectAudioCache(provider,{0L})
        val low=com.metrolist.innertubex.extraction.AudioQuality.LOW
        cache.resolve(id)
        cache.resolve(id,low)
        cache.resolve(id,low)
        cache.resolve(id)
        assertEquals(2,provider.calls)
        cache.invalidate(id)
        cache.resolve(id,low)
        cache.resolve(id)
        assertEquals(4,provider.calls)
    }

    @Test fun cachedTrackDoesNotWaitForUnrelatedNetworkRequest() {
        val entered=java.util.concurrent.CountDownLatch(1)
        val release=java.util.concurrent.CountDownLatch(1)
        val pool=java.util.concurrent.Executors.newFixedThreadPool(2)
        val quality=com.metrolist.innertubex.extraction.AudioQuality.HIGH
        val other=(0..9).map{"lmnopqrst"+it+"v"}.first {
            ((it to quality).hashCode() and Int.MAX_VALUE)%16 !=
                ((id to quality).hashCode() and Int.MAX_VALUE)%16
        }
        val provider=object:DirectAudioProvider {
            override val sessionRevision=1L
            override fun resolveAudio(videoId:String):RemoteAudioStream {
                if(videoId==other){entered.countDown();check(release.await(5,java.util.concurrent.TimeUnit.SECONDS))}
                return RemoteAudioStream(url,120L)
            }
        }
        val cache=DirectAudioCache(provider,{0L})
        cache.resolve(id)
        try {
            val pending=pool.submit<RemoteAudioStream>{cache.resolve(other)}
            assertTrue(entered.await(3,java.util.concurrent.TimeUnit.SECONDS))
            val hit=pool.submit<RemoteAudioStream>{cache.resolve(id)}
            assertEquals(url,hit.get(2,java.util.concurrent.TimeUnit.SECONDS).url)
            release.countDown()
            assertEquals(url,pending.get(3,java.util.concurrent.TimeUnit.SECONDS).url)
        } finally {release.countDown();pool.shutdownNow()}
    }
}
