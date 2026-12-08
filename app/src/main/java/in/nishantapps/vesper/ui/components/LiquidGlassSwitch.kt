package `in`.nishantapps.vesper.ui.components

import `in`.nishantapps.vesper.ui.theme.*

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * A switch with a resting solid thumb and a momentary, expanded optical lens.
 * Pressing changes the material; checked state changes only on tap or drag release.
 */
@Composable
internal fun LiquidGlassSwitch(checked:Boolean,onCheckedChange:(Boolean)->Unit,modifier:Modifier=Modifier) {
    val interaction=remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val dragged by interaction.collectIsDraggedAsState()
    val active by animateFloatAsState(if(pressed || dragged)1f else 0f,
        spring(dampingRatio=.80f,stiffness=Spring.StiffnessMedium),label="switch glass expansion")
    val expansion=active.coerceIn(0f,1f)
    val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
    val target=if(checked xor rtl)1f else 0f
    val density=LocalDensity.current
    val travel=with(density){24.dp.toPx()}
    var dragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(target) }
    // A release settles from the actual finger position, not the old checked position.
    LaunchedEffect(target,dragging) {
        if(!dragging) animate(dragPosition,target,
            animationSpec=spring(dampingRatio=.85f,stiffness=Spring.StiffnessMediumLow)) { value,_ ->
            if(!dragging) dragPosition=value.coerceIn(0f,1f)
        }
    }
    val position=dragPosition
    val accent=Accent
    val trackColor by animateColorAsState(if(checked)artworkTrackColor(accent) else Color(0xff464149),tween(220),label="switch track")
    val thumbColor=artworkThumbColor(accent)
    val currentChecked by rememberUpdatedState(checked)
    val currentChange by rememberUpdatedState(onCheckedChange)
    val currentRtl by rememberUpdatedState(rtl)
    val dragState=rememberDraggableState { delta ->
        dragPosition=(dragPosition+delta/travel).coerceIn(0f,1f)
    }
    // Keep an accessible switch role and keyboard/tap handling, with horizontal dragging.
    Box(modifier.size(width=82.dp,height=48.dp)
        .toggleable(value=checked,interactionSource=interaction,indication=null,
            role=Role.Switch,onValueChange=onCheckedChange)
        .draggable(state=dragState,orientation=Orientation.Horizontal,interactionSource=interaction,
            onDragStarted={dragging=true},
            onDragStopped={
                val next=(dragPosition>=.5f) xor currentRtl
                if(next!=currentChecked)currentChange(next)
                dragging=false
            }),contentAlignment=Alignment.Center) {
        val lensWidth=32.dp+14.dp*expansion
        val lensHeight=24.dp+12.dp*expansion
        val centerX=29.dp+24.dp*position
        // The source layer contains the track only. AGSL samples this actual layer;
        // the transparent region beyond the track remains transparent.
        val opticalEffect=rememberSwitchLens(centerX.value,lensWidth.value,lensHeight.value,expansion)
        Canvas(Modifier.fillMaxSize().graphicsLayer { renderEffect=opticalEffect }) {
            val w=60.dp.toPx(); val h=28.dp.toPx()
            val origin=Offset((size.width-w)/2,(size.height-h)/2)
            drawRoundRect(Brush.verticalGradient(
                listOf(lerp(trackColor,Color.White,.06f),trackColor,lerp(trackColor,Color.Black,.09f)),
                startY=origin.y,endY=origin.y+h),
                origin,Size(w,h),CornerRadius(h/2))
            drawRoundRect(Color.White.copy(alpha=.12f),origin,Size(w,h),CornerRadius(h/2),
                style=Stroke(.65.dp.toPx()))
        }
        Canvas(Modifier.fillMaxSize()) {
            val w=lensWidth.toPx(); val h=lensHeight.toPx()
            val x=centerX.toPx(); val y=size.height/2f
            val start=Offset(x-w/2,y-h/2)
            val dimensions=Size(w,h)
            val radius=CornerRadius(h/2)
            val rest=1f-expansion
            if(rest>.001f) {
                drawRoundRect(Color.Black.copy(alpha=.16f*rest),
                    start+Offset(0f,1.dp.toPx()),dimensions,radius)
                drawRoundRect(Brush.verticalGradient(listOf(lerp(thumbColor,Color.White,.12f),thumbColor),
                    startY=start.y,endY=start.y+h),start,dimensions,radius,alpha=rest)
            }
            if(expansion>.001f) {
                // A transparent lens tint, not a solid thumb. The track shines through it.
                drawRoundRect(Brush.verticalGradient(listOf(
                    Color.White.copy(alpha=.16f),Color.White.copy(alpha=.025f),
                    Color.Black.copy(alpha=.09f)),startY=start.y,endY=start.y+h),
                    start,dimensions,radius,alpha=expansion)
                val rim=Brush.linearGradient(
                    0f to Color.White.copy(alpha=.92f),
                    .34f to Color.White.copy(alpha=.23f),
                    .58f to Color.White.copy(alpha=.13f),
                    1f to Color.White.copy(alpha=.72f),
                    start=Offset(start.x,start.y),end=Offset(start.x+w,start.y+h))
                drawRoundRect(rim,start,dimensions,radius,alpha=expansion,
                    style=Stroke(1.dp.toPx()))
                val inset=1.5.dp.toPx()
                drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha=.30f),Color.Transparent,Color.White.copy(alpha=.17f)),
                    startY=start.y,endY=start.y+h),
                    start+Offset(inset,inset),Size(w-2*inset,h-2*inset),CornerRadius(h/2-inset),
                    alpha=expansion,style=Stroke(.65.dp.toPx()))
            }
        }
    }
}

@Composable
internal fun rememberSwitchLens(centerDp:Float,widthDp:Float,heightDp:Float,amount:Float,centerYDp:Float=24f):RenderEffect? {
    val density=LocalDensity.current.density
    return remember(centerDp,widthDp,heightDp,amount,density,centerYDp) {
        if(Build.VERSION.SDK_INT<33 || amount<.01f)null
        else runCatching {
            switchLensEffect(centerDp*density,centerYDp*density,widthDp*density,heightDp*density,amount,density)
        }.getOrNull()
    }
}

@RequiresApi(33)
private fun switchLensEffect(x:Float,y:Float,width:Float,height:Float,amount:Float,density:Float):RenderEffect {
    val shader=android.graphics.RuntimeShader(SWITCH_LENS_SHADER)
    shader.setFloatUniform("center",x,y)
    shader.setFloatUniform("extent",width/2,height/2)
    shader.setFloatUniform("amount",amount)
    shader.setFloatUniform("rim",4f*density)
    return android.graphics.RenderEffect.createRuntimeShaderEffect(shader,"track").asComposeRenderEffect()
}

private const val SWITCH_LENS_SHADER="""
uniform shader track;
uniform float2 center;
uniform float2 extent;
uniform float amount;
uniform float rim;
half4 main(float2 p) {
    float2 local = p-center;
    float radius = extent.y;
    float axis = max(0.0,extent.x-radius);
    float2 v = local-float2(clamp(local.x,-axis,axis),0.0);
    float d = length(v);
    float coverage = 1.0-smoothstep(radius-1.0,radius,d);
    half4 original = track.eval(p);
    if(coverage<=0.0) return original;
    // Magnify the track under the glass and gently bend light along the rim.
    float edge=clamp(d/max(radius,1.0),0.0,1.0);
    float2 normal=v/max(d,0.001);
    float2 samplePoint=center+local*(1.0-0.22*amount);
    samplePoint-=normal*rim*smoothstep(0.48,0.99,edge)*amount;
    half4 refracted=track.eval(samplePoint);
    return mix(original,refracted,half(coverage*amount));
}
"""
