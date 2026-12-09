package `in`.nishantapps.vesper.playback.history

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.artwork.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.playback.*

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal const val HISTORY_LIMIT=300

internal data class ListeningEntry(val record:Record,val playedAt:Long?) {
    fun date(zone:ZoneId):LocalDate? = playedAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    val playlist get()=record.isNativePlaylist || record.remoteKind==YouTubeKind.PLAYLIST
    // A playlist card opens the full playlist, not just the track used to capture it.
    fun displayRecord():Record = if(playlist)record.copy(tracks=emptyList()) else record
}

internal data class HistoryDay(val date:LocalDate?,val playlists:List<Record>,val songs:List<Record>) {
    fun label(today:LocalDate):String=when(date) {
        null -> "Earlier"
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DateTimeFormatter.ofPattern("d MMM yyyy"))
    }
}

internal fun recentListening(old:List<ListeningEntry>,entry:ListeningEntry,zone:ZoneId=ZoneId.systemDefault()):List<ListeningEntry> =
    (listOf(entry)+old.filterNot { it.record.id==entry.record.id && it.date(zone)==entry.date(zone) }).take(HISTORY_LIMIT)

internal fun historyDays(entries:List<ListeningEntry>,zone:ZoneId):List<HistoryDay> =
    entries.sortedByDescending { it.playedAt ?: Long.MIN_VALUE }.groupBy { it.date(zone) }.map { (date,items) ->
        HistoryDay(date,items.filter { it.playlist }.map { it.displayRecord() }.distinctBy { it.id },
            items.filterNot { it.playlist }.map { it.displayRecord() }.distinctBy { it.id })
    }

internal enum class HistoryKind(val label:String) { ALL("All"), SONGS("Songs"), PLAYLISTS("Playlists") }
internal enum class HistoryRange(val label:String,val days:Int?) {
    ALL("Any time",null), TODAY("Today",1), WEEK("7 days",7), MONTH("30 days",30)
}
internal fun filterHistory(entries:List<ListeningEntry>,query:String,kind:HistoryKind,range:HistoryRange,
    today:LocalDate,zone:ZoneId):List<ListeningEntry> {
    val terms=query.trim().split(Regex("""\s+""")).filter{it.isNotBlank()}
    return entries.filter { e ->
        val date=e.date(zone)
        val matchesDate=range.days==null || (date!=null && !date.isAfter(today) && !date.isBefore(today.minusDays(range.days.toLong()-1)))
        val matchesKind=kind==HistoryKind.ALL || (kind==HistoryKind.PLAYLISTS)==e.playlist
        val text=e.record.title+" "+e.record.artist
        matchesDate && matchesKind && terms.all{text.contains(it,ignoreCase=true)}
    }.sortedByDescending{it.playedAt ?: Long.MIN_VALUE}
}
internal fun removeHistoryEntry(entries:List<ListeningEntry>,entry:ListeningEntry)=
    entries.filterNot{it.record.id==entry.record.id && it.playedAt==entry.playedAt}

/** Capture the actual track even when it was played from a playlist.
 * Retain the separate collection card for reopening that playlist. */
internal fun historyRecords(source:Record):List<Record> {
    val track=source.tracks.singleOrNull() ?: return emptyList()
    val song=historyRecord(SongMenuTarget(source,track).song) ?: return emptyList()
    val collection=historyRecord(source)?.takeIf{it.isNativePlaylist || it.remoteKind==YouTubeKind.PLAYLIST}
    return listOfNotNull(song,collection).distinctBy{it.id}
}
internal fun recentSongRecords(entries:List<ListeningEntry>,local:List<Record>,limit:Int=30):List<Record> {
    val byId=local.associateBy{it.id}
    return entries.sortedByDescending{it.playedAt ?: Long.MIN_VALUE}.asSequence()
        .filterNot{it.playlist}.mapNotNull{e->
            val track=e.record.tracks.singleOrNull() ?: return@mapNotNull null
            if(track.isRemoteTrack)SongMenuTarget(e.record,track).song else byId[track.id]
        }.distinctBy{it.id}.take(limit).toList()
}
internal object ListeningHistoryCodec {
    fun encode(entries:List<ListeningEntry>,scope:String):String=JSONObject().put("scope",scope)
        .put("records",JSONArray().apply {
            entries.take(HISTORY_LIMIT).filter { it.record.tracks.size==1 && !it.record.isDemo }.forEach { entry ->
                put(LastPlaybackCodec.encode(LastPlayback(entry.record,0,0,false,0,scope))
                    .put("playedAt",entry.playedAt).put("params",entry.record.remoteParams))
            }
        }).toString()
    fun decode(raw:String?,scope:String):List<ListeningEntry> = runCatching {
        if(raw==null || raw.length>512*1024)return emptyList()
        val obj=JSONObject(raw)
        if(obj.optString("scope")!=scope)return emptyList()
        val items=obj.optJSONArray("records") ?: return emptyList()
        (0 until minOf(items.length(),HISTORY_LIMIT)).mapNotNull { i ->
            runCatching {
                val item=items.getJSONObject(i)
                val record=LastPlaybackCodec.decode(item,scope)?.record ?: return@runCatching null
                val params=item.optString("params").takeIf { it.isNotBlank() && it!="null" && it.length<=4096 }
                ListeningEntry(record.copy(remoteParams=params),item.optLong("playedAt",-1L).takeIf { it>0 })
            }.getOrNull()?.takeIf { it.record.tracks.size==1 }
        }
    }.getOrDefault(emptyList())
}

internal fun historyRecord(source:Record):Record? {
    val track=source.tracks.singleOrNull() ?: return null
    if(source.isNativePlaylist)return source
    if(source.isGeneratedMix)return historyRecord(SongMenuTarget(source,track).song)
    val remote=source.remoteKind!=null
    val video=track.id.removePrefix("yt-track-")
    val art=track.artUri ?: source.artUri
    val safeArt=if(remote)normalizedArtworkUrl(art) else art
    if(source.remoteKind==YouTubeKind.PLAYLIST && !source.remoteId.isNullOrBlank()) {
        return source.copy(artUri=normalizedArtworkUrl(source.artUri) ?: safeArt,
            tracks=listOf(track.copy(artUri=safeArt)))
    }
    return source.copy(id=if(remote)"yt-song-"+video else source.id,
        title=track.title,artist=track.artist ?: source.artist,artUri=safeArt,
        tracks=listOf(track.copy(artUri=safeArt)),remoteKind=if(remote)YouTubeKind.SONG else null,
        remoteId=if(remote)video else null,remoteParams=null)
}

internal class ListeningHistory(context:Context) {
    private val app=context.applicationContext
    private val prefs=app.getSharedPreferences("listening_history",0)
    fun read()=ListeningHistoryCodec.decode(prefs.getString("records",null),playbackScope(app))
    fun clear() { prefs.edit().remove("records").apply() }
    private fun write(entries:List<ListeningEntry>,scope:String) {
        var bounded=entries.take(HISTORY_LIMIT)
        var encoded=ListeningHistoryCodec.encode(bounded,scope)
        while(encoded.length>512*1024 && bounded.isNotEmpty()) {
            bounded=bounded.take(bounded.size*3/4)
            encoded=ListeningHistoryCodec.encode(bounded,scope)
        }
        if(scope==playbackScope(app))prefs.edit().putString("records",encoded).apply()
    }
    fun remove(entry:ListeningEntry) {
        val scope=playbackScope(app)
        write(removeHistoryEntry(read(),entry),scope)
    }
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
        val records=historyRecords(source)
        val now=System.currentTimeMillis()
        val next=records.asReversed().fold(read()){old,record->recentListening(old,ListeningEntry(record,now))}
        if(records.isNotEmpty())write(next,scope)
    }
}
