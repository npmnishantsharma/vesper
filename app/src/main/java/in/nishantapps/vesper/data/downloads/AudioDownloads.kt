package `in`.nishantapps.vesper.data.downloads

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import `in`.nishantapps.vesper.data.artwork.openCoverStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI

internal fun writeIntegrity(file:File,value:DownloadIntegrity):Boolean=runCatching {
    val atomic=android.util.AtomicFile(file)
    val out=atomic.startWrite()
    try { out.write(DownloadIntegrityCodec.encode(value).toByteArray());atomic.finishWrite(out) }
    catch(error:Exception) { atomic.failWrite(out);throw error }
    true
}.getOrDefault(false)

internal data class SavedAudio(
    val id:String, val file:File, val title:String, val artist:String, val seconds:Int, val cover:File?,
    val bytes:Long=0L, val sha256:String="", val bitrateKbps:Int=0, val mimeType:String?=null
)

/** A resolved audio source: a direct file, an authorized catalog stream or a device file. */
internal data class DownloadSource(
    val url:String,
    val headers:Map<String,String> = emptyMap(),
    val title:String?=null,
    val artist:String?=null,
    val mimeType:String?=null,
    val bitrateKbps:Int=0
)

internal data class SavedTransfer(val saved:SavedAudio,val integrity:DownloadIntegrity,val resumedFrom:Long=0L)

internal class AudioDownloads(private val context:Context) {
    val directory=File(context.noBackupFilesDir,"downloads")
    val layout=DownloadLayout(directory)

    /**
     * Download (or resume) a direct HTTPS audio file. [resumeFrom] is the byte offset already
     * present in the partial file; a matching [validator] makes the server reject a stale resume
     * and the transfer restarts from zero instead of appending garbage.
     */
    suspend fun fetch(source:DownloadSource,audioId:String,resumeFrom:Long=0L,validator:String?=null,
        progress:(Long,Long?)->Unit,onValidator:(String?,Long?)->Unit={_,_->}):SavedTransfer {
        require(validSavedAudioId(audioId)){"Invalid download id."}
        var uri=directAudioUri(source.url) ?: error("Enter a direct HTTPS audio-file URL.")
        check(layout.ensureDirectory()){"Couldn't create download folder."}
        val plan=resumePlan(resumeFrom,null,validator)
        // A fresh transfer of a range-capable file is fetched on several connections at once: a
        // CDN host throttles each connection, so one sequential stream leaves most of the link idle.
        if(!plan.resuming) {
            val ranges=probeRanges(uri,source.headers)
            if(ranges!=null) {
                val total=ranges.total
                DownloadLog.info("range_plan","task="+DownloadLog.task(audioId)+" total=$total chunks="+
                    rangeChunks(total).size+" parallel="+PARALLEL_CONNECTIONS)
                onValidator(ranges.validator,total)
                return assemble(audioId,total,0L,uri.path.substringAfterLast('/').substringBeforeLast('.').ifBlank{"Downloaded audio"},source,progress) { temporary ->
                    try {
                        downloadRanges(temporary,uri,source.headers,total){ bytes,size->progress(bytes,size) }
                    } catch(error:java.io.IOException) {
                        DownloadLog.failure("range_transfer_failed",error,"task="+DownloadLog.task(audioId))
                        throw error
                    }
                    Assembled(total,0,null)
                }
            }
        }
        val temporary=layout.part(audioId)
        if(!plan.resuming)temporary.delete()
        try {
            repeat(5) {
                currentCoroutineContext().ensureActive()
                val connection=uri.toURL().openConnection() as HttpURLConnection
                try {
                    connection.instanceFollowRedirects=false
                    connection.connectTimeout=15000;connection.readTimeout=20000
                    connection.setRequestProperty("Accept","audio/*, application/octet-stream")
                    connection.setRequestProperty("Accept-Encoding","identity")
                    source.headers.forEach { (name,value)->if(name.isNotBlank() && value.isNotBlank())connection.setRequestProperty(name,value) }
                    plan.range?.let{connection.setRequestProperty("Range",it)}
                    plan.ifRange?.let{connection.setRequestProperty("If-Range",it)}
                    val code=connection.responseCode
                    DownloadLog.info("http_response","task="+DownloadLog.task(audioId)+" status=$code requested_offset="+plan.offset)
                    if(code in 300..399) {
                        val location=connection.getHeaderField("Location") ?: error("Invalid download redirect.")
                        uri=directAudioUri(uri.resolve(location).toString()) ?: error("Invalid download redirect.")
                        return@repeat
                    }
                    val contentLength=connection.contentLengthLong.takeIf{it>0}
                    val contentRange=connection.getHeaderField("Content-Range")
                    val decision=resumeDecision(plan.offset,code,parseContentRangeStart(contentRange),contentLength)
                    DownloadLog.info("resume_decision","task="+DownloadLog.task(audioId)+" decision="+decision.name+" offset="+plan.offset+" range_start="+(parseContentRangeStart(contentRange) ?: -1))
                    if(decision==ResumeDecision.FAIL)error("Download failed (HTTP $code).")
                    // A playlist is not a file: let the caller save it through the segment path.
                    if(isHlsResponseType(connection.contentType) || isHlsManifestUrl(uri.toString()))
                        throw HlsManifestDetected(uri.toString())
                    if(!isAudioResponse(connection.contentType) && source.mimeType.isNullOrBlank())
                        error("This link does not return an audio file.")
                    val total=when {
                        decision==ResumeDecision.APPEND && plan.resuming && contentRange!=null ->
                            contentRange.substringAfterLast('/',"").trim().toLongOrNull()?.takeIf{it>0}
                        else -> contentLength
                    }
                    if(total!=null && total>MAX_AUDIO_BYTES)error("Audio exceeds the 250 MB limit.")
                    val append=decision==ResumeDecision.APPEND && plan.resuming && plan.offset>0
                    // getHeaderField is a platform type; both headers can be absent, which is
                    // normal on CDN media URLs and must not be dereferenced directly.
                    val validatorValue=resumeValidator(connection.getHeaderField("ETag"),
                        connection.getHeaderField("Last-Modified"))
                    onValidator(validatorValue?.take(200),total)
                    if(!append)temporary.delete()
                    val startingAt=if(append)plan.offset else 0L
                    val fallback=uri.path.substringAfterLast('/').substringBeforeLast('.').ifBlank{"Downloaded audio"}
                    return connection.inputStream.use { input ->
                        save(input,audioId,total,startingAt,fallback,source,progress)
                    }
                } finally {connection.disconnect()}
            }
        } catch(error:CancellationException) {
            // Keep the partial file: pausing must resume from this exact byte.
            throw error
        }
        error("Too many download redirects.")
    }

    /** Keep a user-selected device file as a private offline copy. */
    suspend fun copy(uri:Uri,title:String,audioId:String,progress:(Long,Long?)->Unit):SavedTransfer {
        require(uri.scheme=="content" || uri.scheme=="file")
        require(validSavedAudioId(audioId)){"Invalid download id."}
        val total=runCatching{context.contentResolver.openAssetFileDescriptor(uri,"r")?.use{it.length.takeIf{n->n>=0}}}.getOrNull()
        check(layout.ensureDirectory()){"Couldn't create download folder."}
        return context.contentResolver.openInputStream(uri)?.use { input ->
            save(input,audioId,total,0L,title,DownloadSource(uri.toString(),title=title),progress)
        } ?: error("Could not open audio file.")
    }

    /**
     * Save an HLS audio stream by concatenating its segments in playlist order. A resumed
     * download continues at a segment boundary, which is the finest checkpoint a playlist gives
     * us; the init segment and every earlier segment are already inside the partial file.
     */
    suspend fun fetchHls(manifestUrl:String,audioId:String,headers:Map<String,String> = emptyMap(),
        bitrateKbps:Int=0,mimeType:String?=null,anyHost:Boolean=false,fallbackTitle:String,
        progress:(Long,Long?)->Unit):SavedTransfer {
        require(validSavedAudioId(audioId)){"Invalid download id."}
        val stateFile=layout.hlsState(audioId)
        val state=HlsResumeCodec.decode(runCatching{stateFile.readText()}.getOrNull())
        var written=0L
        var playlistSeconds=0
        val result=assemble(audioId,null,0L,fallbackTitle,
            DownloadSource(manifestUrl,headers,mimeType=mimeType,bitrateKbps=bitrateKbps),progress) { temporary ->
            val first=fetchHlsText(manifestUrl,headers,anyHost)
            val mediaUrl=if(isHlsMaster(first))hlsVariantUri(first,manifestUrl)
                ?: error("This HLS master playlist has no audio variant.")
            else manifestUrl
            val mediaText=if(mediaUrl==manifestUrl)first else fetchHlsText(mediaUrl,headers,anyHost)
            val playlist=parseHlsMedia(mediaText,mediaUrl,bitrateKbps)
                ?: error("This HLS playlist has no downloadable segments.")
            val key=playlist.key
            if(key!=null && !key.supported)
                error("This HLS stream uses "+key.method+" encryption, which can't be saved.")
            playlistSeconds=playlist.seconds.toInt()
            val segments=playlist.segments
            // Resume only when the playlist shape and the last written segment still match.
            var startIndex=0
            var offset=0L
            if(state!=null && state.segmentCount in 1..segments.size && state.totalSegments==segments.size &&
                state.bytes>0L && state.marker==hlsSegmentMarker(segments[state.segmentCount-1])) {
                startIndex=state.segmentCount
                offset=state.bytes
            }
            DownloadLog.info("hls_plan","task="+DownloadLog.task(audioId)+" segments="+segments.size+" resume_segment=$startIndex resume_bytes=$offset")
            if(startIndex==0) {
                temporary.delete()
                stateFile.delete()
            }
            var keyBytes:ByteArray?=null
            var keyUri:String?=null
            RandomAccessFile(temporary,"rw").use { file ->
                file.setLength(offset)
                file.seek(offset)
                var count=offset
                var lastUpdate=0L
                fun report(force:Boolean) {
                    val now=android.os.SystemClock.elapsedRealtime()
                    if(force || now-lastUpdate>=150) {
                        progress(count,playlist.totalBytes)
                        lastUpdate=now
                    }
                }
                fun append(segment:HlsSegment) {
                    val appended=appendHlsSegment(file,segment,headers,key,keyBytes,keyUri,anyHost)
                    keyBytes=appended.key
                    keyUri=appended.keyUri
                    count+=appended.count
                    if(count>MAX_AUDIO_BYTES)error("Audio exceeds the 250 MB limit.")
                    report(false)
                }
                if(startIndex==0)playlist.initSegment?.let { append(it) }
                for(index in startIndex until segments.size) {
                    currentCoroutineContext().ensureActive()
                    append(segments[index])
                    runCatching {
                        stateFile.writeText(HlsResumeCodec.encode(
                            HlsResumeState(hlsSegmentMarker(segments[index]),index+1,segments.size,count)))
                    }
                }
                report(true)
                written=count
            }
            Assembled(written,playlistSeconds,mimeType)
        }
        stateFile.delete()
        progress(written,written)
        return result
    }

    /**
     * Save a streaming session's audio by writing its contiguous byte ranges at their absolute
     * offsets. The session cannot seek, so a resumed download replays it and skips the prefix.
     */
    suspend fun fetchSabr(chunks:Flow<StreamChunk>,audioId:String,contentLength:Long?=null,
        resumeFrom:Long=0L,fallbackSeconds:Int=0,mimeType:String?=null,fallbackTitle:String,
        progress:(Long,Long?)->Unit):SavedTransfer {
        require(validSavedAudioId(audioId)){"Invalid download id."}
        // A partial file left by an HLS attempt is a different byte layout, so never append to it.
        val foreign=layout.hlsState(audioId)
        val cleanResume=if(foreign.exists()) { foreign.delete();0L } else resumeFrom
        val total=contentLength?.takeIf{it>0L && it<=MAX_AUDIO_BYTES}
        return assemble(audioId,total,0L,fallbackTitle,
            DownloadSource("sabr://session",title=fallbackTitle,mimeType=mimeType),progress) { temporary ->
            val assembler=SabrAssembler(temporary)
            try {
                assembler.resumeFrom(cleanResume)
                DownloadLog.info("sabr_resume","task="+DownloadLog.task(audioId)+" offset="+assembler.available)
                var lastUpdate=0L
                chunks.collect { chunk ->
                    currentCoroutineContext().ensureActive()
                    assembler.append(chunk.start,chunk.endExclusive,chunk.data)
                    val now=android.os.SystemClock.elapsedRealtime()
                    if(now-lastUpdate>=150) {
                        progress(assembler.available,total)
                        lastUpdate=now
                    }
                }
                Assembled(assembler.available,fallbackSeconds,mimeType)
            } finally { assembler.close() }
        }
    }

    /** Fetches one HLS segment (with its byte range and key) and appends it to the partial file. */
    private fun appendHlsSegment(file:RandomAccessFile,segment:HlsSegment,headers:Map<String,String>,
        key:HlsKey?,knownKey:ByteArray?,knownKeyUri:String?,anyHost:Boolean):HlsAppended {
        var data=fetchHlsBytes(segment.uri,headers,segment.range,anyHost)
        var keyBytes=knownKey
        var keyUri=knownKeyUri
        if(key!=null && key.encrypted) {
            val uri=key.uri ?: error("This HLS stream is missing its decryption key.")
            if(keyBytes==null || keyUri!=uri) {
                keyBytes=fetchHlsKey(uri,headers,anyHost)
                keyUri=uri
            }
            data=decryptHlsSegment(data,keyBytes,hlsIv(key,0L))
        }
        file.write(data)
        return HlsAppended(data.size.toLong(),keyBytes,keyUri)
    }

    /** The playlist key is an opaque 16-byte AES key, not audio, so it bypasses the media checks. */
    private fun fetchHlsKey(url:String,headers:Map<String,String>,anyHost:Boolean):ByteArray {
        require(hlsUrlAllowed(url,anyHost)){"Blocked unexpected HLS key host."}
        val connection=openHls(url,headers,null,anyHost)
        return try {
            val code=connection.responseCode
            if(code!=200)error("HLS key request failed (HTTP "+code+").")
            val key=connection.inputStream.use { it.readBytes() }
            require(key.size==16){"Invalid HLS key length."}
            key
        } finally { connection.disconnect() }
    }

    private suspend fun fetchHlsText(url:String,headers:Map<String,String>,anyHost:Boolean):String {
        val connection=openHls(url,headers,null,anyHost)
        return try {
            val code=connection.responseCode
            if(code!=200)error("HLS playlist request failed (HTTP "+code+").")
            if(connection.contentLengthLong>HLS_MAX_PLAYLIST_BYTES)error("HLS playlist is too large.")
            connection.inputStream.use { input ->
                val buffer=java.io.ByteArrayOutputStream()
                val chunk=ByteArray(16*1024)
                while(true) {
                    currentCoroutineContext().ensureActive()
                    val n=input.read(chunk)
                    if(n<0)break
                    buffer.write(chunk,0,n)
                    if(buffer.size()>HLS_MAX_PLAYLIST_BYTES)error("HLS playlist is too large.")
                }
                buffer.toString("UTF-8")
            }
        } finally { connection.disconnect() }
    }

    private fun fetchHlsBytes(url:String,headers:Map<String,String>,range:HlsByteRange?,
        anyHost:Boolean):ByteArray {
        require(hlsUrlAllowed(url,anyHost)){"Blocked unexpected HLS segment host."}
        val connection=openHls(url,headers,range,anyHost)
        return try {
            val code=connection.responseCode
            if(code!=200 && code!=206)error("HLS segment failed (HTTP "+code+").")
            connection.inputStream.use { it.readBytes() }
        } finally { connection.disconnect() }
    }

    /** Opens an HLS resource, following redirects only to validated provider hosts. */
    private fun openHls(url:String,headers:Map<String,String>,range:HlsByteRange?,
        anyHost:Boolean):HttpURLConnection {
        var current=url
        repeat(5) {
            require(hlsUrlAllowed(current,anyHost)){"Blocked unexpected HLS host."}
            val connection=java.net.URL(current).openConnection() as HttpURLConnection
            connection.instanceFollowRedirects=false
            connection.connectTimeout=15000
            connection.readTimeout=20000
            connection.setRequestProperty("Accept","*/*")
            headers.forEach { (name,value)->if(name.isNotBlank() && value.isNotBlank())connection.setRequestProperty(name,value) }
            if(range!=null)connection.setRequestProperty("Range",
                "bytes="+range.effectiveStart+"-"+(range.effectiveStart+range.length-1))
            val code=connection.responseCode
            if(code in 300..399) {
                val location=connection.getHeaderField("Location") ?: error("Invalid HLS redirect.")
                current=resolveHlsUri(current,location)
                connection.disconnect()
                return@repeat
            }
            return connection
        }
        error("Too many HLS redirects.")
    }

    /**
     * Keep a permanent offline copy of the catalog/local artwork if the audio does not contain
     * its own cover. Artwork failures must not discard an otherwise successful download.
     */
    suspend fun withOfflineCover(saved:SavedAudio,artUri:String?):SavedAudio {
        if(saved.cover!=null || artUri.isNullOrBlank())return saved
        val uri=Uri.parse(artUri)
        if(uri.scheme !in setOf("https","file","content"))return saved
        val cover=layout.cover(saved.id)
        val temp=layout.coverPart(saved.id)
        var complete=false
        try {
            val stream=openCoverStream(context,uri) ?: return saved
            stream.use { input ->
                temp.outputStream().buffered().use { output ->
                    val buffer=ByteArray(16*1024)
                    var size=0L
                    while(true) {
                        currentCoroutineContext().ensureActive()
                        val count=input.read(buffer)
                        if(count<0)break
                        if(count==0)continue
                        size+=count
                        if(size>MAX_COVER_BYTES)return saved
                        output.write(buffer,0,count)
                    }
                }
            }
            val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
            BitmapFactory.decodeFile(temp.absolutePath,bounds)
            if(bounds.outWidth !in 1..8192 || bounds.outHeight !in 1..8192)return saved
            currentCoroutineContext().ensureActive()
            if(!temp.renameTo(cover))return saved
            complete=true
            return saved.copy(cover=cover)
        } catch(e:CancellationException) {
            throw e
        } catch(e:Exception) {
            return saved
        } finally {
            temp.delete()
            if(!complete)cover.delete()
        }
    }

    /** Full integrity check: size, SHA-256 and a decodable audio stream. */
    fun verify(id:String):IntegrityVerdict {
        if(!validSavedAudioId(id))return IntegrityVerdict.MISSING
        val audio=savedAudioFile(directory,id) ?: return IntegrityVerdict.MISSING
        val meta=readIntegrity(layout.meta(id))
        val sizeVerdict=integrityVerdict(meta,audio.length())
        if(!sizeVerdict.healthy)return sizeVerdict
        val digest=sha256(audio)
        if(digest.isBlank())return IntegrityVerdict.UNREADABLE
        val verdict=integrityVerdict(meta,audio.length(),digest)
        if(verdict!=IntegrityVerdict.VERIFIED)return verdict
        return if(decodesAsAudio(audio))IntegrityVerdict.VERIFIED else IntegrityVerdict.UNREADABLE
    }

    /**
     * Concatenated HLS and SABR saves are exact byte copies, so the digest already proves them;
     * the platform reader only corroborates. When it cannot open the file, the container header
     * decides, which keeps a valid assembly from being reported as damaged.
     */
    private fun decodesAsAudio(file:File):Boolean {
        val probe=probeAudio(file) ?: return looksLikeAudioContainer(headBytes(file))
        if(probe.hasVideo && !probe.hasAudio)return false
        if(probe.hasAudio && probe.seconds>0)return true
        return looksLikeAudioContainer(headBytes(file))
    }

    /** Cheap startup audit: flags missing or truncated files without re-reading every byte. */
    fun audit(ids:Set<String>):Map<String,IntegrityVerdict> =
        ids.mapNotNull { id ->
            val verdict=runCatching {
                val audio=savedAudioFile(directory,id) ?: return@runCatching IntegrityVerdict.MISSING
                integrityVerdict(readIntegrity(layout.meta(id)),audio.length())
            }.getOrDefault(IntegrityVerdict.MISSING)
            if(verdict==IntegrityVerdict.VERIFIED) null else id to verdict
        }.toMap()

    fun storage(lyricsDirectory:File?=null)=measureStorage(directory,lyricsDirectory)

    /** Removes a saved copy and its extracted or downloaded cover, meta and partial file. */
    fun delete(id:String):Boolean {
        if(!validSavedAudioId(id))return false
        val audio=layout.audio(id).delete()
        val partial=layout.part(id).delete()
        layout.cover(id).delete()
        layout.coverPart(id).delete()
        layout.hlsState(id).delete()
        layout.meta(id).delete()
        return audio || partial
    }

    fun partialBytes(id:String)=layout.partialBytes(id)

    /** Streams a plain response into the partial file, then finalises it. */
    private data class HlsAppended(val count:Long,val key:ByteArray?,val knownKeyUri:String?) {
        val keyUri:String? get()=knownKeyUri
    }

    private suspend fun save(input:InputStream,id:String,total:Long?,startingAt:Long,
        fallbackTitle:String,source:DownloadSource,progress:(Long,Long?)->Unit):SavedTransfer =
        assemble(id,total,startingAt,fallbackTitle,source,progress) { temporary ->
            var count=startingAt
            var lastUpdate=0L
            FileOutputStream(temporary,startingAt>0L).buffered().use { output ->
                val buffer=ByteArray(64*1024)
                while(true) {
                    currentCoroutineContext().ensureActive()
                    val n=input.read(buffer)
                    if(n<0)break
                    if(n==0)continue
                    count+=n
                    if(count>MAX_AUDIO_BYTES)error("Audio exceeds the 250 MB limit.")
                    output.write(buffer,0,n)
                    val now=android.os.SystemClock.elapsedRealtime()
                    if(now-lastUpdate>=150) {
                        progress(count,total)
                        lastUpdate=now
                    }
                }
            }
            Assembled(count,0,source.mimeType)
        }

    /**
     * Shared wrapper for every transfer: the writer fills `local-<id>.part` and returns the byte
     * count, then size, SHA-256, tags and the rename are handled in one place.
     */
    private data class Assembled(val bytes:Long,val fallbackSeconds:Int=0,val mimeType:String?=null)

    private suspend fun assemble(id:String,total:Long?,startingAt:Long,fallbackTitle:String,
        source:DownloadSource,progress:(Long,Long?)->Unit,
        write:suspend (File)->Assembled):SavedTransfer {
        layout.ensureDirectory()
        if(total!=null && total>MAX_AUDIO_BYTES)error("Audio exceeds the 250 MB limit.")
        val temporary=layout.part(id)
        val audio=layout.audio(id)
        val cover=layout.cover(id)
        var completed=false
        var keepPartial=false
        try {
            progress(startingAt,total)
            val assembled=write(temporary)
            val result=finishPart(id,total,startingAt,fallbackTitle,source,temporary,assembled,progress)
            completed=true
            return result
        } catch(cancel:CancellationException) {
            // A pause or a dropped connection leaves a valid resume point.
            keepPartial=true
            throw cancel
        } catch(io:java.io.IOException) {
            keepPartial=true
            throw io
        } finally {
            if(!completed && !keepPartial) {
                temporary.delete()
                audio.delete();cover.delete();layout.meta(id).delete()
            }
        }
    }

    private data class AudioProbe(val hasAudio:Boolean,val hasVideo:Boolean,val seconds:Int,
        val title:String?,val artist:String?,val bitrateKbps:Int,val mimeType:String?,val picture:ByteArray?)

    /** Reads container metadata; null when the platform reader cannot open the file at all. */
    private fun probeAudio(file:File):AudioProbe? {
        val retriever=MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val hasAudio=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)=="yes"
            val hasVideo=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)=="yes"
            val duration=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            AudioProbe(hasAudio,hasVideo,(duration/1000L).coerceIn(0L,Int.MAX_VALUE.toLong()).toInt(),
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf{it.isNotBlank()},
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf{it.isNotBlank()},
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
                    ?.div(1000L)?.toInt()?.takeIf{it>0} ?: 0,
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)?.takeIf{it.isNotBlank()},
                retriever.embeddedPicture?.takeIf{it.size<=MAX_COVER_BYTES})
        } catch(e:Exception) {
            null
        } finally { runCatching { retriever.release() } }
    }

    private fun headBytes(file:File):ByteArray=runCatching {
        file.inputStream().use { input ->
            val buffer=ByteArray(16)
            val read=input.read(buffer)
            if(read<=0)ByteArray(0) else buffer.copyOf(read)
        }
    }.getOrDefault(ByteArray(0))

    private suspend fun finishPart(id:String,total:Long?,startingAt:Long,fallbackTitle:String,
        source:DownloadSource,temporary:File,assembled:Assembled,
        progress:(Long,Long?)->Unit):SavedTransfer {
        val audio=layout.audio(id)
        val cover=layout.cover(id)
        var keepPartial=false
        try {
            val written=temporary.length()
            DownloadLog.info("integrity_started","task="+DownloadLog.task(id)+" bytes=$written expected="+(total ?: -1))
            if(written==0L || total!=null && written!=total)error("Incomplete audio file.")
            currentCoroutineContext().ensureActive()
            // Integrity is computed over the finished file, so it also covers a resumed transfer.
            val digest=sha256(temporary)
            if(digest.isBlank() || (total!=null && written!=total))error("Couldn't verify the audio file.")
            val probe=probeAudio(temporary)
            if(probe!=null && probe.hasVideo && !probe.hasAudio)
                error("The file is not supported standalone audio.")
            // A concatenated HLS or SABR assembly may be readable by the player but not by the
            // platform metadata reader, so the container header decides when a duration is known.
            val seconds=when {
                probe!=null && probe.hasAudio && probe.seconds>0 -> probe.seconds
                assembled.fallbackSeconds>0 && looksLikeAudioContainer(headBytes(temporary)) ->
                    assembled.fallbackSeconds
                else -> error("The file is not supported standalone audio.")
            }
            val title=source.title?.takeIf{it.isNotBlank()} ?: probe?.title ?: fallbackTitle
            val artist=source.artist?.takeIf{it.isNotBlank()} ?: probe?.artist ?: "Offline audio"
            val bitrate=probe?.bitrateKbps?.takeIf{it>0} ?: source.bitrateKbps
            val mime=probe?.mimeType ?: assembled.mimeType ?: source.mimeType
            probe?.picture?.let { picture -> runCatching { cover.writeBytes(picture) } }
            if(!keepPartial) {
                val result=SavedAudio(id,audio,title.take(160),artist.take(160),
                    seconds.coerceIn(1,86_400),cover.takeIf{it.exists()},written,digest,bitrate,mime)
                currentCoroutineContext().ensureActive()
                if(!temporary.renameTo(audio)) {
                    // A finished transfer is worth keeping: the next attempt can still rename it.
                    keepPartial=true
                    error("Couldn't save audio.")
                }
                val integrity=DownloadIntegrity(id,digest,written,result.seconds,result.bitrateKbps,
                    result.mimeType,DownloadQuality.nearest(result.bitrateKbps),System.currentTimeMillis())
                val metadataWritten=writeIntegrity(layout.meta(id),integrity)
                DownloadLog.info("integrity_finished","task="+DownloadLog.task(id)+" bytes=$written metadata_written=$metadataWritten")
                progress(written,written)
                return SavedTransfer(result,integrity,startingAt)
            }
            error("Couldn't save audio.")
        } catch(io:java.io.IOException) {
            keepPartial=true
            throw io
        } finally {
            if(!keepPartial && !audio.exists())temporary.delete()
        }
    }
}

/** Resolve a catalog song's saved copy by the video id used in its media item. */
internal fun downloadedAudioFile(context:Context,videoId:String?):File? {
    if(videoId==null || !videoId.matches(REMOTE_TRACK_ID))return null
    return offlineFile(context,"yt-song-$videoId")
}

internal fun offlineFile(context:Context,sourceKey:String):File? {
    val prefs=context.getSharedPreferences("record_room",Context.MODE_PRIVATE)
    val id=runCatching{org.json.JSONObject(prefs.getString("downloaded_sources","{}")!!).optString(sourceKey)}.getOrNull()
    if(id !in prefs.getStringSet("downloaded_audio",emptySet()).orEmpty())return null
    return savedAudioFile(File(context.noBackupFilesDir,"downloads"),id)
}

internal fun lyricsDirectory(context:Context)=File(context.noBackupFilesDir,"offline_lyrics")

/**
 * Offline-first playback: returns a saved copy only when its size still matches the recorded
 * integrity metadata, so a truncated file falls back to streaming instead of failing.
 */
internal fun healthyOfflineFile(context:Context,sourceKey:String):File? {
    val file=offlineFile(context,sourceKey) ?: return null
    val id=file.name.removeSuffix(".audio")
    if(!validSavedAudioId(id))return null
    return file.takeIf{fileHealthy(DownloadLayout(file.parentFile),id)}
}
