package `in`.nishantapps.vesper.data.home

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import org.json.JSONArray
import org.json.JSONObject

internal const val SPEED_DIAL_LIMIT=24
internal const val SPEED_DIAL_KEY="speed dial|vesper-speed-dial"
internal data class SpeedDialPin(val id:String,val remote:Record?=null)
internal fun SpeedDialPin.resolve(available:Map<String,Record>):Record? =
    available[id]?.takeIf{!it.isDemo && (remote==null || (it.remoteId==remote.remoteId && it.remoteKind==remote.remoteKind)) &&
        (it.remoteKind!=YouTubeKind.SONG || it.tracks.isNotEmpty())} ?: remote
internal fun List<SpeedDialPin>.movePin(id:String,to:String):List<SpeedDialPin> {
    val from=indexOfFirst{it.id==id};val target=indexOfFirst{it.id==to}
    if(from<0 || target<0 || from==target)return this
    return toMutableList().apply{add(target,removeAt(from))}
}
internal fun speedDialPin(record:Record):SpeedDialPin? {
    if(record.isDemo || record.isGeneratedMix)return null
    if(record.remoteKind!=null) {
        if(record.remoteKind !in setOf(YouTubeKind.SONG,YouTubeKind.ALBUM,YouTubeKind.PLAYLIST,YouTubeKind.ARTIST))return null
        val remoteId=record.remoteId ?: return null
        if(record.remoteKind==YouTubeKind.SONG && (!remoteId.matches(Regex("[A-Za-z0-9_-]{11}")) ||
            record.tracks.firstOrNull()?.id!="yt-track-$remoteId"))return null
        return SpeedDialPin(record.id,record.copy(tracks=if(record.remoteKind==YouTubeKind.SONG)record.tracks.take(1) else emptyList(),remoteSections=emptyList()))
    }
    return if(record.isNativePlaylist || record.id.startsWith("local-"))SpeedDialPin(record.id) else null
}
internal object SpeedDialCodec {
    fun encode(pins:List<SpeedDialPin>):String=JSONArray().apply{
        pins.take(SPEED_DIAL_LIMIT).forEach{p->
            put(JSONObject().put("id",p.id).put("remote",p.remote?.let{HomeSnapshotCodec.encodeRecords(listOf(it),1).optJSONObject(0)}))
        }
    }.toString()
    fun decode(raw:String?):List<SpeedDialPin> = runCatching {
        if(raw!=null && raw.length>256*1024)return emptyList()
        val a=JSONArray(raw ?: "[]")
        (0 until minOf(a.length(),SPEED_DIAL_LIMIT)).mapNotNull{i->
            val o=a.optJSONObject(i) ?: return@mapNotNull null
            val id=o.optString("id")
            val remote=o.optJSONObject("remote")?.let{HomeSnapshotCodec.decodeRecords(JSONArray().put(it),1).singleOrNull()}
            if(remote!=null && remote.id==id)speedDialPin(remote)
            else if(id.startsWith("local-") || id.startsWith("vesper-playlist-"))SpeedDialPin(id)
            else null
        }.distinctBy{it.id}
    }.getOrDefault(emptyList())
}
