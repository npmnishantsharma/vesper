package `in`.nishantapps.vesper.data.downloads

import android.content.Context
import android.net.Uri
import android.media.MediaMetadataRetriever
import android.graphics.BitmapFactory
import `in`.nishantapps.vesper.data.artwork.openCoverStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID

internal const val MAX_AUDIO_BYTES=250L*1024*1024

internal data class DownloadProgress(val title:String,val bytes:Long=0,val total:Long?=null,val sourceKey:String?=null) {
    val fraction:Float? get()=total?.takeIf{it>0}?.let{(bytes.toDouble()/it).coerceIn(0.0,1.0).toFloat()}
}

internal fun directAudioUri(raw:String):URI?=runCatching {
    val uri=URI(raw.trim())
    uri.takeIf{it.scheme.equals("https",true) && !it.host.isNullOrBlank() &&
        it.userInfo==null && it.fragment==null && it.port in listOf(-1,443) &&
        !it.path.orEmpty().endsWith(".m3u8",true) && !it.path.orEmpty().endsWith(".mpd",true)}
}.getOrNull()

internal fun isAudioResponse(mime:String?):Boolean {
    val type=mime?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    return type.startsWith("audio/") && type !in setOf("audio/mpegurl","audio/x-mpegurl") ||
        type in setOf("application/octet-stream","binary/octet-stream")
}

internal data class SavedAudio(val id:String,val file:File,val title:String,val artist:String,val seconds:Int,val cover:File?)

internal class AudioDownloads(private val context:Context) {
    private val directory=File(context.noBackupFilesDir,"downloads")

    /**
     * Saves a direct HTTPS audio file. [headers] carries stream authorization for catalog
     * downloads; [title] and [artist] override embedded tags when the stream carries none.
     */
    suspend fun download(raw:String,headers:Map<String,String> = emptyMap(),title:String?=null,artist:String?=null,
                         progress:(Long,Long?)->Unit):SavedAudio {
        var uri=directAudioUri(raw) ?: error("Enter a direct HTTPS audio-file URL.")
        repeat(5) {
            currentCoroutineContext().ensureActive()
            val connection=uri.toURL().openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects=false
                connection.connectTimeout=10000;connection.readTimeout=10000
                connection.setRequestProperty("Accept","audio/*, application/octet-stream")
                headers.forEach { (name,value)->if(name.isNotBlank() && value.isNotBlank())connection.setRequestProperty(name,value) }
                val code=connection.responseCode
                if(code in 300..399) {
                    val location=connection.getHeaderField("Location") ?: error("Invalid download redirect.")
                    uri=directAudioUri(uri.resolve(location).toString()) ?: error("Invalid download redirect.")
                } else {
                    if(code!=200)error("Download failed (HTTP $code).")
                    if(!isAudioResponse(connection.contentType))error("This link does not return an audio file.")
                    val total=connection.contentLengthLong.takeIf{it>=0}
                    return connection.inputStream.use { input ->
                        save(input,total,uri.path.substringAfterLast('/').substringBeforeLast('.').ifBlank{"Downloaded audio"},progress,title,artist)
                    }
                }
            } finally {connection.disconnect()}
        }
        error("Too many download redirects.")
    }

    suspend fun copy(uri:Uri,title:String,progress:(Long,Long?)->Unit):SavedAudio {
        require(uri.scheme=="content" || uri.scheme=="file")
        val total=runCatching{context.contentResolver.openAssetFileDescriptor(uri,"r")?.use{it.length.takeIf{n->n>=0}}}.getOrNull()
        return context.contentResolver.openInputStream(uri)?.use{save(it,total,title,progress)}
            ?: error("Could not open audio file.")
    }

    /**
     * Keep a permanent offline copy of the catalog/local artwork if the audio
     * does not contain its own cover. Reuse the existing validated image loader.
     * Artwork failures must not discard an otherwise successful audio download.
     */
    suspend fun withOfflineCover(saved:SavedAudio,artUri:String?):SavedAudio {
        if(saved.cover!=null || artUri.isNullOrBlank())return saved
        val uri=Uri.parse(artUri)
        if(uri.scheme !in setOf("https","file","content"))return saved
        val cover=File(directory,"${saved.id}.jpg")
        val temp=File(directory,"${saved.id}.cover.part")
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
                        if(size>8L*1024*1024)return saved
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

    /** Removes a saved copy and its extracted or downloaded cover. */
    fun delete(id:String):Boolean {
        if(!validSavedAudioId(id))return false
        val audio=File(directory,"$id.audio").delete()
        val partial=File(directory,"$id.part").delete()
        File(directory,"$id.jpg").delete()
        File(directory,"$id.cover.part").delete()
        return audio || partial
    }

    private suspend fun save(input:InputStream,total:Long?,fallbackTitle:String,progress:(Long,Long?)->Unit,
                             forcedTitle:String?=null,forcedArtist:String?=null):SavedAudio {
        if(total!=null && total>MAX_AUDIO_BYTES)error("Audio exceeds the 250 MB limit.")
        check(directory.exists() || directory.mkdirs()){"Couldn't create download folder."}
        // Remove abandoned partial transfers from a prior terminated process.
        directory.listFiles()?.filter { it.name.endsWith(".part") && it.lastModified()<System.currentTimeMillis()-24*60*60*1000L }
            ?.forEach { it.delete() }
        val id="local-"+UUID.randomUUID()
        val temporary=File(directory,"$id.part")
        val audio=File(directory,"$id.audio")
        val cover=File(directory,"$id.jpg")
        var completed=false
        try {
            var count=0L
            var lastUpdate=0L
            progress(0,total)
            temporary.outputStream().buffered().use { output ->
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
                    if(now-lastUpdate>=150){progress(count,total);lastUpdate=now}
                }
            }
            if(count==0L || total!=null && count!=total)error("Incomplete audio file.")
            currentCoroutineContext().ensureActive()
            val retriever=MediaMetadataRetriever()
            val result=try {
                retriever.setDataSource(temporary.absolutePath)
                if(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)!="yes" ||
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)=="yes")error("The file is not supported standalone audio.")
                val duration=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                if(duration<=0)error("Couldn't read audio duration.")
                val title=forcedTitle?.takeIf{it.isNotBlank()}
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf{it.isNotBlank()}
                    ?: fallbackTitle
                val artist=forcedArtist?.takeIf{it.isNotBlank()}
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf{it.isNotBlank()}
                    ?: "Offline audio"
                val picture=retriever.embeddedPicture?.takeIf{it.size<=4*1024*1024}
                if(picture!=null)cover.writeBytes(picture)
                SavedAudio(id,audio,title.take(160),artist.take(160),(duration/1000L).coerceIn(1,Int.MAX_VALUE.toLong()).toInt(),
                    cover.takeIf{it.exists()})
            } finally { retriever.release() }
            currentCoroutineContext().ensureActive()
            check(temporary.renameTo(audio)){"Couldn't save audio."}
            progress(count,total ?: count)
            completed=true
            return result
        } finally {
            temporary.delete()
            if(!completed){audio.delete();cover.delete()}
        }
    }
}

internal fun validSavedAudioId(id:String)=id.matches(Regex("local-[a-fA-F0-9-]{36}"))

/** Resolve only app-owned, registered copies, never arbitrary paths from catalog metadata. */
internal fun savedAudioFile(directory:File,id:String?):File? {
    if(id==null || !validSavedAudioId(id))return null
    val file=File(directory,"$id.audio")
    return runCatching{file.takeIf{it.isFile && it.length()>0 && it.canonicalFile.parentFile==directory.canonicalFile}}.getOrNull()
}

internal fun offlineFile(context:Context,sourceKey:String):File? {
    val prefs=context.getSharedPreferences("record_room",Context.MODE_PRIVATE)
    val id=runCatching{org.json.JSONObject(prefs.getString("downloaded_sources","{}")!!).optString(sourceKey)}.getOrNull()
    if(id !in prefs.getStringSet("downloaded_audio",emptySet()).orEmpty())return null
    return savedAudioFile(File(context.noBackupFilesDir,"downloads"),id)
}
