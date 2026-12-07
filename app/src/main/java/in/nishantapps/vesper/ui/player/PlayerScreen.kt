package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.playback.*
import `in`.nishantapps.vesper.ui.components.*

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.*

/** A single fixed player layout. The same vinyl instance moves between both modes. */
@Composable
internal fun PlayerScreen(m:RoomModel,chooseCover:(Record)->Unit,more:(String)->Unit) {
    var lyricsMode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val record=m.currentRecord ?: return
    val track=record.tracks.getOrNull(m.trackIndex) ?: return
    val r=record.forQueueTrack(track)
    LaunchedEffect(track.id,m.youtubeAccountRevision,lyricsMode) {
        if(r.remoteKind!=null) {
            m.loadRemotePlaybackContext()
            if(lyricsMode) m.loadTranscript()
        }
    }
    val nativeLoading=m.lyricsLoadingFor(track.id)
    val durationReady=m.duration>0 || track.seconds>0
    LaunchedEffect(lyricsMode,track.id,m.youtubeAccountRevision,nativeLoading,durationReady) {
        if(lyricsMode && !nativeLoading && durationReady) m.loadSyncedLyrics()
    }
    LaunchedEffect(lyricsMode,track.id,m.youtubeAccountRevision,durationReady) {
        if(lyricsMode && durationReady)m.loadWordLyrics()
        else m.cancelWordLyricsLookup()
    }
    DisposableEffect(Unit) { onDispose { m.cancelWordLyricsLookup() } }
    BackHandler(lyricsMode && m.screen==Screen.PLAYER) { lyricsMode=false }
    val transition=updateTransition(lyricsMode,label="vinyl to lyrics")
    val progress by transition.animateFloat(transitionSpec={tween(460,easing=FastOutSlowInEasing)},label="player layout") { if(it)1f else 0f }
    val fraction=(m.position.toFloat()/m.duration.coerceAtLeast(1)).coerceIn(0f,1f)
    val smooth by animateFloatAsState(fraction,tween(180,easing=LinearEasing),label="progress")
    val seek by rememberUpdatedState<(Float)->Unit>(m::seek)
    Column(Modifier.fillMaxSize().padding(horizontal=20.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(48.dp)) {
            GlassIcon(if(lyricsMode)RecordIcons.Close else RecordIcons.Down,if(lyricsMode)"Close lyrics" else "Minimize player",
                Modifier.align(Alignment.CenterStart),size=42) {
                if(lyricsMode) lyricsMode=false else m.back()
            }
            GlassIcon(RecordIcons.More,"Song options",Modifier.align(Alignment.CenterEnd),size=42) { m.openSongMenu(record,track) }
        }
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            val metadataHeight=86.dp.coerceAtMost(maxHeight*.32f)
            val largeSize=minOf(336.dp,maxWidth,(maxHeight-metadataHeight-12.dp).coerceAtLeast(1.dp))
            val smallSize=minOf(78.dp,maxWidth*.26f,(maxHeight*.32f).coerceAtLeast(1.dp))
            val smallRow=maxOf(smallSize,66.dp).coerceAtMost(maxHeight)
            fun between(a:Dp,b:Dp)=a+(b-a)*progress
            val discSize=between(largeSize,smallSize)
            val largeY=((maxHeight-metadataHeight-largeSize)/2).coerceAtLeast(0.dp)
            val discX=between((maxWidth-largeSize)/2,0.dp)
            val discY=between(largeY,(smallRow-smallSize)/2)
            val infoX=between(0.dp,smallSize+12.dp)
            val infoY=between(maxHeight-metadataHeight,0.dp)
            val infoHeight=between(metadataHeight,smallRow)
            val infoWidth=(maxWidth-infoX).coerceAtLeast(1.dp)
            // Reveal just the lyric viewport from below. No full-screen crossfade or scroll.
            transition.AnimatedVisibility(visible={it},modifier=Modifier.fillMaxSize().padding(top=smallRow+8.dp),
                enter=slideInVertically(tween(460,easing=FastOutSlowInEasing)){it}+fadeIn(tween(300,delayMillis=90)),
                exit=slideOutVertically(tween(380,easing=FastOutSlowInEasing)){it}+fadeOut(tween(220))) {
                PlayerLyrics(m,Modifier.fillMaxSize(),visible=lyricsMode)
            }
            // Keep this node mounted (and its rotation state intact) throughout the transition.
            Box(Modifier.offset(x=discX,y=discY).size(discSize),contentAlignment=Alignment.Center) {
                Vinyl(r,m.playing,Modifier.fillMaxSize(.965f),glow=true)
                val wheelAccent=Accent
                Canvas(Modifier.fillMaxSize().semantics {
                    progressBarRangeInfo=ProgressBarRangeInfo(fraction,0f..1f)
                    contentDescription="Playback position"
                    setProgress{seek(it);true}
                }.pointerInput(Unit){
                    fun pos(p:Offset):Float {
                        val a=atan2((p.y-size.height/2f).toDouble(),(p.x-size.width/2f).toDouble())
                        return (((a+PI/2+2*PI)%(2*PI))/(2*PI)).toFloat()
                    }
                    detectDragGestures(onDragStart={seek(pos(it))}) { change,_->change.consume();seek(pos(change.position))}
                }.pointerInput(Unit) {
                    detectTapGestures { p->
                        if(hypot(p.x-size.width/2f,p.y-size.height/2f)>=size.width*.32f) {
                            val a=atan2((p.y-size.height/2f).toDouble(),(p.x-size.width/2f).toDouble())
                            seek((((a+PI/2+2*PI)%(2*PI))/(2*PI)).toFloat())
                        }
                    }
                }) {
                    val radius=(size.minDimension/2-5.dp.toPx()).coerceAtLeast(0f)
                    val origin=Offset(center.x-radius,center.y-radius)
                    val ring=Size(radius*2,radius*2)
                    val stroke=(2.6f-progress*.9f).dp.toPx()
                    drawCircle(Ink.copy(alpha=.17f),radius,style=Stroke(stroke))
                    drawArc(wheelAccent,-90f,smooth*360f,false,origin,ring,style=Stroke(stroke,cap=StrokeCap.Round))
                    val angle=(smooth*2*PI-PI/2).toFloat()
                    val knob=Offset(center.x+radius*cos(angle),center.y+radius*sin(angle))
                    val knobRadius=(7f-progress*4f).dp.toPx()
                    drawCircle(wheelAccent.copy(alpha=.85f),knobRadius,knob)
                    drawCircle(Ink.copy(alpha=.78f),knobRadius,knob,style=Stroke(.9.dp.toPx()))
                }
            }
            // Fade metadata briefly while its path crosses the moving disc.
            val infoAlpha=(abs(progress-.5f)*3.3f-.35f).coerceIn(0f,1f)
            Row(Modifier.offset(x=infoX,y=infoY).width(infoWidth).height(infoHeight)
                .graphicsLayer { alpha=infoAlpha },
                verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end=8.dp)) {
                    Text(track.title,color=Ink,fontSize=(36f-19f*progress).sp,
                        fontWeight=if(lyricsMode)FontWeight.SemiBold else FontWeight.Light,
                        letterSpacing=(-1.6f*(1f-progress)).sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(r.artist,color=Muted,fontSize=(17f-4f*progress).sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                val song=SongMenuTarget(record,track).song
                GlassIcon(if(song.id in m.liked)RecordIcons.HeartFilled else RecordIcons.Heart,
                    if(song.id in m.liked)"Remove saved song" else "Save song",size=42,selected=song.id in m.liked){m.toggleLike(song)}
            }
        }
        // Common fixed controls in both modes; the wheel is the seek control.
        Row(Modifier.fillMaxWidth().height(26.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.Center) {
            Text("${time(m.position)}  /  ${time(m.duration)}",fontSize=12.sp,color=Accent)
        }
        if(m.remotePlaybackError!=null) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(m.remotePlaybackError.orEmpty(),Modifier.weight(1f),fontSize=11.sp,color=Accent,maxLines=1,overflow=TextOverflow.Ellipsis)
                TextButton(onClick=m::retryNativePlayback) { Text("Retry") }
            }
        }
        Row(Modifier.fillMaxWidth().height(68.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=m::toggleShuffle){Icon(RecordIcons.Shuffle,if(m.shuffle)"Shuffle on" else "Shuffle off",tint=if(m.shuffle)Accent else Ink)}
            IconButton(onClick=m::previous){Icon(RecordIcons.Previous,"Previous",Modifier.size(29.dp),tint=Ink)}
            GlassIcon(if(m.playing||m.buffering)RecordIcons.Pause else RecordIcons.Play,
                if(m.playing||m.buffering)"Pause" else "Play",size=64,selected=m.playing||m.buffering,onClick=m::toggle)
            IconButton(onClick=m::next){Icon(RecordIcons.Next,"Next",Modifier.size(29.dp),tint=Ink)}
            IconButton(onClick=m::toggleRepeat){Icon(if(m.repeatOne)RecordIcons.RepeatOne else RecordIcons.Repeat,
                if(m.repeatOne)"Repeat one" else if(m.repeat)"Repeat all" else "Repeat off",tint=if(m.repeat)Accent else Ink)}
        }
        Row(Modifier.fillMaxWidth().height(56.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.SpaceEvenly) {
            GlassIcon(RecordIcons.Lyrics,if(lyricsMode)"Close lyrics" else "Lyrics",selected=lyricsMode,size=44){lyricsMode=!lyricsMode}
            GlassIcon(RecordIcons.Album,"Vinyl player",selected=!lyricsMode,size=44){lyricsMode=false}
            GlassIcon(RecordIcons.Queue,"Queue",size=44){m.loadRemotePlaybackContext();more("Queue")}
        }
        Spacer(Modifier.height(8.dp))
    }
}
