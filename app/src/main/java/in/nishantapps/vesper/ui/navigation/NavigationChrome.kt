package `in`.nishantapps.vesper.ui.navigation

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.ui.components.*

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
internal fun MiniPlayer(m:RoomModel,r:Record,backdropBlurred:Boolean,onBounds:(Rect)->Unit) {
    val t=r.tracks.getOrNull(m.trackIndex) ?: return
    Box(Modifier.fillMaxWidth().padding(horizontal=18.dp)) {
        Row(Modifier.fillMaxWidth().height(64.dp)
            .onGloballyPositioned { onBounds(Rect(it.positionInRoot(), Size(it.size.width.toFloat(), it.size.height.toFloat()))) }
            .shadow(8.dp,RoundedCornerShape(32.dp),clip=false).frostedChrome(32,backdropBlurred).clickable{m.showPlayer()}.padding(horizontal=10.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Cover(r.forQueueTrack(t),Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
            Column(Modifier.weight(1f).padding(horizontal=10.dp)){
                Text(t.title,fontWeight=FontWeight.Medium,color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(t.artist ?: t.queueOrigin(r).artist,fontSize=11.sp,color=Ink.copy(alpha=.84f),maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            GlassIcon(if(m.playing || m.buffering)RecordIcons.Pause else RecordIcons.Play,if(m.playing || m.buffering)"Pause" else "Play",size=42,onClick=m::toggle)
            Spacer(Modifier.width(6.dp));GlassIcon(RecordIcons.Next,"Next",size=42,onClick=m::next)
        }
    }
}
