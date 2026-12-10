package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.playback.*
import `in`.nishantapps.vesper.playback.insights.ShuffleChoice
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.adaptive.LocalAdaptiveLayout
import `in`.nishantapps.vesper.ui.onboarding.*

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
internal fun PlayerScreen(m:RoomModel,chooseCover:(Record)->Unit,more:(String)->Unit,artHandoff:Modifier=Modifier,metadataHandoff:Modifier=Modifier) {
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
    // Local scrub preview: no repeated network seeks while turning the record.
    var ringDraft by remember(track.id){mutableStateOf<Float?>(null)}
    var ringRotation by remember(track.id){mutableFloatStateOf(0f)}
    var ringStartRotation by remember(track.id){mutableFloatStateOf(0f)}
    val previewRing:(Float)->Unit={ value ->
        if(ringDraft==null)ringStartRotation=ringRotation
        ringRotation+=vinylSeekDelta(ringDraft ?: fraction,value)
        ringDraft=value
    }
    val commitRing:(Float)->Unit={ value ->
        seek(value)
        ringDraft=null
    }
    val cancelRing:()->Unit={
        ringRotation=ringStartRotation
        ringDraft=null
    }

    val gestures=m.playerGestures
    val swipeDirections=remember { setOf(PlayerGesture.NEXT,PlayerGesture.PREVIOUS,PlayerGesture.MINIMIZE) }
    var motion by remember { mutableStateOf(Offset.Zero) }
    var minimizing by remember { mutableStateOf(false) }
    val motionX by animateFloatAsState(motion.x,if(motion.x!=0f)snap() else spring(dampingRatio=.8f,stiffness=Spring.StiffnessMedium),label="player swipe x")
    val motionY by animateFloatAsState(motion.y,if(motion.y!=0f)snap() else spring(dampingRatio=.8f,stiffness=Spring.StiffnessMedium),label="player swipe y")
    var direction by remember { mutableIntStateOf(1) }
    LaunchedEffect(m.screen) {
        if(m.screen==Screen.PLAYER && minimizing) {
            minimizing=false;motion=Offset.Zero
        }
    }
    val reportMotion:(Offset)->Unit={ if(!minimizing)motion=it }
    fun changeSong(next:Boolean,strictPrevious:Boolean=true) {
        direction=if(next)1 else -1
        if(next)m.next() else if(strictPrevious)m.previousSong() else m.previous()
    }
    fun minimize() {
        if(m.screen==Screen.PLAYER){minimizing=true;m.back()}
    }
    val onGesture:(PlayerGesture)->Unit={ gesture ->
        if(m.screen==Screen.PLAYER && m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id==track.id) {
            when(gesture) {
                PlayerGesture.NEXT->changeSong(true)
                PlayerGesture.PREVIOUS->changeSong(false)
                PlayerGesture.MINIMIZE->minimize()
                PlayerGesture.LIKE->m.toggleLike(SongMenuTarget(record,track).song)
                else->Unit
            }
        }
    }

    val responsive=LocalAdaptiveLayout.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val short=maxHeight<480.dp || responsive.short
    val scroll=rememberScrollState()
    val contentHeight=if(short)maxOf(maxHeight,480.dp) else maxHeight
    Column(Modifier.fillMaxWidth().then(if(short)Modifier.verticalScroll(scroll) else Modifier)
        .height(contentHeight).graphicsLayer {
        translationY=motionY
    }.padding(horizontal=if(responsive.compact)8.dp else 20.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(48.dp)) {
            Box(Modifier.fillMaxSize().padding(horizontal=56.dp)
                .playerGestureSurface(track.id,gestures,swipeDirections,onGesture,animate=false,onDragMotion=reportMotion))

            GlassIcon(if(lyricsMode)RecordIcons.Close else RecordIcons.Down,if(lyricsMode)"Close lyrics" else "Minimize player",
                Modifier.align(Alignment.CenterStart).tourTarget(TourTarget.PLAYER_MINIMIZE),size=42,themed=!vinyl) {
                if(lyricsMode) lyricsMode=false else minimize()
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
                    Box(Modifier.size(60.dp).playerGestureSurface(track.id,gestures,swipeDirections,onGesture,
                        doubleTap=true,onDragMotion=reportMotion)) {
                        TrackArtworkExchange(track.id,r,direction,false,Modifier.fillMaxSize().then(artHandoff),motionX) { item ->
                            Cover(item,Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)),description="Album artwork")
                        }
                    }
                    Column(Modifier.weight(1f).playerGestureSurface(track.id,gestures,swipeDirections,onGesture,onDragMotion=reportMotion).padding(horizontal=12.dp).then(metadataHandoff),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        TrackTextExchange(track.id,track.title,track.artist ?: r.artist,direction) { title,artist ->
                            Column {
                                Text(title,color=Ink,fontSize=23.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                                Text(artist,color=Muted,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                        }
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
            Box(Modifier.offset(x=discX,y=discY).size(artworkWidth,artworkHeight)
                .playerGestureSurface(track.id,gestures,swipeDirections,onGesture,doubleTap=true,
                    ringSeek=if(vinyl && m.duration>0)commitRing else null,onDragMotion=reportMotion,
                    onRingPreview=previewRing,onRingCancel=cancelRing),
                contentAlignment=Alignment.Center) {
                TrackArtworkExchange(track.id,r,direction,vinyl,Modifier.fillMaxSize().then(artHandoff),motionX) { item ->
                if(vinyl) {
                    VinylSeekFace(item,m.playing && item.id==r.id,ringDraft ?: smooth,ringDraft!=null,
                        ringRotation,onSeek={ value -> previewRing(value);commitRing(value) },enabled=m.duration>0)
                } else {
                    val corner=between(22.dp,12.dp)
                    val shape=RoundedCornerShape(corner)
                    Box(Modifier.fillMaxSize().shadow(8.dp*(1f-progress),shape,clip=false).clip(shape)) {
                        Cover(item,Modifier.fillMaxSize(),description="Album artwork")
                    }
                }
                }
            }
            // Fade metadata briefly while its path crosses the moving disc.
            val infoAlpha=(abs(progress-.5f)*3.3f-.35f).coerceIn(0f,1f)
            Row(Modifier.offset(x=infoX,y=infoY).width(infoWidth).height(infoHeight)
                .graphicsLayer { alpha=infoAlpha },
                verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f).playerGestureSurface(track.id,gestures,swipeDirections,onGesture,onDragMotion=reportMotion).padding(end=8.dp).then(metadataHandoff)) {
                    TrackTextExchange(track.id,track.title,r.artist,direction) { title,artist ->
                        Column {
                            Text(title,color=Ink,fontSize=(36f-19f*progress).sp,
                                fontWeight=if(lyricsMode)FontWeight.SemiBold else FontWeight.Light,
                                letterSpacing=(-1.6f*(1f-progress)).sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                            Text(artist,color=Muted,fontSize=(17f-4f*progress).sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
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
            Text("${time(ringDraft?.let{(it*m.duration).toLong()} ?: m.position)}  /  ${time(m.duration)}",fontSize=12.sp,color=Accent)
        }
        if(m.remotePlaybackError!=null) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(m.remotePlaybackError.orEmpty(),Modifier.weight(1f),fontSize=11.sp,color=Accent,maxLines=1,overflow=TextOverflow.Ellipsis)
                GlassActionButton(onClick=m::retryNativePlayback) { Text("Retry") }
            }
        }
        Row(Modifier.fillMaxWidth().height(68.dp).then(if(responsive.compact)Modifier.horizontalScroll(rememberScrollState()) else Modifier),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            if(vinyl) {
                ShuffleControl(m,true)
                IconButton(onClick={changeSong(false,false)}){Icon(RecordIcons.Previous,"Previous",Modifier.size(29.dp),tint=Ink)}
            } else {
                ShuffleControl(m,false)
                GlassIcon(RecordIcons.Previous,"Previous",size=48,glyphSize=27,themed=true,onClick={changeSong(false,false)})
            }
            GlassIcon(if(m.playing||m.buffering)RecordIcons.Pause else RecordIcons.Play,
                if(m.playing||m.buffering)"Pause" else "Play",size=64,selected=m.playing||m.buffering,themed=!vinyl,onClick=m::toggle)
            if(vinyl) {
                IconButton(onClick={changeSong(true)}){Icon(RecordIcons.Next,"Next",Modifier.size(29.dp),tint=Ink)}
                IconButton(onClick=m::toggleRepeat){Icon(if(m.repeatOne)RecordIcons.RepeatOne else RecordIcons.Repeat,
                    if(m.repeatOne)"Repeat one" else if(m.repeat)"Repeat all" else "Repeat off",tint=if(m.repeat)Accent else Ink)}
            } else {
                GlassIcon(RecordIcons.Next,"Next",size=48,glyphSize=27,themed=true,onClick={changeSong(true)})
                GlassIcon(if(m.repeatOne)RecordIcons.RepeatOne else RecordIcons.Repeat,
                    if(m.repeatOne)"Repeat one" else if(m.repeat)"Repeat all" else "Repeat off",size=42,
                    selected=m.repeat,themed=true,onClick=m::toggleRepeat)
            }
        }
        Row(Modifier.fillMaxWidth().height(56.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.SpaceEvenly) {
            GlassIcon(RecordIcons.Lyrics,if(lyricsMode)"Close lyrics" else if(immersive)"Expand lyrics" else "Lyrics",modifier=Modifier.tourTarget(TourTarget.PLAYER_LYRICS),selected=lyricsMode,size=44,themed=!vinyl){lyricsMode=!lyricsMode}
            GlassIcon(RecordIcons.Album,if(vinyl)"Vinyl player" else if(immersive)"Current lyric" else "Artwork player",selected=!lyricsMode,size=44,themed=!vinyl){lyricsMode=false}
            GlassIcon(RecordIcons.Queue,"Queue",modifier=Modifier.tourTarget(TourTarget.PLAYER_QUEUE),size=44,themed=!vinyl){m.loadRemotePlaybackContext();more("Queue")}
        }
        Spacer(Modifier.height(8.dp))
    }
    }
}


@Composable
private fun ShuffleControl(m:RoomModel,vinyl:Boolean) {
    var expanded by remember{mutableStateOf(false)}
    val mode=m.shuffleChoice
    val selected=mode!=ShuffleChoice.OFF
    Box {
        if(vinyl) IconButton(onClick={expanded=true}) {
            Icon(RecordIcons.Shuffle,mode.label,tint=if(selected)Accent else Ink)
        } else GlassIcon(RecordIcons.Shuffle,mode.label,size=42,selected=selected,themed=true,onClick={expanded=true})
        if(m.smartShuffle)Text("S",color=Accent,fontSize=9.sp,fontWeight=FontWeight.Bold,
            modifier=Modifier.align(Alignment.TopEnd).padding(2.dp))
        DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) {
            ShuffleChoice.entries.forEach { choice ->
                DropdownMenuItem(text={
                    Column {
                        Text(choice.label,fontWeight=if(choice==mode)FontWeight.SemiBold else FontWeight.Normal)
                        if(choice==ShuffleChoice.SMART)Text("Variety, favorites and recent listens",fontSize=11.sp,color=Muted)
                        if(choice==ShuffleChoice.OFF && m.smartShuffle)Text("Keep the current queue order",fontSize=11.sp,color=Muted)
                    }
                },enabled=!m.smartShuffleBusy,onClick={expanded=false;m.setShuffleChoice(choice)},
                    trailingIcon={if(choice==mode)Icon(RecordIcons.Done,"Selected",tint=Accent)})
            }
            if(m.smartShuffleBusy)DropdownMenuItem(text={Text("Arranging upcoming songs…")},enabled=false,onClick={})
        }
    }
}
