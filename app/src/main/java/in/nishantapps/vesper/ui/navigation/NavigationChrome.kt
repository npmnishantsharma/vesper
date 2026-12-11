package `in`.nishantapps.vesper.ui.navigation

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.ui.adaptive.LocalAdaptiveLayout
import `in`.nishantapps.vesper.ui.adaptive.adaptiveFocusOutline
import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.player.*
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.*

@Composable
internal fun HomeEditControl(icon:ImageVector,label:String,selected:Boolean,
    backdropBlurred:Boolean,onBounds:(Rect)->Unit,onClick:()->Unit) {
    Box(Modifier.size(44.dp)
        .onGloballyPositioned { onBounds(Rect(it.positionInRoot(),Size(it.size.width.toFloat(),it.size.height.toFloat()))) }
        .shadow(8.dp,CircleShape,clip=false).frostedChrome(22,backdropBlurred)
        .clickable(role=Role.Button,onClick=onClick),contentAlignment=Alignment.Center) {
        Icon(icon,label,Modifier.size(24.dp),tint=if(selected)Accent else Ink)
    }
}

/** Recolor the actual launcher vector without flattening its glass gradients. */
@Composable
private fun VesperWordmarkEmblem(modifier:Modifier=Modifier) {
    val accent=Accent
    val filter=remember(accent) {
        // Map original luminance to the animated artwork hue. Retain alpha, shadow
        // depth and specular highlights instead of using a flat Icon tint.
        val highlight=lerp(accent,Color.White,.30f)
        val r=highlight.red
        val g=highlight.green
        val b=highlight.blue
        ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
            .2126f*r,.7152f*r,.0722f*r,0f,0f,
            .2126f*g,.7152f*g,.0722f*g,0f,0f,
            .2126f*b,.7152f*b,.0722f*b,0f,0f,
            0f,0f,0f,1f,0f
        )))
    }
    Image(painter=painterResource(R.drawable.ic_vesper),contentDescription=null,
        modifier=modifier,colorFilter=filter)
}

@Composable
internal fun Header(modifier:Modifier=Modifier,glass:Boolean,
    backdropBlurred:Boolean,onBounds:(Rect)->Unit) {
    // Measure only the wordmark capsule, excluding outer padding.
    Box(modifier) {
        Box(Modifier.height(52.dp).wrapContentWidth()
            .onGloballyPositioned { onBounds(Rect(it.positionInRoot(), Size(it.size.width.toFloat(),it.size.height.toFloat()))) }) {
            AnimatedVisibility(glass,Modifier.matchParentSize(),enter=fadeIn(tween(240)),exit=fadeOut(tween(200))) {
                Box(Modifier.fillMaxSize().shadow(8.dp,RoundedCornerShape(26.dp),clip=false).frostedChrome(26,backdropBlurred))
            }
            Row(Modifier.height(52.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
                VesperWordmarkEmblem(Modifier.size(36.dp))
                Spacer(Modifier.width(4.dp))
                Text("vesper.",color=Ink,fontSize=19.sp,fontWeight=FontWeight.SemiBold,maxLines=1)
            }
        }
    }
}
@Composable
internal fun NavBar(m:RoomModel,route:Screen,modifier:Modifier=Modifier,backdropBlurred:Boolean,onBounds:(Rect)->Unit) {
    val tabs=listOf(Screen.HOME,Screen.SEARCH,Screen.LIBRARY,Screen.SETTINGS)
    val icons=listOf(RecordIcons.Home,RecordIcons.Search,RecordIcons.Library,RecordIcons.Settings)
    // Measure the capsule, not the external top/bottom spacing.
    Box(modifier,contentAlignment=Alignment.Center) {
        Box(Modifier.widthIn(max=292.dp).fillMaxWidth().height(56.dp)
            .onGloballyPositioned { onBounds(Rect(it.positionInRoot(), Size(it.size.width.toFloat(), it.size.height.toFloat()))) }
            .shadow(8.dp,RoundedCornerShape(28.dp),clip=false).frostedChrome(28,backdropBlurred)) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
            val tabWidth=maxWidth/tabs.size
            val x by animateDpAsState(tabWidth*tabs.indexOf(route).coerceAtLeast(0),
                spring(dampingRatio=.75f,stiffness=Spring.StiffnessLow),label="nav lens")
            Box(Modifier.offset(x=x).width(tabWidth).fillMaxHeight().glass(24,1.35f))
            Row(Modifier.fillMaxSize()) {
                tabs.forEachIndexed { i,t ->
                    val mark=when(t){
                        Screen.SEARCH->TourTarget.SEARCH
                        Screen.LIBRARY->TourTarget.LIBRARY
                        Screen.SETTINGS->TourTarget.SETTINGS
                        else->null
                    }
                    val target=if(mark!=null)Modifier.tourTarget(mark) else Modifier
                    Box(Modifier.weight(1f).fillMaxHeight().then(target).semantics { selected=route==t;contentDescription=t.name.lowercase().replaceFirstChar{it.uppercase()} }.adaptiveFocusOutline(22).clickable(role=Role.Tab){m.navigate(t)},contentAlignment=Alignment.Center) {
                        Icon(icons[i],null,tint=Ink.copy(alpha=if(route==t)1f else .82f))
                    }
                }
            }
            }
        }
    }
}
@Composable
internal fun MiniPlayer(m:RoomModel,r:Record,backdropBlurred:Boolean,artHandoff:Modifier=Modifier,metadataHandoff:Modifier=Modifier,onBounds:(Rect)->Unit) {
    val t=r.tracks.getOrNull(m.trackIndex) ?: return
    val layout=LocalAdaptiveLayout.current
    val style=if(layout.compact || layout.short)MiniPlayerStyle.COMPACT else m.miniPlayerStyle
    Box(Modifier.fillMaxWidth().padding(horizontal=style.margin.dp)) {
        SwipeableMiniPlayer(t.id,m.playerGestures,{gesture ->
            when(gesture) {
                PlayerGesture.MINI_NEXT->m.next()
                PlayerGesture.MINI_PREVIOUS->m.previousSong()
                PlayerGesture.DISMISS->m.dismissPlayback()
                PlayerGesture.EXPAND->m.showPlayer()
                else->Unit
            }
        },onBounds) { motion,seekBounds ->
            MiniPlayerSurface(style,r.forQueueTrack(t),t.title,t.artist ?: t.queueOrigin(r).artist,
                m.playing || m.buffering, if(style==MiniPlayerStyle.ARTWORK) (m.position.toFloat()/m.duration.coerceAtLeast(1L)).coerceIn(0f,1f) else 0f,
                modifier=motion.tourTarget(TourTarget.MINI),backdropBlurred=backdropBlurred,onOpen=m::showPlayer,
                onToggle=m::toggle,onPrevious=m::previous,onNext=m::next,
                trackId=t.id,onSeek=if(m.duration>0)m::seek else null,onSeekBounds=seekBounds,artHandoff=artHandoff,metadataHandoff=metadataHandoff)
        }
    }
}

/** Shared real player and settings preview; preview controls are deliberately noninteractive. */
@Composable
internal fun MiniPlayerSurface(style:MiniPlayerStyle,record:Record?,title:String,artist:String,
    playing:Boolean,progress:Float,modifier:Modifier=Modifier,backdropBlurred:Boolean=false,
    onBounds:((Rect)->Unit)?=null,onOpen:(()->Unit)?=null,onToggle:(()->Unit)?=null,
    onPrevious:(()->Unit)?=null,onNext:(()->Unit)?=null,
    trackId:String?=null,onSeek:((Float)->Unit)?=null,onSeekBounds:((Rect)->Unit)?=null,artHandoff:Modifier=Modifier,metadataHandoff:Modifier=Modifier) {
    val expanded=style==MiniPlayerStyle.ARTWORK
    val compact=style==MiniPlayerStyle.COMPACT
    val artworkSize=if(expanded)88 else if(compact)36 else 44
    val accent=Accent
    val shape=RoundedCornerShape(style.radius.dp)
    Row(modifier.fillMaxWidth().height(style.height.dp)
        .then(if(onBounds!=null)Modifier.onGloballyPositioned {
            onBounds(Rect(it.positionInRoot(),Size(it.size.width.toFloat(),it.size.height.toFloat())))
        } else Modifier)
        .shadow(8.dp,shape,clip=false).frostedChrome(style.radius,backdropBlurred)
        .then(if(style!=MiniPlayerStyle.CAPSULE)Modifier.background(Brush.horizontalGradient(
            listOf(accent.copy(alpha=.10f),accent.copy(alpha=.025f)))) else Modifier)
        .then(if(onOpen!=null)Modifier.clickable(role=Role.Button,onClick=onOpen)
            .semantics{contentDescription="Open now playing"} else Modifier)
        .padding(horizontal=if(expanded)14.dp else 10.dp),verticalAlignment=Alignment.CenterVertically) {
        val artworkModifier=Modifier.size(artworkSize.dp).then(artHandoff).clip(RoundedCornerShape(if(expanded)16.dp else if(compact)10.dp else 12.dp))
        if(record!=null)Cover(record,artworkModifier)
        else Box(artworkModifier.background(Brush.linearGradient(listOf(accent.copy(alpha=.7f),Night))),
            contentAlignment=Alignment.Center) {
            Icon(RecordIcons.Note,null,Modifier.size(22.dp),tint=Ink)
        }
        val playIcon=if(playing)RecordIcons.Pause else RecordIcons.Play
        val playLabel=if(playing)"Pause" else "Play"
        if(expanded) {
            // Reserve space for the glass lens to expand without overlapping the transport buttons.
            Column(Modifier.weight(1f).fillMaxHeight().padding(start=16.dp,top=12.dp,bottom=12.dp),
                verticalArrangement=Arrangement.SpaceBetween) {
                Column(Modifier.fillMaxWidth().then(metadataHandoff),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    Text(title,color=Ink,fontSize=15.sp,lineHeight=19.sp,fontWeight=FontWeight.SemiBold,
                        maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(artist,color=Muted,fontSize=12.sp,lineHeight=15.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                key(trackId) {
                    val smooth by animateFloatAsState(progress.coerceIn(0f,1f),tween(180,easing=LinearEasing),label="mini progress")
                    var dragging by remember { mutableStateOf(false) }
                    var draft by remember { mutableFloatStateOf(0f) }
                    val commit by rememberUpdatedState(onSeek)
                    LiquidGlassSeekBar(value=if(dragging)draft else smooth,
                        onValueChange={dragging=true;draft=it},
                        onValueChangeFinished={
                            if(dragging)commit?.invoke(draft)
                            dragging=false
                        },enabled=onSeek!=null,compact=true,preview=onOpen==null,
                        modifier=Modifier.fillMaxWidth().then(if(onSeekBounds!=null)Modifier.onGloballyPositioned {
                            onSeekBounds(Rect(it.positionInRoot(),Size(it.size.width.toFloat(),it.size.height.toFloat())))
                        } else Modifier))
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,
                    verticalAlignment=Alignment.CenterVertically) {
                    MiniTransport(RecordIcons.Previous,"Previous",40,true,onPrevious)
                    MiniTransport(playIcon,playLabel,44,true,onToggle,selected=playing)
                    MiniTransport(RecordIcons.Next,"Next",40,true,onNext)
                }
            }
        } else {
            Column(Modifier.weight(1f).padding(horizontal=10.dp).then(metadataHandoff)) {
                Text(title,fontWeight=FontWeight.Medium,color=Ink,fontSize=if(compact)13.sp else 14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                if(!compact)Text(artist,fontSize=11.sp,color=Ink.copy(alpha=.84f),maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            MiniTransport(playIcon,playLabel,if(compact)40 else 42,compact,onToggle,selected=compact && playing)
            if(!compact) {
                Spacer(Modifier.width(6.dp))
                MiniTransport(RecordIcons.Next,"Next",42,false,onNext)
            }
        }
    }
}

@Composable
private fun MiniTransport(icon:ImageVector,label:String,size:Int,themed:Boolean,onClick:(()->Unit)?,selected:Boolean=false) {
    if(onClick!=null)GlassIcon(icon,label,size=size,themed=themed,selected=selected,onClick=onClick)
    else Box(Modifier.size(size.dp).glass(size/2,if(selected)1.35f else .82f),contentAlignment=Alignment.Center) {
        Icon(icon,null,Modifier.size(20.dp),tint=if(selected)Accent else Ink)
    }
}
