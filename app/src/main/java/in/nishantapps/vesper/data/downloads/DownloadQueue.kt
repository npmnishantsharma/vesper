package `in`.nishantapps.vesper.data.downloads

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import `in`.nishantapps.vesper.playback.playbackScope
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A queued task as a library record, used by the compact rows in the song menu. */
internal fun DownloadTask.record():Record {
    val remote=scope!=null
    val video=uri.removePrefix("yt-track-")
    return Record(source ?: id,title,artist,if(remote)Source.YOUTUBE else Source.LOCAL,"Song",artUri=art,
        tracks=listOf(Track(title,seconds,if(remote)"https://music.youtube.com/watch?v=$video" else uri,if(remote)uri else id)),
        remoteKind=if(remote)YouTubeKind.SONG else null,remoteId=if(remote)video else null)
}

/**
 * The single owner of the download queue. Every mutation is persisted before it becomes
 * visible, so a process death never loses queued, paused or failed work. The active entry
 * keeps its partial file, which is what makes byte-exact resume possible.
 */
internal object DownloadQueue {
    val tasks=MutableStateFlow<List<DownloadTask>>(emptyList())
    val progress=MutableStateFlow<DownloadProgress?>(null)
    val progressById=MutableStateFlow<Map<String,DownloadProgress>>(emptyMap())
    val error=MutableStateFlow<String?>(null)
    val notice=MutableStateFlow<String?>(null)
    val storage=MutableStateFlow(DownloadStorage.EMPTY)
    val pausedAll=MutableStateFlow(false)
    val activeIds=MutableStateFlow<Set<String>>(emptySet())
    private var initialized=false

    fun settings(c:Context)=c.getSharedPreferences("record_room",Context.MODE_PRIVATE)
    private fun queueFile(c:Context)=android.util.AtomicFile(File(c.noBackupFilesDir,"download_queue.json"))
    internal fun savedId(taskId:String)="local-$taskId"

    /** Every partial artifact of a task: the byte file plus any transport-specific resume state. */
    private fun partialsOf(c:Context,taskId:String):List<File> {
        val layout=AudioDownloads(c).layout
        val id=savedId(taskId)
        return listOf(layout.part(id),layout.hlsState(id))
    }

    fun init(c:Context) {
        if(initialized)return
        initialized=true
        tasks.value=DownloadTaskCodec.decode(runCatching{queueFile(c).readFully().toString(Charsets.UTF_8)}.getOrNull())
        pausedAll.value=settings(c).getBoolean("download_paused_all",false)
        DownloadLog.info("queue_restored","count="+tasks.value.size+" paused_all="+pausedAll.value)
        DownloadLayout(File(c.noBackupFilesDir,"downloads")).cleanupStale()
    }

    @Synchronized fun update(c:Context,next:List<DownloadTask>) {
        val f=queueFile(c);val out=f.startWrite()
        try {out.write(DownloadTaskCodec.encode(next).toByteArray());f.finishWrite(out)}
        catch(e:Exception){f.failWrite(out);throw e}
        tasks.value=next
    }

    @Synchronized fun updateTask(c:Context,id:String,block:(DownloadTask)->DownloadTask) {
        val next=tasks.value.map{if(it.id==id)block(it) else it}
        if(next!=tasks.value)update(c,next)
    }

    fun start(c:Context) {
        init(c)
        if(tasks.value.none{it.ready})return
        runCatching{ContextCompat.startForegroundService(c,Intent(c,DownloadService::class.java))}
            .onFailure{DownloadLog.failure("service_start_failed",it);error.value="Open Vesper to resume downloads."}
    }

    fun enqueue(c:Context,t:DownloadTask):Boolean {
        init(c)
        if(tasks.value.any{it.key==t.key}) { notice.value="Already in the download queue"; return false }
        if(t.scope==null && t.uri.startsWith("https://")) {
            val sources=runCatching{JSONObject(settings(c).getString("downloaded_sources","{}"))}.getOrNull()
            val saved=sources?.optString("link:"+t.uri).orEmpty()
            if(saved.isNotBlank() && saved in settings(c).getStringSet("downloaded_audio",emptySet()).orEmpty()) {
                notice.value="This link is already downloaded";return false
            }
        }
        if(tasks.value.size>=MAX_QUEUE_TASKS){error.value="Download queue is full.";return false}
        error.value=null
        val stamped=t.copy(madeAt=t.madeAt.takeIf{it>0} ?: System.currentTimeMillis())
        update(c,tasks.value+stamped)
        DownloadLog.info("enqueued","task="+DownloadLog.task(t.id)+" quality="+t.quality.name+" trigger="+t.trigger.name+" queue="+tasks.value.size)
        start(c)
        return true
    }

    /** Bulk albums and playlists share one persisted write and one queue-cap check. */
    fun enqueueAll(c:Context,additions:List<DownloadTask>):Int {
        init(c)
        val seen=tasks.value.mapTo(mutableSetOf()){it.key}
        val now=System.currentTimeMillis()
        val accepted=additions.asSequence()
            .filter{seen.add(it.key)}
            .take((MAX_QUEUE_TASKS-tasks.value.size).coerceAtLeast(0))
            .map{it.copy(madeAt=it.madeAt.takeIf{age->age>0} ?: now)}
            .toList()
        if(accepted.isEmpty())return 0
        error.value=null
        update(c,tasks.value+accepted)
        DownloadLog.info("bulk_enqueued","count="+accepted.size+" queue="+tasks.value.size)
        start(c)
        return accepted.size
    }

    fun pause(c:Context,id:String) {
        init(c)
        DownloadLog.info("queue_pause","task="+DownloadLog.task(id))
        updateTask(c,id){it.copy(paused=true)}
        signal(c,"pause",id)
    }

    fun resume(c:Context,id:String) {
        init(c)
        DownloadLog.info("queue_resume","task="+DownloadLog.task(id))
        pausedAll.value=false
        settings(c).edit().putBoolean("download_paused_all",false).apply()
        updateTask(c,id){it.copy(paused=false,wifiHold=false,error=null)}
        start(c)
    }

    fun pauseAll(c:Context) {
        init(c)
        DownloadLog.info("queue_pauseAll","count="+tasks.value.size)
        pausedAll.value=true
        settings(c).edit().putBoolean("download_paused_all",true).apply()
        update(c,tasks.value.map{it.copy(paused=true)})
        DownloadService.pauseActive(c)
    }

    fun resumeAll(c:Context) {
        init(c)
        DownloadLog.info("queue_resumeAll","count="+tasks.value.size)
        pausedAll.value=false
        settings(c).edit().putBoolean("download_paused_all",false).apply()
        // Failed tasks keep their message until the user retries them explicitly.
        update(c,tasks.value.map{it.copy(paused=false,wifiHold=false)})
        start(c)
    }

    fun cancel(c:Context,id:String) {
        init(c)
        DownloadLog.info("queue_cancel","task="+DownloadLog.task(id))
        val task=tasks.value.firstOrNull{it.id==id}
        update(c,tasks.value.filterNot{it.id==id})
        if(id in activeIds.value)DownloadService.cancelActive(c,id)
        task?.let{partialsOf(c,it.id).forEach{file->file.delete()}}
        clearProgress(id)
        refreshStorage(c)
    }

    fun retry(c:Context,id:String) {
        init(c)
        DownloadLog.info("queue_retry","task="+DownloadLog.task(id))
        error.value=null
        updateTask(c,id){task->
            val remote=task.scope!=null
            task.copy(error=null,paused=false,wifiHold=false,attempts=0,
                scope=if(remote)playbackScope(c) else task.scope,
                validator=null)
        }
        start(c)
    }

    fun retryAll(c:Context) {
        init(c)
        DownloadLog.info("queue_retryAll","count="+tasks.value.size)
        error.value=null
        val scope=playbackScope(c)
        update(c,tasks.value.map{ if(it.error==null)it else it.copy(error=null,paused=false,wifiHold=false,
            attempts=0,scope=if(it.scope!=null)scope else null,validator=null) })
        start(c)
    }

    fun clearFailed(c:Context) {
        init(c)
        DownloadLog.info("queue_clearFailed","count="+tasks.value.size)
        val failed=tasks.value.filter{it.error!=null}
        if(failed.isEmpty())return
        update(c,tasks.value.filterNot{it.error!=null})
        failed.forEach{task->partialsOf(c,task.id).forEach{file->file.delete()}}
        refreshStorage(c)
    }

    /** Move a queued task to the front without touching the active transfer. */
    fun moveToFront(c:Context,id:String) {
        init(c)
        DownloadLog.info("queue_moveToFront","task="+DownloadLog.task(id))
        val task=tasks.value.firstOrNull{it.id==id} ?: return
        if(id in activeIds.value)return
        update(c,listOf(task)+tasks.value.filterNot{it.id==id})
    }

    fun clearQueue(c:Context) {
        init(c)
        DownloadLog.info("queue_clearQueue","count="+tasks.value.size)
        val active=activeIds.value
        val removable=tasks.value.filterNot{it.id in active}
        update(c,tasks.value.filter{it.id in active})
        removable.forEach{task->partialsOf(c,task.id).forEach{file->file.delete()}}
        refreshStorage(c)
    }

    /** Tasks held back until an unmetered connection is available. */
    @Synchronized fun holdForWifi(c:Context) {
        val next=tasks.value.map{ if(it.ready)it.copy(wifiHold=true) else it }
        if(next!=tasks.value){update(c,next);DownloadLog.info("wifi_hold","count="+next.count{it.wifiHold})}
    }

    @Synchronized fun releaseWifiHold(c:Context) {
        val next=tasks.value.map{ if(it.wifiHold)it.copy(wifiHold=false) else it }
        if(next!=tasks.value){update(c,next);DownloadLog.info("wifi_hold_released")}
        if(next.any{it.ready})start(c)
    }

    fun refreshStorage(c:Context) {
        storage.value=AudioDownloads(c).storage(lyricsDirectory(c))
    }

    fun publish(p:DownloadProgress) {
        progress.value=p
        val id=p.taskId ?: return
        progressById.value=progressById.value+(id to p)
    }

    fun clearProgress(id:String) {
        progressById.value=progressById.value-id
        if(progress.value?.taskId==id)progress.value=progressById.value.values.firstOrNull()
    }

    /** Commit a finished copy to the library exactly once, with its artwork and lyrics. */
    fun register(c:Context,t:DownloadTask,s:SavedAudio,integrity:DownloadIntegrity?) {
        val prefs=settings(c)
        val rows=JSONArray(prefs.getString("local","[]") ?: "[]")
        rows.put(JSONObject().put("id",s.id).put("title",s.title).put("artist",s.artist)
            .put("art",s.cover?.let{Uri.fromFile(it).toString()} ?: "")
            .put("uri",Uri.fromFile(s.file).toString())
            .put("seconds",s.seconds).put("colors",JSONArray().put(0xff6d6574.toInt()))
            .put("quality",(integrity?.quality ?: DownloadQuality.nearest(s.bitrateKbps)).name)
            .put("bitrate",s.bitrateKbps))
        val ids=prefs.getStringSet("downloaded_audio",emptySet()).orEmpty()+s.id
        val sources=JSONObject(prefs.getString("downloaded_sources","{}") ?: "{}")
        t.source?.let{sources.put(it,s.id)}
        if(t.source==null && t.uri.startsWith("https://"))sources.put("link:"+t.uri,s.id)
        val done=JSONArray(prefs.getString("completed_download_tasks","[]") ?: "[]")
        val recent=(0 until done.length()).map{done.optString(it)}.takeLast(499)+t.id
        check(prefs.edit().putString("completed_download_tasks",JSONArray(recent).toString())
            .putString("local",rows.toString()).putStringSet("downloaded_audio",ids)
            .putString("downloaded_sources",sources.toString()).commit()){"Could not register download"}
        if(s.bitrateKbps>0)QualityCatalog.recordSingle("local:"+s.id,s.bitrateKbps,s.mimeType)
        clearProgress(t.id)
        refreshStorage(c)
    }

    private fun signal(c:Context,action:String,id:String) {
        runCatching{c.startService(Intent(c,DownloadService::class.java).setAction(action).putExtra("id",id))}
    }

    fun wifiOnly(c:Context)=settings(c).getBoolean("download_wifi_only",true)
}
