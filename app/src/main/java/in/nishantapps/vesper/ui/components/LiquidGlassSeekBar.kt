package `in`.nishantapps.vesper.ui.components

import `in`.nishantapps.vesper.ui.theme.artworkThumbColor
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Material slider semantics and gestures, with our own optical track and thumb.
 * Only the small track layer is refracted, and only while interacting (API 33+).
 * Older Android versions retain the translucent material without the shader. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiquidGlassSeekBar(value:Float,onValueChange:(Float)->Unit,onValueChangeFinished:()->Unit,
    enabled:Boolean,modifier:Modifier=Modifier,compact:Boolean=false,preview:Boolean=false,
    valueRange:ClosedFloatingPointRange<Float> = 0f..1f,steps:Int=0,tint:Color=Accent,
    description:String="Playback position") {
    val interaction=remember{MutableInteractionSource()}
    val dragged by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val animated by animateFloatAsState(if(enabled && (dragged || pressed))1f else 0f,
        spring(dampingRatio=.78f,stiffness=Spring.StiffnessMedium),label="seek lens")
    val expansion=animated.coerceIn(0f,1f)
    val accent=tint
    val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
    val opacity=if(enabled || preview)1f else .40f
    val lensWidth=if(compact)14f+12f*expansion else 18f+16f*expansion
    val lensHeight=if(compact)10f+10f*expansion else 12f+14f*expansion
    val layerHeight=if(compact)32 else 44
    val thumbWidth=if(compact)30 else 38
    Slider(value=value.coerceIn(valueRange.start,valueRange.endInclusive),valueRange=valueRange,steps=steps,onValueChange=onValueChange,onValueChangeFinished=onValueChangeFinished,
        enabled=enabled,interactionSource=interaction,
        modifier=modifier.height(if(compact)36.dp else 48.dp).semantics{contentDescription=description},
        thumb={
            // A fixed measurement keeps the slider's touch mapping stable as the lens expands.
            Canvas(Modifier.size(width=thumbWidth.dp,height=layerHeight.dp)) {
                val w=lensWidth.dp.toPx();val h=lensHeight.dp.toPx()
                val origin=Offset(center.x-w/2,center.y-h/2)
                val dimensions=Size(w,h);val corner=CornerRadius(h/2)
                val thumb=artworkThumbColor(accent)
                drawRoundRect(Color.Black.copy(alpha=.21f*opacity),origin+Offset(0f,1.5.dp.toPx()),dimensions,corner)
                if(expansion<.999f)drawRoundRect(Brush.verticalGradient(
                    listOf(lerp(thumb,Color.White,.35f),thumb,lerp(thumb,accent,.28f)),startY=origin.y,endY=origin.y+h),
                    origin,dimensions,corner,alpha=(1f-expansion)*opacity)
                if(expansion>.001f)drawRoundRect(Brush.verticalGradient(
                    listOf(accent.copy(alpha=.22f),Color.White.copy(alpha=.055f),accent.copy(alpha=.16f)),
                    startY=origin.y,endY=origin.y+h),origin,dimensions,corner,alpha=expansion*opacity)
                drawRoundRect(Brush.linearGradient(
                    listOf(Color.White.copy(alpha=.92f),Color.White.copy(alpha=.20f),Color.White.copy(alpha=.12f),
                        lerp(accent,Color.White,.65f).copy(alpha=.78f)),start=origin,end=origin+Offset(w,h)),
                    origin,dimensions,corner,alpha=opacity,style=Stroke(.85.dp.toPx()))
                if(expansion>.001f) {
                    val inset=1.5.dp.toPx()
                    drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha=.35f),Color.Transparent,accent.copy(alpha=.45f)),
                        startY=origin.y,endY=origin.y+h),
                        origin+Offset(inset,inset),Size(w-2*inset,h-2*inset),CornerRadius(h/2-inset),
                        alpha=expansion*opacity,style=Stroke(.6.dp.toPx()))
                }
            }
        },
        track={state->
            BoxWithConstraints(Modifier.fillMaxWidth().height(layerHeight.dp)) {
                val fraction=((state.value-valueRange.start)/(valueRange.endInclusive-valueRange.start).coerceAtLeast(.0001f)).coerceIn(0f,1f)
                val physicalFraction=if(rtl)1f-fraction else fraction
                val lens=rememberSwitchLens(maxWidth.value*physicalFraction,lensWidth,lensHeight,expansion,layerHeight/2f)
                Canvas(Modifier.fillMaxSize().graphicsLayer {renderEffect=lens}) {
                    val h=(if(compact)6f+2f*expansion else 8f+3f*expansion).dp.toPx().coerceAtMost(size.height)
                    val y=(size.height-h)/2
                    val origin=Offset(0f,y);val dimensions=Size(size.width,h);val corner=CornerRadius(h/2)
                    drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha=.20f*opacity),
                        accent.copy(alpha=.09f*opacity),Color.Black.copy(alpha=.17f*opacity)),startY=y,endY=y+h),
                        origin,dimensions,corner)
                    if(fraction>0f)clipRect(left=if(rtl)size.width*physicalFraction else 0f,
                        right=if(rtl)size.width else size.width*physicalFraction) {
                        drawRoundRect(Brush.verticalGradient(listOf(lerp(accent,Color.White,.25f).copy(alpha=.94f*opacity),
                            accent.copy(alpha=.76f*opacity),lerp(accent,Color.Black,.20f).copy(alpha=.68f*opacity)),startY=y,endY=y+h),
                            origin,dimensions,corner)
                    }
                    drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha=.36f*opacity),
                        Color.White.copy(alpha=.055f*opacity),accent.copy(alpha=.20f*opacity)),startY=y,endY=y+h),
                        origin,dimensions,corner,style=Stroke(.65.dp.toPx()))
                }
            }
        })
}
