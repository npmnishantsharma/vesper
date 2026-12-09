package `in`.nishantapps.vesper.core.model

import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import org.json.JSONObject
import org.json.JSONArray

data class SongDestination(val id:String,val title:String,val kind:YouTubeKind,val params:String?=null) {
    fun asRecord()=Record("yt-${kind.name.lowercase(java.util.Locale.ROOT)}-$id",title,
        if(kind==YouTubeKind.ARTIST)title else "",Source.YOUTUBE,
        if(kind==YouTubeKind.ARTIST)"Artist" else "Album",tracks=emptyList(),
        remoteKind=kind,remoteId=id,remoteParams=params)
}
data class SongDestinations(val album:SongDestination?=null,val artists:List<SongDestination> = emptyList()) {
    fun merge(other:SongDestinations)=SongDestinations(album ?: other.album,(artists+other.artists).distinctBy{it.id})
    fun encode():JSONObject=JSONObject().put("album",album?.json()).put("artists",JSONArray().apply{artists.take(20).forEach{put(it.json())}})
    private fun SongDestination.json()=JSONObject().put("id",id).put("title",title).put("kind",kind.name).put("params",params)
    companion object {
        fun decode(obj:JSONObject?):SongDestinations {
            fun parse(o:JSONObject?,kind:YouTubeKind):SongDestination? {
                val id=o?.optString("id") ?: return null
                val title=o.optString("title").trim().take(512)
                if(title.isBlank() || !validDestination(id,kind))return null
                return SongDestination(id,title,kind,o.optString("params").takeIf{it.isNotBlank() && it.length<=4096 && it!="null"})
            }
            val a=obj?.optJSONArray("artists")
            return SongDestinations(parse(obj?.optJSONObject("album"),YouTubeKind.ALBUM),
                (0 until minOf(a?.length() ?: 0,20)).mapNotNull{parse(a?.optJSONObject(it),YouTubeKind.ARTIST)}.distinctBy{it.id})
        }
    }
}
internal fun validDestination(id:String,kind:YouTubeKind):Boolean =
    id.matches(Regex("[A-Za-z0-9_-]{3,200}")) && when(kind){
        YouTubeKind.ALBUM->id.startsWith("MPRE")
        YouTubeKind.ARTIST->id.startsWith("UC")||id.startsWith("MPLA")
        else->false
    }
internal fun Record.destination():SongDestination? {
    val kind=remoteKind ?: return null
    val id=remoteId ?: return null
    return if(validDestination(id,kind))SongDestination(id,title,kind,remoteParams) else null
}
internal fun Track.destinationsIn(record:Record):SongDestinations {
    if(!isRemoteTrack)return SongDestinations()
    val o=origin
    val parent=record.destination().takeIf { o==null || o.id==record.id }
    val originDestination=if(o?.kind!=null && o.remoteId!=null && validDestination(o.remoteId,o.kind))
        SongDestination(o.remoteId,o.title,o.kind,o.params) else null
    val candidates=listOfNotNull(originDestination,parent)
    return destinations.merge(SongDestinations(candidates.firstOrNull{it.kind==YouTubeKind.ALBUM},
        candidates.filter{it.kind==YouTubeKind.ARTIST}))
}
