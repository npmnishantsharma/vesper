package `in`.nishantapps.vesper.data.downloads

import java.io.File
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest

/** Only direct HTTPS audio files are accepted: no credentials, fragments or stream manifests. */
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

/**
 * The on-disk layout of the download folder. Every saved copy is a set of app-owned files
 * named after one stable id, so a partially written transfer can be resumed after a crash
 * or a reboot without touching a finished file.
 */
internal class DownloadLayout(val directory:File) {
    fun audio(id:String)=File(directory,"$id.audio")
    fun cover(id:String)=File(directory,"$id.jpg")
    fun part(id:String)=File(directory,"$id.part")
    fun meta(id:String)=File(directory,"$id.meta.json")
    fun coverPart(id:String)=File(directory,"$id.cover.part")
    fun hlsState(id:String)=File(directory,"$id.hlsstate")
    fun partialBytes(id:String)=part(id).lengthOrNull()?.coerceAtLeast(0L) ?: 0L
    fun ensureDirectory():Boolean=directory.isDirectory || directory.mkdirs()

    /** Remove abandoned partial transfers. Finished files are never touched here. */
    fun cleanupStale(now:Long=System.currentTimeMillis()) {
        val cutoff=now-48L*60*60*1000
        runCatching {
            directory.listFiles()?.forEach { file ->
                val stale=file.lastModified()<cutoff
                val releasable=file.name.endsWith(".part") || file.name.endsWith(".cover.part") ||
                    file.name.endsWith(".hlsstate") || file.name.endsWith(".meta.json.tmp")
                if(stale && releasable)file.delete()
            }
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

/** Every audio id with a finished file, used to find downloads whose index row was lost. */
internal fun savedAudioIds(directory:File):Set<String> =
    runCatching {
        directory.listFiles().orEmpty().asSequence()
            .filter{it.isFile && it.name.endsWith(".audio")}
            .map{it.name.removeSuffix(".audio")}
            .filter{validSavedAudioId(it)}
            .toSet()
    }.getOrDefault(emptySet())

internal fun measureStorage(directory:File,lyricsDirectory:File?=null):DownloadStorage {
    var audio=0L;var covers=0L;var partials=0L
    runCatching {
        directory.listFiles()?.forEach { file ->
            if(!file.isFile)return@forEach
            val size=file.lengthOrNull() ?: return@forEach
            when {
                file.name.endsWith(".audio") -> audio+=size
                file.name.endsWith(".jpg") -> covers+=size
                file.name.endsWith(".part") || file.name.endsWith(".cover.part") -> partials+=size
            }
        }
    }
    val lyrics=runCatching {
        lyricsDirectory?.listFiles()?.filter{it.isFile && it.name.endsWith(".json")}?.sumOf{it.lengthOrNull() ?: 0L} ?: 0L
    }.getOrDefault(0L)
    return DownloadStorage(audio,covers,lyrics,partials)
}

internal fun sha256(input:InputStream,buffer:ByteArray=ByteArray(64*1024)):String {
    val digest=MessageDigest.getInstance("SHA-256")
    while(true) {
        val count=input.read(buffer)
        if(count<0)break
        if(count==0)continue
        digest.update(buffer,0,count)
    }
    return digest.digest().joinToString(""){"%02x".format(it)}
}

internal fun sha256(file:File):String=runCatching {
    file.inputStream().buffered().use{sha256(it)}
}.getOrDefault("")

internal fun readIntegrity(file:File):DownloadIntegrity?=
    runCatching{DownloadIntegrityCodec.decode(file.takeIf{it.isFile && it.length()<=4096}?.readText())}.getOrNull()

/** True when a file exists and its size was not truncated: the cheap startup audit. */
internal fun fileHealthy(layout:DownloadLayout,id:String):Boolean {
    val audio=savedAudioFile(layout.directory,id) ?: return false
    return integrityVerdict(readIntegrity(layout.meta(id)),audio.length()).healthy
}
