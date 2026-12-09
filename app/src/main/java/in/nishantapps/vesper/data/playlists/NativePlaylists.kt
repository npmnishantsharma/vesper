package `in`.nishantapps.vesper.data.playlists

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import org.json.JSONArray
import org.json.JSONObject

internal const val PLAYLIST_LIMIT=100
internal const val PLAYLIST_TRACK_LIMIT=150
internal const val PLAYLIST_STORAGE_LIMIT=4*1024*1024

internal data class NativePlaylist(val id:String,val title:String,val description:String="",
    val cover:String?=null,val tracks:List<Track> = emptyList(),
    val linkedPlaylist:String?=null,val linkedScope:String?=null,val lastSync:Long?=null) {
    fun asRecord(local:List<Record>):Record {
        val lookup=local.associateBy { it.id }
        val resolved=tracks.map { t ->
            if(t.isRemoteTrack)t else lookup[t.id]?.let { r ->
                r.tracks.firstOrNull()?.copy(origin=null)?.withQueueOrigin(r)
            } ?: t
        }
        return Record(id,title,"Vesper playlist",Source.LOCAL,"Playlist",
            artUri=cover ?: resolved.firstNotNullOfOrNull { it.artUri },tracks=resolved)
    }
    fun add(track:Track):NativePlaylist? =
        if(tracks.size>=PLAYLIST_TRACK_LIMIT || tracks.any { it.id==track.id })null
        else copy(tracks=tracks+track)
    fun remove(trackId:String)=copy(tracks=tracks.filterNot { it.id==trackId })
    fun move(from:Int,to:Int):NativePlaylist? =
        if(from !in tracks.indices || to !in tracks.indices || from==to)null
        else copy(tracks=tracks.toMutableList().apply { add(to,removeAt(from)) })
}

internal object NativePlaylistCodec {
    private fun JSONObject.optional(key:String)=optString(key).takeIf { it.isNotBlank() && it!="null" }
    private fun safeArt(uri:String?)=uri?.takeIf { it.length<=2048 &&
        (it.startsWith("https://") || it.startsWith("content://") || it.startsWith("file://")) }
    fun encode(playlists:List<NativePlaylist>):String = JSONArray().apply {
        playlists.take(PLAYLIST_LIMIT).forEach { p ->
            put(JSONObject().put("id",p.id).put("title",p.title).put("description",p.description)
                .put("cover",safeArt(p.cover)).put("linkedPlaylist",p.linkedPlaylist)
                .put("linkedScope",p.linkedScope).put("lastSync",p.lastSync).put("tracks",JSONArray().apply {
                    p.tracks.take(PLAYLIST_TRACK_LIMIT).forEach { t ->
                        put(JSONObject().put("id",t.id).put("title",t.title.take(512))
                            .put("artist",t.artist?.take(512)).put("seconds",t.seconds)
                            .put("art",safeArt(t.artUri)).put("destinations",t.destinations.encode())
                            .put("uri",if(t.isRemoteTrack)null else t.uri))
                    }
                }))
        }
    }.toString()
    fun decode(raw:String?):List<NativePlaylist> = runCatching {
        if(raw==null || raw.length>PLAYLIST_STORAGE_LIMIT)return emptyList()
        val lists=JSONArray(raw)
        (0 until minOf(lists.length(),PLAYLIST_LIMIT)).mapNotNull { i ->
            runCatching {
                val p=lists.getJSONObject(i)
                val id=p.getString("id").takeIf { it.matches(Regex("vesper-playlist-[a-f0-9-]{36}")) } ?: return@runCatching null
                val title=p.getString("title").trim().take(100).takeIf { it.isNotBlank() } ?: return@runCatching null
                val items=p.optJSONArray("tracks") ?: JSONArray()
                val tracks=(0 until minOf(items.length(),PLAYLIST_TRACK_LIMIT)).mapNotNull { j ->
                    runCatching {
                        val t=items.getJSONObject(j)
                        val tid=t.getString("id")
                        val remote=tid.startsWith("yt-track-")
                        val video=tid.removePrefix("yt-track-")
                        val uri=if(remote) {
                            if(!video.matches(Regex("[A-Za-z0-9_-]{11}")))return@runCatching null
                            "https://music.youtube.com/watch?v=$video"
                        } else {
                            if(!tid.startsWith("local-"))return@runCatching null
                            t.getString("uri").takeIf { it.length<=4096 && (it.startsWith("file://") || it.startsWith("content://")) }
                                ?: return@runCatching null
                        }
                        val name=t.getString("title").take(512)
                        val artist=t.optional("artist")?.take(512).orEmpty()
                        val art=safeArt(t.optional("art"))
                        val origin=QueueTrackOrigin(if(remote)"yt-song-$video" else tid,name,artist,art,
                            if(remote)YouTubeKind.SONG else null,if(remote)video else null)
                        Track(name,t.optInt("seconds").coerceIn(0,86400),uri,tid,art,artist,origin,SongDestinations.decode(t.optJSONObject("destinations")))
                    }.getOrNull()
                }.distinctBy { it.id }
                NativePlaylist(id,title,p.optString("description").take(1000),safeArt(p.optional("cover")),tracks,
                    p.optional("linkedPlaylist")?.takeIf(::validYoutubePlaylistId),
                    p.optional("linkedScope")?.takeIf { it.matches(Regex("(?:true|false):[0-9]+")) },
                    p.optLong("lastSync",-1).takeIf { it>0 })
            }.getOrNull()
        }.distinctBy { it.id }
    }.getOrDefault(emptyList())
}
