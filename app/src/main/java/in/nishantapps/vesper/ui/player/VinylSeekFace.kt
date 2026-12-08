package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlin.math.*

/** Keep the track just outside the record, with a narrow clear gap.
 * The glass lens may straddle the edge as it expands. */
internal const val VINYL_SEEK_RADIUS_FRACTION=.445f
internal fun vinylTrackWidth(side:Float)=min(5f,side*.020f)
internal fun vinylRingGap(side:Float)=min(3f,side*.012f)
internal fun vinylDiscScale(side:Float):Float =
    if(side<=0f)0f else ((side*VINYL_SEEK_RADIUS_FRACTION-vinylTrackWidth(side)/2f-vinylRingGap(side))*2f/(side*.965f))
        .coerceIn(0f,1f)

internal fun vinylThumbDiameter(side:Float,expansion:Float):Float =
    min(18f,side*.065f)+min(12f,side*.025f)*expansion.coerceIn(0f,1f)

internal fun vinylSeekFraction(x:Float,y:Float,width:Float,height:Float):Float {
    val angle=atan2((y-height/2f).toDouble(),(x-width/2f).toDouble())
    return (((angle+PI/2+2*PI)%(2*PI))/(2*PI)).toFloat()
}

/** Keep the disc's visual rotation continuous at the 12 o'clock seam. */
internal fun vinylSeekDelta(previous:Float,next:Float):Float {
    val turns=next.coerceIn(0f,1f)-previous.coerceIn(0f,1f)
    return (when {
        turns>.5f->turns-1f
        turns<-.5f->turns+1f
        else->turns
    })*360f
}

@Composable
internal fun VinylSeekFace(record:Record,spinning:Boolean,fraction:Float,scrubbing:Boolean,
    scrubRotation:Float,onSeek:(Float)->Unit,modifier:Modifier=Modifier,enabled:Boolean=true) {
    val accent=Accent
    val progress=fraction.coerceIn(0f,1f)
    val expansion by animateFloatAsState(if(scrubbing)1f else 0f,
        spring(dampingRatio=.78f,stiffness=Spring.StiffnessMedium),label="vinyl seek glass")
    val expanded=expansion.coerceIn(0f,1f)
    BoxWithConstraints(modifier.fillMaxSize().semantics {
        progressBarRangeInfo=ProgressBarRangeInfo(progress,0f..1f)
        contentDescription="Playback position"
        if(enabled)setProgress{onSeek(it.coerceIn(0f,1f));true}
        else disabled()
    },contentAlignment=Alignment.Center) {
        val side=minOf(maxWidth.value,maxHeight.value)
        val radius=side*VINYL_SEEK_RADIUS_FRACTION
        val angle=progress*2f*PI.toFloat()-PI.toFloat()/2f
        val thumbDiameter=vinylThumbDiameter(side,expanded)
        val lens=rememberSwitchLens(maxWidth.value/2f+radius*cos(angle),thumbDiameter,thumbDiameter,
            expanded,maxHeight.value/2f+radius*sin(angle))
        // Refract the ring layer beneath the lens, keeping the separate record centered.
        Box(Modifier.fillMaxSize().graphicsLayer {renderEffect=lens},contentAlignment=Alignment.Center) {
            Vinyl(record,spinning && !scrubbing,Modifier.fillMaxSize(vinylDiscScale(side)),glow=true,rotationOffset=scrubRotation)
            Canvas(Modifier.fillMaxSize()) {
                val r=size.minDimension*VINYL_SEEK_RADIUS_FRACTION
                val trackWidth=vinylTrackWidth(side).dp.toPx()
                val origin=Offset(center.x-r,center.y-r)
                val bounds=Size(r*2,r*2)
                drawCircle(Color.Black.copy(alpha=.28f),r,style=Stroke(trackWidth+1.dp.toPx()))
                drawCircle(Brush.linearGradient(listOf(Color.White.copy(alpha=.28f),
                    accent.copy(alpha=.14f),Color.White.copy(alpha=.09f))),r,style=Stroke(trackWidth))
                if(progress>0f)drawArc(Brush.sweepGradient(
                    listOf(accent.copy(alpha=.56f),lerp(accent,Color.White,.38f).copy(alpha=.86f),accent.copy(alpha=.68f))),
                    -90f,progress*360f,false,origin,bounds,style=Stroke(trackWidth,cap=StrokeCap.Round))
                drawCircle(Color.White.copy(alpha=.15f),r+trackWidth*.40f,style=Stroke(.6.dp.toPx()))
                drawCircle(Color.Black.copy(alpha=.24f),r-trackWidth*.40f,style=Stroke(.7.dp.toPx()))
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val r=size.minDimension*VINYL_SEEK_RADIUS_FRACTION
            val knob=Offset(center.x+r*cos(angle),center.y+r*sin(angle))
            val rr=thumbDiameter.dp.toPx()/2f
            val top=knob-Offset(rr,rr)
            val bottom=knob+Offset(rr,rr)
            drawCircle(Color.Black.copy(alpha=.26f),rr,knob+Offset(0f,1.5.dp.toPx()))
            drawCircle(Brush.linearGradient(listOf(
                lerp(accent,Color.White,.70f).copy(alpha=.68f-.40f*expanded),
                accent.copy(alpha=.40f-.29f*expanded),
                Color.White.copy(alpha=.19f)),start=top,end=bottom),rr,knob)
            drawCircle(Brush.linearGradient(listOf(Color.White.copy(alpha=.94f),Color.White.copy(alpha=.14f),
                lerp(accent,Color.White,.6f).copy(alpha=.80f)),start=top,end=bottom),
                rr,knob,style=Stroke(.9.dp.toPx()))
            if(expanded>.01f)drawCircle(Color.White.copy(alpha=.22f*expanded),
                (rr-1.8.dp.toPx()).coerceAtLeast(0f),knob,style=Stroke(.65.dp.toPx()))
        }
    }
}
