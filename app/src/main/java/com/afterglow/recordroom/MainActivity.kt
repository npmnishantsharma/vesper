package com.afterglow.recordroom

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

class MainActivity : ComponentActivity() {
    private val room by viewModels<RoomModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hideStatusBar()
        setContent {
            MaterialTheme(colorScheme=darkColorScheme(background=Night,surface=Color(0xff251d27),onSurface=Ink,primary=Accent)) {
                RecordRoom(room)
            }
        }
    }

    private fun hideStatusBar() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideStatusBar()
    }
}
@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun RecordRoom(m:RoomModel) {
    val audio=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){ it?.let(m::importAudio) }
    var coverFor by remember { mutableStateOf<Record?>(null) }
    val cover=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){ uri -> val record=coverFor; if(uri!=null && record!=null)m.setCover(record,uri) }
    val chooseCover:(Record)->Unit={ coverFor=it;cover.launch(arrayOf("image/*")) }
    var sheet by remember { mutableStateOf<String?>(null) }
    var showAccountLogin by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var homeEditing by remember { mutableStateOf(false) }
    var homePicker by remember { mutableStateOf(false) }
    LaunchedEffect(m.screen) { if (m.screen != Screen.HOME) homeEditing = false }
    LaunchedEffect(homeEditing) { if(!homeEditing) homePicker=false }
    val editingHome = m.screen==Screen.HOME && homeEditing
    val context=androidx.compose.ui.platform.LocalContext.current
    val homeViewport=remember(m.youtubeAccountRevision) { HomeViewportStore(context,playbackScope(context)) }
    var homeHeaderCollapsed by remember(homeViewport) { mutableStateOf(homeViewport.headerCollapsed) }
    val homeScroll = key(m.youtubeAccountRevision) { rememberLazyListState() }
    val searchScroll = rememberLazyListState()
    val libraryScroll = rememberScrollState()
    val settingsScroll = rememberScrollState()
    val browseScroll = rememberLazyListState()
    val miniRecord = m.currentRecord?.takeIf { !it.isDemo && it.tracks.getOrNull(m.trackIndex) != null }
    // Only reserve room at the end of scrollable content, never shrink its viewport.
    val chromeClearance = 82.dp + if (miniRecord != null) 64.dp else 0.dp
    val homeClearance by animateDpAsState(if(editingHome)0.dp else chromeClearance,tween(300,easing=FastOutSlowInEasing),label="home edit clearance")
    // Reserve the header/cutout only at the beginning of scrollable feeds.
    // The viewport itself extends behind the former status-bar area.
    val topClearance = 64.dp + WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val feedInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    LaunchedEffect(m.remoteBrowseTitle) { browseScroll.scrollToItem(0) }
    LaunchedEffect(m.searchInput, m.searchTab, m.source) { searchScroll.scrollToItem(0) }
    LaunchedEffect(m.message) { m.message?.let { message=it; m.message=null } }
    LaunchedEffect(message) { if(message!=null) { delay(2800);message=null } }
    BackHandler(m.screen!=Screen.HOME || sheet!=null || homeEditing) {
        if(sheet!=null) sheet=null else if(homePicker) homePicker=false else if(homeEditing) homeEditing=false else m.back()
    }
    val showChrome=m.screen in listOf(Screen.HOME,Screen.SEARCH,Screen.LIBRARY,Screen.BROWSE,Screen.SETTINGS)
    val showMini = !editingHome && miniRecord != null && (showChrome || m.screen == Screen.ALBUM)
    val miniVisibility=remember { MutableTransitionState(showMini) }
    miniVisibility.targetState=showMini
    val miniLens=miniVisibility.currentState || miniVisibility.targetState
    val atTop by remember(m.screen) { derivedStateOf {
        when(m.screen) {
            Screen.HOME -> !homeScroll.canScrollBackward
            Screen.SEARCH -> !searchScroll.canScrollBackward
            Screen.LIBRARY -> !libraryScroll.canScrollBackward
            Screen.SETTINGS -> !settingsScroll.canScrollBackward
            Screen.BROWSE -> !browseScroll.canScrollBackward
            else -> true
        }
    } }
    val scrolling by remember(m.screen) { derivedStateOf {
        when(m.screen) {
            Screen.HOME -> homeScroll.isScrollInProgress
            Screen.SEARCH -> searchScroll.isScrollInProgress
            Screen.LIBRARY -> libraryScroll.isScrollInProgress
            Screen.SETTINGS -> settingsScroll.isScrollInProgress
            Screen.BROWSE -> browseScroll.isScrollInProgress
            else -> false
        }
    } }
    var headerCollapsed by remember(m.screen) { mutableStateOf(false) }
    LaunchedEffect(atTop,m.screen) { if(atTop && m.screen!=Screen.HOME) headerCollapsed = false }
    fun collapseHeader(value: Boolean) {
        if(m.screen==Screen.HOME) {
            homeHeaderCollapsed=value
            homeViewport.setHeaderCollapsed(value)
        } else headerCollapsed=value
    }
    val threshold = with(LocalDensity.current) { 12.dp.toPx() }
    val headerScroll = remember(m.screen,threshold,homeViewport) {
        object : NestedScrollConnection {
            private var travel = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // Observe vertical feed motion without consuming it or changing the scroll position.
                if (source == NestedScrollSource.UserInput && abs(consumed.y) > abs(consumed.x) && consumed.y != 0f) {
                    if (travel * consumed.y < 0f) travel = 0f
                    travel += consumed.y
                    if (travel <= -threshold) { collapseHeader(true); travel = 0f }
                    else if (travel >= threshold) { collapseHeader(false); travel = 0f }
                }
                return Offset.Zero
            }
        }
    }
    val showHeader = showChrome && (atTop || !(if(m.screen==Screen.HOME)homeHeaderCollapsed else headerCollapsed) || homeEditing)
    val glassHeader = showChrome && !atTop
    val headerVisibility = remember { MutableTransitionState(showHeader) }
    headerVisibility.targetState = showHeader
    var interacting by remember { mutableStateOf(false) }
    var activityTick by remember { mutableIntStateOf(0) }
    var navIdle by remember { mutableStateOf(false) }
    val idleAllowed = m.hideIdleNavigation && showChrome && showMini && m.playing && !homeEditing && sheet == null && !showAccountLogin
    LaunchedEffect(idleAllowed, interacting, scrolling, activityTick, m.screen, m.searchInput, m.source) {
        navIdle = false
        if (idleAllowed && !interacting && !scrolling) {
            delay(5_000L)
            navIdle = true
        }
    }
    val showNav = !editingHome && showChrome && (!idleAllowed || !navIdle || interacting || scrolling)
    val navVisibility = remember { MutableTransitionState(showNav) }
    navVisibility.targetState = showNav
    val headerLens = glassHeader && (headerVisibility.currentState || headerVisibility.targetState)
    val navLens = navVisibility.currentState || navVisibility.targetState
    var navBounds by remember { mutableStateOf<Rect?>(null) }
    var miniBounds by remember { mutableStateOf<Rect?>(null) }
    var headerBounds by remember { mutableStateOf<Rect?>(null) }
    var addWidgetBounds by remember { mutableStateOf<Rect?>(null) }
    var doneBounds by remember { mutableStateOf<Rect?>(null) }
    val editVisibility=remember { MutableTransitionState(editingHome) }
    editVisibility.targetState=editingHome
    val editLens=editVisibility.currentState || editVisibility.targetState
    var feedOrigin by remember { mutableStateOf(Offset.Zero) }
    var homeDrag by remember { mutableStateOf<HomeDragOverlay?>(null) }
    val dragOverlay = homeDrag.takeIf { m.screen == Screen.HOME && homeEditing }
    val density = LocalDensity.current
    val dragInset = with(density) { HomeEditFrameInset.toPx() }
    val dragRect = dragOverlay?.bounds?.let { Rect(it.left+dragInset,it.top,it.right-dragInset,it.bottom) }
    val lensEffect = rememberGlassRefraction(
        navBounds?.takeIf { navLens }?.translate(-feedOrigin),
        miniBounds?.takeIf { miniLens }?.translate(-feedOrigin),
        headerBounds?.takeIf { headerLens }?.translate(-feedOrigin),
        dragRect?.translate(-feedOrigin),
        addWidgetBounds?.takeIf { editLens }?.translate(-feedOrigin),
        doneBounds?.takeIf { editLens }?.translate(-feedOrigin),
        headerLens || navLens || miniLens || editLens || dragRect != null
    )
    Box(Modifier.fillMaxSize().background(Night)
        .onPreviewKeyEvent { activityTick++; navIdle = false; false }
        .pointerInput(Unit) {
            try {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.any { it.pressed }
                        if (pressed != interacting || event.changes.any { it.position != it.previousPosition }) {
                            interacting = pressed
                            activityTick++
                            navIdle = false
                        }
                    }
                }
            } finally { interacting = false }
        }) {
        SharedTransitionLayout(Modifier.fillMaxSize()
            .onGloballyPositioned { feedOrigin = it.positionInRoot() }
            .then(if(lensEffect != null) Modifier.graphicsLayer { renderEffect = lensEffect } else Modifier)) {
            Box(Modifier.fillMaxSize()) {
            val playingRecord = m.currentRecord
            val playingTrack = playingRecord?.tracks?.getOrNull(m.trackIndex)
            val themeRecord = playingRecord?.let { r ->
                playingTrack?.artUri?.takeIf { it != r.artUri }?.let { r.copy(art=0, artUri=it) } ?: r
            }
            InkFluidBackground(themeRecord,m.playing,m.youtubeAccountRevision,Modifier.fillMaxSize(),motionEnabled=m.motionBackground)
            AnimatedContent(targetState=m.screen,modifier=Modifier.fillMaxSize(),transitionSpec={
                if (initialState==Screen.LOADING && targetState==Screen.ALBUM) {
                    fadeIn(tween(630)) togetherWith fadeOut(tween(420,delayMillis=80))
                } else {
                    (fadeIn(tween(300,delayMillis=35))+scaleIn(tween(340),initialScale=.985f)) togetherWith
                        (fadeOut(tween(220))+scaleOut(tween(250),targetScale=1.014f))
                }
            },label="screen") { route ->
                val detail=route in listOf(Screen.LOADING,Screen.ALBUM,Screen.PLAYER)
                val backdrop=if(route==Screen.PLAYER)m.currentRecord ?:m.selected else m.selected
                val artHandoff=if(backdrop != null && (route==Screen.ALBUM||route==Screen.LOADING)) {
                    Modifier.sharedElement(
                        state=rememberSharedContentState(key="sleeve-${backdrop.id}"),
                        animatedVisibilityScope=this@AnimatedContent,
                        boundsTransform={ _,_->tween(630,easing=FastOutSlowInEasing) }
                    )
                } else Modifier
                Box(Modifier.fillMaxSize()) {
                    // Album artwork stays visible, but fades into the shared fluid instead of
                    // replacing it with a separate opaque background.
                    if(route==Screen.ALBUM && backdrop != null) AlbumBackdrop(backdrop,artHandoff,transparentBody=true)
                    Column(Modifier.fillMaxSize().windowInsetsPadding(if (detail) WindowInsets.safeDrawing else feedInsets)) {
                        Box(Modifier.weight(1f).then(if (!detail) Modifier.nestedScroll(headerScroll) else Modifier)) {
                            when(route) {
                                Screen.HOME -> HomeScreen(m,homeScroll,{ sheet="About" },homeClearance,topClearance,homeEditing,{ homeEditing=it },{ homeDrag=it },homeViewport,homePicker,{homePicker=it})
                                Screen.SEARCH -> SearchScreen(m,searchScroll,chromeClearance,topClearance)
                                Screen.LIBRARY -> LibraryScreen(m,libraryScroll,{ audio.launch(arrayOf("audio/*")) },{ sheet="Saved records" },{ sheet="YouTube Music account" },chromeClearance,topClearance)
                                Screen.BROWSE -> BrowseScreen(m,browseScroll,chromeClearance,topClearance)
                                Screen.LOADING -> LoadingScreen(m,artHandoff)
                                Screen.ALBUM -> AlbumScreen(m,chooseCover,{ sheet=it },if(miniRecord != null) 78.dp else 0.dp)
                                Screen.PLAYER -> PlayerScreen(m,chooseCover,{sheet=it})
                                Screen.SETTINGS -> SettingsScreen(m,settingsScroll,topClearance,chromeClearance,
                                    account={sheet="YouTube Music account"},
                                    customize={m.navigate(Screen.HOME);homeEditing=true},
                                    playback={sheet="Playback settings"},about={sheet="About"})
                            }
                        }
                    }
                }
            }
        }
        }
        dragOverlay?.let { lifted ->
            val rect=lifted.bounds
            // Root-space position matches the drag gesture and the glass shader.
            LiftedHomeShelf(lifted,m,lensEffect!=null,Modifier
                .offset { IntOffset(rect.left.roundToInt(),rect.top.roundToInt()) }
                .wrapContentSize(Alignment.TopStart, unbounded = true)
                .width(with(density){rect.width.toDp()})
                .height(with(density){rect.height.toDp()}))
        }
        // Independent overlay chrome: the feed never shrinks as the header or navigation hides.
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            AnimatedVisibility(headerVisibility, Modifier.align(Alignment.TopStart),
                enter=slideInVertically(tween(300,easing=FastOutSlowInEasing)) { -it } + fadeIn(tween(180)),
                exit=slideOutVertically(tween(240,easing=FastOutSlowInEasing)) { -it } + fadeOut(tween(170))) {
                Header(Modifier.padding(horizontal=8.dp,vertical=6.dp),
                    glass=glassHeader, backdropBlurred=headerLens && lensEffect != null && headerBounds != null) { headerBounds = it }
            }
            AnimatedVisibility(editVisibility,Modifier.align(Alignment.TopEnd).padding(horizontal=12.dp,vertical=10.dp),
                enter=slideInVertically(tween(300,easing=FastOutSlowInEasing)){-it}+fadeIn(tween(200)),
                exit=slideOutVertically(tween(240,easing=FastOutSlowInEasing)){-it}+fadeOut(tween(170))) {
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                    HomeEditControl(RecordIcons.AddWidget,"Add widgets",homePicker,
                        backdropBlurred=editLens && lensEffect!=null && addWidgetBounds!=null,
                        onBounds={ addWidgetBounds=it }) { homePicker=!homePicker }
                    HomeEditControl(RecordIcons.Done,"Finish customizing",true,
                        backdropBlurred=editLens && lensEffect!=null && doneBounds!=null,
                        onBounds={ doneBounds=it }) { homePicker=false;homeEditing=false }
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                val miniBottom by animateDpAsState(if(showNav) 0.dp else 14.dp,
                    tween(300,easing=FastOutSlowInEasing),label="mini player clearance")
                AnimatedVisibility(miniVisibility,
                    enter=slideInVertically(tween(320,easing=FastOutSlowInEasing)){it}+expandVertically(tween(300),expandFrom=Alignment.Top,clip=false)+fadeIn(tween(220)),
                    exit=slideOutVertically(tween(300,easing=FastOutSlowInEasing)){it}+shrinkVertically(tween(300),shrinkTowards=Alignment.Top,clip=false)+fadeOut(tween(200))) {
                    Box(Modifier.fillMaxWidth().padding(bottom=miniBottom)) {
                        miniRecord?.let{ MiniPlayer(m,it,backdropBlurred=lensEffect != null && miniBounds != null) { miniBounds = it } }
                    }
                }
                AnimatedVisibility(navVisibility,
                    enter=slideInVertically(tween(320,easing=FastOutSlowInEasing)) { it } +
                        expandVertically(tween(320,easing=FastOutSlowInEasing),expandFrom=Alignment.Top,clip=false) + fadeIn(tween(230)),
                    exit=slideOutVertically(tween(300,easing=FastOutSlowInEasing)) { it } +
                        shrinkVertically(tween(300,easing=FastOutSlowInEasing),shrinkTowards=Alignment.Top,clip=false) + fadeOut(tween(220))) {
                    Box(Modifier.fillMaxWidth(), contentAlignment=Alignment.Center) {
                        NavBar(m,m.screen,Modifier.padding(top=12.dp,bottom=14.dp),backdropBlurred=lensEffect != null && navBounds != null) { navBounds = it }
                    }
                }
            }
        }
        AnimatedVisibility(message!=null,Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom=86.dp)) {
            Text(message.orEmpty(),Modifier.padding(horizontal=20.dp).glass(19).background(Color(0xff28222a)).padding(16.dp),color=Ink,fontSize=13.sp)
        }
        if(sheet!=null) {
            val name=sheet.orEmpty()
            val r=if(m.screen==Screen.PLAYER)m.currentRecord ?:m.selected else m.selected
            ModalBottomSheet(onDismissRequest={sheet=null},containerColor=Color(0xff251e28),contentColor=Ink) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=22.dp).padding(bottom=28.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Headline(name,28)
                    when(name) {
                        "YouTube Music account" -> {
                            Text(if (m.youtubeAccountBusy) "Checking account…" else if (m.youtubeAccountConnected)
                                m.youtubeAccountName ?: "Connected" else "Not connected", color=Ink, fontSize=17.sp)
                            m.youtubeAccountInfo?.let { info ->
                                listOfNotNull(info.email, info.channelHandle).takeIf { it.isNotEmpty() }?.let {
                                    Text(it.joinToString(" · "), color=Muted, fontSize=12.sp)
                                }
                            }
                            Text("Connect your account to personalize browsing and authenticate playback requests. Some tracks may still be unavailable.",
                                color=Muted, fontSize=13.sp)
                            m.youtubeAccountError?.let { Text(it, color=Accent, fontSize=13.sp) }
                            if (m.youtubeAccountSaved) {
                                TextButton(onClick=m::disconnectYoutubeAccount, enabled=!m.youtubeAccountBusy){Text("Disconnect account")}
                            }
                            if (!m.youtubeAccountConnected) {
                                Button(onClick={sheet=null;showAccountLogin=true}, enabled=!m.youtubeAccountBusy, modifier=Modifier.fillMaxWidth()){
                                    Text(if(m.youtubeAccountSaved) "Reconnect account" else "Sign in with Google")
                                }
                            }
                        }
                        "Player options" -> {
                            Text(r?.title.orEmpty(),color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                            TextButton(onClick={sheet="Playback settings"}) { Text("Playback settings") }
                            if(r?.remoteKind!=null) {
                                TextButton(onClick={sheet="YouTube Music account"}) { Text("YouTube Music account") }
                                if(m.remoteRelatedRecords.isNotEmpty()) TextButton(onClick={sheet="Related music"}) { Text("Related music") }
                            }
                            if(r?.source==Source.LOCAL) TextButton(onClick={chooseCover(r);sheet=null}) { Text("Change cover artwork") }
                        }
                        "Related music" -> {
                            m.remoteRelatedRecords.forEach { item ->
                                RecordRow(item,item.artist,{sheet=null;m.open(item)})
                            }
                        }
                        "Playback settings" -> PlaybackOptions(m)
                        "Queue" -> {
                            (m.remoteQueueTracks.ifEmpty { m.currentRecord?.tracks.orEmpty() }).forEachIndexed { i,t ->
                                Row(Modifier.fillMaxWidth().clickable {
                                    if (m.currentRecord?.remoteKind != null) m.playRemoteTrack(t) else m.currentRecord?.let { m.play(it,i) }
                                    sheet=null
                                }.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
                                    Icon(if(i==m.trackIndex)RecordIcons.Equalizer else RecordIcons.Note,null,tint=Accent)
                                    Spacer(Modifier.width(12.dp));Text(t.title,Modifier.weight(1f),color=Ink);Text(time(t.seconds*1000L),color=Muted,fontSize=12.sp)
                                }
                            }
                            if (m.remoteQueueContinuation != null) TextButton(onClick=m::loadMoreRemoteQueue, enabled=!m.remoteQueueLoading) {
                                Text(if(m.remoteQueueLoading) "Loading…" else "Load more queue")
                            }
                        }
                        "Saved records" -> {
                            val saved=m.records.filter { it.id in m.liked }
                            if(saved.isEmpty()) Text("No saved records yet.",color=Muted)
                            saved.forEach { record -> RecordRow(record,"Saved record",{ sheet=null;m.open(record) }) }
                        }
                        "About" -> {
                            Text("Afterglow / Record Room\nMusic, in your hands.\n\nYouTube Music browsing uses our own Kotlin client. Remote playback uses Media3 when a direct audio stream is available. Import local audio for native playback and cover-reactive atmosphere.",color=Muted,lineHeight=24.sp)
                            if (BuildConfig.DEBUG) {
                                Text("Development diagnostics: only sanitized error types and code locations are sent to your local server.",color=Muted,fontSize=12.sp)
                                TextButton(onClick={
                                    ErrorReporter.report("app","test_report")
                                    m.message="Diagnostic test queued."
                                }) { Text("Send test report") }
                            }
                        }
                        else -> if(r != null) {
                            Text(r.title+" · "+r.artist,color=Muted)
                            if(name=="Album options") r.remoteRadioEndpoint?.let { endpoint ->
                                TextButton(onClick={sheet=null;m.playRemoteEndpoint(endpoint)}) { Text("Start radio") }
                            }
                            TextButton(onClick={m.toggleLike(r);sheet=null}){Text(if(r.id in m.liked)"Remove from your shelf" else "Save to your shelf")}
                            if(r.source==Source.LOCAL)TextButton(onClick={chooseCover(r);sheet=null}){Text("Change cover artwork")}
                        }
                    }
                }
            }
        }
        if (showAccountLogin) YouTubeLoginScreen(m) {
            if (!m.youtubeAccountConnected) m.cancelYoutubeLogin()
            showAccountLogin = false
        }
    }
}

@Composable
private fun HomeEditControl(icon:ImageVector,label:String,selected:Boolean,
    backdropBlurred:Boolean,onBounds:(Rect)->Unit,onClick:()->Unit) {
    Box(Modifier.size(44.dp)
        .onGloballyPositioned { onBounds(Rect(it.positionInRoot(),Size(it.size.width.toFloat(),it.size.height.toFloat()))) }
        .shadow(8.dp,CircleShape,clip=false).frostedChrome(22,backdropBlurred)
        .clickable(role=Role.Button,onClick=onClick),contentAlignment=Alignment.Center) {
        Icon(icon,label,Modifier.size(24.dp),tint=if(selected)Accent else Ink)
    }
}

@Composable
private fun Header(modifier:Modifier=Modifier,glass:Boolean,
    backdropBlurred:Boolean,onBounds:(Rect)->Unit) {
    // Measure only the wordmark capsule, excluding outer padding.
    Box(modifier) {
        Box(Modifier.height(52.dp).wrapContentWidth()
            .onGloballyPositioned { onBounds(Rect(it.positionInRoot(), Size(it.size.width.toFloat(),it.size.height.toFloat()))) }) {
            AnimatedVisibility(glass,Modifier.matchParentSize(),enter=fadeIn(tween(240)),exit=fadeOut(tween(200))) {
                Box(Modifier.fillMaxSize().shadow(8.dp,RoundedCornerShape(26.dp),clip=false).frostedChrome(26,backdropBlurred))
            }
            Row(Modifier.height(52.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
                Icon(RecordIcons.Logo,null,tint=Accent,modifier=Modifier.size(26.dp))
                Spacer(Modifier.width(4.dp))
                Text("afterglow.",color=Ink,fontSize=19.sp,fontWeight=FontWeight.SemiBold,maxLines=1)
            }
        }
    }
}
@Composable
private fun NavBar(m:RoomModel,route:Screen,modifier:Modifier=Modifier,backdropBlurred:Boolean,onBounds:(Rect)->Unit) {
    val tabs=listOf(Screen.HOME,Screen.SEARCH,Screen.LIBRARY,Screen.SETTINGS)
    val icons=listOf(RecordIcons.Home,RecordIcons.Search,RecordIcons.Library,RecordIcons.Settings)
    // Measure the capsule, not the external top/bottom spacing.
    Box(modifier,contentAlignment=Alignment.Center) {
        Box(Modifier.width(292.dp).height(56.dp)
            .onGloballyPositioned { onBounds(Rect(it.positionInRoot(), Size(it.size.width.toFloat(), it.size.height.toFloat()))) }
            .shadow(8.dp,RoundedCornerShape(28.dp),clip=false).frostedChrome(28,backdropBlurred)) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
            val tabWidth=maxWidth/tabs.size
            val x by animateDpAsState(tabWidth*tabs.indexOf(route).coerceAtLeast(0),
                spring(dampingRatio=.75f,stiffness=Spring.StiffnessLow),label="nav lens")
            Box(Modifier.offset(x=x).width(tabWidth).fillMaxHeight().glass(24,1.35f))
            Row(Modifier.fillMaxSize()) {
                tabs.forEachIndexed { i,t ->
                    Box(Modifier.weight(1f).fillMaxHeight().semantics { selected=route==t;contentDescription=t.name.lowercase().replaceFirstChar{it.uppercase()} }.clickable(role=Role.Tab){m.navigate(t)},contentAlignment=Alignment.Center) {
                        Icon(icons[i],null,tint=Ink.copy(alpha=if(route==t)1f else .82f))
                    }
                }
            }
            }
        }
    }
}
@Composable
private fun MiniPlayer(m:RoomModel,r:Record,backdropBlurred:Boolean,onBounds:(Rect)->Unit) {
    val t=r.tracks.getOrNull(m.trackIndex) ?: return
    Box(Modifier.fillMaxWidth().padding(horizontal=18.dp)) {
        Row(Modifier.fillMaxWidth().height(64.dp)
            .onGloballyPositioned { onBounds(Rect(it.positionInRoot(), Size(it.size.width.toFloat(), it.size.height.toFloat()))) }
            .shadow(8.dp,RoundedCornerShape(32.dp),clip=false).frostedChrome(32,backdropBlurred).clickable{m.showPlayer()}.padding(horizontal=10.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Cover(if(t.artUri!=null) r.copy(art=0,artUri=t.artUri) else r,Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
            Column(Modifier.weight(1f).padding(horizontal=10.dp)){
                Text(t.title,fontWeight=FontWeight.Medium,color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(t.artist ?: r.artist,fontSize=11.sp,color=Ink.copy(alpha=.84f),maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            GlassIcon(if(m.playing || m.buffering)RecordIcons.Pause else RecordIcons.Play,"Play or pause",size=42,onClick=m::toggle)
            Spacer(Modifier.width(6.dp));GlassIcon(RecordIcons.Next,"Next",size=42,onClick=m::next)
        }
    }
}
@Composable
private fun Primary(label:String,icon:ImageVector=RecordIcons.Play,modifier:Modifier=Modifier,onClick:()->Unit) {
    Row(modifier.height(54.dp).glass(28,1.5f).clickable(role=Role.Button,onClick=onClick).padding(horizontal=17.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Icon(icon,null,tint=Ink,modifier=Modifier.size(22.dp));Spacer(Modifier.width(10.dp))
        Text(label,color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium,maxLines=1)
    }
}
@Composable
private fun SearchScreen(m:RoomModel, scroll:LazyListState, bottomClearance:Dp, topClearance:Dp) {
    val query = m.searchInput
    val tab = m.searchTab
    var retry by remember { mutableIntStateOf(0) }
    val kind = when(tab) {
        0 -> YouTubeKind.ALBUM
        1 -> YouTubeKind.ARTIST
        2 -> YouTubeKind.PLAYLIST
        3 -> YouTubeKind.SONG
        else -> null
    }
    val filter = when(tab) {
        0 -> YouTubeSearchFilter.ALBUM
        1 -> YouTubeSearchFilter.ARTIST
        2 -> if(m.playlistSearchFilter == 0) YouTubeSearchFilter.FEATURED_PLAYLIST else YouTubeSearchFilter.COMMUNITY_PLAYLIST
        3 -> YouTubeSearchFilter.SONG
        4 -> YouTubeSearchFilter.VIDEO
        else -> null
    }
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(query, editing, m.source, m.youtubeAccountRevision) {
        if (editing) m.loadSearchSuggestions(query)
    }
    val suggestions = m.searchSuggestions.takeIf {
        editing && m.includesYouTube && m.suggestionQuery == query.trim()
    }
    var handledRetry by remember { mutableIntStateOf(0) }
    LaunchedEffect(query, tab, m.playlistSearchFilter, m.source, m.youtubeAccountRevision, retry) {
        val force = retry != handledRetry
        handledRetry = retry
        m.loadRemoteSearch(query, kind, force, filter)
    }
    val matches = m.displayedSearchQuery == query.trim() && m.displayedSearchKind == kind && m.displayedSearchFilter == filter?.value
    val filtered = if(matches) m.remoteSearch else emptyList()
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=20.dp),state=scroll,contentPadding=PaddingValues(top=topClearance,bottom=bottomClearance+8.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        item { Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Headline("Dig through\nsound.",43)
        Row(Modifier.fillMaxWidth().height(49.dp).glass(25).padding(horizontal=15.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(RecordIcons.Search,"Search",tint=Ink,modifier=Modifier.size(22.dp));Spacer(Modifier.width(10.dp))
            BasicTextField(query,{m.searchInput=it},Modifier.weight(1f).onFocusChanged { editing=it.isFocused },singleLine=true,textStyle=TextStyle(color=Ink,fontSize=15.sp),cursorBrush=SolidColor(Accent),
                decorationBox={inner-> Box { if(query.isEmpty())Text("Search the record crate",color=Muted,fontSize=15.sp);inner() }})
            if(query.isNotEmpty())IconButton(onClick={m.searchInput=""}){Icon(RecordIcons.Close,"Clear query")}
        }
        if (suggestions != null && (suggestions.queries.isNotEmpty() || suggestions.records.isNotEmpty())) {
            Column(Modifier.fillMaxWidth().glass(16).padding(10.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Eyebrow("SUGGESTIONS",Muted)
                suggestions.queries.take(5).forEach { suggestion ->
                    Row(Modifier.fillMaxWidth().clickable { m.searchInput=suggestion; editing=false }.padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
                        Icon(RecordIcons.Search,null,tint=Muted,modifier=Modifier.size(16.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(suggestion,color=Ink,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
                suggestions.records.take(3).forEach { record ->
                    Row(Modifier.fillMaxWidth().clickable { editing=false; m.open(record) }.padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
                        Cover(record,Modifier.size(38.dp).clip(RoundedCornerShape(7.dp)))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(record.title,color=Ink,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                            Text(record.artist,color=Muted,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().height(40.dp).glass(22).padding(3.dp)) {
            val width=maxWidth/6
            val offset by animateDpAsState(width*tab,spring(dampingRatio=.8f,stiffness=Spring.StiffnessMediumLow),label="catalog")
            Box(Modifier.offset(x=offset).width(width).fillMaxHeight().glass(19,1.4f))
            Row(Modifier.fillMaxSize()) {
                listOf("Albums","Artists","Playlists","Songs","Videos","All").forEachIndexed { i,label->Box(Modifier.weight(1f).fillMaxHeight().clickable{m.searchTab=i},contentAlignment=Alignment.Center){Text(label,fontSize=11.sp,color=if(tab==i)Ink else Muted,maxLines=1)} }
            }
        }
        if(tab == 2) {
            Row(Modifier.fillMaxWidth().height(34.dp).glass(18).padding(3.dp)) {
                listOf("Featured", "Community").forEachIndexed { index, label ->
                    Box(Modifier.weight(1f).fillMaxHeight().then(if(m.playlistSearchFilter == index) Modifier.glass(15,1.35f) else Modifier)
                        .clickable { m.selectPlaylistSearchFilter(index) }, contentAlignment = Alignment.Center) {
                        Text(label, color = if(m.playlistSearchFilter == index) Ink else Muted, fontSize = 12.sp)
                    }
                }
            }
        }
        Column {Eyebrow("RECORD WALL",Color(0xffc2e5dd));Text(if(query.isBlank())"New in the crate" else "Search results",fontSize=23.sp,color=Ink,fontWeight=FontWeight.Medium)}
        if(m.includesYouTube && (!matches || m.remoteSearchLoading) && filtered.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth(), color=Accent)
        if(m.includesYouTube && matches && m.remoteSearchError != null) {
            Text(m.remoteSearchError.orEmpty(),color=Muted,fontSize=13.sp)
            TextButton(onClick={retry++}){Text("Retry YouTube Music")}
        }
        } }
        if(filtered.isEmpty() && matches && !m.remoteSearchLoading && m.remoteSearchError==null) item {
            Text("Nothing in this crate. Try another search.",Modifier.padding(vertical=30.dp),color=Muted)
        }
        items((filtered.size + 1) / 2) { row ->
            val pair = filtered.drop(row * 2).take(2)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                pair.forEachIndexed { col,r ->
                    val title=r.title
                    val subtitle=r.artist
                    Box(Modifier.weight(if(col==0)1.1f else 1f).height(if(row%2==0)196.dp else 156.dp).clip(RoundedCornerShape(17.dp)).clickable{m.open(r)}) {
                        Cover(r,Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent,Color.Transparent,Color.Black.copy(alpha=.8f)))))
                        Column(Modifier.align(Alignment.BottomStart).padding(11.dp)) {
                            Text(title,fontSize=22.sp,color=Ink,fontWeight=FontWeight.Medium,maxLines=2,overflow=TextOverflow.Ellipsis)
                            Text(subtitle,fontSize=12.sp,color=Ink.copy(alpha=.85f),maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                        Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(27.dp).glass(15),contentAlignment=Alignment.Center){ProviderIcon(r.source,Modifier.size(15.dp))}
                    }
                }
                if(pair.size==1) Spacer(Modifier.weight(1f))
            }
        }
        item {
        if(m.includesYouTube && matches && m.searchContinuation!=null && !m.remoteSearchLoading) TextButton(onClick=m::loadMoreRemote){Text("Load more results")}
        Text("YOUTUBE MUSIC CATALOG",fontSize=9.sp,letterSpacing=1.sp,color=Muted)
        Spacer(Modifier.height(5.dp))
        }
    }
}
@Composable private fun rememberSaveableString():MutableState<String> = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }

@Composable
private fun LibraryScreen(m:RoomModel,scroll:ScrollState,importAudio:()->Unit,likedSongs:()->Unit,account:()->Unit,bottomClearance:Dp,topClearance:Dp) {
    LaunchedEffect(m.youtubeAccountConnected, m.youtubeAccountRevision) {
        if (m.youtubeAccountConnected) m.loadLikedPlaylists()
    }
    val liked=m.records.filter { it.id in m.liked }
    val collected=liked.distinctBy { it.id }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal=20.dp).padding(top=topClearance),verticalArrangement=Arrangement.spacedBy(15.dp)) {
        Column {Eyebrow("THE COLLECTION",Muted);Headline("Your shelf.",38);Text("Keep what moves you.",color=Muted,fontSize=15.sp)}
        Row(Modifier.fillMaxWidth().height(64.dp).glass(20).clickable(onClick=account).padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(45.dp).glass(22),contentAlignment=Alignment.Center){ProviderIcon(Source.YOUTUBE,Modifier.size(24.dp))}
            Column(Modifier.weight(1f).padding(start=12.dp)) {
                Text("YouTube Music account",color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
                Text(if(m.youtubeAccountBusy)"Checking…" else if(m.youtubeAccountConnected)m.youtubeAccountName ?: "Connected" else "Sign in",
                    color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            Icon(RecordIcons.Chevron,"Manage YouTube Music account",tint=Ink)
        }
        Row(Modifier.fillMaxWidth().height(64.dp).glass(20).clickable(onClick=likedSongs).padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(45.dp).glass(24,1.5f).background(Color(0xffad5670).copy(alpha=.25f),CircleShape),contentAlignment=Alignment.Center){Icon(RecordIcons.Heart,null,tint=Ink)}
            Column(Modifier.weight(1f).padding(start=12.dp)){Text("Saved records",fontSize=18.sp,color=Ink,fontWeight=FontWeight.Medium);Text("${liked.size} saved in Afterglow",fontSize=12.sp,color=Muted)}
            Icon(RecordIcons.Chevron,"Open saved records",tint=Ink)
        }
        Row(verticalAlignment=Alignment.CenterVertically){Text("Collected records",fontSize=23.sp,color=Ink,fontWeight=FontWeight.Medium);Spacer(Modifier.weight(1f));Text("${collected.size} saved",fontSize=13.sp,color=Muted)}
        if(collected.isEmpty()) Text("Save music to see it here.",color=Muted,fontSize=13.sp)
        collected.chunked(3).forEach { chunk ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                chunk.forEach { r->
                    Column(Modifier.weight(1f).clickable{m.open(r)}) {
                        Cover(r,Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(7.dp)))
                        Spacer(Modifier.height(5.dp));Text(r.title,color=Ink,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis);Text(r.artist,color=Muted,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
                repeat(3-chunk.size){Spacer(Modifier.weight(1f))}
            }
        }
        if(m.remoteLikedPlaylists.isNotEmpty()) {
            Row(verticalAlignment=Alignment.CenterVertically){Text("Liked playlists",color=Ink,fontSize=23.sp,fontWeight=FontWeight.Medium);Spacer(Modifier.weight(1f));Text("YouTube Music",fontSize=12.sp,color=Muted)}
            m.remoteLikedPlaylists.forEach { playlist ->
                RecordRow(playlist,"YouTube Music playlist",{m.open(playlist)})
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically){Text("Local records",color=Ink,fontSize=23.sp,fontWeight=FontWeight.Medium);Spacer(Modifier.weight(1f));GlassIcon(RecordIcons.Add,"Import audio",onClick=importAudio)}
        m.localRecords.forEach { r->RecordRow(r,"Local audio",{m.open(r)}) }
        Primary("Import a song",RecordIcons.File,Modifier.fillMaxWidth(),importAudio)
        if(m.localRecords.isEmpty())Text("Play a song from your phone, with its artwork or a cover you choose.",color=Muted,fontSize=13.sp)
        Spacer(Modifier.height(bottomClearance+8.dp))
    }
}

@Composable
private fun RecordRow(r:Record,subtitle:String,onClick:()->Unit,title:String=r.title){
    Row(Modifier.fillMaxWidth().height(74.dp).glass(19).clickable(onClick=onClick).padding(8.dp),verticalAlignment=Alignment.CenterVertically){
        Cover(r,Modifier.size(58.dp).clip(RoundedCornerShape(9.dp)))
        Column(Modifier.weight(1f).padding(horizontal=12.dp)){Text(title,color=Ink,fontSize=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis);Text(subtitle,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)}
        Icon(RecordIcons.Chevron,null,tint=Muted)
    }
}
@Composable
private fun DetailHeader(m:RoomModel,r:Record,more:(()->Unit)?=null) {
    Box(Modifier.fillMaxWidth().height(53.dp)) {
        GlassIcon(RecordIcons.Down,"Go back",Modifier.align(Alignment.CenterStart),onClick=m::back)
        Box(Modifier.align(Alignment.Center)){SourceBadge(r.source)}
        if(more!=null)GlassIcon(RecordIcons.More,"More options",Modifier.align(Alignment.CenterEnd),onClick=more)
    }
}
@Composable
private fun LoadingScreen(m:RoomModel,artHandoff:Modifier) {
    val r=m.selected ?: return
    val anim=remember { Animatable(0f) }
    LaunchedEffect(r.id) {anim.animateTo(1f,tween(1850,easing=CubicBezierEasing(.22f,.72f,.22f,1f)))}
    Column(Modifier.fillMaxSize().padding(horizontal=20.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        DetailHeader(m,r)
        Spacer(Modifier.weight(.7f))
        Eyebrow((r.title+" / "+r.artist).uppercase(),Ink)
        Spacer(Modifier.height(30.dp))
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.12f),contentAlignment=Alignment.Center) {
            val movement=((anim.value-.17f)/.83f).coerceIn(0f,1f)
            Vinyl(r,true,Modifier.size(maxWidth*.63f).offset(x=60.dp*movement,y=(-36).dp*movement))
            Cover(r,Modifier.size(maxWidth*.635f).offset(x=(-50).dp*movement,y=35.dp*movement).then(artHandoff).clip(RoundedCornerShape(8.dp)))
        }
        Spacer(Modifier.height(21.dp));Headline("Loading album…",34)
        Spacer(Modifier.height(25.dp))
        Box(Modifier.width(128.dp).height(30.dp).glass(15).padding(4.dp)){
            Box(Modifier.offset(x=78.dp*anim.value).width(42.dp).fillMaxHeight().glass(12,1.6f).background(Accent.copy(alpha=.14f)))
        }
        Spacer(Modifier.height(13.dp));Eyebrow("FETCHING ALBUM DETAILS",Muted)
        Spacer(Modifier.weight(1f))
    }
}
private fun Modifier.albumScrollFade(scroll: LazyListState): Modifier =
    this.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val fade = min(52.dp.toPx(), size.height * .24f)
            if (fade > 0f) {
                val top = if (scroll.firstVisibleItemIndex > 0) 1f else (scroll.firstVisibleItemScrollOffset / fade).coerceIn(0f, 1f)
                val info = scroll.layoutInfo
                val last = info.visibleItemsInfo.lastOrNull()
                val bottom = when {
                    !scroll.canScrollForward -> 0f
                    last == null || last.index < info.totalItemsCount - 1 -> 1f
                    else -> ((last.offset + last.size - info.viewportEndOffset) / fade).coerceIn(0f, 1f)
                }
                if (top > 0f || bottom > 0f) {
                    val edge = fade / size.height
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 1f - top),
                            edge to Color.Black,
                            (1f - edge) to Color.Black,
                            1f to Color.Black.copy(alpha = 1f - bottom),
                            startY = 0f,
                            endY = size.height
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
            }
        }

@Composable
private fun AlbumScreen(m:RoomModel,chooseCover:(Record)->Unit,more:(String)->Unit,bottomClearance:Dp) {
    val r=m.selected ?: return
    val scroll=key(r.id) { rememberLazyListState() }
    Column(Modifier.fillMaxSize().padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().height(53.dp),verticalAlignment=Alignment.CenterVertically) {
            GlassIcon(RecordIcons.Down,"Go back",onClick=m::back)
            Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                SourceBadge(r.source)
            }
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                GlassIcon(RecordIcons.Heart,"Save record",selected=r.id in m.liked){m.toggleLike(r)}
                GlassIcon(RecordIcons.Shuffle,"Shuffle album"){
                    r.remoteShuffleEndpoint?.let(m::playRemoteEndpoint)
                        ?: m.play(r,if(r.tracks.size>1)r.tracks.indices.random() else 0,true)
                }
                GlassIcon(RecordIcons.More,"More options"){more("Album options")}
            }
        }
        Spacer(Modifier.height(100.dp))
        Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Headline(r.title,43)
            Text(r.artist,fontSize=18.sp,color=Muted)
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically) {
            GlassIcon(RecordIcons.Play,"Play album",size=54,selected=true){m.play(r)}
        }
        // Only the track viewport scrolls and fades. Header and album controls stay pinned.
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().albumScrollFade(scroll), state=scroll,
            contentPadding=PaddingValues(bottom=if(r.source==Source.LOCAL) 0.dp else bottomClearance)
        ) {
            items(r.tracks.size, key={ index -> r.tracks[index].id + "-" + index }) { index ->
                val t = r.tracks[index]
                Column {
                Row(Modifier.fillMaxWidth().height(53.dp).clickable { m.play(r,index) },verticalAlignment=Alignment.CenterVertically) {
                    Text((index+1).toString().padStart(2,'0'),modifier=Modifier.width(34.dp),fontSize=12.sp,color=Accent)
                    Column(Modifier.weight(1f)){Text(t.title,color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis);Text(r.artist,fontSize=11.sp,color=Muted)}
                    IconButton(onClick={more("Album options")}){Icon(RecordIcons.More,"Track options",tint=Muted)}
                }
                if(index < r.tracks.lastIndex) HorizontalDivider(color=Ink.copy(alpha=.055f))
                }
            }
            r.remoteSections.forEach { section ->
                item(key = "section-${section.title}") {
                    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)) {
                        Text(section.title, color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Medium)
                        section.more?.let { endpoint ->
                            TextButton(onClick = { m.openBrowse(endpoint, section.title) }) { Text("See all") }
                        }
                    }
                }
                items(section.records, key = { it.id }) { item ->
                    Row(Modifier.fillMaxWidth().height(64.dp).clickable {
                        if (item.remoteKind == YouTubeKind.SONG) m.play(item) else m.open(item)
                    }.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(item, Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(item.title, color = Ink, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(item.artist, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(RecordIcons.Chevron, null, tint = Muted)
                    }
                }
            }
            if(r.remoteKind!=null && r.tracks.isEmpty()) item { Text("No tracks available.",color=Muted,fontSize=13.sp) }
        }
        if(r.source==Source.LOCAL)Primary("Change cover art",RecordIcons.Image,Modifier.fillMaxWidth()){chooseCover(r)}
        Spacer(Modifier.height(14.dp + if(r.source==Source.LOCAL) bottomClearance else 0.dp))
    }
}
/** A single fixed player layout. The same vinyl instance moves between both modes. */
@Composable
private fun PlayerScreen(m:RoomModel,chooseCover:(Record)->Unit,more:(String)->Unit) {
    var lyricsMode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val record=m.currentRecord ?: return
    val track=record.tracks.getOrNull(m.trackIndex) ?: return
    val r=record.copy(art=if(track.artUri!=null) 0 else record.art,
        artUri=track.artUri ?: record.artUri,artist=track.artist ?: record.artist)
    LaunchedEffect(track.id,m.youtubeAccountRevision,lyricsMode) {
        if(r.remoteKind!=null) {
            m.loadRemotePlaybackContext()
            if(lyricsMode) m.loadTranscript()
        }
    }
    val nativeLoading=m.lyricsLoadingFor(track.id)
    val durationReady=m.duration>0 || track.seconds>0
    LaunchedEffect(lyricsMode,track.id,m.youtubeAccountRevision,nativeLoading,durationReady) {
        if(lyricsMode && r.remoteKind!=null && !nativeLoading && durationReady) m.loadSyncedLyrics()
    }
    BackHandler(lyricsMode && m.screen==Screen.PLAYER) { lyricsMode=false }
    val transition=updateTransition(lyricsMode,label="vinyl to lyrics")
    val progress by transition.animateFloat(transitionSpec={tween(460,easing=FastOutSlowInEasing)},label="player layout") { if(it)1f else 0f }
    val fraction=(m.position.toFloat()/m.duration.coerceAtLeast(1)).coerceIn(0f,1f)
    val smooth by animateFloatAsState(fraction,tween(180,easing=LinearEasing),label="progress")
    val seek by rememberUpdatedState<(Float)->Unit>(m::seek)
    Column(Modifier.fillMaxSize().padding(horizontal=20.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(48.dp)) {
            GlassIcon(RecordIcons.Down,if(lyricsMode)"Close lyrics" else "Go back",
                Modifier.align(Alignment.CenterStart),size=42) {
                if(lyricsMode) lyricsMode=false else m.back()
            }
            GlassIcon(RecordIcons.More,"Player options",Modifier.align(Alignment.CenterEnd),size=42) { more("Player options") }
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
                PlayerLyrics(m,Modifier.fillMaxSize())
            }
            // Keep this node mounted (and its rotation state intact) throughout the transition.
            Box(Modifier.offset(x=discX,y=discY).size(discSize),contentAlignment=Alignment.Center) {
                Vinyl(r,m.playing,Modifier.fillMaxSize(.965f),glow=true)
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
                    drawArc(Accent,-90f,smooth*360f,false,origin,ring,style=Stroke(stroke,cap=StrokeCap.Round))
                    val angle=(smooth*2*PI-PI/2).toFloat()
                    val knob=Offset(center.x+radius*cos(angle),center.y+radius*sin(angle))
                    val knobRadius=(7f-progress*4f).dp.toPx()
                    drawCircle(Accent.copy(alpha=.85f),knobRadius,knob)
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
                GlassIcon(RecordIcons.Heart,"Save record",size=42,selected=r.id in m.liked){m.toggleLike(r)}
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
            IconButton(onClick=m::toggleShuffle){Icon(RecordIcons.Shuffle,"Shuffle",tint=if(m.shuffle)Accent else Ink)}
            IconButton(onClick=m::previous){Icon(RecordIcons.Previous,"Previous",Modifier.size(29.dp),tint=Ink)}
            GlassIcon(if(m.playing||m.buffering)RecordIcons.Pause else RecordIcons.Play,
                if(m.playing||m.buffering)"Pause" else "Play",size=64,selected=m.playing||m.buffering,onClick=m::toggle)
            IconButton(onClick=m::next){Icon(RecordIcons.Next,"Next",Modifier.size(29.dp),tint=Ink)}
            IconButton(onClick=m::toggleRepeat){Icon(RecordIcons.Repeat,"Repeat",tint=if(m.repeat)Accent else Ink)}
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
internal fun time(ms:Long):String {
    val s=ms.coerceAtLeast(0)/1000
    return "${s/60}:${(s%60).toString().padStart(2,'0')}"
}
