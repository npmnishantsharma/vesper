package `in`.nishantapps.vesper.data.downloads

import java.io.File
import java.io.RandomAccessFile
import java.net.URI
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Saving audio that the provider does not serve as one plain file.
 *
 * Two transports reach the player without a downloadable URL:
 *
 *  - HLS serves an `.m3u8` playlist of short segments, optionally AES-128 encrypted and
 *    addressed by byte range. Concatenating the (decrypted) segments in order, with the
 *    `EXT-X-MAP` init segment in front, reproduces a single playable audio file.
 *  - SABR delivers contiguous byte ranges of one logical audio file through a request
 *    session instead of a URL. Writing those ranges at their absolute offsets reproduces
 *    the same file the player spools for playback.
 *
 * Neither is resumable at an arbitrary byte boundary: HLS restarts at a segment boundary and
 * SABR replays the session and skips the prefix it already has. Everything below the
 * network is pure so it can be unit tested.
 */

internal const val HLS_MAX_PLAYLIST_BYTES = 4L * 1024 * 1024
internal const val HLS_MAX_SEGMENTS = 20_000
internal const val SABR_MAX_CHUNK_BYTES = 32L * 1024 * 1024

internal data class HlsByteRange(val length:Long, val offset:Long?) {
    /** Parsed segments always carry an absolute start; this keeps the request total. */
    val effectiveStart:Long get()=offset ?: 0L
}

internal data class HlsSegment(val uri:String, val seconds:Double, val range:HlsByteRange?) {
    /** Absolute byte range, resolved against the running offset when HLS omits the start. */
    fun rangeAt(previousEnd:Long):Pair<Long,Long>? {
        val r=range ?: return null
        val start=r.offset ?: previousEnd
        return start to start+r.length
    }
}

internal data class HlsKey(val method:String, val uri:String?, val ivHex:String?) {
    val encrypted get()=!method.equals("NONE",true)
    val supported get()=!encrypted || method.equals("AES-128",true)
}

internal data class HlsPlaylist(
    val segments:List<HlsSegment>,
    val initSegment:HlsSegment?=null,
    val key:HlsKey?=null,
    val totalBytes:Long?=null,
    val seconds:Double=0.0,
    val ended:Boolean=false
) {
    val encrypted get()=key?.encrypted==true
}

/** True when the text is a master playlist that points at variant or rendition playlists. */
internal fun isHlsMaster(text:String):Boolean=
    text.contains("#EXT-X-STREAM-INF") || text.contains("#EXT-X-MEDIA:")

internal fun resolveHlsUri(baseUrl:String, reference:String):String {
    val reference_=reference.trim()
    if(reference_.isBlank())return baseUrl
    return runCatching { URI(baseUrl).resolve(reference_).toString() }.getOrDefault(reference_)
}

private fun hlsAttributes(line:String):Map<String,String> {
    val attributes=linkedMapOf<String,String>()
    var index=line.indexOf(':')+1
    if(index<=0)return attributes
    while(index<line.length) {
        val equals=line.indexOf('=',index)
        if(equals<0)break
        val name=line.substring(index,equals).trim().trimStart(',').uppercase()
        var valueStart=equals+1
        val value=if(valueStart<line.length && line[valueStart]=='"') {
            val end=line.indexOf('"',valueStart+1).takeIf{it>0} ?: line.length
            valueStart+=1
            line.substring(valueStart,end).also { index=end+2 }
        } else {
            val end=line.indexOf(',',valueStart).takeIf{it>0} ?: line.length
            line.substring(valueStart,end).also { index=end+1 }
        }
        if(name.isNotBlank())attributes[name]=value.trim()
        if(index<=equals)break
    }
    return attributes
}

private fun hlsByteRange(raw:String?):HlsByteRange? {
    val value=raw?.trim()?.takeIf{it.isNotEmpty()} ?: return null
    val length=value.substringBefore('@').trim().toLongOrNull()?.takeIf{it>0} ?: return null
    val offset=value.substringAfter('@',"").trim().toLongOrNull()?.takeIf{it>=0}
    return HlsByteRange(length,offset)
}

/**
 * Picks the audio-only playlist from a master playlist: an `EXT-X-MEDIA` audio rendition when
 * the provider exposes one, otherwise the highest-bandwidth variant.
 */
internal fun hlsVariantUri(text:String, baseUrl:String):String? {
    var bestRendition:String?=null
    var bestVariant:String?=null
    var bestBandwidth=-1.0
    var pendingBandwidth=-1.0
    text.lineSequence().forEach { raw ->
        val line=raw.trim()
        when {
            line.startsWith("#EXT-X-MEDIA:") -> {
                val a=hlsAttributes(line)
                val type=a["TYPE"]?.uppercase()
                val uri=a["URI"]
                if(type=="AUDIO" && !uri.isNullOrBlank() && bestRendition==null)bestRendition=uri
            }
            line.startsWith("#EXT-X-STREAM-INF:") -> {
                pendingBandwidth=hlsAttributes(line)["BANDWIDTH"]?.toDoubleOrNull() ?: -1.0
            }
            line.isNotEmpty() && !line.startsWith("#") && pendingBandwidth>=0.0 -> {
                if(pendingBandwidth>bestBandwidth) {
                    bestBandwidth=pendingBandwidth
                    bestVariant=line
                }
                pendingBandwidth=-1.0
            }
        }
    }
    val chosen=bestRendition ?: bestVariant ?: return null
    return resolveHlsUri(baseUrl,chosen)
}

internal fun parseHlsMedia(text:String, baseUrl:String, declaredBitrateKbps:Int=0):HlsPlaylist? {
    val segments=mutableListOf<HlsSegment>()
    var initSegment:HlsSegment?=null
    var key:HlsKey?=null
    var pendingRange:HlsByteRange?=null
    var pendingSeconds=0.0
    var mediaSequence=0L
    var ended=false
    var seconds=0.0
    var previousEnd=0L
    text.lineSequence().forEach { raw ->
        val line=raw.trim()
        when {
            line.isEmpty() -> Unit
            line.startsWith("#EXT-X-MEDIA-SEQUENCE:") ->
                mediaSequence=line.substringAfter(':').trim().toLongOrNull() ?: 0L
            line.startsWith("#EXT-X-KEY:") -> {
                val a=hlsAttributes(line)
                val method=a["METHOD"]?.uppercase() ?: "NONE"
                key=if(method=="NONE")null else HlsKey(method,
                    a["URI"]?.takeIf{it.isNotBlank()}?.let{resolveHlsUri(baseUrl,it)},a["IV"])
            }
            line.startsWith("#EXT-X-MAP:") -> {
                val a=hlsAttributes(line)
                val uri=a["URI"]?.takeIf{it.isNotBlank()} ?: return@forEach
                initSegment=HlsSegment(resolveHlsUri(baseUrl,uri),0.0,hlsByteRange(a["BYTERANGE"]))
            }
            line.startsWith("#EXT-X-BYTERANGE:") -> pendingRange=hlsByteRange(line.substringAfter(':'))
            line.startsWith("#EXTINF:") -> pendingSeconds=line.substringAfter(':').substringBefore(',').toDoubleOrNull() ?: 0.0
            line.startsWith("#EXT-X-ENDLIST") -> ended=true
            line.startsWith("#") -> Unit
            else -> {
                if(segments.size>=HLS_MAX_SEGMENTS)return@forEach
                val range=pendingRange
                val resolved=range?.let { HlsByteRange(it.length,it.offset ?: previousEnd) }
                if(resolved!=null)previousEnd=resolved.effectiveStart+resolved.length
                seconds+=pendingSeconds
                segments+=HlsSegment(resolveHlsUri(baseUrl,line),pendingSeconds,resolved)
                pendingRange=null
                pendingSeconds=0.0
            }
        }
    }
    if(segments.isEmpty())return null
    val bytes=declaredBitrateKbps.takeIf{it>0}?.let{(it*125L*(seconds.takeIf{s->s>0} ?: 0.0)).toLong()}
        ?.takeIf{it>0}
    return HlsPlaylist(segments,initSegment,key,bytes,seconds,ended)
}

/** The AES-128 IV is explicit when the playlist provides one, else the media sequence number. */
internal fun hlsIv(key:HlsKey?, mediaSequence:Long):ByteArray {
    val explicit=key?.ivHex?.trim()?.removePrefix("0x")?.removePrefix("0X")
    if(!explicit.isNullOrBlank()) {
        val padded=explicit.padStart(32,'0').takeLast(32)
        val bytes=ByteArray(16)
        for(index in 0 until 16) {
            bytes[index]=((hlsHex(padded[index*2]) shl 4) or hlsHex(padded[index*2+1])).toByte()
        }
        return bytes
    }
    val iv=ByteArray(16)
    var value=mediaSequence
    for(index in 15 downTo 0) {
        iv[index]=(value and 0xff).toByte()
        value=value shr 8
    }
    return iv
}

private fun hlsHex(character:Char):Int=when(character) {
    in '0'..'9' -> character-'0'
    in 'a'..'f' -> character-'a'+10
    in 'A'..'F' -> character-'A'+10
    else -> 0
}

/** AES-128-CBC with PKCS#7 padding, which is what `EXT-X-KEY:METHOD=AES-128` specifies. */
internal fun decryptHlsSegment(data:ByteArray,key:ByteArray,iv:ByteArray):ByteArray {
    require(key.size==16){"Invalid HLS key."}
    require(iv.size==16){"Invalid HLS IV."}
    if(data.isEmpty())return data
    val cipher=Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.DECRYPT_MODE,SecretKeySpec(key,"AES"),IvParameterSpec(iv))
    return cipher.doFinal(data)
}

/**
 * Segment-boundary resume state, kept beside the partial file. [marker] is the path of the last
 * written segment without its query, so an expired signature still resumes the same download.
 */
internal data class HlsResumeState(val marker:String, val segmentCount:Int, val totalSegments:Int, val bytes:Long)

internal object HlsResumeCodec {
    fun encode(state:HlsResumeState):String=org.json.JSONObject()
        .put("v",1).put("m",state.marker.take(300)).put("n",state.segmentCount)
        .put("t",state.totalSegments).put("b",state.bytes).toString()

    fun decode(raw:String?):HlsResumeState?=runCatching {
        val json=org.json.JSONObject(raw ?: return null)
        if(json.optInt("v")!=1)return null
        val count=json.optInt("n")
        val total=json.optInt("t")
        if(count<0 || count>HLS_MAX_SEGMENTS || total<0 || total>HLS_MAX_SEGMENTS)return null
        HlsResumeState(json.optString("m"),count,total,json.optLong("b").coerceAtLeast(0L))
    }.getOrNull()
}

/** Stable identity of a segment: its path without the expiring query string. */
internal fun hlsSegmentMarker(segment:HlsSegment):String=
    runCatching { URI(segment.uri).path.orEmpty() }.getOrDefault(segment.uri.substringBefore('?'))
        .take(300)

/**
 * HLS URLs must be https with no embedded credentials. Catalog streams additionally have to stay
 * on the provider's media hosts; a link the user pasted themselves may live anywhere.
 */
internal fun hlsUrlAllowed(url:String,anyHost:Boolean=false):Boolean {
    val uri=runCatching { URI(url.trim()) }.getOrNull() ?: return false
    if(!uri.scheme.equals("https",true))return false
    if(!uri.userInfo.isNullOrBlank())return false
    if(anyHost)return true
    val host=uri.host?.lowercase() ?: return false
    return host=="googlevideo.com" || host.endsWith(".googlevideo.com") || host=="youtube.com" ||
        host.endsWith(".youtube.com")
}

/** A manifest the user pasted, or one the provider rewrites without a `.m3u8` suffix. */
internal fun isHlsManifestUrl(url:String):Boolean {
    val uri=runCatching { URI(url.trim()) }.getOrNull() ?: return false
    if(!uri.scheme.equals("https",true))return false
    val path=uri.path.orEmpty().lowercase()
    val host=uri.host?.lowercase().orEmpty()
    return path.endsWith(".m3u8") || path.contains("/manifest/hls/") || host.startsWith("manifest.")
}

/** Response types that mean "this is a playlist, not a file". */
internal fun isHlsResponseType(mime:String?):Boolean {
    val type=mime?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    return type in setOf("audio/mpegurl","audio/x-mpegurl","application/vnd.apple.mpegurl",
        "application/x-mpegurl","application/mpegurl")
}

/** Raised when a plain link turns out to serve an HLS playlist. */
internal class HlsManifestDetected(val url:String):Exception("This link is an HLS playlist.")

/** Any transport that needs its own fetch path failed; the caller may try another one. */
internal class StreamAttemptFailed(message:String,cause:Throwable?=null):Exception(message,cause)

/** A contiguous byte range of the audio file produced by a streaming session (SABR). */
internal data class StreamChunk(val start:Long, val endExclusive:Long, val data:ByteArray)

private val MP4_BOXES=setOf("ftyp","styp","moov","moof","mdat","sidx","emsg","free","skip","wide")

/**
 * A segment assembly has no platform metadata to trust, so after a failed
 * MediaMetadataRetriever probe the first bytes are checked against the audio containers the
 * player can parse: fragmented MP4, MPEG-TS, WebM/Matroska, Ogg, ADTS and MPEG audio.
 */
internal fun looksLikeAudioContainer(head:ByteArray):Boolean {
    if(head.size<4)return false
    if(head[0]==0x47.toByte())return true
    if(head[0]==0x1A.toByte() && head[1]==0x45.toByte() && head[2]==0xDF.toByte() && head[3]==0xA3.toByte())return true
    if(head[0]=='O'.code.toByte() && head[1]=='g'.code.toByte() && head[2]=='g'.code.toByte() && head[3]=='S'.code.toByte())return true
    if(head[0]=='I'.code.toByte() && head[1]=='D'.code.toByte() && head[2]=='3'.code.toByte())return true
    if(head.size>=4) {
        val magic=String(head,0,4,Charsets.US_ASCII)
        if(magic=="fLaC" || magic=="RIFF" || magic=="FORM" || magic=="#!AM" || magic=="caff")return true
        if(head[0]==0x0B.toByte() && head[1]==0x77.toByte())return true   // AC-3 sync word
    }
    // ADTS AAC frame sync: 12 set bits.
    if(head[0]==0xFF.toByte() && (head[1].toInt() and 0xF0)==0xF0)return true
    if(head.size>=8) {
        val box=String(head,4,4,Charsets.US_ASCII)
        if(box in MP4_BOXES)return true
    }
    return false
}

/**
 * Writes contiguous SABR byte ranges into one file. A range that starts past the bytes already
 * present would leave a hole, so it is rejected instead of producing an unplayable file.
 */
internal class SabrAssembler(private val file:File) {
    private val output=RandomAccessFile(file,"rw")

    /** Highest contiguous byte count. */
    var available:Long=output.length()
        private set

    fun append(start:Long,endExclusive:Long,data:ByteArray,limit:Long=MAX_AUDIO_BYTES):Long {
        require(start>=0 && endExclusive>=start){"Invalid SABR byte range."}
        require(endExclusive-start<=data.size){"Truncated SABR chunk."}
        require(endExclusive<=limit){"Audio exceeds the 250 MB limit."}
        if(endExclusive<=available)return available
        require(start<=available){"SABR stream is missing bytes."}
        val usable=(endExclusive-start).toInt().coerceAtMost(data.size)
        val skip=(available-start).toInt().coerceAtLeast(0)
        output.seek(available)
        output.write(data,skip,usable-skip)
        available=endExclusive
        return available
    }

    /** Truncates the file so a replayed session continues from [bytes]. */
    fun resumeFrom(bytes:Long):Long {
        val target=bytes.coerceIn(0L,output.length())
        if(output.length()!=target)output.setLength(target)
        available=target
        output.seek(target)
        return target
    }

    fun close()=output.close()
}
