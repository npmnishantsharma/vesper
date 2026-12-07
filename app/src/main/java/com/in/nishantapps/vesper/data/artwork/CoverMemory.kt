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
    private val bitmaps = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width.toLong() * value.height * 4).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }
    private val running = mutableMapOf<String, Deferred<ImageBitmap?>>()
    private val failures = LinkedHashMap<String, Long>()

    fun peek(uri: String?): ImageBitmap? = uri?.let { bitmaps.get(it) }

    @Synchronized private fun request(context: Context, uri: String): Deferred<ImageBitmap?> {
        peek(uri)?.let { return CompletableDeferred(it) }
        running[uri]?.let { return it }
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
                        while (maxOf(options.outWidth, options.outHeight) / sample > 1024) sample *= 2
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
                if (result != null) { bitmaps.put(uri, result); failures.remove(uri) }
                else {
                    logArtworkFailure("decode_or_fetch_failed", uri)
                    ErrorReporter.report("artwork", "decode_cover_failed")
                    failures[uri] = SystemClock.elapsedRealtime()
                    while(failures.size > 128) failures.remove(failures.keys.first())
                }
            }
            result
        }
        running[uri] = job
        job.invokeOnCompletion { synchronized(this) { if(running[uri] === job) running.remove(uri) } }
        job.start()
        return job
    }

    suspend fun load(context: Context, uri: String?): ImageBitmap? =
        if (uri == null) null else request(context.applicationContext, uri).await()
}
