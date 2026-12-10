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
 * Keep the existing phone experience intact. All alternative panes observe
 * the same RoomModel / MediaSession: no duplicate player or independent queue.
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
    BoxWithConstraints(Modifier.fillMaxSize()) {
        when (vesperViewport(maxWidth.value,maxHeight.value,watch,tv)) {
            VesperViewport.STANDARD -> standardContent()
            VesperViewport.EXPANDED -> {
                // Original application (all sheets, account and library functions)
                // remains the primary pane. The right pane is a persistent player.
                Row(Modifier.fillMaxSize().background(Night)) {
                    val mainWidth = (maxWidth * .58f).coerceIn(480.dp,760.dp)
                    Box(Modifier.width(mainWidth).fillMaxHeight()) { standardContent() }
                    VerticalDivider(color=Ink.copy(alpha=.10f))
                    Box(Modifier.weight(1f).fillMaxHeight().background(adaptiveBackdrop(m))
                        .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal=20.dp,vertical=16.dp)) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                            verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            AdaptivePlayer(m, compact=false, tv=false, queue=true, allowLyrics=m.screen!=Screen.PLAYER)
                        }
                    }
                }
            }
            VesperViewport.SHORT_WIDE, VesperViewport.TELEVISION ->
                AdaptiveBrowserRoom(m, sideBySide=maxWidth>=520.dp, round=false, watch=false, tv=tv)
            VesperViewport.WATCH, VesperViewport.COMPACT ->
                AdaptiveBrowserRoom(m, sideBySide=false, round=configuration.isScreenRound, watch=watch, tv=false)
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

private val navDestinations=listOf(
    Screen.HOME to "Home", Screen.SEARCH to "Search",
    Screen.LIBRARY to "Library", Screen.PLAYER to "Player",
    Screen.SETTINGS to "Settings"
)

@Composable
private fun AdaptiveBrowserRoom(m: RoomModel, sideBySide: Boolean, round: Boolean,
    watch: Boolean, tv: Boolean) {
    val screen=m.screen
    val importAudio=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        it?.let { uri -> m.importAudio(uri) }
    }
    BackHandler(screen!=Screen.HOME) { m.back() }
    LaunchedEffect(screen,m.youtubeAccountRevision) {
        if(screen==Screen.HOME)m.loadRemoteHome()
        if(screen==Screen.LIBRARY)m.loadLikedPlaylists()
    }
    LaunchedEffect(screen,m.searchInput,m.youtubeAccountRevision) {
        if(screen==Screen.SEARCH && m.searchInput.trim().length>=2)
            m.loadRemoteSearch(m.searchInput.trim(),null)
    }
    LaunchedEffect(m.message) {
        val message=m.message
        if(message!=null){ delay(4500); if(m.message==message)m.message=null }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(adaptiveBackdrop(m))
        .windowInsetsPadding(WindowInsets.safeDrawing)) {
        val inset=adaptiveHorizontalInset(maxWidth.value,round,tv).dp
        val outer=Modifier.fillMaxSize().padding(horizontal=inset,
            vertical=if(tv)20.dp else if(round)12.dp else 6.dp)
        if(sideBySide) {
            Row(outer,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                AdaptiveBrowser(m,Modifier.weight(1.12f).fillMaxHeight(),watch,tv,sideBySide=true,
                    importAudio={importAudio.launch(arrayOf("audio/*"))})
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    AdaptivePlayer(m,compact=false,tv=tv,queue=true,allowLyrics=true)
                }
            }
        } else {
            AdaptiveBrowser(m,outer,watch,tv,sideBySide=false,
                importAudio={importAudio.launch(arrayOf("audio/*"))})
        }
    }
}

@Composable
private fun AdaptiveBrowser(m: RoomModel, modifier: Modifier, watch: Boolean, tv: Boolean,
    sideBySide: Boolean, importAudio: () -> Unit) {
    val screen=m.screen
    val list=rememberLazyListState()
    val focus=remember { FocusRequester() }
    val rotaryFocus=remember { FocusRequester() }
    val scope=rememberCoroutineScope()
    val compact=!sideBySide
    LaunchedEffect(screen) { list.scrollToItem(0) }
    LaunchedEffect(watch,tv) {
        if(watch)rotaryFocus.requestFocus()
        else if(tv)focus.requestFocus()
    }
    val inputModifier=if(watch)Modifier.onRotaryScrollEvent {
        scope.launch { list.scrollBy(it.verticalScrollPixels) }
        true
    }.focusRequester(rotaryFocus).focusable() else Modifier
    val record=m.selected
    val query=m.searchInput.trim()
    val records=when(screen) {
        Screen.HOME -> (m.recentlyPlayedSongs + m.speedDialRecords + m.dailyMixRecords + m.remoteHome + m.localRecords)
        Screen.LIBRARY -> (m.nativePlaylistRecords + m.localRecords + m.remoteLikedPlaylists +
            m.records.filter { it.id in m.liked })
        Screen.SEARCH -> if(query.isEmpty())emptyList() else
            (m.localRecords + m.nativePlaylistRecords).filter {
                it.title.contains(query,true) || it.artist.contains(query,true)
            } + if(query.length>=2 && m.displayedSearchQuery==query)m.remoteSearch else emptyList()
        Screen.BROWSE -> m.remoteBrowse?.records.orEmpty()
        else -> emptyList()
    }.filterNot { it.isDemo }.distinctBy { it.id }
    LazyColumn(modifier.then(inputModifier),state=list,
        verticalArrangement=Arrangement.spacedBy(if(tv)10.dp else 6.dp),
        contentPadding=PaddingValues(bottom=if(watch)26.dp else 18.dp)) {
        item(key="navigation") {
            Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Text("Vesper",color=Ink,fontSize=if(tv)28.sp else 20.sp,fontWeight=FontWeight.Light)
                // Use two-column rows even on a round watch. No 5-icon strip
                // that can be clipped by its circular corners.
                navDestinations.chunked(if(tv)3 else 2).forEachIndexed { rowIndex, destinations ->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        destinations.forEachIndexed { index,(destination,label) ->
                            val first=if(tv && rowIndex==0 && index==0)Modifier.focusRequester(focus) else Modifier
                            AdaptiveAction(label,Modifier.weight(1f).then(first),tv=tv,
                                active=screen==destination,enabled=destination!=Screen.PLAYER || m.currentRecord!=null) {
                                if(destination==Screen.PLAYER)m.showPlayer() else m.navigate(destination)
                            }
                        }
                        repeat((if(tv)3 else 2)-destinations.size){ Spacer(Modifier.weight(1f)) }
                    }
                }
                if(screen==Screen.ALBUM || screen==Screen.LOADING || screen==Screen.BROWSE)
                    AdaptiveAction("Back",Modifier.fillMaxWidth(),tv=tv,onClick=m::back)
                m.message?.let { Text(it,color=Ink,fontSize=13.sp) }
            }
        }
        if(screen==Screen.PLAYER) {
            if(!sideBySide)item(key="player"){
                AdaptivePlayer(m,compact=true,tv=false,queue=true,allowLyrics=true)
            } else item(key="player-info") {
                Text("Now playing",fontSize=if(tv)26.sp else 20.sp,color=Ink)
                Text("Playback and queue controls are in the right pane.",color=Muted,fontSize=14.sp)
            }
        } else {
            if(!sideBySide && m.currentRecord!=null)item(key="mini-player"){
                AdaptiveMiniPlayer(m)
            }
            when(screen) {
                Screen.SEARCH -> item(key="search") {
                    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(m.searchInput,{m.searchInput=it.take(200)},Modifier.fillMaxWidth(),
                            singleLine=true,label={Text("Search music")})
                        if(m.remoteSearchLoading)LinearProgressIndicator(Modifier.fillMaxWidth())
                        m.remoteSearchError?.let { Text("Online search unavailable.",color=Muted,fontSize=12.sp) }
                    }
                }
                Screen.HOME -> item(key="home"){
                    Text(if(m.remoteHomeLoading && records.isEmpty())"Loading music…" else "Listen now",
                        color=Ink,fontSize=if(tv)24.sp else 18.sp)
                }
                Screen.LIBRARY -> item(key="library"){
                    Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text("Your library",color=Ink,fontSize=if(tv)24.sp else 18.sp)
                        AdaptiveAction("Import audio",Modifier.fillMaxWidth(),tv=tv,onClick=importAudio)
                    }
                }
                Screen.BROWSE -> item(key="browse"){Text(m.remoteBrowseTitle,color=Ink,fontSize=20.sp)}
                Screen.LOADING -> item(key="loading"){
                    Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.fillMaxWidth()){
                        CircularProgressIndicator(Modifier.size(30.dp))
                        Text("Loading album…",color=Muted)
                    }
                }
                Screen.ALBUM -> if(record!=null) {
                    item(key="album-header"){
                        Column(verticalArrangement=Arrangement.spacedBy(6.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            Cover(record,Modifier.size(if(compact)92.dp else 144.dp).clip(RoundedCornerShape(14.dp)))
                            Text(record.title,color=Ink,fontSize=if(tv)24.sp else 18.sp,textAlign=TextAlign.Center)
                            Text(record.artist,color=Muted,fontSize=13.sp,textAlign=TextAlign.Center)
                            AdaptiveAction("Play",Modifier.fillMaxWidth(),tv=tv,enabled=record.tracks.isNotEmpty()){m.play(record)}
                            AdaptiveAction("Shuffle",Modifier.fillMaxWidth(),tv=tv,enabled=record.tracks.isNotEmpty()){m.play(record,0,true)}
                        }
                    }
                    itemsIndexed(record.tracks,key={i,t->"track:"+i+":"+t.id}) { index,track ->
                        AdaptiveTrackRow(track.title,track.artist ?: record.artist,record.forQueueTrack(track),tv,
                            active=m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id==track.id) { m.play(record,index) }
                    }
                }
                Screen.SETTINGS -> item(key="settings") {
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Text("Playback settings",color=Ink,fontSize=20.sp)
                        AdaptiveAction("Toggle shuffle",Modifier.fillMaxWidth(),tv=tv,onClick=m::toggleShuffle)
                        AdaptiveAction("Cycle repeat",Modifier.fillMaxWidth(),tv=tv,onClick=m::toggleRepeat)
                        AdaptiveAction("Import audio",Modifier.fillMaxWidth(),tv=tv,onClick=importAudio)
                        Text("Advanced audio, playlist editing, and account setup are available in the full phone/tablet layout.",
                            color=Muted,fontSize=13.sp)
                    }
                }
                else -> Unit
            }
            itemsIndexed(records,key={i,r->"record:"+i+":"+r.id}) { _,r ->
                AdaptiveTrackRow(r.title,r.artist,r,tv,active=false){m.open(r)}
            }
            if(records.isEmpty() && screen in setOf(Screen.HOME,Screen.SEARCH,Screen.LIBRARY) &&
                !(screen==Screen.HOME && m.remoteHomeLoading) &&
                !(screen==Screen.SEARCH && m.remoteSearchLoading))item(key="empty"){
                Text(if(screen==Screen.SEARCH)"Enter a song or artist." else "No music available yet.",
                    color=Muted,fontSize=13.sp)
            }
        }
    }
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
private fun AdaptiveMiniPlayer(m:RoomModel) {
    val record=m.currentRecord ?: return
    val track=record.tracks.getOrNull(m.trackIndex) ?: return
    Column(Modifier.fillMaxWidth().glass(18).background(Color.Black.copy(alpha=.32f)).padding(8.dp),
        verticalArrangement=Arrangement.spacedBy(5.dp)) {
        AdaptiveAction(track.title,Modifier.fillMaxWidth(),onClick=m::showPlayer)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            AdaptiveGlyph(RecordIcons.Previous,"Previous",Modifier.weight(1f),onClick=m::previousSong)
            AdaptiveGlyph(if(m.playing)RecordIcons.Pause else RecordIcons.Play,
                if(m.playing)"Pause" else "Play",Modifier.weight(1f),onClick=m::toggle)
            AdaptiveGlyph(RecordIcons.Next,"Next",Modifier.weight(1f),onClick=m::next)
        }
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
