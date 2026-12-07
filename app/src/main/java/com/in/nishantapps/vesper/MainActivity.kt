package `in`.nishantapps.vesper

import `in`.nishantapps.vesper.core.diagnostics.*
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.data.home.*
import `in`.nishantapps.vesper.playback.*
import `in`.nishantapps.vesper.ui.account.*
import `in`.nishantapps.vesper.ui.album.*
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.home.*
import `in`.nishantapps.vesper.ui.library.*
import `in`.nishantapps.vesper.ui.navigation.*
import `in`.nishantapps.vesper.ui.player.*
import `in`.nishantapps.vesper.ui.search.*
import `in`.nishantapps.vesper.ui.settings.*
import `in`.nishantapps.vesper.ui.theme.*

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
            RecordRoom(room)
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
@Composable
fun RecordRoom(m:RoomModel) {
    val playingRecord=m.currentRecord
    val playingTrack=playingRecord?.tracks?.getOrNull(m.trackIndex)
    val themeRecord=playingRecord?.let { r ->
        playingTrack?.artUri?.takeIf { it != r.artUri }?.let { r.copy(art=0,artUri=it) } ?: r
    }
    val prepared=rememberPreparedFluid(themeRecord,m.youtubeAccountRevision)
    val target=remember(prepared) { artworkAccent(prepared?.takeIf { it.fromArtwork }?.pigment) }
    val accent by androidx.compose.animation.animateColorAsState(target,
        tween(1800,easing=FastOutSlowInEasing),label="artwork accent")
    MaterialTheme(colorScheme=darkColorScheme(background=Night,surface=Color(0xff251d27),onSurface=Ink,
        primary=accent,onPrimary=Night,primaryContainer=artworkTrackColor(accent),onPrimaryContainer=Ink,
        secondary=accent,tertiary=accent)) {
        RecordRoomContent(m,themeRecord,prepared)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun RecordRoomContent(m:RoomModel,themeRecord:Record?,prepared:PreparedFluid?) {
    val audio=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){ it?.let { uri->m.importAudio(uri) } }
    val offlineAudio=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){ it?.let { uri->m.importAudio(uri,downloaded=true) } }
    var coverFor by remember { mutableStateOf<Record?>(null) }
    val cover=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){ uri -> val record=coverFor; if(uri!=null && record!=null)m.setCover(record,uri) }
    val chooseCover:(Record)->Unit={ coverFor=it;cover.launch(arrayOf("image/*")) }
    var sheet by remember { mutableStateOf<String?>(null) }
    var libraryLayoutTarget by remember { mutableStateOf(LibraryLayoutTarget.ALL) }
    var confirmHomeReset by remember { mutableStateOf(false) }
    var showAccountLogin by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var homeEditing by remember { mutableStateOf(false) }
    var homePicker by remember { mutableStateOf(false) }
    var homeMenu by remember { mutableStateOf<HomeMenuAnchor?>(null) }
    LaunchedEffect(m.screen) { if (m.screen != Screen.HOME) homeEditing = false }
    LaunchedEffect(homeEditing) { if(!homeEditing) { homePicker=false;homeMenu=null } }
    val editingHome = m.screen==Screen.HOME && homeEditing
    val context=androidx.compose.ui.platform.LocalContext.current
    val homeViewport=remember(m.youtubeAccountRevision) { HomeViewportStore(context,playbackScope(context)) }
    var homeHeaderCollapsed by remember(homeViewport) { mutableStateOf(homeViewport.headerCollapsed) }
    val homeScroll = key(m.youtubeAccountRevision) { rememberLazyListState() }
    val searchScroll = rememberLazyListState()
    val libraryScroll = rememberLazyListState()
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
    LaunchedEffect(m.searchInput, m.searchTab, m.playlistSearchFilter, m.source) { searchScroll.scrollToItem(0) }
    LaunchedEffect(m.message) { m.message?.let { message=it; m.message=null } }
    LaunchedEffect(message) { if(message!=null) { delay(2800);message=null } }
    BackHandler(m.screen!=Screen.HOME || sheet!=null || homeEditing || confirmHomeReset) {
        if(confirmHomeReset) confirmHomeReset=false else if(sheet!=null) sheet=null else if(homePicker) homePicker=false else if(homeEditing) homeEditing=false else m.back()
    }
    val showChrome=m.screen in listOf(Screen.HOME,Screen.SEARCH,Screen.LIBRARY,Screen.BROWSE,Screen.SETTINGS)
    val bottomModalOpen = sheet!=null || showAccountLogin
    val searchKeyboardVisible=m.screen==Screen.SEARCH && WindowInsets.ime.getBottom(LocalDensity.current)>0
    val showMini = !editingHome && !bottomModalOpen && !searchKeyboardVisible && miniRecord != null && (showChrome || m.screen == Screen.ALBUM)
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
    val showHeader = m.screen !in listOf(Screen.SEARCH,Screen.LIBRARY) && showChrome && (atTop || !(if(m.screen==Screen.HOME)homeHeaderCollapsed else headerCollapsed) || homeEditing)
    val glassHeader = showChrome && !atTop
    val headerVisibility = remember { MutableTransitionState(showHeader) }
    headerVisibility.targetState = showHeader
    var interacting by remember { mutableStateOf(false) }
    var activityTick by remember { mutableIntStateOf(0) }
    var navIdle by remember { mutableStateOf(false) }
    val idleAllowed = m.hideIdleNavigation && showChrome && showMini && m.playing && !homeEditing && sheet == null && !showAccountLogin && !confirmHomeReset && !homePicker && homeMenu==null
    LaunchedEffect(idleAllowed, interacting, scrolling, activityTick, m.screen, m.searchInput, m.source) {
        navIdle = false
        if (idleAllowed && !interacting && !scrolling) {
            delay(5_000L)
            navIdle = true
        }
    }
    val showNav = !editingHome && !bottomModalOpen && !searchKeyboardVisible && showChrome && (!idleAllowed || !navIdle || interacting || scrolling)
    val navVisibility = remember { MutableTransitionState(showNav) }
    navVisibility.targetState = showNav
    val headerLens = glassHeader && (headerVisibility.currentState || headerVisibility.targetState)
    val navLens = navVisibility.currentState || navVisibility.targetState
    var navBounds by remember { mutableStateOf<Rect?>(null) }
    var miniBounds by remember { mutableStateOf<Rect?>(null) }
    var headerBounds by remember { mutableStateOf<Rect?>(null) }
    var addWidgetBounds by remember { mutableStateOf<Rect?>(null) }
    var doneBounds by remember { mutableStateOf<Rect?>(null) }
    var modalBounds by remember { mutableStateOf<Rect?>(null) }
    val activePopup=when {
        showAccountLogin -> "login"
        confirmHomeReset -> "reset"
        sheet!=null -> "sheet:"+sheet
        editingHome && homePicker -> "widgets"
        editingHome && homeMenu!=null -> "layout"
        else -> null
    }
    var lastPopup by remember { mutableStateOf<String?>(null) }
    var lastMenu by remember { mutableStateOf<HomeMenuAnchor?>(null) }
    SideEffect {
        if(activePopup!=null) lastPopup=activePopup
        if(homeMenu!=null) lastMenu=homeMenu
    }
    val modalVisibility=remember { MutableTransitionState(false) }
    modalVisibility.targetState=activePopup!=null
    val modalLens=modalVisibility.currentState || modalVisibility.targetState
    val shownPopup=activePopup ?: lastPopup
    val modalFocus=androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(activePopup) {
        if(activePopup!=null) modalFocus.clearFocus(force=true)
    }
    LaunchedEffect(homeMenu,m.remoteHomeSections,m.remoteHome,m.remoteExplore) {
        val key=homeMenu?.key
        if(key!=null && homeSections(m).none { it.homeKey()==key })homeMenu=null
    }
    fun dismissPopup() {
        when(shownPopup) {
            "login" -> if(!m.youtubeAccountBusy) { m.cancelYoutubeLogin();showAccountLogin=false }
            "reset" -> confirmHomeReset=false
            "widgets" -> homePicker=false
            "layout" -> homeMenu=null
            else -> sheet=null
        }
    }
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
        modalBounds?.takeIf { modalLens }?.translate(-feedOrigin),
        headerLens || navLens || miniLens || editLens || modalLens || dragRect != null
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
        SharedTransitionLayout(Modifier.fillMaxSize().then(if(modalLens) Modifier.clearAndSetSemantics {} else Modifier)
            .onGloballyPositioned { feedOrigin = it.positionInRoot() }
            .then(if(lensEffect != null) Modifier.graphicsLayer { renderEffect = lensEffect } else Modifier)) {
            Box(Modifier.fillMaxSize()) {
            AppBackground(themeRecord,m.playing,m.youtubeAccountRevision,prepared,m.backgroundPreferences,
                motionEnabled=m.motionBackground,modifier=Modifier.fillMaxSize())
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
                                Screen.HOME -> HomeScreen(m,homeScroll,{ sheet="About" },homeClearance,topClearance,homeEditing,{ homeEditing=it },{ homeDrag=it },homeViewport,homePicker,{homePicker=it},homeMenu,{homeMenu=it})
                                Screen.SEARCH -> SearchScreen(m,searchScroll,if(searchKeyboardVisible)0.dp else chromeClearance,topClearance)
                                Screen.LIBRARY -> LibraryScreen(m,libraryScroll,{ audio.launch(arrayOf("audio/*")) },chromeClearance,topClearance,
                                    onLayout={target->libraryLayoutTarget=target;sheet="Library layout"},
                                    importDownload={offlineAudio.launch(arrayOf("audio/*"))},
                                    clearHistory={sheet="Clear listening history"})
                                Screen.BROWSE -> BrowseScreen(m,browseScroll,chromeClearance,topClearance)
                                Screen.LOADING -> LoadingScreen(m,artHandoff)
                                Screen.ALBUM -> AlbumScreen(m,chooseCover,{ sheet=it },if(miniRecord != null) 78.dp else 0.dp)
                                Screen.PLAYER -> PlayerScreen(m,chooseCover,{sheet=it})
                                Screen.SETTINGS -> SettingsScreen(m,settingsScroll,topClearance,chromeClearance,
                                    account={sheet="YouTube Music account"},
                                    customize={m.navigate(Screen.HOME);homeEditing=true},
                                    playback={sheet="Playback settings"},about={sheet="About"},resetHome={confirmHomeReset=true},
                                    background={sheet="Background"})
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
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).then(if(modalLens) Modifier.clearAndSetSemantics {} else Modifier)) {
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
            Text(message.orEmpty(),Modifier.padding(horizontal=20.dp).frostedChrome(19,false).padding(16.dp),color=Ink,fontSize=13.sp)
        }
        AnimatedVisibility(modalVisibility,Modifier.fillMaxSize(),
            enter=fadeIn(tween(240)),exit=fadeOut(tween(180))) {
            val blurred=lensEffect!=null && modalBounds!=null
            val bounds:(Rect)->Unit={modalBounds=it}
            val bottomAnimation=Modifier.animateEnterExit(
                enter=slideInVertically(tween(330,easing=FastOutSlowInEasing)){it},
                exit=slideOutVertically(tween(250,easing=FastOutSlowInEasing)){it})
            when(shownPopup) {
                "reset" -> GlassConfirmDialog(
                    title="Reset Home layout?",
                    message="This restores default layouts and hidden shelves. Your saved music and account are unchanged.",
                    confirmText="Reset",dismissText="Cancel",
                    backdropBlurred=blurred,onBounds=bounds,
                    onDismiss={confirmHomeReset=false},
                    onConfirm={m.updateHomePreferences(HomePreferences());confirmHomeReset=false})
                "widgets" -> GlassBottomSheet("Add widgets",blurred,bounds,{homePicker=false},bottomAnimation) {
                    HomeWidgetPickerContent(m){homePicker=false}
                }
                "layout" -> (homeMenu ?: lastMenu)?.let { menu ->
                    homeSections(m).firstOrNull { it.homeKey()==menu.key }?.let { section ->
                        GlassModalSurface("Choose layout",GlassPlacement.ANCHORED,blurred,bounds,
                            {homeMenu=null},anchor=menu.point) {
                            HomeLayoutPopupContent(m,section){homeMenu=null}
                        }
                    }
                }
                "login" -> if(showAccountLogin) YouTubeLoginScreen(m,blurred,bounds) {
                    if (!m.youtubeAccountConnected) m.cancelYoutubeLogin()
                    showAccountLogin=false
                }
                "sheet:Clear listening history" -> GlassConfirmDialog(
                    title="Clear listening history?",message="Remove your recent listening history from Vesper on this device?",
                    confirmText="Clear",dismissText="Cancel",backdropBlurred=blurred,onBounds=bounds,
                    onDismiss={sheet=null},onConfirm={m.clearListeningHistory();sheet=null})
                "sheet:Background" -> GlassBottomSheet("Background",blurred,bounds,{sheet=null},bottomAnimation) {
                    BackgroundSettings(m.backgroundPreferences,prepared?.pigment,
                        onApply={m.updateBackgroundPreferences(it);sheet=null})
                }
                "sheet:Library layout" -> GlassBottomSheet("Library layout",blurred,bounds,{sheet=null},bottomAnimation) {
                    LayoutChoiceContent(libraryLayoutTarget.label,m.libraryViews.choice(libraryLayoutTarget),
                        onChoose={choice->m.updateLibraryLayout(libraryLayoutTarget,choice);sheet=null},
                        description=if(libraryLayoutTarget==LibraryLayoutTarget.ALL)
                            "Choose a layout for all sections except dated History" else "Choose a layout for this section")
                }
                else -> if(shownPopup?.startsWith("sheet:")==true) {
                    val name=shownPopup.removePrefix("sheet:")
                    val r=if(m.screen==Screen.PLAYER)m.currentRecord ?:m.selected else m.selected
                    GlassBottomSheet(name,blurred,bounds,{sheet=null},bottomAnimation) {
                        key(name) {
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
                            Text("Vesper\nMusic, in your hands.\n\nYouTube Music browsing uses our own Kotlin client. Remote playback uses Media3 when a direct audio stream is available. Import local audio for native playback and cover-reactive atmosphere.",color=Muted,lineHeight=24.sp)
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
                }
            }
        }
        // Registered after child screen handlers: a modal always owns the Back action.
        BackHandler(modalLens) { dismissPopup() }

    }
}
