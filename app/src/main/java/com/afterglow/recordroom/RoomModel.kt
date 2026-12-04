package com.afterglow.recordroom

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.max

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class RoomModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("record_room",0)
    val demos = demoCatalog()
    var localRecords by mutableStateOf(readLocal()); private set
    val records get() = demos + localRecords
    var liked by mutableStateOf(prefs.getStringSet("liked", emptySet())!!.toSet()); private set
    private var sourceState by mutableStateOf(runCatching { Source.valueOf(prefs.getString("source","BOTH")!!) }.getOrDefault(Source.BOTH))
    var source: Source
        get() = sourceState
        set(value) { sourceState=value; prefs.edit().putString("source",value.name).apply() }
    var screen by mutableStateOf(Screen.HOME); private set
    var selected by mutableStateOf(demos.first()); private set
    var currentRecord by mutableStateOf<Record?>(null); private set
    var trackIndex by mutableIntStateOf(0); private set
    var playing by mutableStateOf(false); private set
    var ready by mutableStateOf(false); private set
    var position by mutableLongStateOf(0); private set
    var duration by mutableLongStateOf(0); private set
    var shuffle by mutableStateOf(false); private set
    var repeat by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null)
    private var detailOrigin = Screen.HOME
    private var playerOrigin = Screen.HOME
    private var opening = 0
    private var controller: MediaController? = null
    private val future = MediaController.Builder(app, SessionToken(app,ComponentName(app,PlaybackService::class.java))).buildAsync()
    init {
        future.addListener({
            runCatching { future.get() }.onSuccess { c ->
                controller = c
                ready = true
                c.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) { sync() }
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        message = "Could not play this audio. Check that the file is still available."
                    }
                })
                sync()
            }.onFailure { message = "Audio service could not start." }
        },app.mainExecutor)
        viewModelScope.launch {
            var previous = android.os.SystemClock.elapsedRealtime()
            while(true) {
                delay(180)
                val now = android.os.SystemClock.elapsedRealtime()
                if(currentRecord?.isDemo == true) {
                    if(playing) {
                        position += now - previous
                        if(position >= duration) {
                            if(repeat) position = 0
                            else if(trackIndex < (currentRecord?.tracks?.lastIndex ?: 0)) next()
                            else { position=duration; playing=false }
                        }
                    }
                } else sync()
                previous = now
            }
        }
    }
    private fun sync() {
        if (currentRecord?.isDemo == true) return
        val c = controller ?: return
        val id = c.currentMediaItem?.mediaId
        if(id != null) records.firstOrNull { r -> r.tracks.any { it.id==id } }?.let { r ->
            if (currentRecord?.id != r.id) currentRecord = r
            val i = r.tracks.indexOfFirst { it.id==id }
            if(i >= 0) trackIndex=i
        }
        playing=c.isPlaying
        position=c.currentPosition.coerceAtLeast(0)
        duration=if(c.duration>0) c.duration else (currentRecord?.tracks?.getOrNull(trackIndex)?.seconds ?: 0)*1000L
        shuffle=c.shuffleModeEnabled; repeat=c.repeatMode!=Player.REPEAT_MODE_OFF
    }
    fun navigate(to: Screen) { opening++; screen=to }
    fun open(record: Record) {
        selected=record
        detailOrigin=if(screen==Screen.LOADING || screen==Screen.ALBUM) detailOrigin else screen
        screen=Screen.LOADING
        val token=++opening
        viewModelScope.launch { delay(1850); if(opening==token && screen==Screen.LOADING) screen=Screen.ALBUM }
    }
    fun back() {
        opening++
        screen= when(screen) {
            Screen.PLAYER -> playerOrigin
            Screen.ALBUM, Screen.LOADING -> detailOrigin
            Screen.SEARCH,Screen.LIBRARY -> Screen.HOME
            else -> Screen.HOME
        }
    }
    fun play(record: Record, index:Int=0, shuffled:Boolean=false) {
        if(record.isDemo) {
            // The web demo is an interactive mock catalog, not a streaming client.
            currentRecord=record
            controller?.stop()
            controller?.clearMediaItems()
            trackIndex=index.coerceIn(0,record.tracks.lastIndex)
            position=0; duration=record.tracks[trackIndex].seconds*1000L
            shuffle=shuffled; repeat=false; playing=true; showPlayer(); return
        }
        val c=controller ?: run { message="Playback is starting. Try again in a moment."; return }
        currentRecord=record
        val items=record.tracks.map { t -> MediaItem.Builder().setMediaId(t.id).setUri(t.uri).setMediaMetadata(
            MediaMetadata.Builder().setTitle(t.title).setArtist(record.artist).setAlbumTitle(record.title)
                .setArtworkUri(record.artworkUri(app)).build()).build() }
        if(items.isEmpty())return
        c.shuffleModeEnabled=shuffled
        c.setMediaItems(items,index.coerceIn(0,items.lastIndex),0L); c.prepare(); c.play()
        currentRecord=record; trackIndex=index.coerceIn(0,items.lastIndex)
        position=0; duration=record.tracks[trackIndex].seconds*1000L
        showPlayer()
    }
    fun showPlayer() { if(currentRecord!=null && screen!=Screen.PLAYER) { playerOrigin=screen; screen=Screen.PLAYER } }
    fun toggle() {
        if(currentRecord?.isDemo==true) { if(position>=duration)position=0; playing=!playing;return }
        controller?.let { c -> if(c.isPlaying) c.pause() else { if(c.playbackState==Player.STATE_ENDED) c.seekTo(0); c.play() } }; sync()
    }
    fun seek(fraction:Float) {
        if(duration<=0)return
        val to=(fraction.coerceIn(0f,1f)*duration).toLong()
        if(currentRecord?.isDemo==true) position=to else { controller?.seekTo(to);sync() }
    }
    private fun selectDemoTrack(index:Int) {
        val r=currentRecord ?: return
        trackIndex=index.coerceIn(0,r.tracks.lastIndex)
        position=0;duration=r.tracks[trackIndex].seconds*1000L
    }
    fun next() {
        val r=currentRecord
        if(r?.isDemo==true) {
            selectDemoTrack(if(shuffle && r.tracks.size>1) r.tracks.indices.filter { it!=trackIndex }.random() else (trackIndex+1)%r.tracks.size);return
        }
        controller?.let { if(it.hasNextMediaItem()) it.seekToNextMediaItem() else it.seekTo(0,0) }; sync()
    }
    fun previous() {
        val r=currentRecord
        if(r?.isDemo==true) { if(position>3000)position=0 else selectDemoTrack((trackIndex-1+r.tracks.size)%r.tracks.size);return }
        controller?.let { if(it.currentPosition>3000) it.seekTo(0) else if(it.hasPreviousMediaItem()) it.seekToPreviousMediaItem() else it.seekTo(0) }; sync()
    }
    fun toggleShuffle() {
        if(currentRecord?.isDemo==true){shuffle=!shuffle;return}
        controller?.let { it.shuffleModeEnabled=!it.shuffleModeEnabled }; sync()
    }
    fun toggleRepeat() {
        if(currentRecord?.isDemo==true){repeat=!repeat;return}
        controller?.let { it.repeatMode=if(it.repeatMode==Player.REPEAT_MODE_OFF) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF };sync()
    }
    fun toggleLike(record:Record) { liked=if(record.id in liked) liked-record.id else liked+record.id; prefs.edit().putStringSet("liked",liked).apply() }

    fun importAudio(uri: Uri) {
        viewModelScope.launch {
            val record=withContext(Dispatchers.IO) { runCatching {
                app.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val id="local-"+UUID.randomUUID()
                val display=app.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst()) it.getString(0) else null } ?: "Local song"
                val retriever=MediaMetadataRetriever()
                try {
                    retriever.setDataSource(app,uri)
                    val title=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: display.substringBeforeLast(".")
                    val artist=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "Local audio"
                    val seconds= max(1,(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L).div(1000).toInt())
                    val art=retriever.embeddedPicture?.let { data -> File(app.filesDir,"$id.jpg").apply { writeBytes(data) }.let { Uri.fromFile(it).toString() } }
                    Record(id,title,artist,Source.LOCAL,"Local audio",artUri=art,tracks=listOf(Track(title,seconds,uri.toString(),id)),colors=palette(art))
                } finally { retriever.release() }
            }.getOrNull() }
            if(record==null) { message="Couldn't import this audio file."; return@launch }
            localRecords=localRecords+record; saveLocal(); selected=record; detailOrigin=Screen.LIBRARY; screen=Screen.ALBUM
        }
    }
    fun setCover(record:Record,uri:Uri) {
        if(record.source!=Source.LOCAL) return
        viewModelScope.launch {
            val updated=withContext(Dispatchers.IO) { runCatching {
                val target=File(app.filesDir,"${record.id}-cover-${UUID.randomUUID()}")
                app.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } } ?: error("No image")
                val art=Uri.fromFile(target).toString()
                record.copy(artUri=art,colors=palette(art))
            }.getOrNull() }
            if(updated==null) {message="Couldn't load artwork.";return@launch}
            localRecords=localRecords.map { if(it.id==updated.id)updated else it }
            if(selected.id==updated.id) selected=updated
            if(currentRecord?.id==updated.id) currentRecord=updated
            saveLocal()
        }
    }
    private fun palette(uri:String?):List<Color> {
        if(uri==null)return listOf(Color(0xff91849a),Color(0xff54485d),Color(0xff292331))
        return runCatching {
            val options=BitmapFactory.Options().apply {inSampleSize=4}
            val bitmap=app.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it,null,options) } ?: error("Invalid art")
            val p=Palette.from(bitmap).maximumColorCount(12).generate()
            val swatches=p.swatches.sortedByDescending { it.population }.map { Color(it.rgb) }
            bitmap.recycle(); swatches.ifEmpty { listOf(Color(0xff6d6574)) }
        }.getOrDefault(listOf(Color(0xff6d6574)))
    }
    private fun saveLocal() {
        val data=JSONArray()
        localRecords.forEach { r -> data.put(JSONObject().apply {
            put("id",r.id);put("title",r.title);put("artist",r.artist);put("art",r.artUri ?: "");put("uri",r.tracks.first().uri);put("seconds",r.tracks.first().seconds)
            put("colors",JSONArray(r.colors.map { it.toArgb() }))
        }) }
        prefs.edit().putString("local",data.toString()).apply()
    }
    private fun readLocal():List<Record> = runCatching {
        val a=JSONArray(prefs.getString("local","[]"))
        (0 until a.length()).map { i ->
            val o=a.getJSONObject(i);val id=o.getString("id");val title=o.getString("title");val c=o.getJSONArray("colors")
            Record(id,title,o.getString("artist"),Source.LOCAL,"Local audio",artUri=o.optString("art").ifBlank { null },tracks=listOf(Track(title,o.getInt("seconds"),o.getString("uri"),id)),colors=(0 until c.length()).map { Color(c.getInt(it)) })
        }
    }.getOrDefault(emptyList())
    override fun onCleared() { MediaController.releaseFuture(future); super.onCleared() }
}
