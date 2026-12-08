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

/** Shared controls and lyrics transition; only artwork and seeking presentation vary. */
@Composable
internal fun PlayerScreen(m:RoomModel,chooseCover:(Record)->Unit,more:(String)->Unit) {
    var lyricsMode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val record=m.currentRecord ?: return
    val track=record.tracks.getOrNull(m.trackIndex) ?: return
    val r=record.forQueueTrack(track)
    val layout=m.playerLayout
    val vinyl=layout==PlayerLayout.VINYL
    val immersive=layout==PlayerLayout.IMMERSIVE
    val wantsLyrics=(lyricsMode || immersive) && m.screen==Screen.PLAYER
    LaunchedEffect(track.id,m.youtubeAccountRevision,wantsLyrics) {
        if(r.remoteKind!=null) {
            m.loadRemotePlaybackContext()
            if(wantsLyrics) m.loadTranscript()
        }
    }
    val nativeLoading=m.lyricsLoadingFor(track.id)
    val durationReady=m.duration>0 || track.seconds>0
    LaunchedEffect(wantsLyrics,track.id,m.youtubeAccountRevision,nativeLoading,durationReady) {
        if(wantsLyrics && !nativeLoading && durationReady) m.loadSyncedLyrics()
    }
    LaunchedEffect(wantsLyrics,track.id,m.youtubeAccountRevision,durationReady) {
        if(wantsLyrics && durationReady)m.loadWordLyrics()
        else m.cancelWordLyricsLookup()
    }
    DisposableEffect(Unit) { onDispose { m.cancelWordLyricsLookup() } }
    BackHandler(lyricsMode && m.screen==Screen.PLAYER) { lyricsMode=false }
    val transition=updateTransition(lyricsMode,label="artwork to lyrics")
    val progress by transition.animateFloat(transitionSpec={tween(460,easing=FastOutSlowInEasing)},label="player layout") { if(it)1f else 0f }
    val fraction=(m.position.toFloat()/m.duration.coerceAtLeast(1)).coerceIn(0f,1f)
    val smooth by animateFloatAsState(fraction,tween(180,easing=LinearEasing),label="progress")
    val seek by rememberUpdatedState<(Float)->Unit>(m::seek)
    Column(Modifier.fillMaxSize().padding(horizontal=20.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(48.dp)) {
            GlassIcon(if(lyricsMode)RecordIcons.Close else RecordIcons.Down,if(lyricsMode)"Close lyrics" else "Minimize player",
                Modifier.align(Alignment.CenterStart),size=42,themed=!vinyl) {
                if(lyricsMode) lyricsMode=false else m.back()
            }
            GlassIcon(RecordIcons.More,"Song options",Modifier.align(Alignment.CenterEnd),size=42,themed=!vinyl) { m.openSongMenu(record,track) }
        }
        Spacer(Modifier.height(8.dp))
        if(immersive) {
            Column(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                PlayerLyrics(m,Modifier.weight(1f).fillMaxWidth(),visible=wantsLyrics,focused=!lyricsMode,immersive=true,
                    onExpand={lyricsMode=true})
                Row(Modifier.fillMaxWidth().height(76.dp).glass(22,.95f)
                    .background(Brush.horizontalGradient(listOf(Accent.copy(alpha=.11f),Accent.copy(alpha=.025f))))
                    .padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Cover(r,Modifier.size(60.dp).clip(RoundedCornerShape(14.dp)),description="Album artwork")
                    Column(Modifier.weight(1f).padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text(track.title,color=Ink,fontSize=23.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(track.artist ?: r.artist,color=Muted,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    val song=SongMenuTarget(record,track).song
                    GlassIcon(if(song.id in m.liked)RecordIcons.HeartFilled else RecordIcons.Heart,
                        if(song.id in m.liked)"Remove saved song" else "Save song",size=42,selected=song.id in m.liked,themed=!vinyl){m.toggleLike(song)}
                }
            }
        } else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            val metadataHeight=86.dp.coerceAtMost(maxHeight*.32f)
            val largeSize=minOf(336.dp,maxWidth,(maxHeight-metadataHeight-12.dp).coerceAtLeast(1.dp))
            val smallSize=minOf(78.dp,maxWidth*.26f,(maxHeight*.32f).coerceAtLeast(1.dp))
            val smallRow=maxOf(smallSize,66.dp).coerceAtMost(maxHeight)
            fun between(a:Dp,b:Dp)=a+(b-a)*progress
            val artworkWidth=between(largeSize,smallSize)
            val artworkHeight=artworkWidth
            val largeY=((maxHeight-metadataHeight-largeSize)/2).coerceAtLeast(0.dp)
            val discX=between((maxWidth-largeSize)/2,0.dp)
            val discY=between(largeY,(smallRow-smallSize)/2)
            val infoX=between(0.dp,smallSize+12.dp)
            val infoY=between((maxHeight-metadataHeight).coerceAtLeast(0.dp),0.dp)
            val infoHeight=between(metadataHeight,smallRow)
            val infoWidth=(maxWidth-infoX).coerceAtLeast(1.dp)
            // Reveal just the lyric viewport from below. No full-screen crossfade or scroll.
            transition.AnimatedVisibility(visible={it},modifier=Modifier.fillMaxSize().padding(top=smallRow+8.dp),
                enter=slideInVertically(tween(460,easing=FastOutSlowInEasing)){it}+fadeIn(tween(300,delayMillis=90)),
                exit=slideOutVertically(tween(380,easing=FastOutSlowInEasing)){it}+fadeOut(tween(220))) {
                PlayerLyrics(m,Modifier.fillMaxSize(),visible=lyricsMode)
            }
            // Keep this node mounted (and its rotation state intact) throughout the transition.
            Box(Modifier.offset(x=discX,y=discY).size(artworkWidth,artworkHeight),contentAlignment=Alignment.Center) {
                if(vinyl) {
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
                } else {
                    val corner=between(22.dp,12.dp)
                    val shape=RoundedCornerShape(corner)
                    Box(Modifier.fillMaxSize().shadow(8.dp*(1f-progress),shape,clip=false).clip(shape)) {
                        Cover(r,Modifier.fillMaxSize(),description="Album artwork")
                    }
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
                    if(song.id in m.liked)"Remove saved song" else "Save song",size=42,selected=song.id in m.liked,themed=!vinyl){m.toggleLike(song)}
            }
        }
        // Keep the original circular seek wheel for Vinyl; other layouts use a linear seek bar.
        if(!vinyl) {
            var dragging by remember(track.id){mutableStateOf(false)}
            var draft by remember(track.id){mutableFloatStateOf(0f)}
            LiquidGlassSeekBar(value=if(dragging)draft else smooth,onValueChange={dragging=true;draft=it},
                onValueChangeFinished={if(dragging)seek(draft);dragging=false},
                enabled=m.duration>0,modifier=Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().height(22.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.SpaceBetween) {
                Text(time(if(dragging)(draft*m.duration).toLong() else m.position),fontSize=12.sp,color=Muted)
                Text(time(m.duration),fontSize=12.sp,color=Muted)
            }
        } else Row(Modifier.fillMaxWidth().height(26.dp),verticalAlignment=Alignment.CenterVertically,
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
            if(vinyl) {
                IconButton(onClick=m::toggleShuffle){Icon(RecordIcons.Shuffle,if(m.shuffle)"Shuffle on" else "Shuffle off",tint=if(m.shuffle)Accent else Ink)}
                IconButton(onClick=m::previous){Icon(RecordIcons.Previous,"Previous",Modifier.size(29.dp),tint=Ink)}
            } else {
                GlassIcon(RecordIcons.Shuffle,if(m.shuffle)"Shuffle on" else "Shuffle off",size=42,
                    selected=m.shuffle,themed=true,onClick=m::toggleShuffle)
                GlassIcon(RecordIcons.Previous,"Previous",size=48,glyphSize=27,themed=true,onClick=m::previous)
            }
            GlassIcon(if(m.playing||m.buffering)RecordIcons.Pause else RecordIcons.Play,
                if(m.playing||m.buffering)"Pause" else "Play",size=64,selected=m.playing||m.buffering,themed=!vinyl,onClick=m::toggle)
            if(vinyl) {
                IconButton(onClick=m::next){Icon(RecordIcons.Next,"Next",Modifier.size(29.dp),tint=Ink)}
                IconButton(onClick=m::toggleRepeat){Icon(if(m.repeatOne)RecordIcons.RepeatOne else RecordIcons.Repeat,
                    if(m.repeatOne)"Repeat one" else if(m.repeat)"Repeat all" else "Repeat off",tint=if(m.repeat)Accent else Ink)}
            } else {
                GlassIcon(RecordIcons.Next,"Next",size=48,glyphSize=27,themed=true,onClick=m::next)
                GlassIcon(if(m.repeatOne)RecordIcons.RepeatOne else RecordIcons.Repeat,
                    if(m.repeatOne)"Repeat one" else if(m.repeat)"Repeat all" else "Repeat off",size=42,
                    selected=m.repeat,themed=true,onClick=m::toggleRepeat)
            }
        }
        Row(Modifier.fillMaxWidth().height(56.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.SpaceEvenly) {
            GlassIcon(RecordIcons.Lyrics,if(lyricsMode)"Close lyrics" else if(immersive)"Expand lyrics" else "Lyrics",selected=lyricsMode,size=44,themed=!vinyl){lyricsMode=!lyricsMode}
            GlassIcon(RecordIcons.Album,if(vinyl)"Vinyl player" else if(immersive)"Current lyric" else "Artwork player",selected=!lyricsMode,size=44,themed=!vinyl){lyricsMode=false}
            GlassIcon(RecordIcons.Queue,"Queue",size=44,themed=!vinyl){m.loadRemotePlaybackContext();more("Queue")}
        }
        Spacer(Modifier.height(8.dp))
    }
}
