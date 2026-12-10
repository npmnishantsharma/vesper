package `in`.nishantapps.vesper.data.downloads

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.atomic.AtomicLong



internal data class RangePlan(val total:Long, val validator:String?)

/**
 * A single one-byte range request discovers the file size and whether the server honours
 * Range at all. Anything unexpected returns null, so the caller keeps the sequential path.
 */
internal fun probeRanges(uri:URI, headers:Map<String,String>):RangePlan? {
    var current=uri
    repeat(3) {
        val connection=try { current.toURL().openConnection() as HttpURLConnection }
            catch(error:Exception) { return null }
        try {
            connection.instanceFollowRedirects=false
            connection.connectTimeout=15000;connection.readTimeout=20000
            connection.setRequestProperty("Accept","audio/*, application/octet-stream")
            connection.setRequestProperty("Accept-Encoding","identity")
            connection.setRequestProperty("Range","bytes=0-0")
            headers.forEach { (name,value)->if(name.isNotBlank() && value.isNotBlank())connection.setRequestProperty(name,value) }
            val code=connection.responseCode
            if(code in 300..399) {
                val location=connection.getHeaderField("Location") ?: return null
                current=directAudioUri(current.resolve(location).toString()) ?: return null
                return@repeat
            }
            if(code!=206)return null
            val range=parseContentRange(connection.getHeaderField("Content-Range")) ?: return null
            if(range.start!=0L || range.total<=0L || range.total>MAX_AUDIO_BYTES)return null
            return RangePlan(range.total,resumeValidator(connection.getHeaderField("ETag"),
                connection.getHeaderField("Last-Modified")))
        } catch(error:Exception) {
            return null
        } finally {
            runCatching { connection.disconnect() }
        }
    }
    return null
}

/** Opens one validated chunk response, following redirects and checking its Content-Range. */
internal fun rangeConnection(uri:URI, headers:Map<String,String>, chunk:LongRange):HttpURLConnection {
    var current=uri
    repeat(5) {
        val connection=current.toURL().openConnection() as HttpURLConnection
        connection.instanceFollowRedirects=false
        connection.connectTimeout=15000;connection.readTimeout=30000
        connection.setRequestProperty("Accept","audio/*, application/octet-stream")
        connection.setRequestProperty("Accept-Encoding","identity")
        connection.setRequestProperty("Range","bytes="+chunk.first+"-"+chunk.last)
        headers.forEach { (name,value)->if(name.isNotBlank() && value.isNotBlank())connection.setRequestProperty(name,value) }
        val code=connection.responseCode
        if(code in 300..399) {
            val location=connection.getHeaderField("Location")
            connection.disconnect()
            current=location?.let{directAudioUri(current.resolve(it).toString())}
                ?: error("Invalid download redirect.")
            return@repeat
        }
        if(code!=206) {
            connection.disconnect()
            error("Download failed (HTTP $code).")
        }
        val range=parseContentRange(connection.getHeaderField("Content-Range"))
            ?: run { connection.disconnect(); error("Missing audio Content-Range.") }
        if(range.start!=chunk.first || range.end!=chunk.last) {
            connection.disconnect()
            error("Audio range does not match the request.")
        }
        return connection
    }
    error("Too many download redirects.")
}

/** Streams exactly one chunk into its own offset. Transient failures are retried twice. */
internal suspend fun writeRange(temporary:File, uri:URI, headers:Map<String,String>, chunk:LongRange,
    onBytes:suspend (Int)->Unit)=withContext(Dispatchers.IO) {
    var attempt=0
    while(true) {
        currentCoroutineContext().ensureActive()
        try {
            val connection=rangeConnection(uri,headers,chunk)
            try {
                RandomAccessFile(temporary,"rw").use { file ->
                    file.seek(chunk.first)
                    connection.inputStream.use { input ->
                        val buffer=ByteArray(64*1024)
                        var position=chunk.first
                        while(position<=chunk.last) {
                            currentCoroutineContext().ensureActive()
                            val wanted=minOf(buffer.size.toLong(),chunk.last-position+1L).toInt()
                            val read=input.read(buffer,0,wanted)
                            if(read<0)error("Download ended early.")
                            if(read==0)continue
                            file.write(buffer,0,read)
                            position+=read
                            onBytes(read)
                        }
                    }
                }
            } finally {
                runCatching { connection.disconnect() }
            }
            return@withContext
        } catch(cancel:CancellationException) {
            throw cancel
        } catch(error:Exception) {
            if(++attempt>=3)throw error
            delay(600L*attempt)
        }
    }
}

/**
 * Writes a fresh transfer on several connections at once.
 *
 * The partial file is deleted on any failure: with out-of-order writes a hole would look like a
 * valid resume point and would corrupt the finished file on the next attempt.
 */
internal suspend fun downloadRanges(file:File, uri:URI, headers:Map<String,String>, total:Long,
    parallel:Int=PARALLEL_CONNECTIONS, chunkBytes:Long=PARALLEL_CHUNK_BYTES,
    onProgress:suspend (Long,Long)->Unit={_,_->}):Long {
    val chunks=rangeChunks(total,chunkBytes)
    val done=AtomicLong(0L)
    val reportLock=Mutex()
    val semaphore=Semaphore(parallel.coerceAtLeast(1))
    var lastUpdate=0L
    try {
        coroutineScope {
            chunks.map { chunk ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        writeRange(file,uri,headers,chunk) { written ->
                            done.addAndGet(written.toLong())
                            val now=System.nanoTime()/1_000_000L
                            if(now-lastUpdate>=150L || done.get()==total) {
                                lastUpdate=now
                                reportLock.withLock { onProgress(done.get(),total) }
                            }
                        }
                    }
                }
            }.awaitAll()
        }
        if(done.get()!=total)error("Incomplete audio file.")
        return total
    } catch(cancel:CancellationException) {
        file.delete()
        throw cancel
    } catch(error:Exception) {
        file.delete()
        throw error
    }
}
