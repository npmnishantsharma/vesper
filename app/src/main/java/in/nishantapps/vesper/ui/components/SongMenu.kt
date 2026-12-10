package `in`.nishantapps.vesper.ui.components

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.ui.adaptive.adaptiveFocusOutline
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.playback.insights.SessionMood
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.songClickable(m:RoomModel,record:Record,track:Track?=null,onClick:()->Unit):Modifier {
    val target=track ?: record.tracks.firstOrNull()?.takeIf { record.playsDirectlyOnTap() }
    return if(target==null) adaptiveFocusOutline().clickable(onClick=onClick) else adaptiveFocusOutline().combinedClickable(
        onClick=onClick,onLongClick={m.openSongMenu(record,target)},onLongClickLabel="Song options")
}

@Composable
internal fun SongMenuContent(m:RoomModel,target:SongMenuTarget,dismiss:()->Unit,onPlaylist:((SongMenuTarget)->Unit)?=null,onShareClip:((Record)->Unit)?=null) {
    val song=target.song
    val current=m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id==target.track.id
    val liked=song.id in m.liked
    val seconds=if(current && m.duration>0)m.duration/1000 else target.track.seconds.toLong()
    val length=if(seconds>0)" · %d:%02d".format(seconds/60,seconds%60) else ""
    var links by remember(target){mutableStateOf(target.track.destinationsIn(target.record))}
    var loadingLinks by remember(target){mutableStateOf(target.track.isRemoteTrack)}
    var chooseArtist by remember(target){mutableStateOf(false)}
    var chooseMood by remember(target){mutableStateOf(false)}
    LaunchedEffect(target) {
        try { links=m.resolveSongDestinations(target) }
        finally { loadingLinks=false }
    }
    var timer by remember(target.track.id){mutableStateOf(false)}
    var dismissQueue by remember(target.track.id){mutableStateOf(false)}
    Column(Modifier.fillMaxWidth().padding(bottom=12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end=8.dp)) {
                Text(song.title,color=Ink,fontSize=21.sp,fontWeight=FontWeight.SemiBold,maxLines=3,overflow=TextOverflow.Ellipsis)
                Text(song.artist+length,color=Muted,fontSize=14.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            IconButton(onClick={m.toggleLike(song)}) {
                Icon(if(liked)RecordIcons.HeartFilled else RecordIcons.Heart,
                    if(liked)"Unlike song" else "Like song",tint=if(liked)Accent else Ink,modifier=Modifier.size(27.dp))
            }
            IconButton(onClick=dismiss) { Icon(RecordIcons.Close,"Close song options",tint=Ink,modifier=Modifier.size(26.dp)) }
        }
        HorizontalDivider(color=Ink.copy(alpha=.12f))
        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(horizontal=18.dp)) {
            Row(Modifier.fillMaxWidth().padding(top=16.dp,bottom=14.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                SongShortcut(RecordIcons.PlayNext,"Play next",Modifier.weight(1f)) { dismiss();m.enqueueSong(target,true) }
                if(onPlaylist!=null)SongShortcut(RecordIcons.PlaylistAdd,"Save to playlist",Modifier.weight(1f)) { onPlaylist(target) }
                if(onShareClip!=null)SongShortcut(RecordIcons.ShareArrow,"Share",Modifier.weight(1f)) { onShareClip(song) }
            }
            if(!current)SongAction(RecordIcons.Play,"Play now") { dismiss();m.play(song) }
            SongAction(RecordIcons.QueueAdd,"Add to queue") { dismiss();m.enqueueSong(target,false) }
            SongAction(if(liked)RecordIcons.Done else RecordIcons.Bookmark,if(liked)"Remove from library" else "Save to library") { m.toggleLike(song);dismiss() }
            if(FeatureFlags.DOWNLOADS) {
                val downloaded=song.id in m.downloadedIds || song.id in m.downloadedSourceIds
                if(downloaded) {
                    Row(Modifier.fillMaxWidth().heightIn(min=53.dp).padding(horizontal=4.dp,vertical=9.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        val green=Color(0xff72e8a3)
                        Box(Modifier.size(28.dp).clip(CircleShape)
                            .background(Brush.verticalGradient(listOf(green.copy(alpha=.28f),green.copy(alpha=.08f))))
                            .border(1.dp,green.copy(alpha=.55f),CircleShape).glass(14,.65f),
                            contentAlignment=Alignment.Center) {
                            Icon(RecordIcons.Done,null,Modifier.size(19.dp),tint=green)
                        }
                        Spacer(Modifier.width(17.dp))
                        Text("Downloaded",color=Ink,fontSize=17.sp,modifier=Modifier.weight(1f))
                        IconButton(onClick={m.removeSongDownload(song)}){Icon(RecordIcons.Close,"Remove download",tint=Muted)}
                    }
                } else if(m.downloadProgress?.sourceKey==song.id) {
                    val activeTask=m.downloadTasks.firstOrNull{it.source==song.id || it.id==m.downloadProgress?.taskId}
                    val paused=activeTask?.paused==true
                    Row(Modifier.fillMaxWidth().heightIn(min=53.dp).padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(25.dp),strokeWidth=2.dp,color=Accent)
                        Spacer(Modifier.width(20.dp))
                        Text((if(paused)"Paused" else "Downloading")+(m.downloadProgress?.fraction?.let{" ${(it*100).toInt()}%"} ?: ""),
                            color=Ink,fontSize=17.sp,modifier=Modifier.weight(1f))
                        IconButton(onClick={
                            val id=activeTask?.id ?: return@IconButton
                            if(paused)m.resumeDownload(id) else m.pauseDownload(id)
                        }){Icon(if(paused)RecordIcons.Play else RecordIcons.Pause,if(paused)"Resume download" else "Pause download",tint=Muted)}
                        IconButton(onClick={activeTask?.id?.let(m::cancelQueuedDownload) ?: m.cancelDownload()}){
                            Icon(RecordIcons.Close,"Cancel download",tint=Muted)
                        }
                    }
                } else if(m.pendingDownloads.any{it.id==song.id}) {
                    val queued=m.downloadTasks.firstOrNull{it.source==song.id}
                    val waiting=queued?.let{it.paused || it.wifiHold}==true
                    SongAction(if(waiting)RecordIcons.Play else RecordIcons.Close,
                        if(waiting)"Paused · resume" else "Queued · cancel") {
                        if(waiting)queued?.let{m.resumeDownload(it.id)} else m.cancelQueuedDownload(song.id)
                    }
                } else SongAction(RecordIcons.Download,"Download"){m.saveOfflineCopy(song)}
                if(!downloaded && m.failedDownloads.any{it.id==song.id})m.downloadError?.let { Text(it,color=Muted,fontSize=12.sp,modifier=Modifier.padding(start=49.dp)) }
            }
            SongAction(RecordIcons.Bookmark,if(m.isPinned(song))"Remove from Speed Dial" else "Pin to Speed Dial"){m.toggleSpeedDial(song);dismiss()}
            SongAction(RecordIcons.Equalizer,"Mood tags",trailing={Icon(RecordIcons.Down,null,Modifier.size(19.dp).rotate(if(chooseMood)180f else 0f),tint=Muted)}){chooseMood=!chooseMood}
            AnimatedVisibility(chooseMood,enter=expandVertically()+fadeIn(),exit=shrinkVertically()+fadeOut()) {
                Column(Modifier.fillMaxWidth().padding(start=42.dp,bottom=8.dp)) {
                    SessionMood.entries.chunked(2).forEach { pair ->
                        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            pair.forEach{mood->FilterChip(selected=mood in m.moodsFor(song),
                                onClick={m.toggleMood(song,mood)},label={Text(mood.label)})}
                        }
                    }
                    Text("Choose how this song fits your listening sessions.",fontSize=11.sp,color=Muted)
                }
            }
            links.album?.let { album -> SongAction(RecordIcons.Album,"Go to album"){dismiss();m.open(album.asRecord())} }
            if(links.artists.isNotEmpty()) {
                val expandable=links.artists.size>1
                val arrowRotation by animateFloatAsState(if(chooseArtist)180f else 0f,
                    tween(280,easing=FastOutSlowInEasing),label="artist expansion")
                SongAction(RecordIcons.Artist,"Go to artist",trailing=if(expandable) {
                    { Icon(RecordIcons.Down,if(chooseArtist)"Collapse artists" else "Expand artists",
                        Modifier.size(21.dp).rotate(arrowRotation),tint=Muted) }
                } else null) {
                    if(!expandable){dismiss();m.open(links.artists.single().asRecord())}
                    else chooseArtist=!chooseArtist
                }
                AnimatedVisibility(visible=chooseArtist && expandable,
                    enter=expandVertically(expandFrom=Alignment.Top,animationSpec=tween(320,easing=FastOutSlowInEasing))+
                        fadeIn(tween(220,delayMillis=40)),
                    exit=shrinkVertically(shrinkTowards=Alignment.Top,animationSpec=tween(280,easing=FastOutSlowInEasing))+
                        fadeOut(tween(150))) {
                    Column(Modifier.fillMaxWidth()) {
                        links.artists.forEach { artist ->
                            key(artist.id) {
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .clickable { dismiss();m.open(artist.asRecord()) }
                                    .padding(start=48.dp,end=4.dp,top=14.dp,bottom=14.dp),
                                    verticalAlignment=Alignment.CenterVertically) {
                                    Text(artist.title,color=Ink,fontSize=15.sp,modifier=Modifier.weight(1f))
                                    Icon(RecordIcons.Chevron,null,Modifier.size(18.dp),tint=Muted)
                                }
                            }
                        }
                    }
                }
            }
            if(loadingLinks && (links.album==null || links.artists.isEmpty())) {
                Row(Modifier.padding(horizontal=4.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp,color=Muted)
                    Spacer(Modifier.width(12.dp));Text("Finding album and artists…",color=Muted,fontSize=13.sp)
                }
            }
            if(current) {
                SongAction(RecordIcons.QueueClear,"Dismiss queue"){dismissQueue=!dismissQueue;timer=false}
                if(dismissQueue) {
                    Text("Stop playback and clear the current queue?",color=Muted,fontSize=13.sp,modifier=Modifier.padding(start=42.dp))
                    Row(Modifier.fillMaxWidth().padding(start=42.dp,bottom=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        GlassActionButton(onClick={dismissQueue=false},modifier=Modifier.weight(1f)){Text("Cancel")}
                        GlassActionButton(onClick={dismiss();m.dismissPlayback()},modifier=Modifier.weight(1f)){Text("Dismiss")}
                    }
                }
                if(FeatureFlags.SLEEP_TIMER) {
                    SongAction(RecordIcons.Sleep,if(m.sleepSeconds>0)"Sleep timer · ${m.sleepSeconds/60}m ${m.sleepSeconds%60}s" else "Sleep timer"){timer=!timer;dismissQueue=false}
                    if(timer) {
                        Row(Modifier.fillMaxWidth().padding(start=42.dp,bottom=8.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            listOf(15,30,60).forEach { minutes ->
                                GlassActionButton(onClick={m.startSleepTimer(minutes);dismiss()},modifier=Modifier.weight(1f)){Text("${minutes}m")}
                            }
                        }
                        if(m.sleepSeconds>0)SongAction(RecordIcons.Close,"Cancel timer"){m.startSleepTimer(0);timer=false}
                    }
                }
            }
        }
    }
}

@Composable
private fun SongShortcut(icon:ImageVector,label:String,modifier:Modifier=Modifier,action:()->Unit) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick=action,role=androidx.compose.ui.semantics.Role.Button),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(72.dp).glass(16,.85f),contentAlignment=Alignment.Center) {
            Icon(icon,null,Modifier.size(29.dp),tint=Ink)
        }
        Text(label,color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium,textAlign=TextAlign.Center,
            modifier=Modifier.padding(top=9.dp).heightIn(min=40.dp),maxLines=2)
    }
}

@Composable
private fun SongAction(icon:ImageVector,label:String,enabled:Boolean=true,trailing:(@Composable ()->Unit)?=null,action:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=53.dp).clip(RoundedCornerShape(12.dp))
        .clickable(enabled=enabled,onClick=action,role=androidx.compose.ui.semantics.Role.Button).padding(horizontal=4.dp,vertical=9.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Icon(icon,null,Modifier.size(25.dp),tint=Ink)
        Spacer(Modifier.width(20.dp))
        Text(label,color=Ink,fontSize=17.sp,modifier=Modifier.weight(1f))
        trailing?.invoke()
    }
}
