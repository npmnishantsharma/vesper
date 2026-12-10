package `in`.nishantapps.vesper.data.downloads

/**
 * User-facing audio quality for downloads. The provider exposes several audio-only formats
 * per track; Vesper maps them onto these three tiers and always records which exact
 * bitrates were really available for a track.
 */
internal enum class DownloadQuality(val label:String,val short:String,val targetKbps:Int,val detail:String) {
    LOW("Low","LQ",64,"Smallest files, about 64 kbps"),
    MEDIUM("Medium","MQ",160,"Balanced, about 160 kbps"),
    HIGH("High","HQ",256,"Best available, up to 256 kbps");

    companion object {
        fun of(raw:String?):DownloadQuality=entries.firstOrNull{it.name.equals(raw?.trim(),true)} ?: HIGH
        /** Ascending ladder used by every quality row and badge. */
        val ladder get()=listOf(LOW,MEDIUM,HIGH)
        /** The closest tier a stored bitrate belongs to, used for imported local audio. */
        fun nearest(kbps:Int):DownloadQuality=when {
            kbps<=0 -> HIGH
            kbps<96 -> LOW
            kbps<200 -> MEDIUM
            else -> HIGH
        }
    }
}

/** One audio-only stream returned by the catalog. Bitrates are already converted to kbps. */
internal data class AudioFormatInfo(
    val itag:Int=0,
    val bitrateKbps:Int,
    val mimeType:String="",
    val url:String="",
    val contentLength:Long?=null,
    val isDrc:Boolean=false,
    val sampleRateHz:Int?=null,val channelCount:Int?=null
) {
    val codec:String get()=codecLabel(mimeType)
}

internal fun codecLabel(mimeType:String):String {
    val codecs=mimeType.substringAfter("codecs=","").trim().trim('"','\'').lowercase()
    if(codecs.isNotBlank()) {
        return when {
            codecs.startsWith("mp4a")->"AAC"
            codecs.startsWith("opus")->"Opus"
            codecs.startsWith("vorbis")->"Vorbis"
            codecs.startsWith("flac")->"FLAC"
            codecs.startsWith("alac")->"ALAC"
            else->""
        }
    }
    return when(mimeType.substringBefore(';').trim().lowercase()) {
    "audio/mp4","audio/aac","audio/m4a","audio/x-m4a" -> "AAC"
    "audio/webm","audio/opus" -> "Opus"
    "audio/mpeg","audio/mp3" -> "MP3"
    "audio/flac","audio/x-flac" -> "FLAC"
    "audio/alac","audio/x-alac" -> "ALAC"
    "audio/raw","audio/pcm","audio/l16","audio/l24" -> "PCM"
    "audio/vorbis","audio/ogg" -> "Vorbis"
    "" -> ""
    else -> mimeType.substringAfter('/',"").uppercase()
    }
}
internal fun encodingLabel(codec:String):String=when(codec.uppercase()) {
    "FLAC","ALAC","PCM"->"Lossless encoding"
    "AAC","OPUS","MP3","VORBIS"->"Lossy"
    else->"Unknown"
}
internal const val MAX_QUALITY_KBPS=20000

internal data class QualityTier(val quality:DownloadQuality,val kbps:Int,val codec:String="",
    val sampleRateHz:Int?=null,val channelCount:Int?=null,val contentBytes:Long?=null,val mimeType:String="")

/**
 * The qualities a track really offers. [bitrates] lists every distinct audio-only bitrate,
 * [tiers] maps the three selectable tiers onto the stream each one would save.
 * [verified] is false only for the provider ladder estimate shown before a track has ever
 * been resolved, so the UI never pretends to know bitrates it has not seen.
 */
internal data class TrackQualityProfile(
    val tiers:List<QualityTier> = emptyList(),
    val bitrates:List<Int> = emptyList(),
    val verified:Boolean=false,
    val updatedAt:Long=0L
) {
    fun tier(quality:DownloadQuality)=tiers.firstOrNull{it.quality==quality}
    fun kbps(quality:DownloadQuality)=tier(quality)?.kbps
    val highest get()=tiers.maxByOrNull{it.kbps}
    val codecs get()=tiers.mapNotNull{it.codec.ifBlank{null}}.distinct()
    /** "64 / 160 / 256 kbps" for verified profiles, empty when nothing is known. */
    fun bitrateLabel():String=bitrates.take(4).joinToString(" / "){ "$it" }+
        if(bitrates.isNotEmpty()) " kbps" else ""
    /** Compact material used inside list rows and menus. */
    fun badge():String = when {
        bitrates.isNotEmpty() -> bitrates.take(3).joinToString("·"){ "${it}k" }
        verified && highest!=null -> "${highest!!.kbps}k"
        else -> "Quality unknown"
    }
    fun contentDescription():String = when {
        verified && bitrates.isNotEmpty() -> "Available qualities: "+bitrateLabel()
        else -> "Audio quality unknown"
    }
}

/** Provider ladder shown before a track has been resolved. Never claims real bitrates. */
internal fun estimatedQualityProfile():TrackQualityProfile=TrackQualityProfile(
    tiers=DownloadQuality.ladder.map{QualityTier(it,it.targetKbps)},
    bitrates=emptyList(),verified=false
)

private fun isAudioMime(mime:String):Boolean {
    val type=mime.substringBefore(';').trim().lowercase()
    return type.startsWith("audio/") && type !in setOf("audio/mpegurl","audio/x-mpegurl") ||
        type in setOf("application/octet-stream","binary/octet-stream")
}

/**
 * Build the quality profile from the audio-only formats the provider actually returned.
 * Tiers follow the same index rule used when a download picks a stream, so the kbps shown
 * in a list is exactly the kbps that "Download · High" will save.
 */
internal fun qualityProfile(formats:List<AudioFormatInfo>,now:Long=0L):TrackQualityProfile? {
    val audio=formats.filter{it.bitrateKbps in 1..MAX_QUALITY_KBPS && isAudioMime(it.mimeType)}.sortedBy{it.bitrateKbps}
    if(audio.isEmpty())return null
    val distinct=audio.distinctBy{it.bitrateKbps}
    val tiers=DownloadQuality.ladder.mapNotNull { quality ->
        selectFormatForQuality(distinct,quality)?.let{QualityTier(quality,it.bitrateKbps,it.codec,it.sampleRateHz,it.channelCount,it.contentLength,it.mimeType.substringBefore(';').trim())}
    }.distinctBy{it.kbps to it.quality}
    if(tiers.isEmpty())return null
    return TrackQualityProfile(tiers,distinct.map{it.bitrateKbps}.take(4),true,now)
}

/**
 * Index-based selection: LOW saves the smallest usable stream, MEDIUM the middle one and HIGH
 * the largest. Keeping this deterministic means the badge and the saved file can never drift.
 */
internal fun selectFormatForQuality(formats:List<AudioFormatInfo>,quality:DownloadQuality):AudioFormatInfo? {
    if(formats.isEmpty())return null
    val ordered=formats.filter{!it.isDrc}.ifEmpty{formats}.sortedBy{it.bitrateKbps}
    val index=when(quality) {
        DownloadQuality.LOW -> 0
        DownloadQuality.MEDIUM -> (ordered.size-1).coerceAtLeast(0)/2
        DownloadQuality.HIGH -> ordered.lastIndex
    }
    return ordered.getOrNull(index)
}

/** True when the highest tier of a profile is only a low-bitrate stream, used to warn the UI. */
internal fun TrackQualityProfile.isLowQualityOnly():Boolean {
    val top=highest ?: return false
    return top.kbps<=96
}

internal fun TrackQualityProfile.matches(other:TrackQualityProfile?):Boolean =
    other!=null && bitrates==other.bitrates && verified==other.verified && tiers==other.tiers


/** Compact labels preserve the distinction between observed streams and estimates.
 * A single observed bitrate is not evidence that all three quality tiers exist. */
internal fun TrackQualityProfile.detailBadgeLabels():List<String> {
    if(!verified)return listOf("Quality unknown")
    val observed=bitrates.filter{it>0}.distinct()
    if(observed.size<=1)return (observed.ifEmpty{listOfNotNull(highest?.kbps)}).map{"${it}k"}
    return DownloadQuality.ladder.mapNotNull{q->tier(q)?.let{q.short+" "+it.kbps+"k"}}
        .ifEmpty{observed.take(3).map{"${it}k"}}
}
internal fun estimatedAudioBytes(kbps:Int,seconds:Int):Long? =
    if(kbps>0 && seconds>0)kbps.toLong()*1000L*seconds/8L else null
