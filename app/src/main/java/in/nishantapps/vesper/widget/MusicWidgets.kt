package `in`.nishantapps.vesper.widget

import `in`.nishantapps.vesper.MainActivity
import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.artwork.CoverMemory
import `in`.nishantapps.vesper.playback.LastPlaybackStore
import `in`.nishantapps.vesper.playback.playbackScope
import `in`.nishantapps.vesper.playback.PlaybackService
import `in`.nishantapps.vesper.playback.lyrics.*
import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue
import `in`.nishantapps.vesper.data.catalog.InnerTubeClient
import `in`.nishantapps.vesper.data.catalog.YouTubeWatchEndpoint
import `in`.nishantapps.vesper.ui.player.orderedPlaybackCues
import `in`.nishantapps.vesper.ui.navigation.MiniPlayerStyle
import `in`.nishantapps.vesper.ui.player.PlayerLayout
import `in`.nishantapps.vesper.ui.player.LyricsAppearance
import `in`.nishantapps.vesper.ui.player.LyricAlignment
import `in`.nishantapps.vesper.ui.player.activePlaybackCue
import `in`.nishantapps.vesper.ui.player.activeSungCue
import `in`.nishantapps.vesper.ui.theme.*
import androidx.compose.ui.graphics.toArgb
import android.view.View
import kotlin.math.*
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
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.*

internal data class WidgetTrack(val title:String,val artist:String,val art:String?,val playing:Boolean,
    val position:Long,val duration:Long,val scope:String?,val id:String?,val album:String="",val advancing:Boolean=false) {
    val hasTrack get()=id!=null
    val progress get()=widgetProgress(position,duration)
    companion object { val empty=WidgetTrack("Vesper","Choose a song",null,false,0,0,null,null) }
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
    override fun onDeleted(context:Context,appWidgetIds:IntArray) {
        WidgetUpdates.refreshFromLauncher(context){}
    }
}
class WideMusicWidget:MusicWidgetProvider()

/** Bound controller uses the same session/queue as the full player, including cold restoration. */
class WidgetActionReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val action=intent.action ?: return
        if(action==RETRY_LYRICS) {
            val pending=goAsync()
            WidgetUpdates.retryLyrics(context){pending.finish()}
            return
        }
        if(action==LYRICS) {
            val id=intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,AppWidgetManager.INVALID_APPWIDGET_ID)
            WidgetUpdates.toggleLyrics(context,id)
            return
        }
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
        const val RETRY_LYRICS="in.nishantapps.vesper.widget.RETRY_LYRICS"
        const val LYRICS="in.nishantapps.vesper.widget.LYRICS"
        const val OPEN="in.nishantapps.vesper.widget.OPEN"
    }
}
private fun Context.mainExecutorCompat()=java.util.concurrent.Executor{r->Handler(Looper.getMainLooper()).post(r)}

internal object WidgetUpdates {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val aggregator=LyricsAggregator()
    private var live:WidgetTrack?=null
    private var artKey:Pair<String?,String?>?=null
    private var art:WidgetArt?=null
    private var artworkJob:Job?=null
    private var attemptedAt=0L
    private var lyricKey:LyricLineKey?=null
    private var lyricJob:Job?=null
    private var cues:List<YouTubeTranscriptCue> = emptyList()
    private var credit=""
    private var lyricAttemptedAt:Long?=null
    private var lyricPriority=0
    private var prefsListener:SharedPreferences.OnSharedPreferenceChangeListener?=null
    private val rendered=mutableMapOf<Int,RenderKey>()
    private var backgroundKey:Pair<BackgroundPreferences,WidgetArt?>?=null
    private var background:Bitmap?=null
    private var ticks=false
    private const val LYRICS_OPTION="vesper_widget_lyrics_mode"
    private data class Choice(val presentation:WidgetPresentation,val mode:WidgetLyricsMode,val spacious:Boolean) {
        val lyrics get()=mode!=WidgetLyricsMode.OFF
    }
    private data class RenderKey(val portrait:Choice,val landscape:Choice,val title:String,val artist:String,
        val id:String?,val account:String?,val playing:Boolean,val progress:Int,val art:WidgetArt?,
        val preferences:BackgroundPreferences,val lyric:LyricFrame,val appearance:LyricsAppearance?)
    private data class LyricFrame(val past:String="",val current:String="",val next:String="",val credit:String="")

    fun initialize(context:Context) {
        if(prefsListener!=null)return
        val app=context.applicationContext
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
            if(key==null || key in setOf("player_layout","mini_player_style","background_preferences","lyrics_appearance","connected","revision"))
                scope.launch{runCatching{refresh(app,true)}}
        }
        prefsListener=listener
        app.getSharedPreferences("record_room",Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(listener)
        app.getSharedPreferences("youtube_account",Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(listener)
    }
    fun lyricsChanged(context:Context) {
        scope.launch { runCatching{refresh(context.applicationContext,false)} }
    }
    fun needsLyricTicks()=ticks
    fun publish(context:Context,player:Player,stopped:Boolean=false) {
        val item=player.currentMediaItem
        val md=item?.mediaMetadata
        val remote=item?.mediaId?.startsWith("yt-track-")==true
        val account=if(remote)md?.extras?.getString("vesper.scope") else null
        live=if(item==null || (remote && account!=playbackScope(context)))WidgetTrack.empty
        else WidgetTrack(md?.title?.toString().orEmpty().ifBlank{"Track"}.take(160),md?.artist?.toString().orEmpty().take(160),
            md?.artworkUri?.toString(),!stopped && player.playWhenReady &&
                (player.isPlaying || player.playbackState==Player.STATE_BUFFERING),
            player.currentPosition.coerceAtLeast(0),player.duration.takeIf{it>0} ?: (md?.extras?.getInt("vesper.seconds") ?: 0)*1000L,
            account,item.mediaId,md?.albumTitle?.toString().orEmpty().take(160),!stopped && player.isPlaying)
        runCatching { refresh(context.applicationContext,false) }
    }
    fun detach(){live=null;ticks=false}
    fun refreshFromLauncher(context:Context,done:()->Unit) {
        scope.launch {
            try { refresh(context.applicationContext,true)?.let { withTimeoutOrNull(6500){it.join()} } }
            catch(_:Exception) {}
            finally { done() }
        }
    }
    fun retryLyrics(context:Context,done:()->Unit) {
        lyricAttemptedAt=null
        refreshFromLauncher(context,done)
    }
    fun toggleLyrics(context:Context,id:Int) {
        val app=context.applicationContext
        val manager=AppWidgetManager.getInstance(app)
        if(id !in manager.getAppWidgetIds(ComponentName(app,WideMusicWidget::class.java)))return
        val prefs=app.getSharedPreferences("record_room",Context.MODE_PRIVATE)
        val options=manager.getAppWidgetOptions(id)
        val player=PlayerLayout.decode(prefs.getString("player_layout",null))
        val mode=WidgetLyricsMode.resolve(options.getString(LYRICS_OPTION),player)
        val next=WidgetLyricsMode.next(mode,player)
        manager.updateAppWidgetOptions(id,android.os.Bundle().apply{putString(LYRICS_OPTION,next.name)})
        refreshFromLauncher(app){}
    }
    private fun current(context:Context):WidgetTrack {
        live?.let { return if(it.scope!=null && it.scope!=playbackScope(context))WidgetTrack.empty else it }
        val saved=LastPlaybackStore(context).read() ?: return WidgetTrack.empty
        val t=saved.record.tracks.getOrNull(saved.index) ?: return WidgetTrack.empty
        val origin=t.queueOrigin(saved.record)
        return WidgetTrack(t.title.take(160),(t.artist ?: origin.artist).take(160),t.artUri ?: origin.artUri,
            false,saved.position,t.seconds*1000L,saved.scope.takeIf{t.isRemoteTrack},t.id,origin.title.take(160))
    }
    private fun cancelLyrics() {
        ticks=false
        lyricKey=null
        lyricJob?.cancel();lyricJob=null
        cues=emptyList();credit="";lyricAttemptedAt=null;lyricPriority=0
    }
    private fun updateLyrics(context:Context,track:WidgetTrack,wanted:Boolean) {
        if(!wanted || !track.hasTrack) { cancelLyrics();return }
        val seconds=lyricDurationSeconds(track.duration)
        if(seconds !in 1..3600 && track.scope==null) { cancelLyrics();return }
        val key=LyricLineKey(playbackScope(context),track.id ?: return,seconds)
        val video=track.id.removePrefix("yt-track-").takeIf{track.scope!=null && it.matches(Regex("[A-Za-z0-9_-]{11}"))}
        val query=LyricQuery(video,track.title,track.artist,track.album.takeUnless{it==track.title}.orEmpty(),seconds)
        if(lyricKey!=key){cancelLyrics();lyricKey=key}
        ticks=track.advancing
        fun accept(result:LyricLines) {
            if(lyricKey!=key || playbackScope(context)!=key.scope || result.cues.isEmpty() || result.priority<lyricPriority)return
            cues=orderedPlaybackCues(result.cues)
            credit=result.source
            lyricPriority=result.priority
        }
        SharedLyricLines.get(key)?.let(::accept)
        if(cues.isNotEmpty() || lyricJob?.isActive==true)return
        val now=SystemClock.elapsedRealtime()
        if(lyricAttemptedAt?.let{now-it<60_000L}==true)return
        lyricAttemptedAt=now
        fun receive(result:LyricLines) {
            if(lyricKey!=key || playbackScope(context)!=key.scope)return
            SharedLyricLines.put(key,result)
            accept(result)
            runCatching{refresh(context,false)}
        }
        // Lazy start assigns the job before callbacks can re-enter refresh.
        lyricJob=scope.launch(start=CoroutineStart.LAZY) {
            suspend fun safe(block:suspend ()->Unit) {
                try { block() } catch(e:CancellationException){throw e} catch(_:Exception){}
            }
            try {
                supervisorScope {
                    // Use the exact native lookup and captions paths used by the full player.
                    if(video!=null) {
                        val youtube=InnerTubeClient(context.applicationContext)
                        launch { safe {
                            val page=youtube.nextPage(YouTubeWatchEndpoint(video))
                            val native=page.lyrics?.let{youtube.lyrics(it)}
                            receive(LyricLines(native?.cues.orEmpty(),"YouTube Music",30))
                        } }
                        launch { safe {
                            receive(LyricLines(youtube.transcript(video),"YouTube captions",10))
                        } }
                    }
                    if(query.artist.isNotBlank() && seconds in 1..3600) {
                        launch { safe {
                            receive(LyricLines(lookupSyncedLyrics(query.title,query.artist,seconds),"LRCLIB",25))
                        } }
                        launch { safe {
                            var best:RichLyrics?=null
                            val order=listOf(LyricsSource.BETTER,LyricsSource.PAXSENIX,LyricsSource.LYRICSPLUS,
                                LyricsSource.UNISON,LyricsSource.SIMPMUSIC,LyricsSource.QQ,LyricsSource.KUGOU)
                            fun result(source:LyricsSource,lyrics:RichLyrics?) {
                                if(lyrics==null)return
                                best=bestLyrics(listOfNotNull(best,lyrics),order)
                                best?.let{receive(richLyricLines(it))}
                            }
                            aggregator.lookup(query,LyricsSource.defaults,false,::result)
                            if(best?.hasWordTiming!=true)
                                aggregator.lookup(query,setOf(LyricsSource.LYRICSPLUS),false,::result)
                        } }
                    }
                }
            } finally {
                if(lyricKey==key) {
                    lyricJob=null
                    // Start retry cooldown after the whole lookup finishes, not before.
                    lyricAttemptedAt=SystemClock.elapsedRealtime()
                    runCatching{refresh(context,false)}
                }
            }
        }
        lyricJob?.start()
    }
    private fun lyricFrame(track:WidgetTrack):LyricFrame {
        if(!track.hasTrack)return LyricFrame(current="Choose a song")
        if(cues.isEmpty())return LyricFrame(current=if(lyricJob?.isActive==true)"Loading lyrics…" else "Lyrics unavailable · tap to retry")
        val index=activeSungCue(cues,track.position)
        val anchor=activePlaybackCue(cues,track.position)
        return LyricFrame(cues.getOrNull(if(index>=0)index-1 else anchor)?.text.orEmpty().take(240),
            cues.getOrNull(index)?.text.orEmpty().take(500),
            cues.getOrNull(if(index>=0)index+1 else anchor+1)?.text.orEmpty().take(240),credit)
    }

    private fun refresh(context:Context,force:Boolean):Job? {
        val manager=AppWidgetManager.getInstance(context)
        val ids=manager.getAppWidgetIds(ComponentName(context,WideMusicWidget::class.java))
        if(ids.isEmpty()) {
            artworkJob?.cancel();artworkJob=null;artKey=null;art=null;rendered.clear();background=null;backgroundKey=null;cancelLyrics()
            return null
        }
        rendered.keys.retainAll(ids.toSet())
        val prefs=context.getSharedPreferences("record_room",Context.MODE_PRIVATE)
        val mini=MiniPlayerStyle.decode(prefs.getString("mini_player_style",null))
        val player=PlayerLayout.decode(prefs.getString("player_layout",null))
        val bg=BackgroundPreferences.decode(prefs.getString("background_preferences",null))
        val appearance=LyricsAppearance.decode(prefs.getString("lyrics_appearance",null))
        val choices=ids.associateWith { id ->
            val options=manager.getAppWidgetOptions(id)
            val mode=WidgetLyricsMode.resolve(options.getString(LYRICS_OPTION),player)
            val minW=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,220).coerceAtLeast(1)
            val minH=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,100).coerceAtLeast(1)
            val maxW=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,minW).coerceAtLeast(minW)
            val maxH=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,minH).coerceAtLeast(minH)
            fun choice(w:Int,h:Int):Choice {
                val p=widgetPresentation(w,h,mini,player)
                return Choice(p,if(p.full)mode else WidgetLyricsMode.OFF,h>=280)
            }
            // Android supplies portrait/landscape bounds. Avoid selecting a tall layout
            // from the landscape width paired with portrait height.
            choice(minW,maxH) to choice(maxW,minH)
        }
        val snapshot=current(context)
        val key=snapshot.art to snapshot.scope
        val changed=artKey!=key
        if(changed) { artworkJob?.cancel();artworkJob=null;artKey=key;art=null;attemptedAt=0L }
        updateLyrics(context,snapshot,choices.values.any{it.first.lyrics || it.second.lyrics})
        val bgKey=bg to art
        if(backgroundKey!=bgKey) {
            backgroundKey=bgKey;background=widgetBackground(bg,art?.pigment)
        }
        val frame=lyricFrame(snapshot)
        for((id,pair) in choices) {
            val (portrait,landscape)=pair
            val hasProgress=portrait.presentation.progress || landscape.presentation.progress
            val hasLyrics=portrait.lyrics || landscape.lyrics
            val renderKey=RenderKey(portrait,landscape,snapshot.title,snapshot.artist,snapshot.id,snapshot.scope,snapshot.playing,
                if(hasProgress)snapshot.progress else 0,art,bg,if(hasLyrics)frame else LyricFrame(),appearance.takeIf{hasLyrics})
            if(force || rendered[id]!=renderKey) {
                val ok=runCatching {
                    val pv=views(context,id,portrait,snapshot,frame,appearance)
                    val rv=if(portrait==landscape)pv else RemoteViews(views(context,id,landscape,snapshot,frame,appearance),pv)
                    manager.updateAppWidget(id,rv)
                }.isSuccess
                if(ok)rendered[id]=renderKey
            }
        }
        val uri=snapshot.art ?: return null
        if(art!=null || artworkJob?.isActive==true || (attemptedAt!=0L && SystemClock.elapsedRealtime()-attemptedAt<60_000))return artworkJob
        attemptedAt=SystemClock.elapsedRealtime()
        artworkJob=scope.launch {
            val loaded=try {
                val image=CoverMemory.load(context,uri)
                if(image==null)null else withContext(Dispatchers.Default){makeWidgetArt(image)}
            } catch(e:CancellationException){throw e} catch(_:Exception){null}
            if(artKey==key && loaded!=null && current(context).let{it.art to it.scope}==key) {
                art=loaded;refresh(context,true)
            }
        }
        return artworkJob
    }
    private fun views(context:Context,id:Int,choice:Choice,track:WidgetTrack,frame:LyricFrame,appearance:LyricsAppearance):RemoteViews {
        val p=choice.presentation
        val layout=when(p) {
            WidgetPresentation.TINY->R.layout.widget_tiny
            WidgetPresentation.SQUARE->R.layout.widget_small
            WidgetPresentation.COMPACT->R.layout.widget_compact
            WidgetPresentation.CAPSULE->R.layout.widget_wide
            WidgetPresentation.ARTWORK->R.layout.widget_artwork
            WidgetPresentation.IMMERSIVE->R.layout.widget_immersive
            else->R.layout.widget_full
        }
        val rv=RemoteViews(context.packageName,layout)
        val open=PendingIntent.getActivity(context,710,Intent(context,MainActivity::class.java).setAction(WidgetActionReceiver.OPEN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun button(viewId:Int,action:String,request:Int) {
            rv.setOnClickPendingIntent(viewId,if(track.hasTrack)PendingIntent.getBroadcast(context,request,
                Intent(context,WidgetActionReceiver::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) else open)
        }
        rv.setTextViewText(R.id.widget_title,track.title)
        if(p.artist)rv.setTextViewText(R.id.widget_artist,track.artist)
        background?.let{rv.setImageViewBitmap(R.id.widget_background,it)}
        if(p.artwork) {
            val cover=if(p==WidgetPresentation.VINYL)art?.vinyl else art?.cover
            if(cover!=null)rv.setImageViewBitmap(R.id.widget_art,cover) else rv.setImageViewResource(R.id.widget_art,R.drawable.widget_note)
            rv.setOnClickPendingIntent(R.id.widget_art,open)
        }
        if(p==WidgetPresentation.IMMERSIVE) {
            art?.cover?.let{rv.setImageViewBitmap(R.id.widget_thumbnail,it)}
            rv.setOnClickPendingIntent(R.id.widget_thumbnail,open)
        }
        rv.setImageViewResource(R.id.widget_play,if(track.playing)R.drawable.widget_pause else R.drawable.widget_play)
        rv.setInt(R.id.widget_play,"setColorFilter",art?.accent ?: Color.WHITE)
        rv.setContentDescription(R.id.widget_play,if(track.playing)"Pause" else "Play")
        rv.setOnClickPendingIntent(R.id.widget_root,open)
        rv.setOnClickPendingIntent(R.id.widget_title,open)
        button(R.id.widget_play,WidgetActionReceiver.TOGGLE,711)
        if(p.transport)button(R.id.widget_previous,WidgetActionReceiver.PREVIOUS,712)
        if(p.transport || p==WidgetPresentation.CAPSULE)button(R.id.widget_next,WidgetActionReceiver.NEXT,713)
        if(p.progress) {
            rv.setProgressBar(R.id.widget_progress,100,track.progress,false)
            rv.setOnClickPendingIntent(R.id.widget_progress,open)
        }
        if(p.full) {
            rv.setViewVisibility(R.id.widget_art,if(choice.lyrics)View.GONE else View.VISIBLE)
            rv.setViewVisibility(R.id.widget_lyrics_body,if(choice.lyrics)View.VISIBLE else View.GONE)
            val full=choice.mode==WidgetLyricsMode.FULL
            rv.setViewVisibility(R.id.widget_past,if(full && choice.spacious && frame.past.isNotBlank())View.VISIBLE else View.GONE)
            rv.setViewVisibility(R.id.widget_upcoming,if(full && frame.next.isNotBlank())View.VISIBLE else View.GONE)
            rv.setViewVisibility(R.id.widget_credit,if(choice.spacious && frame.credit.isNotBlank())View.VISIBLE else View.GONE)
            val alignment=when(appearance.alignment) {
                LyricAlignment.START->android.text.Layout.Alignment.ALIGN_NORMAL
                LyricAlignment.END->android.text.Layout.Alignment.ALIGN_OPPOSITE
                else->android.text.Layout.Alignment.ALIGN_CENTER
            }
            // Standard parcelable spans survive the RemoteViews process boundary.
            fun styled(value:String):CharSequence=android.text.SpannableString(value).apply {
                if(isNotEmpty()) {
                    setSpan(android.text.style.TypefaceSpan(appearance.font.androidFamily),0,length,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(android.text.style.AlignmentSpan.Standard(alignment),0,length,
                        android.text.Spanned.SPAN_PARAGRAPH)
                }
            }
            val accent=art?.accent ?: 0xffd8d8ec.toInt()
            val highlight=appearance.highlight.color(androidx.compose.ui.graphics.Color(0xfffcf7f3),
                androidx.compose.ui.graphics.Color(accent)).toArgb()
            rv.setTextColor(R.id.widget_current,highlight)
            rv.setTextViewText(R.id.widget_past,styled(frame.past))
            rv.setTextViewText(R.id.widget_current,styled(frame.current))
            val retry=track.hasTrack && cues.isEmpty() && lyricJob?.isActive!=true
            rv.setOnClickPendingIntent(R.id.widget_current,if(retry)PendingIntent.getBroadcast(context,714,
                Intent(context,WidgetActionReceiver::class.java).setAction(WidgetActionReceiver.RETRY_LYRICS),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) else open)
            rv.setTextViewText(R.id.widget_upcoming,styled(frame.next))
            rv.setTextViewText(R.id.widget_credit,frame.credit)
            rv.setTextViewTextSize(R.id.widget_current,android.util.TypedValue.COMPLEX_UNIT_SP,
                (appearance.size*(if(choice.spacious).76f else .62f)).coerceIn(14f,if(choice.spacious)30f else 24f))
            for(view in listOf(R.id.widget_past,R.id.widget_upcoming))
                rv.setTextViewTextSize(view,android.util.TypedValue.COMPLEX_UNIT_SP,
                    (appearance.size*.414f).coerceIn(10f,16f))
            rv.setInt(R.id.widget_lyrics_toggle,"setColorFilter",if(choice.lyrics)art?.accent ?: 0xffd8d8ec.toInt() else Color.WHITE)
            rv.setContentDescription(R.id.widget_lyrics_toggle,when(choice.mode){
                WidgetLyricsMode.OFF->"Show lyrics"
                WidgetLyricsMode.FOCUS->"Expand lyrics"
                WidgetLyricsMode.FULL->"Hide lyrics"
            })
            val intent=Intent(context,WidgetActionReceiver::class.java).setAction(WidgetActionReceiver.LYRICS)
                .setData(android.net.Uri.parse("vesper-widget://lyrics/$id")).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id)
            rv.setOnClickPendingIntent(R.id.widget_lyrics_toggle,PendingIntent.getBroadcast(context,id,intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        return rv
    }
}

private data class WidgetArt(val cover:Bitmap,val vinyl:Bitmap,val pigment:FluidPigment,val accent:Int)
private fun makeWidgetArt(image:androidx.compose.ui.graphics.ImageBitmap):WidgetArt {
    val source=image.asAndroidBitmap()
    val side=minOf(source.width,source.height)
    val cropped=Bitmap.createBitmap(source,(source.width-side)/2,(source.height-side)/2,side,side)
    val small=Bitmap.createScaledBitmap(cropped,160,160,true)
    val cover=Bitmap.createBitmap(160,160,Bitmap.Config.ARGB_8888)
    val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    paint.shader=BitmapShader(small,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
    Canvas(cover).drawRoundRect(0f,0f,160f,160f,16f,16f,paint)
    val vinyl=Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888)
    val c=Canvas(vinyl)
    paint.shader=null;paint.color=0xff19171c.toInt();c.drawCircle(96f,96f,94f,paint)
    paint.style=Paint.Style.STROKE;paint.strokeWidth=.8f
    for(radius in 46..92 step 4){paint.color=0xff3e3a40.toInt();c.drawCircle(96f,96f,radius.toFloat(),paint)}
    paint.style=Paint.Style.FILL
    c.save();val path=Path().apply{addCircle(96f,96f,42f,Path.Direction.CW)};c.clipPath(path)
    c.drawBitmap(small,null,RectF(54f,54f,138f,138f),paint);c.restore()
    paint.color=0xff17161a.toInt();c.drawCircle(96f,96f,4f,paint)
    val pigment=extractFluidPigment(image)
    return WidgetArt(cover,vinyl,pigment,artworkAccent(pigment).toArgb())
}

/** RemoteViews cannot host the fluid simulation. Static modes use exactly the
 * app's readable colors and angle; liquid modes use a still artwork palette. */
private fun widgetBackground(prefs:BackgroundPreferences,pigment:FluidPigment?):Bitmap {
    val colors=if(!prefs.mode.fluid)staticBackgroundColors(prefs,pigment).map{it.toArgb()}
    else (pigment?.colors?.take(4) ?: listOf(0xff393044.toInt(),0xff242238.toInt()))
        .map{readableBackground(if(prefs.mode==BackgroundMode.DARK_LIQUID)darkLiquidColor(it) else it).toArgb()}+0xff151219.toInt()
    val size=128
    val b=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
    val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    if(colors.size<=1)paint.color=colors.firstOrNull() ?: 0xff151219.toInt()
    else {
        val radians=prefs.angle*PI/180
        val dx=cos(radians).toFloat();val dy=sin(radians).toFloat()
        val extent=(abs(dx)+abs(dy))*size/2
        paint.shader=LinearGradient(size/2f-dx*extent,size/2f-dy*extent,size/2f+dx*extent,size/2f+dy*extent,
            colors.toIntArray(),null,Shader.TileMode.CLAMP)
    }
    Canvas(b).drawRect(0f,0f,size.toFloat(),size.toFloat(),paint)
    return b
}
