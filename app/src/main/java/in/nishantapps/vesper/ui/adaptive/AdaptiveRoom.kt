package `in`.nishantapps.vesper.ui.adaptive

import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.player.PlayerLyrics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Every viewport uses the original full-featured application. The optional
 * second pane is additive; it never substitutes a different catalog or settings
 * route. Movable content keeps the existing sheet and navigation state when
 * folding, resizing or rotating between one and two panes.
 */
@Composable
internal fun AdaptiveRoom(m: RoomModel, standardContent: @Composable () -> Unit) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val mode = configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
    val watch = mode == Configuration.UI_MODE_TYPE_WATCH ||
        remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH) }
    val tv = mode == Configuration.UI_MODE_TYPE_TELEVISION ||
        remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) }
    val latestContent by rememberUpdatedState(standardContent)
    val fullRoom = remember { movableContentOf { latestContent() } }
    BoxWithConstraints(Modifier.fillMaxSize().background(Night)) {
        val outerWidth=maxWidth
        val outerHeight=maxHeight
        val viewport=vesperViewport(outerWidth.value,outerHeight.value,watch,tv)
        val pane=fullRoomPane(outerWidth.value,outerHeight.value,watch,tv,configuration.isScreenRound)
        CompositionLocalProvider(LocalAdaptiveLayout provides pane) {
            if(pane.twoPane) {
                val inset=if(tv)adaptiveHorizontalInset(outerWidth.value,false,true).dp else 0.dp
                Row(Modifier.fillMaxSize().padding(horizontal=inset,vertical=if(tv)12.dp else 0.dp)) {
                    Box(Modifier.weight(1.35f).fillMaxHeight()) { fullRoom() }
                    VerticalDivider(color=Ink.copy(alpha=.10f))
                    Box(Modifier.weight(1f).fillMaxHeight().background(adaptiveBackdrop(m))
                        .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal=16.dp,vertical=12.dp)) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                            verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            AdaptivePlayer(m, compact=false, tv=tv, queue=true, allowLyrics=m.screen!=Screen.PLAYER)
                        }
                    }
                }
            } else if(viewport==VesperViewport.WATCH || pane.verySmall) {
                // The complete application remains available on unusually tiny
                // viewports. A bounded scrollable surface is a compatibility
                // fallback, not a native Wear layout; no actions are removed.
                val scroll=rememberScrollState()
                val coroutine=rememberCoroutineScope()
                val rotary=remember { FocusRequester() }
                val edge=if(configuration.isScreenRound)8.dp else 0.dp
                val density=LocalDensity.current
                val scale=compatibilityDensityScale((outerWidth-edge*2).value)
                val adaptedDensity=Density(density.density*scale,density.fontScale)
                val input=if(watch)Modifier.onRotaryScrollEvent {
                    coroutine.launch { scroll.scrollBy(it.verticalScrollPixels) };true
                }.focusRequester(rotary).focusable() else Modifier
                LaunchedEffect(watch) { if(watch)rotary.requestFocus() }
                Box(Modifier.fillMaxSize().padding(horizontal=edge).then(input).verticalScroll(scroll)) {
                    CompositionLocalProvider(LocalDensity provides adaptedDensity) {
                        Box(Modifier.fillMaxWidth().height(maxOf(440.dp,outerHeight/scale))) { fullRoom() }
                    }
                }
            } else {
                fullRoom()
            }
        }
    }
}

@Composable
private fun adaptiveBackdrop(m: RoomModel): Brush {
    val record=m.currentRecord
    val track=record?.tracks?.getOrNull(m.trackIndex)
    val tones=if(record!=null && track!=null)record.forQueueTrack(track).colors else record?.colors.orEmpty()
    return Brush.linearGradient(listOf(
        (tones.firstOrNull() ?: Night).copy(alpha=1f),
        (tones.getOrNull(1) ?: Night).copy(alpha=1f),
        Night
    ).map { androidx.compose.ui.graphics.lerp(it,Night,.68f) })
}

@Composable
private fun AdaptiveTrackRow(title:String,artist:String,record:Record,tv:Boolean,active:Boolean,onClick:()->Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape=RoundedCornerShape(15.dp)
    Row(Modifier.fillMaxWidth().clip(shape).onFocusChanged{focused=it.isFocused}
        .background(if(focused)Ink.copy(alpha=.20f) else Color.Black.copy(alpha=.23f))
        .border(if(focused)2.dp else .6.dp,if(focused)Color.White else if(active)Accent else Ink.copy(alpha=.10f),shape)
        .clickable(role=Role.Button,onClick=onClick).padding(7.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Cover(record,Modifier.size(if(tv)54.dp else 38.dp).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f)){
            Text(title,color=Ink,fontSize=if(tv)18.sp else 13.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
            Text(artist,color=Muted,fontSize=if(tv)14.sp else 11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        if(active)Icon(RecordIcons.Play,"Current track",Modifier.size(16.dp),tint=Accent)
    }
}

@Composable
private fun AdaptivePlayer(m:RoomModel,compact:Boolean,tv:Boolean,queue:Boolean,allowLyrics:Boolean) {
    val record=m.currentRecord
    val track=record?.tracks?.getOrNull(m.trackIndex)
    var lyrics by rememberSaveable{mutableStateOf(false)}
    val showLyrics=lyrics && allowLyrics && track!=null
    val nativeLoading=track?.let{m.lyricsLoadingFor(it.id)}==true
    val durationReady=m.duration>0 || (track?.seconds ?: 0)>0
    LaunchedEffect(track?.id,showLyrics,m.youtubeAccountRevision) {
        if(showLyrics){m.loadRemotePlaybackContext();m.loadTranscript()}
    }
    LaunchedEffect(track?.id,showLyrics,m.youtubeAccountRevision,nativeLoading,durationReady) {
        if(showLyrics && !nativeLoading && durationReady)m.loadSyncedLyrics()
    }
    LaunchedEffect(track?.id,showLyrics,m.youtubeAccountRevision,durationReady) {
        if(showLyrics && durationReady)m.loadWordLyrics()
    }
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(if(compact)6.dp else 12.dp)) {
        Text("Now playing",color=Muted,fontSize=if(tv)18.sp else 12.sp)
        if(record==null || track==null) {
            Text("Choose a song to start listening.",color=Ink,textAlign=TextAlign.Center)
            return@Column
        }
        val song=record.forQueueTrack(track)
        BoxWithConstraints(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
            val size=minOf(maxWidth * if(compact).72f else .75f,if(compact)120.dp else 300.dp)
            Cover(song,Modifier.size(size).clip(RoundedCornerShape(if(compact)14.dp else 24.dp)),description="Album artwork")
        }
        Text(track.title,color=Ink,fontSize=if(tv)28.sp else if(compact)18.sp else 24.sp,
            maxLines=2,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center,fontWeight=FontWeight.SemiBold)
        Text(track.artist ?: record.artist,color=Muted,fontSize=if(tv)18.sp else 13.sp,textAlign=TextAlign.Center)
        val progress=(m.position.toFloat()/m.duration.coerceAtLeast(1L)).coerceIn(0f,1f)
        var draft by remember(track.id){mutableStateOf<Float?>(null)}
        Slider(value=draft ?: progress,onValueChange={draft=it},
            onValueChangeFinished={draft?.let(m::seek);draft=null},enabled=m.duration>0,
            modifier=Modifier.fillMaxWidth())
        Text("${adaptiveTime(m.position)} / ${adaptiveTime(m.duration)}",color=Muted,fontSize=12.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AdaptiveGlyph(RecordIcons.Previous,"Previous",Modifier.weight(1f),tv,onClick=m::previousSong)
            AdaptiveGlyph(if(m.playing)RecordIcons.Pause else RecordIcons.Play,
                if(m.playing)"Pause" else "Play",Modifier.weight(1f),tv,onClick=m::toggle)
            AdaptiveGlyph(RecordIcons.Next,"Next",Modifier.weight(1f),tv,onClick=m::next)
        }
        AdaptiveAction(if(song.id in m.liked)"Remove from saved" else "Save song",Modifier.fillMaxWidth(),tv,
            active=song.id in m.liked){m.toggleLike(song)}
        if(allowLyrics)AdaptiveAction(if(showLyrics)"Show queue" else "Lyrics",Modifier.fillMaxWidth(),tv){lyrics=!lyrics}
        if(showLyrics) {
            // Existing timed/word lyric renderer, not a duplicate lyrics backend.
            Box(Modifier.fillMaxWidth().height(if(compact)200.dp else 320.dp)){
                PlayerLyrics(m,Modifier.fillMaxSize(),visible=true)
            }
        } else if(queue) {
            Text("Queue",Modifier.fillMaxWidth(),color=Ink,fontSize=if(tv)22.sp else 16.sp)
            // Bound the inline preview on small devices; the same queue remains
            // in the playback engine. Include current and upcoming tracks.
            val start=m.trackIndex.coerceIn(0,record.tracks.lastIndex)
            record.tracks.drop(start).take(if(compact)12 else 40).forEachIndexed { offset,t ->
                AdaptiveTrackRow(t.title,t.artist ?: record.artist,record.forQueueTrack(t),tv,offset==0){
                    m.playQueueIndex(start+offset)
                }
            }
        }
    }
}

private fun adaptiveTime(ms:Long):String {
    val sec=ms.coerceAtLeast(0L)/1000L
    return "${sec/60}:${(sec%60).toString().padStart(2,'0')}"
}

@Composable
private fun AdaptiveAction(label:String,modifier:Modifier=Modifier,tv:Boolean=false,
    active:Boolean=false,enabled:Boolean=true,onClick:()->Unit) {
    AdaptiveButtonSurface(modifier,tv,active,enabled,onClick){
        Text(label,color=if(enabled)Ink else Muted,fontSize=if(tv)17.sp else 12.sp,
            textAlign=TextAlign.Center,maxLines=2,overflow=TextOverflow.Ellipsis)
    }
}

@Composable
private fun AdaptiveGlyph(icon:ImageVector,label:String,modifier:Modifier=Modifier,
    tv:Boolean=false,onClick:()->Unit){
    AdaptiveButtonSurface(modifier,tv,false,true,onClick){
        Icon(icon,label,Modifier.size(if(tv)30.dp else 22.dp),tint=Ink)
    }
}

@Composable
private fun AdaptiveButtonSurface(modifier:Modifier,tv:Boolean,active:Boolean,enabled:Boolean,
    onClick:()->Unit,content:@Composable BoxScope.()->Unit) {
    var focused by remember{mutableStateOf(false)}
    val shape=RoundedCornerShape(18.dp)
    Box(modifier.heightIn(min=if(tv)58.dp else 48.dp).clip(shape)
        .onFocusChanged{focused=it.isFocused}
        .background(if(focused)Ink.copy(alpha=.24f) else if(active)Accent.copy(alpha=.20f) else Color.Black.copy(alpha=.34f))
        .border(if(focused)2.dp else 1.dp,if(focused)Color.White else if(active)Accent else Ink.copy(alpha=.14f),shape)
        .semantics{selected=active}.clickable(enabled=enabled,role=Role.Button,onClick=onClick)
        .padding(horizontal=5.dp,vertical=7.dp),contentAlignment=Alignment.Center,content=content)
}
