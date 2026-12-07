package `in`.nishantapps.vesper.data.playlists

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.util.UUID
import kotlin.math.abs

internal fun validYoutubePlaylistId(id:String)=id.matches(Regex("[A-Za-z0-9_-]{2,128}"))

internal data class PlaylistImport(val playlist:NativePlaylist,val skipped:Int)

internal fun mergePlaylistTracks(existing:List<Track>,remote:List<Track>):List<Track> =
    (existing+remote).distinctBy { it.id }.take(PLAYLIST_TRACK_LIMIT)

/** Portable files contain metadata only. Local files must already exist in the receiving library. */
internal object PlaylistTransfer {
    private const val FORMAT="vesper-playlist"
    private fun JSONObject.value(key:String)=optString(key).takeIf { it.isNotBlank() && it!="null" }
    private fun newId()="vesper-playlist-"+UUID.randomUUID()
    fun encode(p:NativePlaylist):String=JSONObject().put("format",FORMAT).put("version",1)
        .put("title",p.title).put("description",p.description)
        .put("tracks",JSONArray().apply {
            p.tracks.take(PLAYLIST_TRACK_LIMIT).forEach { t ->
                put(JSONObject().put("source",if(t.isRemoteTrack)"youtube" else "local")
                    .put("id",t.id).put("title",t.title.take(512)).put("artist",t.artist.orEmpty().take(512))
                    .put("seconds",t.seconds.coerceIn(0,86400)))
            }
        }).toString(2)

    fun encodeM3u(p:NativePlaylist):String=buildString {
        appendLine("#EXTM3U")
        p.tracks.filter { it.isRemoteTrack }.forEach { t ->
            val id=t.id.removePrefix("yt-track-")
            if(id.matches(Regex("[A-Za-z0-9_-]{11}"))) {
                appendLine("#EXTINF:${t.seconds},${(t.artist.orEmpty()+" - "+t.title).replace(Regex("[\\r\\n]")," ")}")
                appendLine("https://music.youtube.com/watch?v=$id")
            }
        }
    }

    private fun localMatch(local:List<Record>,id:String?,title:String?,artist:String?,seconds:Int):Track? {
        val candidates=local.mapNotNull { r -> r.tracks.singleOrNull()?.withQueueOrigin(r) }
        fun same(t:Track)=title!=null && t.title.trim().equals(title.trim(),true) &&
            (artist.isNullOrBlank() || t.artist.orEmpty().trim().equals(artist.trim(),true)) &&
            (seconds<=0 || abs(t.seconds.toLong()-seconds)<=2)
        return candidates.firstOrNull { it.id==id && same(it) } ?: candidates.filter(::same).singleOrNull()
    }
    private fun onlineTrack(video:String,title:String,artist:String,seconds:Int):Track? {
        if(!video.matches(Regex("[A-Za-z0-9_-]{11}")))return null
        val id="yt-track-$video"
        val name=title.trim().take(512).ifBlank { "YouTube song" }
        val who=artist.trim().take(512)
        return Track(name,seconds.coerceIn(0,86400),"https://music.youtube.com/watch?v=$video",id,
            artist=who,origin=QueueTrackOrigin("yt-song-$video",name,who,null,YouTubeKind.SONG,video))
    }

    fun decode(raw:String,local:List<Record>,fallbackTitle:String="Imported playlist"):PlaylistImport? {
        if(raw.length>PLAYLIST_STORAGE_LIMIT)return null
        val input=raw.trim().removePrefix("\uFEFF").trim()
        if(input.startsWith("#EXTM3U") || !input.startsWith("{"))return parseM3u(input,local,fallbackTitle)
        return runCatching {
            val doc=JSONObject(input)
            if(doc.optString("format")!=FORMAT || doc.optInt("version")!=1)return null
            val array=doc.optJSONArray("tracks") ?: return null
            var skipped=(array.length()-PLAYLIST_TRACK_LIMIT).coerceAtLeast(0)
            val tracks=mutableListOf<Track>()
            for(i in 0 until minOf(array.length(),PLAYLIST_TRACK_LIMIT)) {
                val t=array.optJSONObject(i)
                val track=if(t==null)null else {
                    val title=t.value("title")
                    val artist=t.value("artist")
                    val duration=t.optInt("seconds",0).coerceIn(0,86400)
                    when(t.optString("source")) {
                        "youtube" -> onlineTrack(t.optString("id").removePrefix("yt-track-"),
                            title.orEmpty(),artist.orEmpty(),duration)
                        "local" -> localMatch(local,t.value("id"),title,artist,duration)
                        else -> null
                    }
                }
                if(track==null || tracks.any { it.id==track.id })skipped++ else tracks+=track
            }
            PlaylistImport(NativePlaylist(newId(),doc.optString("title").trim().take(100).ifBlank { fallbackTitle.take(100) },
                doc.optString("description").take(1000),tracks=tracks),skipped)
        }.getOrNull()
    }

    private fun videoId(raw:String):String? = runCatching {
        val url=URI(raw)
        if(url.scheme !in listOf("https","http") || url.userInfo!=null || url.port !in listOf(-1,80,443))return null
        val id=when(url.host?.lowercase()) {
            "youtu.be" -> url.path.trim('/')
            "youtube.com","www.youtube.com","music.youtube.com","m.youtube.com" ->
                if(url.path=="/watch") url.rawQuery.orEmpty().split('&').firstOrNull{it.startsWith("v=")}
                    ?.substringAfter('=')?.let { URLDecoder.decode(it,"UTF-8") }
                else null
            else -> null
        }
        id?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
    }.getOrNull()

    private fun parseM3u(raw:String,local:List<Record>,title:String):PlaylistImport? {
        var label=""
        var seconds=0
        var skipped=0
        var entries=0
        val tracks=mutableListOf<Track>()
        val localTracks=local.mapNotNull { r -> r.tracks.singleOrNull()?.withQueueOrigin(r) }
        for(line in raw.lineSequence().take(30000)) {
            val s=line.trim()
            if(s.isBlank())continue
            if(s.startsWith("#EXTINF:")) {
                label=s.substringAfter(',',"").take(512)
                seconds=s.substringAfter(':').substringBefore(',').toIntOrNull()?.coerceIn(0,86400) ?: 0
                continue
            }
            if(s.startsWith("#"))continue
            entries++
            if(tracks.size>=PLAYLIST_TRACK_LIMIT) { skipped++;continue }
            val video=videoId(s)
            val track=if(video!=null) onlineTrack(video,label.substringAfter(" - ",label),label.substringBefore(" - ",""),seconds)
                else localTracks.firstOrNull { it.uri==s }
                    ?: localMatch(local,null,label.substringAfter(" - ",label),label.substringBefore(" - ",""),seconds)
            if(track==null || tracks.any { it.id==track.id })skipped++ else tracks+=track
            label="";seconds=0
        }
        if(entries==0 && !raw.startsWith("#EXTM3U"))return null
        if(entries>0 && tracks.isEmpty())return null
        return PlaylistImport(NativePlaylist(newId(),title.trim().take(100).ifBlank{"Imported playlist"},tracks=tracks),skipped)
    }
}
