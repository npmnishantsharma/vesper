package `in`.nishantapps.vesper.widget

import `in`.nishantapps.vesper.MainActivity
import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.artwork.CoverMemory
import `in`.nishantapps.vesper.playback.LastPlaybackStore
import `in`.nishantapps.vesper.playback.playbackScope
import `in`.nishantapps.vesper.playback.PlaybackService
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.*
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.graphics.ColorUtils
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.palette.graphics.Palette
import kotlinx.coroutines.*

internal enum class WidgetSize { SMALL, WIDE, LARGE }
internal data class WidgetTrack(val title:String,val artist:String,val art:String?,val playing:Boolean,
    val progress:Int,val scope:String?,val hasTrack:Boolean=true) {
    companion object { val empty=WidgetTrack("Vesper","Choose a song",null,false,0,null,false) }
}

internal fun widgetProgress(position:Long,duration:Long):Int =
    if(duration<=0L)0 else ((position.coerceIn(0L,duration).toDouble()/duration)*100).toInt()

/** All launcher content is read-only metadata, a small bitmap, and explicit immutable actions. */
abstract class MusicWidgetProvider:AppWidgetProvider() {
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray) {
        val pending=goAsync()
        WidgetUpdates.refreshFromLauncher(context) {
            pending.finish()
        }
    }
    override fun onAppWidgetOptionsChanged(context:Context,manager:AppWidgetManager,id:Int,newOptions:android.os.Bundle) {
        onUpdate(context,manager,intArrayOf(id))
    }
}
class SmallMusicWidget:MusicWidgetProvider()
class WideMusicWidget:MusicWidgetProvider()
class LargeMusicWidget:MusicWidgetProvider()

/** Bound controller uses the same session/queue as the full player, including cold restoration. */
class WidgetActionReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val action=intent.action ?: return
        if(action !in setOf(TOGGLE,PREVIOUS,NEXT))return
        val app=context.applicationContext
        val pending=goAsync()
        val handler=Handler(Looper.getMainLooper())
        val future=try { MediaController.Builder(app,SessionToken(app,ComponentName(app,PlaybackService::class.java))).buildAsync() }
            catch(_:Exception){pending.finish();return}
        var finished=false
        fun finish() {
            if(finished)return
            finished=true
            MediaController.releaseFuture(future)
            pending.finish()
        }
        val timeout=Runnable{finish()}
        handler.postDelayed(timeout,8000L)
        future.addListener({
            if(!finished) {
                try {
                    val c=future.get()
                    val item=c.currentMediaItem
                    if(item==null) {
                        // No restored queue: do not start playback of an arbitrary song.
                    } else if(!item.mediaId.startsWith("yt-track-") ||
                        item.mediaMetadata.extras?.getString("vesper.scope")==playbackScope(app)) {
                        when(action) {
                            TOGGLE -> if(c.playWhenReady && (c.isPlaying || c.playbackState==Player.STATE_BUFFERING))c.pause()
                            else {
                                if(c.playbackState==Player.STATE_ENDED)c.seekTo(0)
                                if(c.playbackState==Player.STATE_IDLE)c.prepare()
                                c.play()
                            }
                            PREVIOUS -> if(c.currentPosition>3000L || !c.hasPreviousMediaItem())c.seekTo(0) else c.seekToPreviousMediaItem()
                            NEXT -> {
                                if(c.hasNextMediaItem())c.seekToNextMediaItem() else c.seekTo(0,0)
                                if(c.playbackState==Player.STATE_IDLE){c.prepare();c.play()}
                            }
                        }
                    }
                } catch(_:Exception) {} finally {
                    handler.removeCallbacks(timeout)
                    finish()
                }
            }
        },app.mainExecutorCompat())
    }
    companion object {
        const val TOGGLE="in.nishantapps.vesper.widget.TOGGLE"
        const val PREVIOUS="in.nishantapps.vesper.widget.PREVIOUS"
        const val NEXT="in.nishantapps.vesper.widget.NEXT"
        const val OPEN="in.nishantapps.vesper.widget.OPEN"
    }
}
private fun Context.mainExecutorCompat()=java.util.concurrent.Executor{r->Handler(Looper.getMainLooper()).post(r)}

internal object WidgetUpdates {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private data class Target(val size:WidgetSize,val receiver:Class<out MusicWidgetProvider>,val layout:Int)
    private val targets=listOf(Target(WidgetSize.SMALL,SmallMusicWidget::class.java,R.layout.widget_small),
        Target(WidgetSize.WIDE,WideMusicWidget::class.java,R.layout.widget_wide),
        Target(WidgetSize.LARGE,LargeMusicWidget::class.java,R.layout.widget_large))
    private var live:WidgetTrack?=null
    private var lastRendered:WidgetTrack?=null
    private var artKey:Pair<String?,String?>?=null
    private var art:WidgetArt?=null
    private var artworkJob:Job?=null
    private var attemptedAt=0L

    fun publish(context:Context,player:Player,stopped:Boolean=false) {
        val item=player.currentMediaItem
        val md=item?.mediaMetadata
        val account=if(item?.mediaId?.startsWith("yt-track-")==true)md?.extras?.getString("vesper.scope") else null
        live=if(item==null || (item.mediaId.startsWith("yt-track-") && account!=playbackScope(context)))WidgetTrack.empty
        else WidgetTrack(md?.title?.toString().orEmpty().ifBlank{"Track"}.take(160),md?.artist?.toString().orEmpty().take(160),
            md?.artworkUri?.toString(),!stopped && player.playWhenReady &&
                (player.isPlaying || player.playbackState==Player.STATE_BUFFERING),
            widgetProgress(player.currentPosition,player.duration.takeIf{it>0} ?: (md?.extras?.getInt("vesper.seconds") ?: 0)*1000L),account)
        runCatching { refresh(context.applicationContext,false) }
    }
    fun detach(){live=null}
    fun refreshFromLauncher(context:Context,done:()->Unit) {
        scope.launch {
            try { refresh(context.applicationContext,true)?.let { withTimeoutOrNull(6500){it.join()} } }
            catch(_:Exception) {}
            finally { done() }
        }
    }
    private fun current(context:Context):WidgetTrack {
        live?.let { return if(it.scope!=null && it.scope!=playbackScope(context))WidgetTrack.empty else it }
        val saved=LastPlaybackStore(context).read() ?: return WidgetTrack.empty
        val t=saved.record.tracks.getOrNull(saved.index) ?: return WidgetTrack.empty
        val origin=t.queueOrigin(saved.record)
        return WidgetTrack(t.title.take(160),(t.artist ?: origin.artist).take(160),t.artUri ?: origin.artUri,
            false,widgetProgress(saved.position,t.seconds*1000L),saved.scope.takeIf{t.isRemoteTrack})
    }
    private fun refresh(context:Context,force:Boolean):Job? {
        val manager=AppWidgetManager.getInstance(context)
        val installed=targets.mapNotNull { target ->
            manager.getAppWidgetIds(ComponentName(context,target.receiver)).takeIf{it.isNotEmpty()}?.let{target to it}
        }
        if(installed.isEmpty()) {
            artworkJob?.cancel();artworkJob=null;artKey=null;art=null;lastRendered=null
            return null
        }
        val snapshot=current(context)
        val key=snapshot.art to snapshot.scope
        val changed=artKey!=key
        if(changed) { artworkJob?.cancel();artworkJob=null;artKey=key;art=null;attemptedAt=0L }
        if(force || changed || lastRendered!=snapshot) {
            for((target,ids) in installed) {
                if(force || changed || target.size==WidgetSize.LARGE || lastRendered?.copy(progress=snapshot.progress)!=snapshot)
                    runCatching { manager.updateAppWidget(ids,views(context,target,snapshot,art)) }
            }
            lastRendered=snapshot
        }
        val uri=snapshot.art ?: return null
        if(art!=null || artworkJob?.isActive==true || (attemptedAt!=0L && SystemClock.elapsedRealtime()-attemptedAt<60_000))return artworkJob
        attemptedAt=SystemClock.elapsedRealtime()
        artworkJob=scope.launch {
            val loaded=runCatching {
                val image=CoverMemory.load(context,uri)?.asAndroidBitmap() ?: return@runCatching null
                withContext(Dispatchers.Default){ makeWidgetArt(image) }
            }.getOrNull()
            if(artKey==key && loaded!=null && current(context).let{it.art to it.scope}==key) {
                art=loaded
                refresh(context,true)
            }
        }
        return artworkJob
    }
    private fun views(context:Context,target:Target,track:WidgetTrack,art:WidgetArt?):RemoteViews {
        val rv=RemoteViews(context.packageName,target.layout)
        val open=PendingIntent.getActivity(context,710,Intent(context,MainActivity::class.java).setAction(WidgetActionReceiver.OPEN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun button(id:Int,action:String,request:Int) {
            rv.setOnClickPendingIntent(id,if(track.hasTrack)PendingIntent.getBroadcast(context,request,
                Intent(context,WidgetActionReceiver::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) else open)
        }
        rv.setTextViewText(R.id.widget_title,track.title)
        if(target.size!=WidgetSize.SMALL)rv.setTextViewText(R.id.widget_artist,track.artist)
        if(art!=null) {
            rv.setImageViewBitmap(R.id.widget_art,art.cover)
            rv.setImageViewBitmap(R.id.widget_background,if(target.size==WidgetSize.WIDE)art.wide else art.square)
            rv.setInt(R.id.widget_play,"setColorFilter",art.accent)
        } else {
            rv.setImageViewResource(R.id.widget_art,R.drawable.widget_note)
            rv.setImageViewResource(R.id.widget_background,0)
            rv.setInt(R.id.widget_play,"setColorFilter",Color.WHITE)
        }
        rv.setImageViewResource(R.id.widget_play,if(track.playing)R.drawable.widget_pause else R.drawable.widget_play)
        rv.setContentDescription(R.id.widget_play,if(track.playing)"Pause" else "Play")
        rv.setOnClickPendingIntent(R.id.widget_root,open)
        rv.setOnClickPendingIntent(R.id.widget_art,open)
        rv.setOnClickPendingIntent(R.id.widget_title,open)
        button(R.id.widget_play,WidgetActionReceiver.TOGGLE,711)
        if(target.size!=WidgetSize.SMALL) {
            button(R.id.widget_previous,WidgetActionReceiver.PREVIOUS,712)
            button(R.id.widget_next,WidgetActionReceiver.NEXT,713)
        }
        if(target.size==WidgetSize.LARGE)rv.setProgressBar(R.id.widget_progress,100,track.progress,false)
        return rv
    }
}

private data class WidgetArt(val cover:Bitmap,val square:Bitmap,val wide:Bitmap,val accent:Int)
private fun makeWidgetArt(source:Bitmap):WidgetArt {
    val side=minOf(source.width,source.height)
    val cropped=Bitmap.createBitmap(source,(source.width-side)/2,(source.height-side)/2,side,side)
    val small=Bitmap.createScaledBitmap(cropped,192,192,true)
    val cover=Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888)
    val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    paint.shader=BitmapShader(small,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
    Canvas(cover).drawRoundRect(0f,0f,192f,192f,18f,18f,paint)
    val palette=Palette.from(small).maximumColorCount(8).generate()
    val hue=palette.getVibrantColor(palette.getDominantColor(0xff71657d.toInt()))
    val dark=ColorUtils.blendARGB(hue,0xff141118.toInt(),.72f)
    val accent=ColorUtils.blendARGB(hue,Color.WHITE,.66f)
    fun bg(w:Int,h:Int):Bitmap {
        val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { shader=LinearGradient(0f,0f,w*.6f,h.toFloat(),
            intArrayOf(dark,ColorUtils.blendARGB(dark,Color.BLACK,.37f),0xff151219.toInt()),null,Shader.TileMode.CLAMP) }
        val c=Canvas(bitmap);val radius=minOf(w,h)*.10f
        c.drawRoundRect(0f,0f,w.toFloat(),h.toFloat(),radius,radius,p)
        p.shader=null;p.color=0x40ffffff;p.style=Paint.Style.STROKE;p.strokeWidth=1f
        c.drawRoundRect(1f,1f,w-1f,h-1f,radius,radius,p)
        return bitmap
    }
    return WidgetArt(cover,bg(240,240),bg(320,132),accent)
}
