package `in`.nishantapps.vesper.data.downloads

import org.json.JSONObject
import `in`.nishantapps.vesper.playback.playbackAccessFailure

/** Metadata only, from a response that confirms playback access. No media request or URL extraction. */
internal fun reportedAudioMetadata(response:JSONObject):List<AudioFormatInfo> {
    if(playbackAccessFailure(response)!=null)return emptyList()
    val formats=response.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats") ?: return emptyList()
    return (0 until minOf(formats.length(),64)).mapNotNull{i->
        val f=formats.optJSONObject(i) ?: return@mapNotNull null
        val mime=f.optString("mimeType").take(160)
        val type=mime.substringBefore(';').trim().lowercase()
        if(!type.startsWith("audio/") || type.contains("mpegurl") || f.has("drmFamilies") || f.has("drmTrackType"))return@mapNotNull null
        val kbps=(f.optLong("averageBitrate").takeIf{it>0} ?: f.optLong("bitrate"))/1000
        if(kbps !in 1L..MAX_QUALITY_KBPS.toLong())return@mapNotNull null
        AudioFormatInfo(itag=f.optInt("itag"),bitrateKbps=kbps.toInt(),mimeType=mime,
            contentLength=f.optLong("contentLength").takeIf{it>0},isDrc=f.optBoolean("isDrc"),
            sampleRateHz=f.optInt("audioSampleRate").takeIf{it in 8000..768000},
            channelCount=f.optInt("audioChannels").takeIf{it in 1..32})
    }
}


/** Remote observations are refreshed after a day; a single observed stream is not
 * a complete format listing. Local files do not need repeated network requests. */
internal const val QUALITY_CACHE_TTL_MS=24L*60*60*1000
internal const val QUALITY_RETRY_COOLDOWN_MS=5L*60*1000
internal fun qualityCacheFresh(profile:TrackQualityProfile?,remote:Boolean,now:Long):Boolean {
    if(profile==null || !profile.verified || profile.tiers.isEmpty())return false
    if(!remote)return true
    return profile.tiers.size==DownloadQuality.ladder.size &&
        profile.updatedAt>0 && now-profile.updatedAt in 0 until QUALITY_CACHE_TTL_MS
}
