package `in`.nishantapps.vesper.data.downloads

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import `in`.nishantapps.vesper.data.artwork.openCoverStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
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
        val temporary=layout.part(audioId)
        val plan=resumePlan(resumeFrom,null,validator)
        if(!plan.resuming)temporary.delete()
        try {
            repeat(5) {
                currentCoroutineContext().ensureActive()
                val connection=uri.toURL().openConnection() as HttpURLConnection
                try {
                    connection.instanceFollowRedirects=false
                    connection.connectTimeout=15000;connection.readTimeout=20000
                    connection.setRequestProperty("Accept","audio/*, application/octet-stream")
                    source.headers.forEach { (name,value)->if(name.isNotBlank() && value.isNotBlank())connection.setRequestProperty(name,value) }
                    plan.range?.let{connection.setRequestProperty("Range",it)}
                    plan.ifRange?.let{connection.setRequestProperty("If-Range",it)}
                    val code=connection.responseCode
                    if(code in 300..399) {
                        val location=connection.getHeaderField("Location") ?: error("Invalid download redirect.")
                        uri=directAudioUri(uri.resolve(location).toString()) ?: error("Invalid download redirect.")
                        return@repeat
                    }
                    val contentLength=connection.contentLengthLong.takeIf{it>0}
                    val contentRange=connection.getHeaderField("Content-Range")
                    val decision=resumeDecision(plan.offset,code,parseContentRangeStart(contentRange),contentLength)
                    if(decision==ResumeDecision.FAIL)error("Download failed (HTTP $code).")
                    if(!isAudioResponse(connection.contentType) && source.mimeType.isNullOrBlank())
                        error("This link does not return an audio file.")
                    val total=when {
                        decision==ResumeDecision.APPEND && plan.resuming && contentRange!=null ->
                            contentRange.substringAfterLast('/',"").trim().toLongOrNull()?.takeIf{it>0}
                        else -> contentLength
                    }
                    if(total!=null && total>MAX_AUDIO_BYTES)error("Audio exceeds the 250 MB limit.")
                    val append=decision==ResumeDecision.APPEND && plan.resuming && plan.offset>0
                    val validatorValue=connection.getHeaderField("ETag").takeIf{it.isNotBlank()}
                        ?: connection.getHeaderField("Last-Modified").takeIf{it.isNotBlank()}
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
        return runCatching {
            val retriever=MediaMetadataRetriever()
            try {
                retriever.setDataSource(audio.absolutePath)
                val hasAudio=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)=="yes"
                val duration=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                if(hasAudio && duration>0)IntegrityVerdict.VERIFIED else IntegrityVerdict.UNREADABLE
            } finally { retriever.release() }
        }.getOrDefault(IntegrityVerdict.UNREADABLE)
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
        layout.meta(id).delete()
        return audio || partial
    }

    fun partialBytes(id:String)=layout.partialBytes(id)

    private suspend fun save(input:InputStream,id:String,total:Long?,startingAt:Long,
        fallbackTitle:String,source:DownloadSource,progress:(Long,Long?)->Unit):SavedTransfer {
        layout.ensureDirectory()
        if(total!=null && total>MAX_AUDIO_BYTES)error("Audio exceeds the 250 MB limit.")
        val temporary=layout.part(id)
        val audio=layout.audio(id)
        val cover=layout.cover(id)
        var completed=false
        var keepPartial=false
        try {
            var count=startingAt
            var lastUpdate=0L
            progress(count,total)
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
            val written=temporary.length()
            if(written==0L || total!=null && written!=total)error("Incomplete audio file.")
            currentCoroutineContext().ensureActive()
            // Integrity is computed over the finished file, so it also covers a resumed transfer.
            val digest=sha256(temporary)
            if(digest.isBlank() || (total!=null && written!=total))error("Couldn't verify the audio file.")
            val retriever=MediaMetadataRetriever()
            val result=try {
                retriever.setDataSource(temporary.absolutePath)
                if(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)!="yes" ||
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)=="yes")
                    error("The file is not supported standalone audio.")
                val duration=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                if(duration<=0)error("Couldn't read audio duration.")
                val title=source.title?.takeIf{it.isNotBlank()}
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf{it.isNotBlank()}
                    ?: fallbackTitle
                val artist=source.artist?.takeIf{it.isNotBlank()}
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf{it.isNotBlank()}
                    ?: "Offline audio"
                val bitrate=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
                    ?.div(1000L)?.toInt()?.takeIf{it>0} ?: source.bitrateKbps
                val mime=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)?.takeIf{it.isNotBlank()}
                    ?: source.mimeType
                val picture=retriever.embeddedPicture?.takeIf{it.size<=MAX_COVER_BYTES}
                if(picture!=null)cover.writeBytes(picture)
                SavedAudio(id,audio,title.take(160),artist.take(160),
                    (duration/1000L).coerceIn(1,Int.MAX_VALUE.toLong()).toInt(),cover.takeIf{it.exists()},
                    written,digest,bitrate,mime)
            } finally { retriever.release() }
            currentCoroutineContext().ensureActive()
            if(!temporary.renameTo(audio)) {
                // A finished transfer is worth keeping: the next attempt can still rename it.
                keepPartial=true
                error("Couldn't save audio.")
            }
            val integrity=DownloadIntegrity(id,digest,written,result.seconds,result.bitrateKbps,
                result.mimeType,DownloadQuality.nearest(result.bitrateKbps),System.currentTimeMillis())
            writeIntegrity(layout.meta(id),integrity)
            progress(count,total ?: count)
            completed=true
            return SavedTransfer(result,integrity,startingAt)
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
