package com.afterglow.recordroom

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.*

class MainActivity : ComponentActivity() {
    private val room by viewModels<RoomModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme=darkColorScheme(background=Night,surface=Color(0xff251d27),onSurface=Ink,primary=Accent)) {
                RecordRoom(room)
            }
        }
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
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(m.message) { m.message?.let { message=it; m.message=null } }
    LaunchedEffect(message) { if(message!=null) { delay(2800);message=null } }
    BackHandler(m.screen!=Screen.HOME || sheet!=null) { if(sheet!=null)sheet=null else m.back() }
    Box(Modifier.fillMaxSize().background(Night)) {
        SharedTransitionLayout(Modifier.fillMaxSize()) {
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
                val artHandoff=if(route==Screen.ALBUM||route==Screen.LOADING) {
                    Modifier.sharedElement(
                        state=rememberSharedContentState(key="sleeve-${backdrop.id}"),
                        animatedVisibilityScope=this@AnimatedContent,
                        boundsTransform={ _,_->tween(630,easing=FastOutSlowInEasing) }
                    )
                } else Modifier
                Box(Modifier.fillMaxSize()) {
                    when(route) {
                        Screen.ALBUM -> AlbumBackdrop(backdrop, artHandoff)
                        Screen.LOADING, Screen.PLAYER -> {
                            Cover(backdrop,Modifier.fillMaxSize().graphicsLayer { alpha=.58f;scaleX=1.04f;scaleY=1.04f }.blur(5.dp))
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xb9100e14),Color(0xbf1a1017),Color(0xbc2c1823),Color(0xee110e14),Color(0xff100f13)))))
                            FluidAtmosphere(backdrop,route==Screen.PLAYER && m.playing,Modifier.fillMaxSize().graphicsLayer { alpha=.67f })
                        }
                        else -> {
                            val bg=when(route){
                                Screen.SEARCH->listOf(Color(0xff153532),Color(0xff102725),Color(0xff0d1419))
                                Screen.LIBRARY->listOf(Color(0xff2b192b),Color(0xff151319),Color(0xff090a0e))
                                else->listOf(Color(0xff39232c),Color(0xff2b1b22),Color(0xff171218),Color(0xff100f13))
                            }
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(bg)))
                        }
                    }
                    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                        if(!detail) Spacer(Modifier.height(64.dp))
                        Box(Modifier.weight(1f)) {
                            when(route) {
                                Screen.HOME -> HomeScreen(m,{ sheet="About" })
                                Screen.SEARCH -> SearchScreen(m)
                                Screen.LIBRARY -> LibraryScreen(m,{ audio.launch(arrayOf("audio/*")) },{ sheet="Liked songs" })
                                Screen.LOADING -> LoadingScreen(m,artHandoff)
                                Screen.ALBUM -> AlbumScreen(m,chooseCover,{ sheet=it })
                                Screen.PLAYER -> PlayerScreen(m,chooseCover,{sheet=it})
                            }
                        }
                        if(!detail) {
                            if(m.currentRecord?.isDemo==false) Spacer(Modifier.height(57.dp))
                            Spacer(Modifier.height(73.dp))
                        }
                    }
                }
            }
        }
        // Shared chrome stays mounted while tabs change: its selection lens slides instead of resetting.
        val showChrome=m.screen in listOf(Screen.HOME,Screen.SEARCH,Screen.LIBRARY)
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            AnimatedVisibility(showChrome,enter=fadeIn(tween(240)),exit=fadeOut(tween(160))) {
                Header(m,m.screen,Modifier.padding(horizontal=20.dp,vertical=10.dp))
            }
            Spacer(Modifier.weight(1f))
            AnimatedVisibility(showChrome,enter=fadeIn(tween(240)),exit=fadeOut(tween(160))) {
                Column(Modifier.fillMaxWidth()) {
                    m.currentRecord?.takeIf{!it.isDemo}?.let{ MiniPlayer(m,it) }
                    NavBar(m,m.screen,Modifier.align(Alignment.CenterHorizontally).padding(top=9.dp,bottom=10.dp))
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
                Column(Modifier.fillMaxWidth().padding(horizontal=22.dp).padding(bottom=28.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Headline(name,28)
                    when(name) {
                        "Queue" -> (m.currentRecord?.tracks ?: emptyList()).forEachIndexed { i,t ->
                            Row(Modifier.fillMaxWidth().clickable { m.currentRecord?.let { m.play(it,i) };sheet=null }.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
                                Icon(if(i==m.trackIndex)RecordIcons.Equalizer else RecordIcons.Note,null,tint=Accent)
                                Spacer(Modifier.width(12.dp));Text(t.title,Modifier.weight(1f),color=Ink);Text(time(t.seconds*1000L),color=Muted,fontSize=12.sp)
                            }
                        }
                        "Liked songs" -> m.records.filter { it.id in m.liked }.forEach { record ->
                            RecordRow(record,"Saved record",{ sheet=null;m.open(record) })
                        }
                        "Liner notes" -> Text(if(r.isDemo)"A record-room concept from the original Afterglow design. This sample catalog simulates music playback. Import your own audio on Your shelf to listen to actual music." else "Add artwork to your local track and make this record room your own.",color=Muted,lineHeight=23.sp)
                        "About" -> Text("Afterglow / Record Room\nMusic, in your hands.\n\nAn offline prototype: the source badges and collection counts reproduce the HTML sample data. Spotify and YouTube Music are not yet connected. Import real audio from Your shelf.",color=Muted,lineHeight=24.sp)
                        else -> {
                            Text(r.title+" · "+r.artist,color=Muted)
                            TextButton(onClick={m.toggleLike(r);sheet=null}){Text(if(r.id in m.liked)"Remove from your shelf" else "Save to your shelf")}
                            if(r.source==Source.LOCAL)TextButton(onClick={chooseCover(r);sheet=null}){Text("Change cover artwork")}
                            if(r.isDemo)Text("Demo catalog · simulated playback",fontSize=12.sp,color=Muted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(m:RoomModel,route:Screen,modifier:Modifier=Modifier) {
    Row(modifier.fillMaxWidth().height(44.dp),verticalAlignment=Alignment.CenterVertically) {
        Icon(RecordIcons.Logo,"Afterglow",tint=Accent,modifier=Modifier.size(26.dp))
        Spacer(Modifier.width(4.dp))
        Text("afterglow.",color=Ink,fontSize=19.sp,fontWeight=FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        if(route==Screen.HOME || route==Screen.SEARCH)SourceRail(m.source){m.source=it}
        else Eyebrow("RECORD ROOM",Muted)
    }
}
@Composable
private fun NavBar(m:RoomModel,route:Screen,modifier:Modifier=Modifier) {
    val tabs=listOf(Screen.HOME,Screen.SEARCH,Screen.LIBRARY)
    val icons=listOf(RecordIcons.Home,RecordIcons.Search,RecordIcons.Library)
    val x by animateDpAsState((tabs.indexOf(route).coerceAtLeast(0)*76).dp,spring(dampingRatio=.75f,stiffness=Spring.StiffnessLow),label="nav lens")
    Box(modifier.width(240.dp).height(54.dp).glass(27).padding(4.dp)) {
        Box(Modifier.offset(x=x).width(76.dp).fillMaxHeight().glass(24,1.55f))
        Row(Modifier.fillMaxSize()) {
            tabs.forEachIndexed { i,t ->
                Box(Modifier.width(76.dp).fillMaxHeight().semantics { selected=route==t;contentDescription=t.name.lowercase().replaceFirstChar{it.uppercase()} }.clickable(role=Role.Tab){m.navigate(t)},contentAlignment=Alignment.Center) {
                    Icon(icons[i],null,tint=Ink.copy(alpha=if(route==t)1f else .55f))
                }
            }
        }
    }
}
@Composable
private fun MiniPlayer(m:RoomModel,r:Record) {
    val t=r.tracks.getOrNull(m.trackIndex) ?: return
    Row(Modifier.padding(horizontal=20.dp).fillMaxWidth().height(57.dp).glass(18).clickable{m.showPlayer()}.padding(horizontal=8.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Cover(r,Modifier.size(41.dp).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f).padding(horizontal=10.dp)){
            Text(t.title,fontWeight=FontWeight.Medium,color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(r.artist,fontSize=11.sp,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        GlassIcon(if(m.playing)RecordIcons.Pause else RecordIcons.Play,"Play or pause",size=38,onClick=m::toggle)
        Spacer(Modifier.width(5.dp));GlassIcon(RecordIcons.Next,"Next",size=38,onClick=m::next)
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
private fun HomeScreen(m:RoomModel,about:()->Unit) {
    val r=m.demos.firstOrNull { m.source==Source.BOTH || it.source==m.source } ?:m.demos.first()
    val liked=m.records.filter { it.id in m.liked }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(13.dp)) {
        Spacer(Modifier.height(5.dp))
        Column { Eyebrow("THE LISTENING ROOM");Spacer(Modifier.height(4.dp));Headline("Music, in your hands.",29) }
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.43f).clickable{m.open(r)}) {
            val sleeve=maxWidth*.70f
            Vinyl(r,false,Modifier.align(Alignment.CenterEnd).width(maxWidth*.63f))
            Cover(r,Modifier.size(sleeve).align(Alignment.CenterStart).clip(RoundedCornerShape(8.dp)),"Open ${r.title}")
            Box(Modifier.align(Alignment.TopStart).padding(11.dp).glass(14).background(Color.Black.copy(alpha=.23f)).padding(horizontal=10.dp,vertical=8.dp)){Eyebrow("ON YOUR DECK",Ink)}
        }
        Column {
            Eyebrow("ALBUM / "+r.genre.uppercase());Spacer(Modifier.height(2.dp));Headline(r.title,43)
            Text(r.artist,fontSize=18.sp,color=Muted)
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically) {
            Primary("Drop the needle",modifier=Modifier.weight(1f)){m.play(r)}
            GlassIcon(RecordIcons.Heart,"Save album",selected=r.id in m.liked){m.toggleLike(r)}
            GlassIcon(RecordIcons.More,"About this preview",onClick=about)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment=Alignment.CenterVertically){Text("Your shelf",fontSize=23.sp,color=Ink,fontWeight=FontWeight.Medium);Spacer(Modifier.weight(1f));Text("${12+liked.size} records",fontSize=13.sp,color=Muted)}
        Row(Modifier.fillMaxWidth().clickable{m.navigate(Screen.LIBRARY)},verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.width(155.dp).height(68.dp)){
                listOf(m.demos[4],m.demos[2],m.demos[1]).forEachIndexed { i,record ->
                    Cover(record,Modifier.offset(x=(i*42).dp).size(64.dp).graphicsLayer{rotationZ=listOf(-5f,4f,-3f)[i]}.clip(RoundedCornerShape(7.dp)))
                }
            }
            Column(Modifier.weight(1f)) { Text("Late night collection",color=Ink,fontSize=14.sp);Text("Saved albums & playlists",color=Muted,fontSize=11.sp) }
            Icon(RecordIcons.Chevron,null,tint=Muted)
        }
        Text("DEMO RECORD ROOM",fontSize=9.sp,letterSpacing=1.sp,color=Muted.copy(alpha=.7f))
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SearchScreen(m:RoomModel) {
    var query by rememberSaveableString()
    var tab by remember { mutableIntStateOf(0) }
    val filtered = m.demos.filter { (m.source==Source.BOTH||it.source==m.source) && (query.isBlank()||it.title.contains(query,true)||it.artist.contains(query,true)||it.tracks.any{t->t.title.contains(query,true)}) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Headline("Dig through\nsound.",43)
        Row(Modifier.fillMaxWidth().height(49.dp).glass(25).padding(horizontal=15.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(RecordIcons.Search,"Search",tint=Ink,modifier=Modifier.size(22.dp));Spacer(Modifier.width(10.dp))
            BasicTextField(query,{query=it},Modifier.weight(1f),singleLine=true,textStyle=TextStyle(color=Ink,fontSize=15.sp),cursorBrush=SolidColor(Accent),
                decorationBox={inner-> Box { if(query.isEmpty())Text("Search the record crate",color=Muted,fontSize=15.sp);inner() }})
            if(query.isNotEmpty())IconButton(onClick={query=""}){Icon(RecordIcons.Close,"Clear query")}
        }
        BoxWithConstraints(Modifier.fillMaxWidth().height(40.dp).glass(22).padding(3.dp)) {
            val width=maxWidth/3
            val offset by animateDpAsState(width*tab,spring(dampingRatio=.8f,stiffness=Spring.StiffnessMediumLow),label="catalog")
            Box(Modifier.offset(x=offset).width(width).fillMaxHeight().glass(19,1.4f))
            Row(Modifier.fillMaxSize()) {
                listOf("Albums","Artists","Playlists").forEachIndexed { i,label->Box(Modifier.weight(1f).fillMaxHeight().clickable{tab=i},contentAlignment=Alignment.Center){Text(label,fontSize=14.sp,color=if(tab==i)Ink else Muted)} }
            }
        }
        Column {Eyebrow("RECORD WALL",Color(0xffc2e5dd));Text(if(query.isBlank())"New in the crate" else "Search results",fontSize=23.sp,color=Ink,fontWeight=FontWeight.Medium)}
        if(filtered.isEmpty())Text("Nothing in this crate. Try another search.",Modifier.padding(vertical=30.dp),color=Muted)
        else {
            val arranged=if(query.isBlank()&&m.source==Source.BOTH)listOf(2,4,3,1,0,5).map{m.demos[it]} else filtered
            val columns=listOf(arranged.filterIndexed{i,_->i<2||i==4},arranged.filterIndexed{i,_->i in 2..3||i==5})
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                columns.forEachIndexed { col,list ->
                    Column(Modifier.weight(if(col==0)1.1f else 1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        list.forEachIndexed { i,r ->
                            val title=when(tab){1->r.artist;2->r.title+" mix";else->r.title}
                            val subtitle=when(tab){1->r.title;2->"Playlist";else->r.artist}
                            Box(Modifier.fillMaxWidth().height(if(i==0 && col==0)226.dp else if(i==0)123.dp else if(i==1 && col==0)116.dp else 171.dp).clip(RoundedCornerShape(17.dp)).clickable{m.open(r)}) {
                                Cover(r,Modifier.fillMaxSize())
                                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent,Color.Transparent,Color.Black.copy(alpha=.74f)))))
                                Column(Modifier.align(Alignment.BottomStart).padding(11.dp)) {
                                    Headline(title,22);Text(subtitle,fontSize=12.sp,color=Ink.copy(alpha=.85f))
                                }
                                Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(27.dp).glass(15),contentAlignment=Alignment.Center){ProviderIcon(r.source,Modifier.size(15.dp))}
                            }
                        }
                    }
                }
            }
        }
        Text("SAMPLE CATALOG  ·  NOT LIVE STREAMING",fontSize=9.sp,letterSpacing=1.sp,color=Muted)
        Spacer(Modifier.height(5.dp))
    }
}
@Composable private fun rememberSaveableString():MutableState<String> = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }

@Composable
private fun LibraryScreen(m:RoomModel,importAudio:()->Unit,likedSongs:()->Unit) {
    val liked=m.records.filter { it.id in m.liked }
    val collected=(m.demos.take(3)+liked).distinctBy { it.id }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(15.dp)) {
        Column {Eyebrow("THE COLLECTION",Muted);Headline("Your shelf.",38);Text("Keep what moves you.",color=Muted,fontSize=15.sp)}
        Row(Modifier.fillMaxWidth().height(64.dp).glass(20).clickable(onClick=likedSongs).padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(45.dp).glass(24,1.5f).background(Color(0xffad5670).copy(alpha=.25f),CircleShape),contentAlignment=Alignment.Center){Icon(RecordIcons.Heart,null,tint=Ink)}
            Column(Modifier.weight(1f).padding(start=12.dp)){Text("Liked songs",fontSize=18.sp,color=Ink,fontWeight=FontWeight.Medium);Text("${24+liked.size} songs · from your services",fontSize=12.sp,color=Muted)}
            Icon(RecordIcons.Chevron,"Open liked songs",tint=Ink)
        }
        Row(verticalAlignment=Alignment.CenterVertically){Text("Collected records",fontSize=23.sp,color=Ink,fontWeight=FontWeight.Medium);Spacer(Modifier.weight(1f));Text("${12+liked.size} albums",fontSize=13.sp,color=Muted)}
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
        Box(Modifier.fillMaxWidth().height(6.dp).glass(4,1.2f))
        Row(verticalAlignment=Alignment.CenterVertically){Text("Your mixes",color=Ink,fontSize=23.sp,fontWeight=FontWeight.Medium);Spacer(Modifier.weight(1f));Text("3 playlists",fontSize=12.sp,color=Muted)}
        RecordRow(m.demos[3],"18 tracks · Playlist",{m.open(m.demos[3])},"Golden hour")
        RecordRow(m.demos[4],"29 tracks · Playlist",{m.open(m.demos[4])},"After hours")
        Row(verticalAlignment=Alignment.CenterVertically){Text("Local records",color=Ink,fontSize=23.sp,fontWeight=FontWeight.Medium);Spacer(Modifier.weight(1f));GlassIcon(RecordIcons.Add,"Import audio",onClick=importAudio)}
        m.localRecords.forEach { r->RecordRow(r,"Local audio",{m.open(r)}) }
        Primary("Import a song",RecordIcons.File,Modifier.fillMaxWidth(),importAudio)
        if(m.localRecords.isEmpty())Text("Play a song from your phone, with its artwork or a cover you choose.",color=Muted,fontSize=13.sp)
        Spacer(Modifier.height(8.dp))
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
    val r=m.selected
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
        Spacer(Modifier.height(21.dp));Headline("Opening the sleeve…",34);Text("Getting the album ready for you.",color=Muted,fontSize=14.sp)
        Spacer(Modifier.height(25.dp))
        Box(Modifier.width(128.dp).height(30.dp).glass(15).padding(4.dp)){
            Box(Modifier.offset(x=78.dp*anim.value).width(42.dp).fillMaxHeight().glass(12,1.6f).background(Accent.copy(alpha=.14f)))
        }
        Spacer(Modifier.height(13.dp));Eyebrow("FETCHING ALBUM DETAILS",Muted)
        Spacer(Modifier.weight(1f))
    }
}
@Composable
private fun AlbumScreen(m:RoomModel,chooseCover:(Record)->Unit,more:(String)->Unit) {
    val r=m.selected
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        DetailHeader(m,r){more("Album options")}
        Spacer(Modifier.height(100.dp))
        Column {
            Box(Modifier.glass(15).padding(horizontal=12.dp,vertical=7.dp)){Eyebrow("THE SLEEVE",Ink)}
            Spacer(Modifier.height(6.dp));Headline(r.title,48)
            Text(r.artist,fontSize=18.sp,color=Muted);Spacer(Modifier.height(7.dp))
            Text(if(r.isDemo)"2026 · ${r.genre} · ${r.tracks.size} tracks" else "Local audio · ${r.tracks.size} track",fontSize=13.sp,color=Muted)
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically) {
            Primary("Play this album",modifier=Modifier.weight(1f)){m.play(r)}
            GlassIcon(RecordIcons.Heart,"Save record",selected=r.id in m.liked){m.toggleLike(r)}
            GlassIcon(RecordIcons.Shuffle,"Shuffle album"){m.play(r,if(r.tracks.size>1)r.tracks.indices.random() else 0,true)}
        }
        r.tracks.chunked(2).forEachIndexed { side,tracks ->
            Row(Modifier.padding(top=7.dp),verticalAlignment=Alignment.CenterVertically){Eyebrow(if(side==0)"SIDE A" else "SIDE B");Spacer(Modifier.weight(1f));Text(if(side==0)"First half" else "Second half",fontSize=12.sp,color=Muted)}
            Column {
                tracks.forEachIndexed { i,t->
                    val index=side*2+i
                    Row(Modifier.fillMaxWidth().height(53.dp).clickable { m.play(r,index) },verticalAlignment=Alignment.CenterVertically) {
                        Text((index+1).toString().padStart(2,'0'),modifier=Modifier.width(34.dp),fontSize=12.sp,color=Accent)
                        Column(Modifier.weight(1f)){Text(t.title,color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis);Text(r.artist,fontSize=11.sp,color=Muted)}
                        Text(time(t.seconds*1000L),fontSize=12.sp,color=Muted)
                        IconButton(onClick={more("Album options")}){Icon(RecordIcons.More,"Track options",tint=Muted)}
                    }
                    HorizontalDivider(color=Ink.copy(alpha=.055f))
                }
            }
        }
        if(r.source==Source.LOCAL)Primary("Change cover art",RecordIcons.Image,Modifier.fillMaxWidth()){chooseCover(r)}
        Row(Modifier.fillMaxWidth().height(58.dp).glass(21).clickable{more("Liner notes")}.padding(horizontal=13.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){Eyebrow("A NOTE FROM THE RECORD ROOM");Text("Read the liner notes",color=Ink,fontSize=15.sp)}
            Icon(RecordIcons.Chevron,null)
        }
        Spacer(Modifier.height(14.dp))
    }
}
@Composable
private fun PlayerScreen(m:RoomModel,chooseCover:(Record)->Unit,more:(String)->Unit) {
    val r=m.currentRecord ?:m.selected
    val track=r.tracks.getOrNull(m.trackIndex) ?:r.tracks.first()
    val fraction=(m.position.toFloat()/m.duration.coerceAtLeast(1)).coerceIn(0f,1f)
    val smooth by animateFloatAsState(fraction,tween(180,easing=LinearEasing),label="progress")
    val seek by rememberUpdatedState<(Float)->Unit>(m::seek)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(13.dp)) {
        DetailHeader(m,r){more("Album options")}
        Eyebrow("NOW SPINNING",Ink)
        Box(Modifier.widthIn(max=336.dp).fillMaxWidth().aspectRatio(1f),contentAlignment=Alignment.Center) {
            Cover(r,Modifier.fillMaxSize(.9f).clip(CircleShape).blur(38.dp))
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
                    val distance=hypot(p.x-size.width/2f,p.y-size.height/2f)
                    if(distance>=size.width*.35f){val a=atan2((p.y-size.height/2f).toDouble(),(p.x-size.width/2f).toDouble());seek((((a+PI/2+2*PI)%(2*PI))/(2*PI)).toFloat())}
                }
            }){
                val radius=size.minDimension/2-5.dp.toPx()
                val origin=Offset(center.x-radius,center.y-radius)
                val ring=Size(radius*2,radius*2)
                drawCircle(Ink.copy(alpha=.17f),radius,style=Stroke(2.dp.toPx()))
                drawArc(Accent,-90f,smooth*360f,false,origin,ring,style=Stroke(2.6.dp.toPx(),cap=StrokeCap.Round))
                val angle=(smooth*2*PI-PI/2).toFloat()
                val knob=Offset(center.x+radius*cos(angle),center.y+radius*sin(angle))
                drawCircle(Accent.copy(alpha=.58f),9.dp.toPx(),knob);drawCircle(Ink.copy(alpha=.78f),7.dp.toPx(),knob,style=Stroke(.9.dp.toPx()))
            }
        }
        Text("${time(m.position)}  /  ${time(m.duration)}",fontSize=13.sp,color=Accent)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Eyebrow("SIDE ${if(m.trackIndex<2)"A" else "B"} / TRACK ${(m.trackIndex+1).toString().padStart(2,'0')}")
                Text(track.title,fontSize=41.sp,color=Ink,fontWeight=FontWeight.Light,letterSpacing=(-2).sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(r.artist,color=Muted,fontSize=18.sp)
            }
            GlassIcon(RecordIcons.Heart,"Save record",selected=r.id in m.liked){m.toggleLike(r)}
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
            IconButton(onClick=m::toggleShuffle){Icon(RecordIcons.Shuffle,"Shuffle",tint=if(m.shuffle)Accent else Ink)}
            IconButton(onClick=m::previous){Icon(RecordIcons.Previous,"Previous",modifier=Modifier.size(29.dp),tint=Ink)}
            GlassIcon(if(m.playing)RecordIcons.Pause else RecordIcons.Play,if(m.playing)"Pause" else "Play",size=68,selected=m.playing,onClick=m::toggle)
            IconButton(onClick=m::next){Icon(RecordIcons.Next,"Next",modifier=Modifier.size(29.dp),tint=Ink)}
            IconButton(onClick=m::toggleRepeat){Icon(RecordIcons.Repeat,"Repeat",tint=if(m.repeat)Accent else Ink)}
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Eyebrow(if(r.isDemo)"LYRICS" else "LOCAL AUDIO")
                Text(if(r.isDemo)"The night comes folding in…" else "From your record shelf",fontSize=17.sp,color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(if(r.isDemo)"We leave the noise behind." else "Cover-reactive atmosphere",fontSize=15.sp,color=Muted,maxLines=1)
            }
            Text("Queue",Modifier.glass(22).clickable{more("Queue")}.padding(horizontal=18.dp,vertical=11.dp),color=Ink,fontSize=13.sp)
        }
        if(r.source==Source.LOCAL)TextButton(onClick={chooseCover(r)}){Text("Change cover artwork")}
        Spacer(Modifier.height(10.dp))
    }
}
private fun time(ms:Long):String {
    val s=ms.coerceAtLeast(0)/1000
    return "${s/60}:${(s%60).toString().padStart(2,'0')}"
}
