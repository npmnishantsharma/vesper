package `in`.nishantapps.vesper.ui.components

import `in`.nishantapps.vesper.ui.adaptive.LocalAdaptiveLayout
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.material3.Icon
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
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

/** One persistent in-window sheet for every route. The scrim and glass stay
 *  mounted during route changes; only the bounded content changes size. */
@Composable
internal fun VesperSheet(
    route:String,backdropBlurred:Boolean,onBounds:(Rect)->Unit,
    onDismiss:()->Unit,surfaceAnimation:Modifier=Modifier,
    dismissible:Boolean=true,content:@Composable (String)->Unit
) {
    val density=LocalDensity.current
    var drag by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var dismissedByDrag by remember { mutableStateOf(false) }
    val dismiss by rememberUpdatedState(onDismiss)
    val canDismiss by rememberUpdatedState(dismissible)
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var sheetBounds by remember { mutableStateOf<Rect?>(null) }
    LaunchedEffect(route) { drag=0f;dragging=false;dismissedByDrag=false }
    LaunchedEffect(dragging,dismissedByDrag) {
        if(!dragging && !dismissedByDrag && drag>0f) {
            animate(drag,0f,animationSpec=spring()) { value,_ ->
                if(!dragging)drag=value.coerceAtLeast(0f)
            }
        }
    }
    Box(Modifier.fillMaxSize()
        .onGloballyPositioned { rootOrigin=it.positionInRoot() }
        .pointerInput(Unit) {
            // Handle the scrim at the overlay root, rather than relying on
            // hit testing a sibling behind the animated full-screen layout.
            awaitEachGesture {
                val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
                val bounds=sheetBounds ?: return@awaitEachGesture
                if(bounds.contains(down.position+rootOrigin))return@awaitEachGesture
                down.consume()
                var tap=true
                do {
                    val event=awaitPointerEvent(PointerEventPass.Initial)
                    val change=event.changes.firstOrNull { it.id==down.id }
                    if(change==null || event.changes.count { it.pressed }>1 ||
                        (change.position-down.position).getDistance()>viewConfiguration.touchSlop)tap=false
                    event.changes.forEach { it.consume() }
                    if(change?.pressed!=true) {
                        if(tap && canDismiss && change!=null &&
                            sheetBounds?.contains(change.position+rootOrigin)==false)dismiss()
                        break
                    }
                } while(true)
            }
        }) {
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha=.30f))
            .clearAndSetSemantics {})
        // Horizontal safe insets apply to CONTENT, not the material. The glass
        // reaches the edges even in landscape and behind the navigation bar.
        BoxWithConstraints(Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .imePadding(),contentAlignment=Alignment.BottomCenter) {
            val layout=LocalAdaptiveLayout.current
            val limit=maxHeight*(if(layout.short)1f else .94f)
            val shape=RoundedCornerShape(topStart=28.dp,topEnd=28.dp)
            Column(Modifier.then(surfaceAnimation)
                .offset { IntOffset(0,drag.roundToInt()) }
                .widthIn(max=640.dp).fillMaxWidth().heightIn(max=limit)
                .onGloballyPositioned {
                    val bounds=Rect(it.positionInRoot(),Size(it.size.width.toFloat(),it.size.height.toFloat()))
                    sheetBounds=bounds
                    onBounds(bounds)
                }
                .shadow(18.dp,shape,clip=false)
                .clip(shape)
                .background(Night.copy(alpha=if(backdropBlurred).50f else .94f))
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha=.065f),Color.White.copy(alpha=.025f))))
                .border(1.dp,Color.White.copy(alpha=.10f),shape)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom))
                .semantics { paneTitle=route.removePrefix("sheet:").replace('-',' ') }) {
                val threshold=with(density){72.dp.toPx()}
                Box(Modifier.fillMaxWidth().height(16.dp).pointerInput(threshold) {
                    detectVerticalDragGestures(
                        onDragStart={dismissedByDrag=false;dragging=canDismiss},
                        onDragCancel={dragging=false},
                        onDragEnd={
                            dismissedByDrag=canDismiss && drag>threshold
                            if(dismissedByDrag)dismiss()
                            dragging=false
                        }
                    ) { change,amount ->
                        if(canDismiss) { change.consume();drag=(drag+amount).coerceAtLeast(0f) }
                    }
                }) {}
                AnimatedContent(targetState=route,modifier=Modifier.fillMaxWidth(),
                    contentAlignment=Alignment.TopCenter,
                    transitionSpec={
                        (fadeIn(tween(220,delayMillis=60))+slideInVertically(tween(300,easing=FastOutSlowInEasing)){ it/12 })
                            .togetherWith(fadeOut(tween(140))+slideOutVertically(tween(210,easing=FastOutSlowInEasing)){ -it/16 })
                            .using(SizeTransform(clip=true){_,_->tween(340,easing=FastOutSlowInEasing)})
                    },label="sheet route") { destination ->
                    // Box keeps the finite height constraint for nested lists,
                    // editors and the full-height queue and account screen.
                    val current=destination==route
                    Box(Modifier.fillMaxWidth().then(if(current)Modifier else Modifier
                        .clearAndSetSemantics {}
                        .pointerInput(destination) {
                            awaitPointerEventScope {
                                while(true)awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                            }
                        })) { content(destination) }
                }
            }
        }
    }
}

@Composable
internal fun GlassConfirmContent(
    title:String,message:String,confirmText:String,dismissText:String,
    onDismiss:()->Unit,onConfirm:()->Unit
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal=22.dp,vertical=22.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        Text(title,color=Ink,fontSize=23.sp,fontWeight=FontWeight.Medium,lineHeight=29.sp)
        Text(message,color=Muted,fontSize=14.sp,lineHeight=21.sp)
        if(LocalAdaptiveLayout.current.compact) {
            GlassActionButton(onClick=onConfirm,modifier=Modifier.fillMaxWidth()){Text(confirmText,color=Accent,fontWeight=FontWeight.Medium)}
            GlassActionButton(onClick=onDismiss,modifier=Modifier.fillMaxWidth()){Text(dismissText,color=Ink)}
        } else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically) {
            GlassActionButton(onClick=onDismiss) { Text(dismissText,color=Ink) }
            Spacer(Modifier.width(8.dp))
            GlassActionButton(onClick=onConfirm,modifier=Modifier) { Text(confirmText,color=Accent,fontWeight=FontWeight.Medium) }
        }
    }
}


/** Small selection menus use the same glass sheet instead of floating dropdowns. */
@Composable
internal fun SheetChoices(title:String,choices:List<String>,selected:String,onChoose:(String)->Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal=22.dp).padding(bottom=22.dp)) {
        Headline(title,28)
        choices.forEach { choice ->
            Row(Modifier.fillMaxWidth().clickable { onChoose(choice) }.heightIn(min=48.dp)
                .padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(choice,Modifier.weight(1f),color=if(choice==selected)Accent else Ink,fontSize=15.sp)
                if(choice==selected)Icon(RecordIcons.Done,"Selected",Modifier.size(22.dp),tint=Accent)
            }
        }
    }
}
