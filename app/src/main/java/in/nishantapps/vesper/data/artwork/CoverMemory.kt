package `in`.nishantapps.vesper.data.artwork

import `in`.nishantapps.vesper.core.diagnostics.*

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Decoded images shared by Home, Search, album backdrop and the player. */
internal object CoverMemory {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val permits = Semaphore(3)
    private val bitmaps = object : LruCache<Key, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Key, value: ImageBitmap): Int =
            (value.width.toLong() * value.height * 4).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }
    private data class Key(val uri:String,val edge:Int)
    private val running = mutableMapOf<Key, Deferred<ImageBitmap?>>()
    private val failures = LinkedHashMap<String, Long>()

    fun peek(uri:String?,edge:Int=1024):ImageBitmap? {
        if(uri==null)return null
        return artworkSizeBuckets.asSequence().filter { it>=artworkSizeBucket(edge) }
            .mapNotNull { bitmaps.get(Key(uri,it)) }.firstOrNull()
    }

    @Synchronized private fun request(context: Context, uri: String,edge:Int): Deferred<ImageBitmap?> {
        val key=Key(uri,artworkSizeBucket(edge))
        peek(uri,edge)?.let { return CompletableDeferred(it) }
        running[key]?.let { return it }
        if (failures[uri]?.let { SystemClock.elapsedRealtime() - it < 30_000 } == true)
            return CompletableDeferred(null)
        val job = scope.async(start = CoroutineStart.LAZY) {
            val result = permits.withPermit {
                try {
                    val parsed = Uri.parse(uri)
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    openCoverStream(context, parsed)?.use { BitmapFactory.decodeStream(it, null, options) }
                    if (options.outWidth <= 0 || options.outHeight <= 0) null else {
                        var sample = 1
                        while (maxOf(options.outWidth, options.outHeight) / (sample*2) >= key.edge) sample *= 2
                        options.inJustDecodeBounds = false
                        options.inSampleSize = sample
                        openCoverStream(context, parsed)?.use { BitmapFactory.decodeStream(it, null, options)?.asImageBitmap() }
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (error: Exception) {
                    logArtworkFailure("decode_exception", uri, error = error)
                    ErrorReporter.report("artwork", "decode_cover_failed", error)
                    null
                }
            }
            synchronized(this@CoverMemory) {
                if (result != null) { bitmaps.put(key, result); failures.remove(uri) }
                else {
                    logArtworkFailure("decode_or_fetch_failed", uri)
                    ErrorReporter.report("artwork", "decode_cover_failed")
                    failures[uri] = SystemClock.elapsedRealtime()
                    while(failures.size > 128) failures.remove(failures.keys.first())
                }
            }
            result
        }
        running[key] = job
        job.invokeOnCompletion { synchronized(this) { if(running[key] === job) running.remove(key) } }
        job.start()
        return job
    }

    suspend fun load(context: Context, uri: String?,edge:Int=1024): ImageBitmap? =
        if (uri == null) null else request(context.applicationContext, uri,edge).await()
}
