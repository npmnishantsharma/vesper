package `in`.nishantapps.vesper.ui.components



import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

internal enum class GlassPlacement { CENTER, BOTTOM, ANCHORED, FULL }

/** Shared in-window modal surface: live backdrop sampled below, crisp content above. */
@Composable
internal fun GlassModalSurface(
    title:String,placement:GlassPlacement,backdropBlurred:Boolean,onBounds:(Rect)->Unit,
    onDismiss:()->Unit, anchor:Offset?=null,dismissOutside:Boolean=true,
    surfaceAnimation:Modifier=Modifier, flushBottom:Boolean=false,
    content:@Composable ColumnScope.()->Unit
) {
    val density=LocalDensity.current
    var viewportOrigin by remember { mutableStateOf(Offset.Zero) }
    var drag by remember(title) { mutableFloatStateOf(0f) }
    var dragging by remember(title) { mutableStateOf(false) }
    var dismissedByDrag by remember(title) { mutableStateOf(false) }
    LaunchedEffect(dragging,dismissedByDrag,title) {
        if(!dragging && !dismissedByDrag && drag>0f) {
            animate(drag,0f,animationSpec=spring()) { value,_ ->
                if(!dragging) drag=value.coerceAtLeast(0f)
            }
        }
    }
    val dismiss by rememberUpdatedState(onDismiss)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha=.30f))
            .pointerInput(dismissOutside) { detectTapGestures { if(dismissOutside)dismiss() } }
            .clearAndSetSemantics {})
        val flush=flushBottom && placement==GlassPlacement.BOTTOM
        BoxWithConstraints(Modifier.fillMaxSize()
            .windowInsetsPadding(if(flush) WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) else WindowInsets.safeDrawing)
            .imePadding().padding(if(flush)0.dp else if(placement==GlassPlacement.FULL)10.dp else 16.dp)
            .onGloballyPositioned { viewportOrigin=it.positionInRoot() },
            contentAlignment=when(placement) {
                GlassPlacement.BOTTOM -> Alignment.BottomCenter
                GlassPlacement.ANCHORED -> Alignment.TopStart
                else -> Alignment.Center
            }) {
            val width=if(flush)maxWidth else minOf(maxWidth,when(placement) {
                GlassPlacement.CENTER -> 360.dp
                GlassPlacement.ANCHORED -> 310.dp
                else -> 520.dp
            })
            val limit=when(placement) {
                GlassPlacement.BOTTOM -> maxHeight*.90f
                GlassPlacement.ANCHORED -> minOf(380.dp,maxHeight)
                else -> maxHeight
            }
            val point=(anchor ?: viewportOrigin)-viewportOrigin
            val x=with(density){point.x.toDp()}-width/2
            val y=with(density){point.y.toDp()}-24.dp
            val anchored=if(placement==GlassPlacement.ANCHORED)
                Modifier.offset(x=x.coerceIn(0.dp,(maxWidth-width).coerceAtLeast(0.dp)),
                    y=y.coerceIn(0.dp,(maxHeight-limit).coerceAtLeast(0.dp))) else Modifier
            val shape=if(flush)RoundedCornerShape(topStart=28.dp,topEnd=28.dp) else RoundedCornerShape(28.dp)
            val material=if(flush) Modifier.clip(shape)
                .background(Night.copy(alpha=if(backdropBlurred).50f else .90f))
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha=.065f),Color.White.copy(alpha=.025f))))
                .border(1.dp,Color.White.copy(alpha=.10f),shape)
                else Modifier.frostedChrome(28,backdropBlurred)
            Column(anchored.then(surfaceAnimation)
                .offset { IntOffset(0,drag.roundToInt()) }
                .width(width).heightIn(max=limit)
                .then(if(placement==GlassPlacement.FULL || flush)Modifier.height(limit) else Modifier)
                .onGloballyPositioned { onBounds(Rect(it.positionInRoot(),Size(it.size.width.toFloat(),it.size.height.toFloat()))) }
                .shadow(18.dp,shape,clip=false)
                .then(material)
                .then(if(flush)Modifier.navigationBarsPadding() else Modifier)
                .pointerInput(Unit) { detectTapGestures {} }
                .semantics { paneTitle=title }) {
                if(placement==GlassPlacement.BOTTOM) {
                    val threshold=with(density){72.dp.toPx()}
                    Box(Modifier.fillMaxWidth().height(30.dp).pointerInput(threshold) {
                        detectVerticalDragGestures(
                            onDragStart={dismissedByDrag=false;dragging=true},
                            onDragCancel={dragging=false},
                            onDragEnd={
                                dismissedByDrag=drag>threshold
                                if(dismissedByDrag)dismiss()
                                dragging=false
                            }
                        ) { change,amount -> change.consume();drag=(drag+amount).coerceAtLeast(0f) }
                    },contentAlignment=Alignment.Center) {
                        Box(Modifier.width(36.dp).height(4.dp).background(Ink.copy(alpha=.42f),RoundedCornerShape(4.dp)))
                    }
                }
                content()
            }
        }
    }
}

@Composable
internal fun GlassBottomSheet(title:String,backdropBlurred:Boolean,onBounds:(Rect)->Unit,
    onDismiss:()->Unit,surfaceAnimation:Modifier=Modifier,flushBottom:Boolean=false,content:@Composable ColumnScope.()->Unit) {
    GlassModalSurface(title,GlassPlacement.BOTTOM,backdropBlurred,onBounds,onDismiss,
        surfaceAnimation=surfaceAnimation,flushBottom=flushBottom,content=content)
}

@Composable
internal fun GlassConfirmDialog(
    title:String,message:String,confirmText:String,dismissText:String,
    backdropBlurred:Boolean,onBounds:(Rect)->Unit,onDismiss:()->Unit,onConfirm:()->Unit
) {
    GlassModalSurface(title,GlassPlacement.CENTER,backdropBlurred,onBounds,onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal=22.dp,vertical=22.dp),
            verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Text(title,color=Ink,fontSize=23.sp,fontWeight=FontWeight.Medium,lineHeight=29.sp)
            Text(message,color=Muted,fontSize=14.sp,lineHeight=21.sp)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick=onDismiss) { Text(dismissText,color=Ink) }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick=onConfirm,modifier=Modifier.glass(20)) { Text(confirmText,color=Accent,fontWeight=FontWeight.Medium) }
            }
        }
    }
}
