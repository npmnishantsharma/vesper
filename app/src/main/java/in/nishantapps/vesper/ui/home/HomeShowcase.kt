package `in`.nishantapps.vesper.ui.home

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.data.home.*
import `in`.nishantapps.vesper.playback.insights.*
import `in`.nishantapps.vesper.ui.insights.MoodSessionDialog
import `in`.nishantapps.vesper.ui.components.*

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.Spring
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import kotlin.math.abs
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val gutter = 20.dp
internal val HomeEditFrameInset = 8.dp
private val editInnerPadding = 10.dp
private fun Record.kindLabel() = when(remoteKind) {
    YouTubeKind.SONG -> "Song"
    YouTubeKind.ARTIST -> "Artist"
    YouTubeKind.PLAYLIST -> "Playlist"
    else -> "Album"
}

internal fun homeSections(m:RoomModel):List<YouTubeSection> {
    return buildList<YouTubeSection> {
        add(YouTubeSection("Speed Dial",m.speedDialRecords,YouTubeEndpoint("vesper-speed-dial"),layout=HomeLayout.GRID))
        add(YouTubeSection("Recently played",m.recentlyPlayedSongs,YouTubeEndpoint("vesper-recent-history"),
            layout=HomeLayout.LIST))
        add(YouTubeSection("Made for you",m.dailyMixRecords,YouTubeEndpoint("vesper-daily-mixes"),
            subtitle=m.dailyMixDate?.let{"Updated · "+it.format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))} ?: "Daily rotation",layout=HomeLayout.CAROUSEL))
        add(YouTubeSection("Mood sessions",emptyList(),subtitle="Choose your listening mood",layout=HomeLayout.GRID,
            destinations=SessionMood.entries.map{YouTubeMoodGenre(it.label,it.endpoint,null)}))
        if (m.includesYouTube) {
            addAll(m.remoteHomeSections)
            val grouped = m.remoteHomeSections.flatMap { it.records }.map { it.id }.toSet()
            val remaining = m.remoteHome.filter { it.id !in grouped }
            if (remaining.isNotEmpty()) add(YouTubeSection("More music", remaining, layout = HomeLayout.CAROUSEL))
            m.remoteExplore?.let { page ->
                if (page.newReleaseAlbums.isNotEmpty() && none { it.title.equals("New releases", true) })
                    add(YouTubeSection("New releases", page.newReleaseAlbums,
                        YouTubeEndpoint("FEmusic_new_releases_albums"), "Fresh albums from YouTube Music", HomeLayout.CAROUSEL))
                if (page.moodsAndGenres.isNotEmpty() && none { it.title.equals("Moods and genres", true) })
                    add(YouTubeSection("Moods and genres", emptyList(), subtitle = "Browse by sound",
                        layout = HomeLayout.GRID, destinations = page.moodsAndGenres))
            }
        }
        val saved = m.records.filter { it.id in m.liked }
        if (saved.isNotEmpty()) add(YouTubeSection("Your collection", saved, layout = HomeLayout.GRID))
        if (m.localRecords.isNotEmpty()) add(YouTubeSection("On your device", m.localRecords, layout = HomeLayout.LIST))
    }.let { mergeHomeSections(emptyList(), it) }
}

internal data class HomeMenuAnchor(val key:String,val point:Offset)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeScreen(m: RoomModel, state: LazyListState, about: () -> Unit, bottomClearance: Dp, topClearance: Dp,
    editing: Boolean, onEditingChange: (Boolean) -> Unit,
    onDragOverlay: (HomeDragOverlay?) -> Unit, viewport: HomeViewportStore,
    picker: Boolean, onPickerChange: (Boolean) -> Unit,
    menu:HomeMenuAnchor?, onMenuChange:(HomeMenuAnchor?)->Unit) {
    var retry by remember { mutableIntStateOf(0) }
    var handledRetry by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var initialFetchComplete by remember(m.youtubeAccountRevision) { mutableStateOf(false) }
    val refreshState = rememberPullToRefreshState()
    fun requestRefresh() {
        if (!editing && !refreshing && m.includesYouTube) {
            refreshing = true
            retry++
        }
    }
    val options = m.homePreferences
    val editHorizontal by animateDpAsState(if(editing) HomeEditFrameInset+editInnerPadding else 0.dp,tween(220),label="widget side padding")
    val editVertical by animateDpAsState(if(editing) editInnerPadding else 0.dp,tween(220),label="widget vertical padding")
    val menuKey=menu?.key
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragTop by remember { mutableFloatStateOf(0f) }
    var dragHeight by remember { mutableIntStateOf(0) }
    var viewportBounds by remember { mutableStateOf(Rect.Zero) }
    var dragFinger by remember { mutableFloatStateOf(0f) }
    var dragDirection by remember { mutableIntStateOf(0) }
    var expectedIndex by remember { mutableIntStateOf(-1) }
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    fun enterEdit() {
        if (!editing) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onEditingChange(true)
        }
    }
    LaunchedEffect(editing) {
        if (!editing) { onMenuChange(null); dragKey = null }
    }
    LaunchedEffect(picker) { if(picker) onMenuChange(null) }
    fun update(value: HomePreferences) {
        m.updateHomePreferences(value)
    }
    LaunchedEffect(m.source, m.youtubeAccountRevision, retry) {
        val force = retry != handledRetry
        handledRetry = retry
        if (force && m.includesYouTube) refreshing = true
        try {
            if (m.includesYouTube) {
                m.loadRemoteHome(force = force)
                m.loadRemoteExplore(force = force)
            }
            initialFetchComplete=true
        } finally {
            refreshing = false
        }
    }
    LaunchedEffect(m.youtubeAccountRevision,m.remoteHome,m.remoteHomeSections,m.liked,m.localRecords,m.nativePlaylists,m.listeningHistory,m.speedDialPins) {
        while(true) {
            m.refreshDailyMixes()
            delay(60_000)
        }
    }
    val onlineContent=m.remoteHome.isNotEmpty() || m.remoteHomeSections.isNotEmpty() ||
        m.remoteExplore?.let { it.newReleaseAlbums.isNotEmpty() || it.moodsAndGenres.isNotEmpty() }==true
    if(showHomeSkeleton(m.homeSnapshotReady,onlineContent,initialFetchComplete)) {
        // A separate noninteractive viewport cannot overwrite the saved Home scroll anchor.
        HomeLoadingSkeleton(topClearance,bottomClearance,options.compact)
        return
    }
    val sections by remember(m) { derivedStateOf { homeSections(m) } }
    val byKey=remember(sections){sections.associateBy { it.homeKey() }}
    val keys=remember(sections){sections.map { it.homeKey() }}
    val visible=remember(sections,options) {
        options.ordered(keys).filterNot { it in options.hidden }.mapNotNull(byKey::get)
    }
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var restored by remember(viewport) { mutableStateOf(false) }
    LaunchedEffect(viewport, m.homeSnapshotReady, visible.isNotEmpty()) {
        if(restored || !m.homeSnapshotReady || visible.isEmpty()) return@LaunchedEffect
        val anchor=viewport.vertical
        snapshotFlow { state.layoutInfo.totalItemsCount }.first { it>0 }
        val prefix=if(m.remoteHomeError!=null) 1 else 0
        val index=visible.indexOfFirst { "shelf:"+it.homeKey()==anchor.key }
        val target=if(index>=0) index+prefix else anchor.index.coerceAtMost(state.layoutInfo.totalItemsCount-1)
        state.scrollToItem(target.coerceAtLeast(0),anchor.offset)
        restored=true
    }
    fun captureViewport() {
        if(!restored || !m.homeSnapshotReady || state.layoutInfo.totalItemsCount==0) return
        val index=state.firstVisibleItemIndex
        val key=state.layoutInfo.visibleItemsInfo.firstOrNull { it.index==index }?.key as? String ?: ""
        viewport.setVertical(HomeAnchor(index,state.firstVisibleItemScrollOffset,key))
    }
    val capture by rememberUpdatedState({ captureViewport() })
    LaunchedEffect(viewport,restored) {
        if(!restored) return@LaunchedEffect
        while(true) { delay(1000); capture(); viewport.flush() }
    }
    DisposableEffect(viewport,lifecycle) {
        val observer=LifecycleEventObserver { _,event ->
            if(event==Lifecycle.Event.ON_PAUSE || event==Lifecycle.Event.ON_STOP) { capture(); viewport.flush() }
        }
        lifecycle.addObserver(observer)
        onDispose { capture(); viewport.flush(); lifecycle.removeObserver(observer) }
    }
    val nearEnd by remember(state) { derivedStateOf {
        val info = state.layoutInfo
        (state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0) &&
            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - 3
    } }
    LaunchedEffect(nearEnd, m.homeContinuation, m.homeMoreLoading, m.remoteHomeError, editing, refreshing,restored) {
        if (restored && nearEnd && !refreshing && !editing && m.includesYouTube && m.homeContinuation != null &&
            !m.homeMoreLoading && m.remoteHomeError == null) m.loadMoreHome()
    }
    // Coordinates are relative to the same list viewport throughout the gesture.
    fun topOf(item: LazyListItemInfo): Float =
        (item.offset - state.layoutInfo.viewportStartOffset).toFloat()
    fun shelfAt(y: Float): LazyListItemInfo? = state.layoutInfo.visibleItemsInfo.firstOrNull {
        (it.key as? String)?.startsWith("shelf:") == true && y >= topOf(it) && y < topOf(it) + it.size
    }
    fun maybeMove(direction: Int) {
        val key = dragKey ?: return
        if (direction == 0) return
        val info = state.layoutInfo
        val current = info.visibleItemsInfo.firstOrNull { it.key == "shelf:$key" } ?: return
        if (expectedIndex >= 0 && current.index != expectedIndex) return
        expectedIndex = -1
        val target = info.visibleItemsInfo.filter {
            (it.key as? String)?.startsWith("shelf:") == true &&
                if (direction > 0) it.index > current.index else it.index < current.index
        }.let { if (direction > 0) it.minByOrNull { it.index } else it.maxByOrNull { it.index } } ?: return
        val threshold = topOf(target) + target.size / 2f
        val crossed = if (direction > 0) dragTop + current.size >= threshold else dragTop <= threshold
        if (!crossed) return
        val targetKey = (target.key as String).removePrefix("shelf:")
        val next = options.moveWidget(keys, key, targetKey)
        if (next != options) {
            expectedIndex = target.index
            // Keep the viewport anchored by position, rather than by the moving shelf key.
            if (state.firstVisibleItemIndex in minOf(current.index, target.index)..maxOf(current.index, target.index)) {
                state.requestScrollToItem(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
            }
            update(next)
        }
    }
    val latestMove by rememberUpdatedState<(Int) -> Unit>({ maybeMove(it) })
    val latestHold by rememberUpdatedState<(Offset) -> String?>({ point ->
        if (!editing) {
            // The first five-second hold only enters edit mode.
            enterEdit()
            null
        } else {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        onPickerChange(false); onMenuChange(null)
        val hit = shelfAt(point.y)
        val key = (hit?.key as? String)?.removePrefix("shelf:")
        if (hit != null && key != null) {
            dragTop = topOf(hit)
            dragHeight = hit.size
            dragFinger = point.y
            expectedIndex = -1
        }
        key
        }
    })
    val latestDrag by rememberUpdatedState<(String, Offset) -> Unit>({ key, point ->
        if (dragKey == null) { dragKey = key; onMenuChange(null) }
        val delta = point.y - dragFinger
        dragTop += delta
        dragFinger = point.y
        if (abs(delta) > .5f) dragDirection = if (delta > 0) 1 else -1
        latestMove(dragDirection)
    })
    val latestFinish by rememberUpdatedState<(String?, Offset, Boolean, Boolean) -> Unit>({ key, point, moved, canceled ->
        if (!moved && !canceled && key != null) {
            onMenuChange(HomeMenuAnchor(key,viewportBounds.topLeft+point))
        }
        dragKey = null
        dragDirection = 0
        expectedIndex = -1
    })
    LaunchedEffect(dragKey) {
        if (dragKey == null) return@LaunchedEffect
        while (dragKey != null) {
            withFrameNanos { }
            val info = state.layoutInfo
            val viewportHeight = info.viewportSize.height.toFloat()
            val edge = with(density) { 68.dp.toPx() }
            val lower = viewportHeight - with(density) { (bottomClearance + 16.dp).toPx() }
            val speed = when {
                dragFinger < edge -> -((edge - dragFinger) / edge).coerceIn(0f, 1f)
                dragFinger > lower - edge -> ((dragFinger - lower + edge) / edge).coerceIn(0f, 1f)
                else -> 0f
            } * with(density) { 16.dp.toPx() }
            if (abs(speed) > .5f) {
                state.scrollBy(speed)
                latestMove(if (speed > 0) 1 else -1)
            } else latestMove(dragDirection)
        }
    }
    val latestOverlayCallback by rememberUpdatedState(onDragOverlay)
    val liftedSection = dragKey?.let(byKey::get)
    val lifted = if (editing && liftedSection != null && dragHeight > 0 && viewportBounds.width > 0f) {
        val chosen = options.layouts[liftedSection.homeKey()] ?: HomeLayout.AUTO
        HomeDragOverlay(liftedSection, if (chosen == HomeLayout.AUTO) liftedSection.layout else chosen,
            options.compact, options.showSubtitles, options.showPlayButtons,
            Rect(viewportBounds.left, viewportBounds.top + dragTop, viewportBounds.right,
                viewportBounds.top + dragTop + dragHeight))
    } else null
    SideEffect { latestOverlayCallback(lifted) }
    DisposableEffect(Unit) { onDispose { latestOverlayCallback(null) } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize().onGloballyPositioned {
        val origin = it.positionInRoot()
        viewportBounds = Rect(origin.x,origin.y,origin.x+it.size.width,origin.y+it.size.height)
    }.homeShelfGesture(
        editing = editing,
        onHold = { latestHold(it) },
        onDrag = { key, point -> latestDrag(key, point) },
        onFinish = { key, point, moved, canceled -> latestFinish(key, point, moved, canceled) }
    ).pullToRefresh(isRefreshing = refreshing, state = refreshState,
        enabled = !editing && m.includesYouTube, onRefresh = { requestRefresh() })) {
    val waitingForAnchor=!restored && visible.isNotEmpty() &&
        (viewport.vertical.index>0 || viewport.vertical.offset>0)
    LazyColumn(Modifier.fillMaxSize().graphicsLayer { alpha=if(waitingForAnchor)0f else 1f }, state = state,
        contentPadding = PaddingValues(top = topClearance + 8.dp, bottom = 24.dp + bottomClearance),
        verticalArrangement = Arrangement.spacedBy(if (options.compact) 18.dp else 28.dp)) {
        if (m.includesYouTube && m.remoteHomeError != null) item(key = "home-error") {
            Row(Modifier.padding(horizontal = gutter).fillMaxWidth().glass(18).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(m.remoteHomeError.orEmpty(), Modifier.weight(1f), color = Muted, fontSize = 12.sp)
                Text("Pull down to retry", color = Muted, fontSize = 11.sp)
            }
        }
        items(visible, key = { "shelf:" + it.homeKey() }) { section ->
            val key = section.homeKey()
            val chosen = options.layouts[key] ?: HomeLayout.AUTO
            val dragging = dragKey == key
            val offset = if (dragging) state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "shelf:$key" }
                ?.let { dragTop - topOf(it) } ?: 0f else 0f
            val translation by animateFloatAsState(offset, if (dragging) snap() else spring(stiffness = Spring.StiffnessMediumLow), label = "shelf position")
            val outline by animateFloatAsState(if (editing) .88f else 0f, label = "widget outline")
            Box(Modifier.fillMaxWidth()
                .animateItem(placementSpec = if (dragging) null else spring(dampingRatio = .82f, stiffness = Spring.StiffnessMediumLow))
                .zIndex(if (dragging) 2f else if (menuKey == key) 1f else 0f)
                .graphicsLayer { translationY = translation; alpha = if(dragging && lifted != null) 0f else 1f }
                .semantics { onLongClick(if (editing) "Change shelf layout" else "Enter Home edit mode") {
                    if (editing) {
                        onMenuChange(HomeMenuAnchor(key,viewportBounds.topLeft+
                            Offset(viewportBounds.width/2f,state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "shelf:$key" }?.let { topOf(it) } ?: 0f)))
                    } else enterEdit()
                    true
                } }) {
                Box(Modifier.fillMaxWidth().padding(horizontal=editHorizontal,vertical=editVertical).clipToBounds()) {
                    Box(Modifier.fillMaxWidth().animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))) {
                        HomeShelf(section, if (chosen == HomeLayout.AUTO) section.layout else chosen, options.compact, m, about,
                            options.showSubtitles, options.showPlayButtons,viewport,
                            contentGutter=(gutter-editHorizontal).coerceAtLeast(0.dp))
                    }
                }
                if (outline > 0f) HomeEditFrame(Modifier.matchParentSize().padding(horizontal=HomeEditFrameInset),outline)
            }
        }
        if (visible.isEmpty() && !m.remoteHomeLoading) item(key = "home-empty") {
            Column(Modifier.padding(horizontal = gutter).fillMaxWidth().glass(22).padding(18.dp)) {
                Text(if (sections.isEmpty()) "Nothing on the deck yet" else "All sections are hidden", color = Ink, fontSize = 19.sp)
                if (!editing) Text(if (sections.isEmpty()) "Pull down to try again." else "Hold for 5 seconds to edit.",
                    color = Muted, fontSize = 13.sp)
            }
        }
        if (m.includesYouTube && m.homeContinuation != null) item(key = "home-more") {
            GlassActionButton(onClick = m::loadMoreHome, enabled = !m.homeMoreLoading,
                modifier = Modifier.padding(horizontal = gutter).fillMaxWidth().glass(18)) {
                Text(if (m.homeMoreLoading) "Loading more…" else "Load more recommendations", color = Ink)
            }
        }
    }
    if (!restored && visible.isNotEmpty() &&
        (viewport.vertical.index>0 || viewport.vertical.offset>0)) {
        HomeLoadingSkeleton(topClearance,bottomClearance,options.compact,opaque=true)
    }
    if (!editing && m.includesYouTube) {
        PullToRefreshDefaults.Indicator(
            state = refreshState, isRefreshing = refreshing,
            modifier = Modifier.align(Alignment.TopCenter).padding(top=topClearance),
            containerColor = Night.copy(alpha = .92f), color = Accent
        )
    }
    }
    }
}

@Composable
internal fun HomeLayoutPopupContent(m:RoomModel, selected:YouTubeSection,onDismiss:()->Unit) {
    val options=m.homePreferences
    val key=selected.homeKey()
    LayoutChoiceContent(selected.title,options.layouts[key] ?: HomeLayout.AUTO,
        onChoose={choice ->
            m.updateHomePreferences(options.copy(layouts=options.layouts+(key to choice)))
            onDismiss()
        },onRemove={
            m.updateHomePreferences(options.copy(hidden=options.hidden+key))
            onDismiss()
        })
}

@Composable
internal fun LayoutChoiceContent(
    title:String,selected:HomeLayout,onChoose:(HomeLayout)->Unit,
    onRemove:(()->Unit)?=null,description:String="Choose layout"
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Text(title,color=Ink,fontWeight=FontWeight.SemiBold,maxLines=1,
            overflow=TextOverflow.Ellipsis,modifier=Modifier.padding(8.dp))
        Text(description,color=Muted,fontSize=12.sp,modifier=Modifier.padding(horizontal=8.dp))
        HomeLayout.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                pair.forEach { choice ->
                    val active=selected==choice
                    Column(Modifier.weight(1f).glass(14,if(active)1.5f else .75f)
                        .clickable { onChoose(choice) }.padding(8.dp),
                        verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        LayoutGlyph(choice)
                        Text(choice.label,color=if(active)Accent else Ink,fontSize=11.sp,maxLines=1)
                    }
                }
                if(pair.size==1)Spacer(Modifier.weight(1f))
            }
        }
        if(onRemove!=null)GlassActionButton(onClick=onRemove){Text("Remove widget",color=Accent)}
    }
}

@Composable
internal fun HomeWidgetPickerContent(m:RoomModel,onDismiss:()->Unit) {
    val options=m.homePreferences
    val sections=homeSections(m)
    val byKey=sections.associateBy { it.homeKey() }
    val keys=sections.map { it.homeKey() }
    val ordered=options.ordered(keys)
    Column(Modifier.fillMaxWidth().heightIn(max=420.dp).padding(14.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        var query by remember { mutableStateOf("") }
        Text("Add widgets", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        GlassTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("Find a widget") })
        val available = ordered.filter { it in options.hidden }.mapNotNull(byKey::get).filter { it.title.contains(query, true) }
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(available, key = { it.homeKey() }) { section ->
                Column(Modifier.fillMaxWidth().glass(16).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(section.title, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    WidgetArtworkPreview(section, options.layouts[section.homeKey()] ?: HomeLayout.AUTO)
                    GlassActionButton(onClick = { m.updateHomePreferences(options.addWidget(keys, section.homeKey(), options.layouts[section.homeKey()] ?: HomeLayout.AUTO)); onDismiss() }) {
                        Icon(RecordIcons.AddWidget,"Add widget",tint=Accent)
                    }
                }
            }
            if (available.isEmpty()) item { Text("No hidden widgets match. Hold a shelf and remove it to add it back later.", color = Muted, fontSize = 13.sp) }
            if (m.includesYouTube && m.homeContinuation != null) item {
                GlassActionButton(onClick = m::loadMoreHome, enabled = !m.homeMoreLoading) { Text("Load more recommendations") }
            }
        }
    }
}


/** One stable viewport-level recognizer: a stationary hold opens the context menu on release,
 * while movement after the hold drags the existing shelf. Taps and ordinary scrolls pass through. */
@Composable
private fun Modifier.homeShelfGesture(
    editing: Boolean,
    onHold: (Offset) -> String?, onDrag: (String, Offset) -> Unit,
    onFinish: (String?, Offset, Boolean, Boolean) -> Unit
): Modifier {
    val editMode by rememberUpdatedState(editing)
    val hold by rememberUpdatedState(onHold)
    val drag by rememberUpdatedState(onDrag)
    val finish by rememberUpdatedState(onFinish)
    return this.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // Capture mode at touch-down so entering edit mode never shortens an active hold.
            val timeout = if (editMode) viewConfiguration.longPressTimeoutMillis
                else maxOf(5_000L, viewConfiguration.longPressTimeoutMillis)
            val aborted = withTimeoutOrNull(timeout) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed || event.changes.count { it.pressed } != 1 ||
                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
                true
            }
            if (aborted != null) return@awaitEachGesture
            val key = hold(down.position)
            var moved = false
            var point = down.position
            var completed = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    point = change.position
                    event.changes.forEach { it.consume() }
                    if (event.changes.count { it.pressed } > 1) break
                    if (!change.pressed) { completed = true; break }
                    if (key != null && (moved || abs(point.y - down.position.y) > viewConfiguration.touchSlop)) {
                        moved = true
                        drag(key, point)
                    }
                }
            } finally { finish(key, point, moved, !completed) }
        }
    }
}

@Composable
private fun LayoutGlyph(layout: HomeLayout) {
    val c = Ink.copy(alpha = .65f)
    val muted = Ink.copy(alpha = .20f)
    Canvas(Modifier.fillMaxWidth().height(25.dp)) {
        val w = size.width; val h = size.height
        fun tile(x: Float, y: Float, width: Float, height: Float, color: Color = muted) =
            drawRoundRect(color, topLeft = Offset(x*w, y*h), size = androidx.compose.ui.geometry.Size(width*w, height*h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
        when (layout) {
            HomeLayout.GRID -> repeat(6) { tile((it%3)*.34f, (it/3)*.52f, .29f, .43f) }
            HomeLayout.LIST, HomeLayout.VERTICAL -> repeat(3) {
                tile(0f,it*.34f,.19f,.28f); tile(.25f,it*.34f+.06f,.55f,.10f,c)
            }
            HomeLayout.FEATURE -> { tile(0f,0f,1f,1f); tile(.08f,.69f,.49f,.12f,c) }
            HomeLayout.WIDE -> { tile(0f,0f,.65f,.91f); tile(.71f,0f,.29f,.91f) }
            else -> repeat(3) { tile(it*.34f,0f,.29f,.82f); tile(it*.34f,.88f,.23f,.10f,c) }
        }
    }
}

@Composable
private fun WidgetArtworkPreview(section: YouTubeSection, layout: HomeLayout) {
    val actual = if (layout == HomeLayout.AUTO) section.layout else layout
    if (section.records.isEmpty()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            section.destinations.take(3).forEach { item ->
                Box(Modifier.weight(1f).height(54.dp).glass(12).padding(6.dp), contentAlignment = Alignment.Center) {
                    Text(item.title, color = Ink, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    } else if (actual == HomeLayout.LIST || actual == HomeLayout.VERTICAL) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            section.records.take(2).forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Cover(r, Modifier.size(30.dp).clip(RoundedCornerShape(6.dp)))
                    Text(r.title, Modifier.weight(1f).padding(start = 8.dp), color = Ink, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    } else {
        val count = when (actual) { HomeLayout.FEATURE -> 1; HomeLayout.WIDE -> 2; else -> 3 }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            section.records.take(count).forEach { r ->
                Cover(r, Modifier.weight(1f).height(72.dp).clip(RoundedCornerShape(10.dp)))
            }
        }
    }
}

internal data class HomeDragOverlay(
    val section: YouTubeSection, val layout: HomeLayout, val compact: Boolean,
    val subtitles: Boolean, val playButtons: Boolean, val bounds: Rect
)

@Composable
internal fun LiftedHomeShelf(item: HomeDragOverlay, m: RoomModel, backdropBlurred: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.clearAndSetSemantics {}) {
        Box(Modifier.matchParentSize().padding(horizontal=HomeEditFrameInset)
            .shadow(12.dp,RoundedCornerShape(24.dp),clip=false)
            .frostedChrome(24,backdropBlurred))
        Box(Modifier.fillMaxWidth().padding(horizontal=HomeEditFrameInset+editInnerPadding,vertical=editInnerPadding).clipToBounds()) {
            HomeShelf(item.section,item.layout,item.compact,m,{},item.subtitles,item.playButtons,
                contentGutter=(gutter-HomeEditFrameInset-editInnerPadding).coerceAtLeast(0.dp))
        }
        HomeEditFrame(Modifier.matchParentSize().padding(horizontal=HomeEditFrameInset),1f,lifted=true)
    }
}

/**
 * A soft inward frost follows all four edges and rounded corners of the edit frame.
 * Draw only in the rim so the center stays clear and the overlay cannot intercept touches.
 */
@Composable
private fun HomeEditFrame(modifier:Modifier,alpha:Float,lifted:Boolean=false) {
    val shape=RoundedCornerShape(24.dp)
    Canvas(modifier.clip(shape).border(if(lifted)1.6.dp else 1.4.dp,
        Color.White.copy(alpha=alpha),shape)) {
        val depth=minOf(16.dp.toPx(),size.minDimension*.25f)
        if(depth<=0f) return@Canvas
        val radius=minOf(24.dp.toPx(),size.minDimension*.5f)
        val bands=24
        val step=depth/bands
        for(i in 0 until bands) {
            val inset=(i+.5f)*step
            val remaining=1f-(i+.5f)/bands
            val haze=(if(lifted).25f else .21f)*alpha*remaining*remaining
            drawRoundRect(
                color=Color.White.copy(alpha=haze),
                topLeft=Offset(inset,inset),
                size=Size(size.width-2*inset,size.height-2*inset),
                cornerRadius=CornerRadius((radius-inset).coerceAtLeast(0f)),
                style=Stroke(step*1.08f)
            )
        }
    }
}

/** Neutral glass placeholders follow the real shelf geometry, with no fake metadata. */
@Composable
private fun HomeLoadingSkeleton(topClearance:Dp,bottomClearance:Dp,compact:Boolean,opaque:Boolean=false) {
    val context=LocalContext.current
    val reduced=remember(context) { runCatching {
        android.provider.Settings.Global.getFloat(context.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,1f)==0f
    }.getOrDefault(false) }
    val phase=if(reduced) remember { mutableFloatStateOf(.35f) } else {
        val transition=rememberInfiniteTransition(label="home skeleton shimmer")
        transition.animateFloat(-.8f,1.8f,infiniteRepeatable(tween(1900,easing=LinearEasing)),label="shimmer")
    }
    val cardWidth=if(compact)112.dp else 154.dp
    Column(Modifier.fillMaxSize()
        .then(if(opaque) Modifier.background(Night.copy(alpha=.92f)) else Modifier)
        .padding(top=topClearance+8.dp,bottom=bottomClearance)
        .clip(RoundedCornerShape(1.dp))
        .clearAndSetSemantics { contentDescription="Loading Home" },
        verticalArrangement=Arrangement.spacedBy(if(compact)18.dp else 28.dp)) {
        repeat(3) { shelf ->
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                SkeletonBlock(Modifier.padding(horizontal=gutter).width(if(shelf==1)124.dp else 172.dp).height(21.dp),8,phase)
                if(shelf==1) {
                    Column(Modifier.padding(horizontal=gutter).fillMaxWidth().glass(18).padding(8.dp)) {
                        repeat(3) {
                            Row(Modifier.fillMaxWidth().height(if(compact)57.dp else 68.dp).padding(horizontal=3.dp),
                                verticalAlignment=Alignment.CenterVertically) {
                                SkeletonBlock(Modifier.size(if(compact)42.dp else 50.dp),9,phase)
                                Column(Modifier.weight(1f).padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                                    SkeletonBlock(Modifier.fillMaxWidth(.74f).height(13.dp),5,phase)
                                    SkeletonBlock(Modifier.fillMaxWidth(.42f).height(9.dp),5,phase)
                                }
                                SkeletonBlock(Modifier.size(36.dp),18,phase)
                            }
                        }
                    }
                } else {
                    // Clip at the viewport edge to match the partially visible next card.
                    Row(Modifier.fillMaxWidth().padding(start=gutter),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        repeat(3) {
                            Column(Modifier.requiredWidth(cardWidth),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                SkeletonBlock(Modifier.fillMaxWidth().aspectRatio(1f),16,phase)
                                SkeletonBlock(Modifier.fillMaxWidth(.82f).height(14.dp),5,phase)
                                SkeletonBlock(Modifier.fillMaxWidth(.56f).height(10.dp),5,phase)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SkeletonBlock(modifier:Modifier,radius:Int,phase:State<Float>) {
    Box(modifier.glass(radius,.8f)) {
        Canvas(Modifier.matchParentSize()) {
            drawRect(Color.White.copy(alpha=.035f))
            val span=(size.width+size.height).coerceAtLeast(1f)
            val x=phase.value*span
            drawRect(Brush.linearGradient(listOf(Color.Transparent,Color.White.copy(alpha=.10f),Color.Transparent),
                start=Offset(x-span*.42f,0f),end=Offset(x+span*.20f,size.height)))
        }
    }
}

@Composable
private fun rememberHomeRow(viewport: HomeViewportStore?, key: String, count: Int): LazyListState {
    val saved=remember(viewport,key) { viewport?.row(key) ?: HomeAnchor() }
    val state=androidx.compose.runtime.key(key) { rememberLazyListState(saved.index.coerceIn(0,(count-1).coerceAtLeast(0)),saved.offset) }
    LaunchedEffect(viewport,state,key) {
        if(viewport==null) return@LaunchedEffect
        snapshotFlow { HomeAnchor(state.firstVisibleItemIndex,state.firstVisibleItemScrollOffset) }
            .collect { viewport.setRow(key,it) }
    }
    return state
}

@Composable
private fun HomeShelf(section: YouTubeSection, layout: HomeLayout, compact: Boolean, m: RoomModel, about: () -> Unit, showSubtitles: Boolean, showPlayButtons: Boolean, viewport: HomeViewportStore? = null, contentGutter: Dp = gutter) {
    val records = section.records
    val isSpeedDial=section.homeKey()==SPEED_DIAL_KEY
    val isDailyMix=section.more?.browseId=="vesper-daily-mixes"
    val isRecent=section.more?.browseId=="vesper-recent-history"
    val mixScope=rememberCoroutineScope()
    var editPins by remember{mutableStateOf(false)}
    val actual = if (layout == HomeLayout.AUTO) {if(isSpeedDial)HomeLayout.GRID else HomeLayout.CAROUSEL} else layout
    val cardWidth = if (compact) 112.dp else 154.dp
    val rowKey=section.homeKey()+"|"+actual.name+"|"+compact
    val count=when(actual) {
        HomeLayout.LIST -> (records.size+(if(compact) 4 else 3))/(if(compact) 5 else 4)
        HomeLayout.FEATURE -> (records.size-1).coerceAtLeast(0)
        else -> records.size
    }
    val recordScroll=rememberHomeRow(viewport,rowKey+"|records",count)
    val destinationScroll=rememberHomeRow(viewport,rowKey+"|destinations",section.destinations.size)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(horizontal = contentGutter).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(section.title, color = Ink, fontSize = if (compact) 21.sp else 24.sp,
                    fontWeight = FontWeight.Medium, letterSpacing = (-.5).sp, maxLines = 1,
                    minLines = 1, overflow = TextOverflow.Ellipsis)
                if (showSubtitles && section.subtitle.isNotBlank()) Text(section.subtitle, color = Muted, fontSize = 12.sp,
                    maxLines = 1, minLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if(isSpeedDial && m.speedDialPins.isNotEmpty()) {
                GlassActionButton(onClick={if(!editPins)m.pruneUnavailableSpeedDial();editPins=!editPins}){Text(if(editPins)"Done" else "Edit")}
            } else if(isRecent) {
                GlassActionButton(onClick=m::openListeningHistory){Text("View all")}
            } else if(isDailyMix) {
                GlassActionButton(enabled=!m.dailyMixLoading,onClick={mixScope.launch{m.refreshDailyMixes(force=true)}}){Text("Refresh")}
            } else if(!isSpeedDial)section.more?.let { endpoint ->
                GlassActionButton(onClick = { m.openBrowse(endpoint, section.title) }) { Text("More", color = Ink) }
            }
        }
        if(isSpeedDial && editPins) {
            SpeedDialEditor(m,records,contentGutter)
        } else if(isSpeedDial && records.isEmpty()) {
            Text("Pin music from a song or album menu to keep it here.",color=Muted,fontSize=13.sp,modifier=Modifier.padding(horizontal=contentGutter))
        } else if(isRecent && records.isEmpty()) {
            Text("Songs you play appear here.",color=Muted,fontSize=13.sp,modifier=Modifier.padding(horizontal=contentGutter))
        } else if(isDailyMix && records.isEmpty()) {
            Text(if(m.dailyMixLoading)"Creating your mixes…" else "Play or save some music to build your mixes.",
                color=Muted,fontSize=13.sp,modifier=Modifier.padding(horizontal=contentGutter))
        } else if (records.isNotEmpty()) when (actual) {
            HomeLayout.LIST -> LazyRow(state=recordScroll,contentPadding = PaddingValues(horizontal = contentGutter), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(records.chunked(if (compact) 5 else 4)) { group ->
                    // Keep even the final partial page as tall as the other pages.
                    val rows = minOf(records.size, if (compact) 5 else 4)
                    val pageHeight = (if (compact) 57.dp else 68.dp) * rows + 16.dp
                    Column(Modifier.width(if (compact) 260.dp else 302.dp).height(pageHeight).glass(18).padding(8.dp)) {
                        group.forEach { HomeShelfRow(it, compact, m, showSubtitles, showPlayButtons) }
                    }
                }
            }
            HomeLayout.GRID -> Column(Modifier.padding(horizontal = contentGutter), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val columns = if (compact) 3 else 2
                records.chunked(columns).forEach { group ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        group.forEach { r -> HomeShelfCard(r, m, Modifier.weight(1f), compact, showSubtitles, showPlayButtons) }
                        repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            HomeLayout.VERTICAL -> Column(Modifier.padding(horizontal = contentGutter).fillMaxWidth().glass(18).padding(8.dp)) {
                records.forEach { HomeShelfRow(it, compact, m, showSubtitles, showPlayButtons) }
            }
            HomeLayout.WIDE -> LazyRow(state=recordScroll,contentPadding = PaddingValues(horizontal = contentGutter), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(records, key = { it.id }) {
                    HomeShelfCard(it, m, Modifier.width(if (compact) 190.dp else 258.dp), compact, showSubtitles, showPlayButtons, wide = true)
                }
            }
            HomeLayout.FEATURE -> {
                Spotlight(records.first(), m, about, contentGutter)
                if (records.size > 1) LazyRow(state=recordScroll,contentPadding = PaddingValues(horizontal = contentGutter),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(records.drop(1), key = { it.id }) { HomeShelfCard(it, m, Modifier.width(cardWidth), compact, showSubtitles, showPlayButtons) }
                }
            }
            else -> LazyRow(state=recordScroll,contentPadding = PaddingValues(horizontal = contentGutter), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(records, key = { it.id }) { HomeShelfCard(it, m, Modifier.width(cardWidth), compact, showSubtitles, showPlayButtons) }
            }
        }
        if (section.destinations.isNotEmpty()) {
            if (actual == HomeLayout.GRID || actual == HomeLayout.VERTICAL) {
                Column(Modifier.padding(horizontal = contentGutter), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    val columns = if (actual == HomeLayout.VERTICAL) 1 else 2
                    section.destinations.chunked(columns).forEach { group ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            group.forEach { mood -> HomeDestination(mood, m, Modifier.weight(1f)) }
                            repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            } else LazyRow(state=destinationScroll,contentPadding = PaddingValues(horizontal = contentGutter), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                items(section.destinations, key = { it.endpoint.browseId + "|" + it.title }) { mood ->
                    HomeDestination(mood, m, Modifier.width(172.dp))
                }
            }
        }
    }
}

@Composable
private fun SpeedDialEditor(m:RoomModel,records:List<Record>,gutter:Dp) {
    var dragging by remember{mutableStateOf<String?>(null)}
    var travel by remember{mutableFloatStateOf(0f)}
    val threshold=with(LocalDensity.current){56.dp.toPx()}
    val latest by rememberUpdatedState(records)
    Column(Modifier.fillMaxWidth().padding(horizontal=gutter).glass(18).padding(8.dp)) {
        records.forEachIndexed { index,record -> key(record.id) {
            var previousIndex by remember{mutableIntStateOf(index)}
            val displacement=remember{androidx.compose.animation.core.Animatable(0f)}
            LaunchedEffect(index) {
                if(previousIndex!=index) {
                    displacement.snapTo(displacement.value+(previousIndex-index)*threshold)
                    previousIndex=index
                    displacement.animateTo(0f,spring(dampingRatio=.82f,stiffness=Spring.StiffnessMediumLow))
                }
            }
            Row(Modifier.fillMaxWidth().height(56.dp).graphicsLayer{translationY=displacement.value}
                .zIndex(if(dragging==record.id)1f else 0f)
                .background(if(dragging==record.id)Ink.copy(alpha=.08f) else Color.Transparent)
                .padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
                Cover(record,Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
                Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
                    Text(record.title,color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=14.sp)
                    Text(record.artist,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=11.sp)
                }
                IconButton(onClick={
                    val index=latest.indexOfFirst{it.id==record.id}
                    latest.getOrNull(index-1)?.let{m.moveSpeedDial(record.id,it.id)}
                },enabled=latest.firstOrNull()?.id!=record.id) {
                    Icon(RecordIcons.Down,"Move up",Modifier.graphicsLayer{rotationZ=180f},tint=Muted)
                }
                Box(Modifier.size(40.dp).pointerInput(record.id,threshold) {
                    detectDragGesturesAfterLongPress(onDragStart={dragging=record.id;travel=0f},
                        onDragEnd={dragging=null;travel=0f},onDragCancel={dragging=null;travel=0f}) { change,delta ->
                        change.consume();travel+=delta.y
                        if(abs(travel)>=threshold) {
                            val index=latest.indexOfFirst{it.id==record.id}
                            val direction=if(travel>0)1 else -1
                            latest.getOrNull(index+direction)?.let{m.moveSpeedDial(record.id,it.id)}
                            travel=0f
                        }
                    }
                },contentAlignment=Alignment.Center){Text("≡",color=Muted,fontSize=24.sp)}
                IconButton(onClick={m.unpinSpeedDial(record.id)}){Icon(RecordIcons.Close,"Unpin",tint=Muted)}
            }
        } }
        Text("Hold the handle to reorder.",color=Muted,fontSize=11.sp,modifier=Modifier.padding(8.dp))
    }
}

@Composable
private fun HomeShelfCard(r: Record, m: RoomModel, modifier: Modifier, compact: Boolean, showSubtitles: Boolean, showPlayButtons: Boolean, wide: Boolean = false) {
    Column(modifier.songClickable(m,r) { m.open(r) }) {
        val artist = r.remoteKind == YouTubeKind.ARTIST
        // Use one artwork height for all cards in the current layout, even mixed artist/album shelves.
        Box(Modifier.fillMaxWidth().aspectRatio(if (wide) 1.65f else 1f), contentAlignment = Alignment.Center) {
            if (artist) {
                Cover(r, Modifier.fillMaxHeight().aspectRatio(1f).clip(CircleShape), r.title)
            } else {
                Cover(r, Modifier.matchParentSize().clip(RoundedCornerShape(16.dp)), r.title)
                if (showPlayButtons) GlassIcon(RecordIcons.Play, "Play " + r.title,
                    Modifier.align(Alignment.BottomEnd).padding(6.dp), size = if (compact) 34 else 40) { m.play(r) }
            }
        }
        Spacer(Modifier.height(6.dp))
        // Fixed line slots prevent long or missing metadata from moving neighboring content.
        Text(r.title, Modifier.fillMaxWidth(), color = Ink, fontSize = if (compact) 12.sp else 14.sp,
            fontWeight = FontWeight.Medium, maxLines = 1, minLines = 1, overflow = TextOverflow.Ellipsis)
        if (showSubtitles) Text(r.artist, Modifier.fillMaxWidth(), color = Muted, fontSize = 11.sp,
            maxLines = 1, minLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun HomeShelfRow(r: Record, compact: Boolean, m: RoomModel, showSubtitles: Boolean, showPlayButtons: Boolean) {
    Row(Modifier.fillMaxWidth().height(if (compact) 57.dp else 68.dp).songClickable(m,r) { m.open(r) }.padding(horizontal = 3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Cover(r, Modifier.size(if (compact) 42.dp else 50.dp).clip(RoundedCornerShape(9.dp)))
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(r.title, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (showSubtitles) Text(r.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val artist = r.remoteKind == YouTubeKind.ARTIST
        if (showPlayButtons || artist) GlassIcon(if (artist) RecordIcons.Chevron else RecordIcons.Play, if (artist) "Open artist" else "Play " + r.title,
            size = 38) { if (artist) m.open(r) else m.play(r) }
    }
}

@Composable
private fun HomeDestination(mood: YouTubeMoodGenre, m: RoomModel, modifier: Modifier) {
    val session=SessionMood.fromEndpoint(mood.endpoint.browseId)
    if(session!=null) {
        var open by remember(mood.endpoint.browseId,m.youtubeAccountRevision){mutableStateOf(false)}
        Row(modifier.height(76.dp).glass(18).clickable{open=true}.padding(12.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(Color(session.color).copy(alpha=.35f)),contentAlignment=Alignment.Center) {
                Icon(RecordIcons.Equalizer,null,tint=Color(session.color),modifier=Modifier.size(18.dp))
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(session.label,color=Ink,fontWeight=FontWeight.Medium,maxLines=1)
                Text(session.description,color=Muted,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            Icon(RecordIcons.Chevron,null,tint=Muted,modifier=Modifier.size(16.dp))
        }
        if(open)MoodSessionDialog(m,session,onDismiss={open=false})
        return
    }
    Row(modifier.height(70.dp).glass(18).clickable { m.openBrowse(mood.endpoint, mood.title) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(mood.title, Modifier.weight(1f), color = Ink, fontWeight = FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Icon(RecordIcons.Chevron, null, tint = Muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
internal fun BrowseScreen(m: RoomModel, state: LazyListState, bottomClearance: Dp, topClearance: Dp) {
    val page = m.remoteBrowse
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = gutter), state=state,
        contentPadding = PaddingValues(top = topClearance + 12.dp, bottom = 28.dp + bottomClearance),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                GlassIcon(RecordIcons.Down, "Go back", onClick = m::back)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Eyebrow("YOUTUBE MUSIC", Muted)
                    Text(m.remoteBrowseTitle, color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (m.remoteBrowseLoading && page == null) item { LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent) }
        m.remoteBrowseError?.let { error -> item { Text(error, color = Muted, fontSize = 13.sp) } }
        items(page?.records.orEmpty(), key = { it.id }) { record ->
            Row(Modifier.fillMaxWidth().height(72.dp).glass(14).songClickable(m,record) { m.open(record) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(record, Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(record.title, color = Ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(record.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if(record.playsDirectlyOnTap()) IconButton(onClick={m.openSongMenu(record)}) { Icon(RecordIcons.More,"Song options",tint=Muted) }
                else Icon(RecordIcons.Chevron, null, tint = Muted)
            }
        }
        if (page?.continuation != null) item {
            GlassActionButton(onClick = m::loadMoreBrowse, enabled = !m.remoteBrowseLoading, modifier = Modifier.fillMaxWidth()) {
                Text(if (m.remoteBrowseLoading) "Loading…" else "Load more")
            }
        }
    }
}

@Composable
private fun HomeHeading(title:String,subtitle:String,modifier:Modifier=Modifier) {
    Column(modifier) {
        Text(title,color=Ink,fontSize=23.sp,fontWeight=FontWeight.Medium,letterSpacing=(-.5).sp)
        Text(subtitle,color=Muted,fontSize=12.sp)
    }
}

@Composable
private fun Spotlight(r:Record,m:RoomModel,about:()->Unit,contentGutter:Dp=gutter) {
    Box(Modifier.padding(horizontal=contentGutter).fillMaxWidth().height(265.dp).clip(RoundedCornerShape(28.dp)).songClickable(m,r) { m.open(r) }) {
        Cover(r,Modifier.matchParentSize(),r.title)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha=.2f),.32f to Color.Transparent,.65f to Color.Black.copy(alpha=.55f),1f to Color(0xf5100d13))))
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.clip(CircleShape).background(Color.Black.copy(alpha=.55f)).padding(horizontal=10.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                ProviderIcon(r.source,Modifier.size(15.dp))
                Eyebrow(r.kindLabel().uppercase(),Ink)
            }
            Spacer(Modifier.weight(1f))
            GlassIcon(RecordIcons.Info,"About Vesper",size=40,onClick=about)
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(18.dp)) {
            Eyebrow("IN THE SPOTLIGHT",Ink)
            Spacer(Modifier.height(4.dp))
            Text(r.title,color=Ink,fontSize=30.sp,lineHeight=32.sp,fontWeight=FontWeight.SemiBold,maxLines=1,minLines=1,overflow=TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(r.artist,Modifier.weight(1f),color=Ink.copy(alpha=.85f),fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                GlassIcon(RecordIcons.Heart,"Save",selected=r.id in m.liked,size=44){m.toggleLike(r)}
                Spacer(Modifier.width(8.dp))
                val artist=r.remoteKind==YouTubeKind.ARTIST
                Box(Modifier.size(52.dp).clip(CircleShape).background(Ink).clickable { if(artist)m.open(r) else m.play(r) },contentAlignment=Alignment.Center) {
                    Icon(if(artist)RecordIcons.Chevron else RecordIcons.Play,if(artist)"Open artist" else "Play",tint=Night,modifier=Modifier.size(25.dp))
                }
            }
        }
    }
}

@Composable
private fun ArtworkRail(title:String,subtitle:String,records:List<Record>,m:RoomModel) {
    Column {
        HomeHeading(title,subtitle,Modifier.padding(horizontal=gutter))
        Spacer(Modifier.height(12.dp))
        LazyRow(contentPadding=PaddingValues(horizontal=gutter),horizontalArrangement=Arrangement.spacedBy(13.dp)) {
            items(records.take(20),key={it.id}) { r ->
                Column(Modifier.width(150.dp).clickable { m.open(r) }) {
                    Box(Modifier.size(150.dp).clip(RoundedCornerShape(18.dp))) {
                        Cover(r,Modifier.matchParentSize(),r.title)
                        Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(44.dp).clip(CircleShape).background(Color(0xe6201820)).clickable { m.play(r) },contentAlignment=Alignment.Center) {
                            Icon(RecordIcons.Play,"Play ${r.title}",tint=Ink,modifier=Modifier.size(20.dp))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(r.title,color=Ink,fontSize=14.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(r.artist,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun HomeSong(r:Record,title:String,m:RoomModel) {
    Row(Modifier.fillMaxWidth().height(67.dp).songClickable(m,r) { m.open(r) }.padding(horizontal=2.dp),verticalAlignment=Alignment.CenterVertically) {
        Cover(r,Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
            Text(title,color=Ink,fontSize=14.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(r.artist,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        GlassIcon(RecordIcons.Play,"Play $title",size=44){m.play(r)}
    }
}
