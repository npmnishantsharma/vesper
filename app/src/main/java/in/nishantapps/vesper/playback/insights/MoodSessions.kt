package `in`.nishantapps.vesper.playback.insights

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.data.home.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.random.Random

internal enum class SessionMood(val label:String,val description:String,val aliases:Set<String>,val color:Long) {
    CHILL("Chill","Slow down",setOf("chill","relax","relaxing","chill out"),0xff7899bd),
    FOCUS("Focus","Music for concentration",setOf("focus","study","concentration"),0xff849b91),
    ENERGY("Energy","Upbeat listening",setOf("energy","energize","workout","upbeat"),0xffc48c70),
    HAPPY("Happy","Feel-good music",setOf("happy","feel good","feel-good"),0xffbda66c),
    NIGHT("Night","Quiet evening listening",setOf("night","sleep","bedtime","late night"),0xff9290b8),
    REFLECTIVE("Reflective","Thoughtful listening",setOf("reflective","melancholy","sad","mellow"),0xffa58ba8);
    fun matchesLabel(value:String)=value.trim().lowercase(Locale.ROOT) in aliases
    val endpoint get()=YouTubeEndpoint("vesper-mood-"+name.lowercase(Locale.ROOT))
    companion object {
        fun fromEndpoint(id:String)=entries.firstOrNull{it.endpoint.browseId==id}
    }
}
internal data class MoodTag(val pin:SpeedDialPin,val moods:Set<SessionMood>)
internal object MoodTagsCodec {
    fun encode(tags:List<MoodTag>)=JSONArray().apply {
        tags.take(300).forEach{tag->put(JSONObject().put("pin",JSONArray(SpeedDialCodec.encode(listOf(tag.pin))).optJSONObject(0))
            .put("moods",JSONArray(tag.moods.map{it.name})))}
    }.toString()
    fun decode(raw:String?):List<MoodTag> = runCatching {
        if(raw!=null && raw.length>1024*1024)return emptyList()
        val a=JSONArray(raw ?: "[]")
        (0 until minOf(a.length(),300)).mapNotNull{i->
            val o=a.optJSONObject(i) ?: return@mapNotNull null
            val pin=SpeedDialCodec.decode(JSONArray().put(o.optJSONObject("pin")).toString()).singleOrNull() ?: return@mapNotNull null
            val values=o.optJSONArray("moods") ?: return@mapNotNull null
            val moods=(0 until minOf(values.length(),SessionMood.entries.size)).mapNotNull{j->
                SessionMood.entries.firstOrNull{it.name==values.optString(j)}
            }.toSet()
            if(moods.isEmpty())null else MoodTag(pin,moods)
        }.distinctBy{it.pin.id}
    }.getOrDefault(emptyList())
}

internal data class MoodSession(val record:Record,val estimatedSeconds:Int,val hasUnknownDuration:Boolean,val providerTracks:Int)
private fun Track.sessionSeconds()=seconds.takeIf{it in 1..3600} ?: 180
private fun Track.validSessionTrack()=if(isRemoteTrack)id.removePrefix("yt-track-").matches(Regex("[A-Za-z0-9_-]{11}"))
    else id.startsWith("local-") && (uri.startsWith("content://") || uri.startsWith("file://"))

/** Use explicit user tags and genuine provider mood categories only; no inference from lyrics/title.
 * A user-selected tag is evidence for a song even when the provider gives no mood metadata. */
internal fun buildMoodSession(mood:SessionMood,minutes:Int,catalog:List<Record>,tags:List<MoodTag>,
    providerRecords:List<Record>,localIds:Set<String>,liked:Set<String>,recentIds:Set<String>,
    random:Random=Random.Default):MoodSession {
    val candidates=linkedMapOf<String,Track>()
    val providerIds=mutableSetOf<String>()
    fun add(record:Record,provider:Boolean=false) {
        if(record.isDemo || record.isGeneratedMix)return
        record.tracks.forEach { raw ->
            if(!raw.validSessionTrack() || (!raw.isRemoteTrack && raw.id !in localIds))return@forEach
            val track=raw.withQueueOrigin(record).copy(artist=raw.artist ?: record.artist,artUri=raw.artUri ?: record.artUri)
            candidates.putIfAbsent(track.id,track)
            if(provider)providerIds+=track.id
        }
    }
    val available=catalog.associateBy{it.id}
    tags.filter{mood in it.moods}.forEach{tag->tag.pin.resolve(available)?.let{add(it)}}
    catalog.filter{mood.matchesLabel(it.genre)}.forEach{add(it)}
    providerRecords.forEach{add(it,true)}
    val remaining=candidates.values.shuffled(random).toMutableList()
    val selected=mutableListOf<Track>()
    val budget=minutes.coerceIn(15,60)*60
    var total=0
    while(remaining.isNotEmpty() && selected.size<40 && total<budget) {
        val last=selected.lastOrNull()?.artist?.trim()?.lowercase(Locale.ROOT)
        val within=remaining.filter{total+it.sessionSeconds()<=budget+60}
        if(within.isEmpty())break
        val fits=within
        val different=fits.filter{last.isNullOrBlank() || it.artist?.trim()?.lowercase(Locale.ROOT)!=last}.ifEmpty{fits}
        val next=different.maxByOrNull{t->
            val saved=t.id in liked || "yt-song-"+t.id.removePrefix("yt-track-") in liked
            random.nextDouble()+(if(saved).18 else 0.0)-(if(t.id in recentIds).45 else 0.0)
        } ?: break
        selected+=next;remaining.remove(next);total+=next.sessionSeconds()
    }
    return MoodSession(Record("vesper-mix-mood-"+mood.name.lowercase(Locale.ROOT)+"-"+minutes,mood.label+" session",
        "Made for you",Source.LOCAL,"Mood session",artUri=selected.firstNotNullOfOrNull{it.artUri},tracks=selected),
        total,selected.any{it.seconds !in 1..3600},selected.count{it.id in providerIds})
}
