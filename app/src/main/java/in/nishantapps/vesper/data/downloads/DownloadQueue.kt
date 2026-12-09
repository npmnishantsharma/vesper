package `in`.nishantapps.vesper.data.downloads

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import androidx.core.content.ContextCompat
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.playback.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.*
import java.io.File

internal enum class DownloadQuality(val label:String) { LOW("Low"), MEDIUM("Medium"), HIGH("High") }
internal data class DownloadTask(val id:String,val title:String,val artist:String,val uri:String,val source:String?,
    val art:String?,val quality:DownloadQuality,val scope:String?,val error:String?=null) {
    fun record():Record {
        val remote=scope!=null
        val video=uri.removePrefix("yt-track-")
        return Record(source ?: id,title,artist,if(remote)Source.YOUTUBE else Source.LOCAL,"Song",artUri=art,
            tracks=listOf(Track(title,0,if(remote)"https://music.youtube.com/watch?v=$video" else uri,if(remote)uri else id)),
            remoteKind=if(remote)YouTubeKind.SONG else null,remoteId=if(remote)video else null)
    }
}
internal object DownloadTaskCodec {
    fun encode(tasks:List<DownloadTask>)=JSONArray().apply { tasks.forEach { t ->
        put(JSONObject().put("id",t.id).put("title",t.title).put("artist",t.artist).put("uri",t.uri)
            .put("source",t.source).put("art",t.art).put("quality",t.quality.name).put("scope",t.scope).put("error",t.error))
    }}.toString()
    fun decode(raw:String?):List<DownloadTask> = runCatching {
        val a=JSONArray(raw ?: "[]")
        (0 until minOf(a.length(),150)).mapNotNull { i -> runCatching {
            val o=a.getJSONObject(i)
            fun opt(k:String)=o.optString(k).takeIf{it.isNotBlank() && it!="null"}
            val id=o.getString("id");require(id.matches(Regex("[a-f0-9-]{36}")))
            val uri=o.getString("uri");val scope=opt("scope")
            require(if(scope!=null)uri.matches(Regex("yt-track-[A-Za-z0-9_-]{11}")) else
                uri.startsWith("content://") || uri.startsWith("file://") || directAudioUri(uri)!=null)
            DownloadTask(id,o.getString("title"),o.optString("artist"),uri,opt("source"),opt("art"),
                DownloadQuality.valueOf(o.getString("quality")),scope,opt("error"))
        }.getOrNull() }.distinctBy{it.id}
    }.getOrDefault(emptyList())
}

/** All queue mutations and library commits run on the main thread. The active entry stays
 * persisted until completion; after an interruption it restarts from zero, never appends blindly. */
internal object DownloadQueue {
    val tasks=MutableStateFlow<List<DownloadTask>>(emptyList())
    val progress=MutableStateFlow<DownloadProgress?>(null)
    val error=MutableStateFlow<String?>(null)
    private var initialized=false
    private fun file(c:Context)=android.util.AtomicFile(File(c.noBackupFilesDir,"download_queue.json"))
    fun init(c:Context) {
        if(initialized)return
        initialized=true
        tasks.value=DownloadTaskCodec.decode(runCatching{file(c).readFully().toString(Charsets.UTF_8)}.getOrNull())
    }
    fun update(c:Context,next:List<DownloadTask>) {
        val f=file(c);val out=f.startWrite()
        try {out.write(DownloadTaskCodec.encode(next).toByteArray());f.finishWrite(out)}
        catch(e:Exception){f.failWrite(out);throw e}
        tasks.value=next
    }
    fun start(c:Context) {
        init(c)
        if(tasks.value.none{it.error==null})return
        runCatching{ContextCompat.startForegroundService(c,Intent(c,DownloadService::class.java))}
            .onFailure{error.value="Open Vesper to resume downloads."}
    }
    fun enqueue(c:Context,t:DownloadTask) {
        init(c)
        if(tasks.value.any{it.source!=null && it.source==t.source && it.error==null})return
        if(tasks.value.size>=150){error.value="Download queue is full.";return}
        error.value=null
        update(c,tasks.value.filterNot{it.source!=null && it.source==t.source}+t)
        start(c)
    }
    fun cancel(c:Context,id:String) {
        update(c,tasks.value.filterNot{it.id==id})
        if(progress.value?.sourceKey==id) c.startService(Intent(c,DownloadService::class.java).setAction("cancel").putExtra("id",id))
    }
    fun retry(c:Context,id:String) {
        error.value=null;update(c,tasks.value.map{if(it.id==id)it.copy(error=null) else it});start(c)
    }
    fun register(c:Context,t:DownloadTask,s:SavedAudio) {
        val prefs=c.getSharedPreferences("record_room",Context.MODE_PRIVATE)
        val rows=JSONArray(prefs.getString("local","[]") ?: "[]")
        rows.put(JSONObject().put("id",s.id).put("title",s.title).put("artist",s.artist)
            .put("art",s.cover?.let{Uri.fromFile(it).toString()} ?: "").put("uri",Uri.fromFile(s.file).toString())
            .put("seconds",s.seconds).put("colors",JSONArray().put(0xff6d6574.toInt())))
        val ids=prefs.getStringSet("downloaded_audio",emptySet()).orEmpty()+s.id
        val sources=JSONObject(prefs.getString("downloaded_sources","{}") ?: "{}")
        t.source?.let{sources.put(it,s.id)}
        val done=JSONArray(prefs.getString("completed_download_tasks","[]") ?: "[]")
        val recent=(0 until done.length()).map{done.optString(it)}.takeLast(299)+t.id
        check(prefs.edit().putString("completed_download_tasks",JSONArray(recent).toString()).putString("local",rows.toString()).putStringSet("downloaded_audio",ids)
            .putString("downloaded_sources",sources.toString()).commit()){"Could not register download"}
    }
}
class DownloadService:Service() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var runner:Job?=null
    private var transfer:Job?=null
    private var active:String?=null
    private val manager get()=getSystemService(NotificationManager::class.java)
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onCreate(){super.onCreate();DownloadQueue.init(this)
        manager.createNotificationChannel(NotificationChannel("downloads","Audio downloads",NotificationManager.IMPORTANCE_LOW))}
    private fun notification(title:String,progress:DownloadProgress?=null):Notification {
        val cancel=PendingIntent.getService(this,active?.hashCode() ?: 0,Intent(this,DownloadService::class.java).setAction("cancel").putExtra("id",active),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val open=PendingIntent.getActivity(this,0,Intent(this,`in`.nishantapps.vesper.MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b=Notification.Builder(this,"downloads").setContentIntent(open).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title).setOnlyAlertOnce(true).setOngoing(true)
        if(active!=null)b.addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Cancel",cancel).build())
        val fraction=progress?.fraction
        return b.setProgress(100,((fraction ?: 0f)*100).toInt(),fraction==null).build()
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action=="cancel") {
            val id=intent.getStringExtra("id")
            if(id!=null)DownloadQueue.update(this,DownloadQueue.tasks.value.filterNot{it.id==id})
            if(id==active)transfer?.cancel()
        }
        if(runner?.isActive==true)return START_STICKY
        val n=notification("Preparing downloads")
        if(android.os.Build.VERSION.SDK_INT>=29)startForeground(820,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(820,n)
        runner=scope.launch {
            while(true) {
                val t=DownloadQueue.tasks.value.firstOrNull{it.error==null} ?: break
                active=t.id
                transfer=launch { execute(t) }
                transfer?.join();transfer=null;active=null
            }
            DownloadQueue.progress.value=null
            stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
        }
        return START_STICKY
    }
    private suspend fun execute(t:DownloadTask) {
        var saved:SavedAudio?=null
        var registered=false
        val store=AudioDownloads(this)
        try {
            val done=JSONArray(getSharedPreferences("record_room",MODE_PRIVATE).getString("completed_download_tasks","[]") ?: "[]")
            if((0 until done.length()).any{done.optString(it)==t.id} ||
                (t.source!=null && offlineFile(this,t.source)!=null)) {
                DownloadQueue.update(this,DownloadQueue.tasks.value.filterNot{it.id==t.id});return
            }
            DownloadQueue.progress.value=DownloadProgress(t.title,sourceKey=t.id)
            manager.notify(820,notification(t.title))
            val result=withContext(Dispatchers.IO) {
                val report:(Long,Long?)->Unit={b,total->
                    val p=DownloadProgress(t.title,b,total,t.id)
                    DownloadQueue.progress.value=p;manager.notify(820,notification(t.title,p))
                }
                val audio=when {
                    t.scope!=null -> {
                        if(t.scope!=playbackScope(this@DownloadService))error("Account changed; retry with the original account.")
                        // Retain the existing permitted-file resolver and eligibility checks.
                        val stream=InnerTubeClient(this@DownloadService).resolveAudio(t.uri.removePrefix("yt-track-"),t.quality)
                        if(!stream.canSaveOffline())error("No supported downloadable audio file.")
                        store.download(stream.url,stream.headers,t.title,t.artist,report)
                    }
                    t.uri.startsWith("content://") || t.uri.startsWith("file://")->store.copy(Uri.parse(t.uri),t.title,report)
                    else->store.download(t.uri,progress=report)
                }
                saved=audio
                store.withOfflineCover(audio,t.art).also{saved=it}
            }
            currentCoroutineContext().ensureActive()
            if(t.scope!=null && t.scope!=playbackScope(this))error("Account changed during download.")
            if(DownloadQueue.tasks.value.none{it.id==t.id})return
            DownloadQueue.register(this,t,result);registered=true
            DownloadQueue.update(this,DownloadQueue.tasks.value.filterNot{it.id==t.id})
        } catch(e:CancellationException){throw e}
        catch(e:Exception) {
            val msg="Download failed. Retry when the source is available."
            DownloadQueue.error.value=msg
            DownloadQueue.update(this,DownloadQueue.tasks.value.map{if(it.id==t.id)it.copy(error=msg) else it})
        } finally {
            if(!registered)saved?.let{store.delete(it.id)}
            DownloadQueue.progress.value=null
        }
    }
    override fun onDestroy(){scope.cancel();super.onDestroy()}
    override fun onTimeout(startId:Int,fgsType:Int){scope.cancel();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
}
