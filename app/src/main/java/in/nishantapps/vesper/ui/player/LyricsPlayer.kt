package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.ui.components.*

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Do not guess lyric timings. These are provider-supplied timed captions. */
internal fun orderedPlaybackCues(cues: List<YouTubeTranscriptCue>): List<YouTubeTranscriptCue> =
    cues.filter { it.startOffsetMs >= 0 && it.text.isNotBlank() }
        .sortedBy { it.startOffsetMs }.distinctBy { it.startOffsetMs to it.text }

internal fun activePlaybackCue(cues: List<YouTubeTranscriptCue>,position: Long): Int {
    var low=0; var high=cues.lastIndex; var found=-1
    while(low<=high) {
        val middle=(low+high) ushr 1
        if(cues[middle].startOffsetMs<=position) { found=middle; low=middle+1 }
        else high=middle-1
    }
    return found
}

@Composable
internal fun PlayerLyrics(m:RoomModel, modifier:Modifier=Modifier) {
    val record=m.currentRecord ?: return
    val track=record.tracks.getOrNull(m.trackIndex) ?: return
    val text=m.lyricsFor(track.id).orEmpty()
    val cues=m.captionsFor(track.id)
    var preferTimed by rememberSaveable { mutableStateOf(true) }
    var settings by rememberSaveable { mutableStateOf(false) }
    val timed=cues.isNotEmpty() && (preferTimed || text.isBlank())
    val loading=m.lyricsLoadingFor(track.id) || m.captionsLoadingFor(track.id) || m.syncedLoadingFor(track.id)
    val source=m.timingSource(track.id)
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(36.dp),verticalAlignment=Alignment.CenterVertically) {
            Eyebrow(if(timed && source=="YouTube captions") "CAPTIONS" else "LYRICS",Muted)
            Spacer(Modifier.weight(1f))
            if(text.isNotBlank() && cues.isNotEmpty()) {
                TextButton(onClick={preferTimed=!timed}) { Text(if(timed)"Read lyrics" else "Synced lyrics",color=Ink,fontSize=12.sp) }
            } else if(timed) {
                Text(source,color=Muted,fontSize=11.sp)
            } else if(text.isNotBlank() && loading) {
                Text("Checking timing…",color=Muted,fontSize=11.sp)
            }
            IconButton(onClick={settings=!settings},modifier=Modifier.size(36.dp)) {
                Icon(RecordIcons.Settings,"Lyrics settings",tint=Ink,modifier=Modifier.size(20.dp))
            }
        }
        AnimatedVisibility(settings) {
            Column(Modifier.fillMaxWidth().glass(18).padding(10.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text("Text size",Modifier.weight(1f),color=Ink,fontSize=12.sp)
                    TextButton(onClick={m.changeLyricsFont(m.lyricsFontSize-2)}) { Text("A−") }
                    Text("${m.lyricsFontSize}",color=Muted,fontSize=12.sp)
                    TextButton(onClick={m.changeLyricsFont(m.lyricsFontSize+2)}) { Text("A+") }
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text("Focus current line",Modifier.weight(1f),color=Ink,fontSize=12.sp)
                    Switch(checked=m.lyricsFocus,onCheckedChange=m::changeLyricsFocus)
                }
                if(timed) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text("Timing",Modifier.weight(1f),color=Ink,fontSize=12.sp)
                    TextButton(onClick={m.changeLyricsOffset(m.lyricsOffsetMs-250)}) { Text("−") }
                    TextButton(onClick={m.changeLyricsOffset(0L)}) { Text("${m.lyricsOffsetMs} ms") }
                    TextButton(onClick={m.changeLyricsOffset(m.lyricsOffsetMs+250)}) { Text("+") }
                }
                TextButton(onClick={settings=false},modifier=Modifier.align(Alignment.End)) { Text("Done") }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(track.id,timed,if(timed) source else "") {
                when {
                    timed -> TimedLyricViewport(cues,m.position+m.lyricsOffsetMs,Modifier.fillMaxSize(),m.lyricsFontSize,m.lyricsFocus) { cue ->
                        if(m.duration>0) m.seek(((cue.startOffsetMs-m.lyricsOffsetMs).toFloat()/m.duration).coerceIn(0f,1f))
                    }
                    text.isNotBlank() -> {
                        val lines=remember(text) { text.lineSequence().map(String::trim).filter(String::isNotBlank).toList() }
                        LazyColumn(Modifier.fillMaxSize().lyricEdges(),contentPadding=PaddingValues(top=20.dp,bottom=36.dp),
                            verticalArrangement=Arrangement.spacedBy(19.dp)) {
                            itemsIndexed(lines) { _,line ->
                                Text(line,color=Ink.copy(alpha=.88f),fontSize=m.lyricsFontSize.sp,lineHeight=(m.lyricsFontSize+6).sp,fontWeight=FontWeight.Bold)
                            }
                        }
                    }
                    else -> Column(Modifier.align(Alignment.Center).padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        if(loading) {
                            CircularProgressIndicator(Modifier.size(28.dp),color=Ink,strokeWidth=2.dp)
                            Text("Loading lyrics…",color=Muted)
                        } else {
                            Icon(RecordIcons.Lyrics,null,Modifier.size(38.dp),tint=Muted)
                            Text("Lyrics unavailable",color=Ink,fontWeight=FontWeight.Medium)
                            TextButton(onClick={if(record.remoteKind!=null) { m.loadRemotePlaybackContext(force=true);m.loadTranscript(force=true) } else m.loadSyncedLyrics(force=true)}) {
                                Text("Try again")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimedLyricViewport(cues:List<YouTubeTranscriptCue>,position:Long,modifier:Modifier,fontSize:Int,focus:Boolean,onSeek:(YouTubeTranscriptCue)->Unit) {
    val state=rememberLazyListState()
    var following by remember { mutableStateOf(true) }
    val active=activePlaybackCue(cues,position)
    val gesture=remember {
        object:NestedScrollConnection {
            override fun onPreScroll(available:Offset,source:NestedScrollSource):Offset {
                if(source==NestedScrollSource.UserInput && available.y!=0f) following=false
                return Offset.Zero
            }
        }
    }
    BoxWithConstraints(modifier) {
        val topOffset=with(LocalDensity.current){(maxHeight*.19f).roundToPx()}
        LaunchedEffect(active,following,topOffset) {
            if(following) state.animateScrollToItem(active.coerceAtLeast(0),-topOffset)
        }
        LazyColumn(Modifier.fillMaxSize().lyricEdges().nestedScroll(gesture),state=state,
            contentPadding=PaddingValues(top=20.dp,bottom=maxHeight*.65f),
            verticalArrangement=Arrangement.spacedBy(21.dp)) {
            itemsIndexed(cues,key={i,cue->"${cue.startOffsetMs}-$i"}) { i,cue ->
                val selected=i==active || (active<0 && i==0)
                val color by animateColorAsState(if(selected || !following || !focus)Ink else Ink.copy(alpha=if(i<active).30f else .42f),
                    tween(340),label="lyric emphasis")
                val blur by animateDpAsState(if(selected || !following || !focus)0.dp else 1.6.dp,tween(340),label="lyric focus")
                Text(cue.text,Modifier.fillMaxWidth().clickable { onSeek(cue);following=true }.blur(blur),
                    color=color,fontSize=fontSize.sp,lineHeight=(fontSize+6).sp,fontWeight=FontWeight.Bold)
            }
        }
        AnimatedVisibility(!following,Modifier.align(Alignment.BottomCenter).padding(bottom=8.dp),enter=fadeIn(),exit=fadeOut()) {
            TextButton(onClick={following=true},modifier=Modifier.frostedChrome(24,false)) { Text("Resume following",color=Ink) }
        }
    }
}

private fun Modifier.lyricEdges():Modifier = graphicsLayer { compositingStrategy=CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(0f to Color.Transparent,.07f to Color.Black,.84f to Color.Black,1f to Color.Transparent),
            blendMode=BlendMode.DstIn)
    }
