package com.afterglow.recordroom

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import org.json.JSONArray
import org.json.JSONObject

internal const val HISTORY_LIMIT=100

internal fun recentListening(old:List<Record>,record:Record):List<Record> =
    (listOf(record)+old.filterNot { it.id==record.id }).take(HISTORY_LIMIT)

internal object ListeningHistoryCodec {
    fun encode(records:List<Record>,scope:String):String=JSONObject().put("scope",scope)
        .put("records",JSONArray().apply {
            records.take(HISTORY_LIMIT).filter { it.tracks.size==1 && !it.isDemo }.forEach {
                put(LastPlaybackCodec.encode(LastPlayback(it,0,0,false,0,scope)))
            }
        }).toString()
    fun decode(raw:String?,scope:String):List<Record> = runCatching {
        if(raw==null || raw.length>512*1024)return emptyList()
        val obj=JSONObject(raw)
        if(obj.optString("scope")!=scope)return emptyList()
        val items=obj.optJSONArray("records") ?: return emptyList()
        (0 until minOf(items.length(),HISTORY_LIMIT)).mapNotNull { i ->
            runCatching { LastPlaybackCodec.decode(items.getJSONObject(i),scope)?.record }
                .getOrNull()?.takeIf { it.tracks.size==1 }
        }.distinctBy { it.id }
    }.getOrDefault(emptyList())
}

internal class ListeningHistory(context:Context) {
    private val app=context.applicationContext
    private val prefs=app.getSharedPreferences("listening_history",0)
    fun read()=ListeningHistoryCodec.decode(prefs.getString("records",null),playbackScope(app))
    fun clear() { prefs.edit().remove("records").apply() }
    fun observe(listener:SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }
    fun unobserve(listener:SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }
    @UnstableApi
    fun record(player:Player) {
        if(!player.isPlaying)return
        val item=player.currentMediaItem ?: return
        val scope=playbackScope(app)
        val source=playbackFromItems(listOf(item),item.mediaId,0,false,0,scope)?.record ?: return
        val track=source.tracks.singleOrNull() ?: return
        val remote=source.remoteKind!=null
        val video=track.id.removePrefix("yt-track-")
        val art=track.artUri ?: source.artUri
        val safeArt=if(remote)normalizedArtworkUrl(art) else art
        val song=source.copy(id=if(remote)"yt-song-"+video else source.id,
            title=track.title,artist=track.artist ?: source.artist,artUri=safeArt,
            tracks=listOf(track.copy(artUri=safeArt)),remoteKind=if(remote)YouTubeKind.SONG else null,
            remoteId=if(remote)video else null)
        val encoded=ListeningHistoryCodec.encode(recentListening(read(),song),scope)
        if(encoded.length<=512*1024)prefs.edit().putString("records",encoded).apply()
    }
}
