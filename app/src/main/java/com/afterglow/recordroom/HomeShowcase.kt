package com.afterglow.recordroom

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val gutter = 20.dp
private fun Record.kindLabel() = if (isDemo) "Preview" else when(remoteKind) {
    YouTubeKind.SONG -> "Song"
    YouTubeKind.ARTIST -> "Artist"
    YouTubeKind.PLAYLIST -> "Playlist"
    else -> "Album"
}

@Composable
internal fun HomeScreen(m: RoomModel, state: LazyListState, about: () -> Unit) {
    var retry by remember { mutableIntStateOf(0) }
    var handledRetry by remember { mutableIntStateOf(0) }
    LaunchedEffect(m.source, m.youtubeAccountRevision, retry) {
        val force = retry != handledRetry
        handledRetry = retry
        if(m.includesYouTube) {
            m.loadRemoteHome(force = force)
            m.loadRemoteExplore(force = force)
        }
    }
    val live = if(m.includesYouTube) m.remoteHome.distinctBy { it.id } else emptyList()
    val demos = if(m.source == Source.SPOTIFY || m.source == Source.BOTH) m.demos.filter { it.source == Source.SPOTIFY } else emptyList()
    val albums = live.filter { it.remoteKind == YouTubeKind.ALBUM }
    val songs = live.filter { it.remoteKind == YouTubeKind.SONG }
    val mixes = live.filter { it.remoteKind == YouTubeKind.PLAYLIST }
    val artists = live.filter { it.remoteKind == YouTubeKind.ARTIST }
    val featured = albums.firstOrNull() ?: mixes.firstOrNull() ?: songs.firstOrNull() ?: demos.firstOrNull() ?: artists.firstOrNull()
    val quick = (listOfNotNull(songs.firstOrNull(), albums.firstOrNull { it.id != featured?.id }, mixes.firstOrNull(), artists.firstOrNull()) + live + demos)
        .filter { it.id != featured?.id }.distinctBy { it.id }.take(4)
    val saved = m.records.filter { it.id in m.liked }
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(top=8.dp,bottom=24.dp), verticalArrangement=Arrangement.spacedBy(24.dp)) {
        item {
            Column(Modifier.padding(horizontal=gutter)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Eyebrow("THE LISTENING ROOM")
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick={retry++}) { Text("Refresh",fontSize=12.sp,color=Muted) }
                }
                Spacer(Modifier.height(5.dp))
                Headline("Discover.",43)
                Text("Find something worth listening to.",color=Muted,fontSize=13.sp)
            }
        }
        if(m.includesYouTube && m.remoteHomeLoading) item {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal=gutter),color=Accent)
        }
        if(m.includesYouTube && m.remoteHomeError != null) item {
            Row(Modifier.padding(horizontal=gutter).fillMaxWidth().glass(18).padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(m.remoteHomeError.orEmpty(),Modifier.weight(1f),color=Muted,fontSize=12.sp)
                TextButton(onClick={retry++}) { Text("Retry") }
            }
        }
        if(featured != null) item { Spotlight(featured,m,about) }
        if(quick.isNotEmpty()) item {
            Column(Modifier.padding(horizontal=gutter),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                HomeHeading("Quick picks","A little bit of everything")
                quick.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        pair.forEach { r ->
                            Row(Modifier.weight(1f).height(68.dp).glass(14).clickable { m.open(r) }.padding(6.dp),verticalAlignment=Alignment.CenterVertically) {
                                Cover(r,Modifier.size(52.dp).clip(RoundedCornerShape(9.dp)))
                                Column(Modifier.weight(1f).padding(horizontal=8.dp)) {
                                    Text(r.title,color=Ink,fontSize=12.sp,fontWeight=FontWeight.SemiBold,maxLines=2,lineHeight=15.sp,overflow=TextOverflow.Ellipsis)
                                    Text(r.kindLabel(),color=Muted,fontSize=10.sp)
                                }
                            }
                        }
                        if(pair.size==1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        if(albums.isNotEmpty()) item { ArtworkRail("Albums to explore","Full-length listening",albums,m) }
        if(m.includesYouTube) m.remoteExplore?.newReleaseAlbums?.takeIf { it.isNotEmpty() }?.let { releases ->
            item { ArtworkRail("New releases", "Fresh albums from YouTube Music", releases, m) }
        }
        if(m.includesYouTube) m.remoteExplore?.moodsAndGenres?.takeIf { it.isNotEmpty() }?.let { moods ->
            item {
                Column(Modifier.padding(horizontal = gutter), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HomeHeading("Moods and genres", "Browse by the sound you want")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        items(moods, key = { it.endpoint.browseId + it.title }) { mood ->
                            TextButton(onClick = { m.openBrowse(mood.endpoint, mood.title) }, modifier = Modifier.glass(18).padding(horizontal = 4.dp)) {
                                Text(mood.title, color = Ink, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        if(m.remoteExploreLoading && m.remoteExplore == null) item {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = gutter), color = Accent)
        }
        if(m.includesYouTube && m.remoteExploreError != null) item {
            Text(m.remoteExploreError.orEmpty(), Modifier.padding(horizontal = gutter), color = Muted, fontSize = 12.sp)
        }
        if(songs.isNotEmpty()) item {
            Column(Modifier.padding(horizontal=gutter)) {
                HomeHeading("Pick a track","Straight to the music")
                Spacer(Modifier.height(12.dp))
                Column(Modifier.fillMaxWidth().glass(20).padding(10.dp)) {
                    songs.take(8).forEachIndexed { i,r ->
                        if(i>0) HorizontalDivider(color=Ink.copy(alpha=.07f),modifier=Modifier.padding(start=62.dp))
                        HomeSong(r,r.title,m)
                    }
                }
            }
        }
        if(mixes.isNotEmpty()) item {
            Column {
                HomeHeading("Find your mix","Playlists to get lost in",Modifier.padding(horizontal=gutter))
                Spacer(Modifier.height(12.dp))
                LazyRow(contentPadding=PaddingValues(horizontal=gutter),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    items(mixes.take(20),key={it.id}) { r ->
                        Box(Modifier.width(248.dp).height(158.dp).clip(RoundedCornerShape(22.dp)).clickable { m.open(r) }) {
                            Cover(r,Modifier.matchParentSize())
                            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.85f)))))
                            Column(Modifier.align(Alignment.BottomStart).padding(14.dp).padding(end=42.dp)) {
                                Eyebrow("PLAYLIST",Ink)
                                Text(r.title,color=Ink,fontSize=20.sp,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
                            }
                            GlassIcon(RecordIcons.Play,"Play playlist",Modifier.align(Alignment.BottomEnd).padding(12.dp),size=44){m.play(r)}
                        }
                    }
                }
            }
        }
        if(artists.isNotEmpty()) item {
            Column {
                HomeHeading("Explore artists","Go deeper into their sound",Modifier.padding(horizontal=gutter))
                Spacer(Modifier.height(12.dp))
                LazyRow(contentPadding=PaddingValues(horizontal=gutter),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    items(artists.take(20),key={it.id}) { r ->
                        Column(Modifier.width(112.dp).clickable { m.open(r) },horizontalAlignment=Alignment.CenterHorizontally) {
                            Cover(r,Modifier.size(100.dp).clip(CircleShape))
                            Spacer(Modifier.height(8.dp))
                            Text(r.title,color=Ink,fontSize=13.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                            Text("Artist",color=Muted,fontSize=11.sp)
                        }
                    }
                }
            }
        }
        if(m.includesYouTube && m.homeContinuation != null) item {
            Box(Modifier.fillMaxWidth().padding(horizontal=gutter),contentAlignment=Alignment.Center) {
                TextButton(onClick=m::loadMoreHome, enabled=!m.homeMoreLoading, modifier=Modifier.fillMaxWidth().glass(18)) {
                    Text(if(m.homeMoreLoading) "Loading more…" else "Load more from YouTube Music", color=Ink, fontSize=13.sp)
                }
            }
        }
        if(demos.isNotEmpty()) item { ArtworkRail("Record room previews","Spotify • sample catalog",demos,m) }
        if(demos.isNotEmpty()) item {
            Column(Modifier.padding(horizontal=gutter)) {
                HomeHeading("Sample listening","Preview tracks")
                Spacer(Modifier.height(12.dp))
                Column(Modifier.fillMaxWidth().glass(20).padding(10.dp)) {
                    demos.forEach { r -> r.tracks.firstOrNull()?.let { HomeSong(r,it.title,m) } }
                }
            }
        }
        if(featured==null && !m.remoteHomeLoading && m.remoteHomeError==null) item {
            Column(Modifier.padding(horizontal=gutter).fillMaxWidth().glass(22).padding(18.dp)) {
                Text("Nothing on the deck yet",color=Ink,fontSize=19.sp)
                TextButton(onClick={m.navigate(Screen.SEARCH)}) { Text("Discover music") }
            }
        }
        item {
            Column(Modifier.padding(horizontal=gutter)) {
                HomeHeading("Your shelf","Keep the good ones close")
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth().glass(22).clickable { m.navigate(Screen.LIBRARY) }.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                    if(saved.isNotEmpty()) {
                        Box(Modifier.width(100.dp).height(68.dp)) {
                            saved.take(3).asReversed().forEachIndexed { i,r ->
                                Cover(r,Modifier.offset(x=(i*16).dp).size(62.dp).graphicsLayer { rotationZ=(i-1)*7f }.clip(RoundedCornerShape(9.dp)))
                            }
                        }
                    } else Box(Modifier.size(64.dp).glass(18),contentAlignment=Alignment.Center) {
                        Icon(RecordIcons.Library,null,tint=Accent,modifier=Modifier.size(30.dp))
                    }
                    Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                        Text("Your collection",color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
                        Text(if(saved.isEmpty()) "Save your favorites" else "${saved.size} saved",color=Muted,fontSize=12.sp)
                    }
                    Icon(RecordIcons.Chevron,"Open library",tint=Muted)
                }
            }
        }
    }
}

@Composable
internal fun BrowseScreen(m: RoomModel) {
    val page = m.remoteBrowse
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = gutter),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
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
            Row(Modifier.fillMaxWidth().height(72.dp).glass(14).clickable { m.open(record) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(record, Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(record.title, color = Ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(record.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(RecordIcons.Chevron, null, tint = Muted)
            }
        }
        if (page?.continuation != null) item {
            TextButton(onClick = m::loadMoreBrowse, enabled = !m.remoteBrowseLoading, modifier = Modifier.fillMaxWidth()) {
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
private fun Spotlight(r:Record,m:RoomModel,about:()->Unit) {
    Box(Modifier.padding(horizontal=gutter).fillMaxWidth().height(265.dp).clip(RoundedCornerShape(28.dp)).clickable { m.open(r) }) {
        Cover(r,Modifier.matchParentSize(),r.title)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha=.2f),.32f to Color.Transparent,.65f to Color.Black.copy(alpha=.55f),1f to Color(0xf5100d13))))
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.clip(CircleShape).background(Color.Black.copy(alpha=.55f)).padding(horizontal=10.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                ProviderIcon(r.source,Modifier.size(15.dp))
                Eyebrow(r.kindLabel().uppercase(),Ink)
            }
            Spacer(Modifier.weight(1f))
            GlassIcon(RecordIcons.More,"About",size=40,onClick=about)
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(18.dp)) {
            Eyebrow("IN THE SPOTLIGHT",Ink)
            Spacer(Modifier.height(4.dp))
            Text(r.title,color=Ink,fontSize=30.sp,lineHeight=32.sp,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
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
    Row(Modifier.fillMaxWidth().height(67.dp).clickable { m.open(r) }.padding(horizontal=2.dp),verticalAlignment=Alignment.CenterVertically) {
        Cover(r,Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
            Text(title,color=Ink,fontSize=14.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(r.artist,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        GlassIcon(RecordIcons.Play,"Play $title",size=44){m.play(r)}
    }
}
